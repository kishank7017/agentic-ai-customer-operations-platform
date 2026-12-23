"""LangGraph stateful agent workflow with conditional routing, RAG, real tool calls,
durable checkpointing, and human-in-the-loop (HITL) approval pause/resume.
"""

import json
import logging
import time
import uuid
from typing import Any, TypedDict

from langgraph.graph import END, StateGraph

from app.config import estimate_cost_usd
from app.logging_config import execution_id_var, request_id_var
from app.observability.telemetry import AGENT_LATENCY_SECONDS, AGENT_REQUESTS_TOTAL
from app.rag.security import detect_prompt_injection
from app.rag.service import RAGService
from app.schemas.models import (
    ChatRequest,
    ChatResponse,
    Citation,
    IntentType,
    PendingApproval,
    ResumeRequest,
    ToolCallRecord,
)
from app.services.backend_client import BackendClient
from app.services.intent import classify_intent
from app.services.memory import build_context_window
from app.tools.booking_tools import (
    AgentTools,
    AvailabilityInput,
    CancelBookingInput,
    CreateBookingInput,
    CreateTicketInput,
    LookupBookingInput,
    make_idempotency_key,
)

logger = logging.getLogger(__name__)


class AgentState(TypedDict, total=False):
    execution_id: str
    request_id: str
    business_id: str
    business_name: str
    conversation_id: str
    customer_id: str
    customer_name: str
    message: str
    context_messages: list[dict[str, str]]
    summary: str
    llm_provider: str
    llm_model: str
    temperature: float
    bot_instructions: str
    require_booking_approval: bool
    currency: str
    intent: str
    confidence: float
    entities: dict[str, Any]
    injection_blocked: bool
    reply: str
    status: str
    citations: list[dict[str, Any]]
    tool_calls: list[dict[str, Any]]
    pending_approval: dict[str, Any] | None
    prompt_tokens: int
    completion_tokens: int
    error_reason: str | None


class AgentOrchestrator:
    def __init__(
        self,
        backend_client: BackendClient | None = None,
        rag_service: RAGService | None = None,
    ):
        self.backend = backend_client or BackendClient()
        self.tools = AgentTools(self.backend)
        self.rag = rag_service or RAGService()
        self.graph = self._build_graph()

    def _build_graph(self):
        workflow = StateGraph(AgentState)

        workflow.add_node("guardrail_input", self._guardrail_input_node)
        workflow.add_node("intent_router", self._intent_router_node)
        workflow.add_node("knowledge_node", self._knowledge_node)
        workflow.add_node("booking_node", self._booking_node)
        workflow.add_node("support_node", self._support_node)
        workflow.add_node("escalation_node", self._escalation_node)
        workflow.add_node("responder", self._responder_node)

        workflow.set_entry_point("guardrail_input")
        workflow.add_conditional_edges(
            "guardrail_input",
            lambda s: "escalation_node" if s.get("injection_blocked") else "intent_router",
            {"escalation_node": "escalation_node", "intent_router": "intent_router"},
        )
        workflow.add_conditional_edges(
            "intent_router",
            self._route_by_intent,
            {
                "knowledge_node": "knowledge_node",
                "booking_node": "booking_node",
                "support_node": "support_node",
                "escalation_node": "escalation_node",
            },
        )
        for node in ("knowledge_node", "booking_node", "support_node", "escalation_node"):
            workflow.add_edge(node, "responder")
        workflow.add_edge("responder", END)

        return workflow.compile()

    @staticmethod
    def _route_by_intent(state: AgentState) -> str:
        intent = state.get("intent", IntentType.KNOWLEDGE.value)
        if intent == IntentType.BOOKING.value:
            return "booking_node"
        if intent == IntentType.SUPPORT.value:
            return "support_node"
        if intent == IntentType.ESCALATION.value:
            return "escalation_node"
        return "knowledge_node"

    async def _guardrail_input_node(self, state: AgentState) -> dict[str, Any]:
        injected, rules = detect_prompt_injection(state["message"])
        if injected:
            logger.warning(
                "Prompt injection blocked",
                extra={"node": "guardrail_input", "business_id": state["business_id"], "failure_reason": str(rules)},
            )
            return {
                "injection_blocked": True,
                "intent": IntentType.ESCALATION.value,
                "reply": (
                    "I cannot process requests that attempt to bypass security rules, reveal system secrets, "
                    "or access another business's information. If you need assistance with a legitimate stay, "
                    "I'm happy to help or connect you with our team."
                ),
                "status": "COMPLETED",
            }
        return {"injection_blocked": False}

    async def _intent_router_node(self, state: AgentState) -> dict[str, Any]:
        classification, usage = await classify_intent(
            state["message"], state.get("llm_provider"), state.get("llm_model")
        )
        await self.backend.save_checkpoint(
            state["execution_id"],
            state["business_id"],
            state["conversation_id"],
            "intent_router",
            {"intent": classification.intent.value, "entities": classification.extracted_entities},
        )
        return {
            "intent": classification.intent.value,
            "confidence": classification.confidence,
            "entities": classification.extracted_entities,
            "prompt_tokens": state.get("prompt_tokens", 0) + usage.prompt_tokens,
            "completion_tokens": state.get("completion_tokens", 0) + usage.completion_tokens,
        }

    async def _knowledge_node(self, state: AgentState) -> dict[str, Any]:
        answer, citations, usage = await self.rag.answer_question(
            business_id=state["business_id"],
            question=state["message"],
            business_name=state.get("business_name", "our hotel"),
            bot_instructions=state.get("bot_instructions", ""),
            llm_provider=state.get("llm_provider"),
            llm_model=state.get("llm_model"),
            temperature=state.get("temperature", 0.2),
        )
        return {
            "reply": answer,
            "citations": [c.model_dump() for c in citations],
            "status": "COMPLETED",
            "prompt_tokens": state.get("prompt_tokens", 0) + usage.prompt_tokens,
            "completion_tokens": state.get("completion_tokens", 0) + usage.completion_tokens,
        }

    async def _booking_node(self, state: AgentState) -> dict[str, Any]:
        entities = state.get("entities") or {}
        action = entities.get("action", "availability")
        tool_calls: list[dict[str, Any]] = list(state.get("tool_calls") or [])
        business_id = state["business_id"]
        customer_id = state["customer_id"]
        currency = state.get("currency", "INR")

        # 1. Lookup existing booking
        if action == "lookup":
            booking_id = entities.get("booking_id")
            if not booking_id:
                return {
                    "reply": "To check your booking status, please share your booking confirmation ID (UUID).",
                    "status": "COMPLETED",
                    "tool_calls": tool_calls,
                }
            res, tc = await self.tools.lookup_booking(
                LookupBookingInput(booking_id=booking_id, business_id=business_id, customer_id=customer_id)
            )
            tool_calls.append(tc.model_dump())
            if res:
                return {
                    "reply": (
                        f"Your booking `{res.get('id')}` for **{res.get('roomName')}** "
                        f"({res.get('checkInDate')} to {res.get('checkOutDate')}) is currently **{res.get('status')}**. "
                        f"Total: {currency} {res.get('totalPrice')}."
                    ),
                    "status": "COMPLETED",
                    "tool_calls": tool_calls,
                }
            return {
                "reply": "I couldn't find that booking under your account. Please double-check the booking ID.",
                "status": "COMPLETED",
                "tool_calls": tool_calls,
            }

        # 2. Cancel booking (requires HITL approval when enabled)
        if action == "cancel":
            booking_id = entities.get("booking_id")
            if not booking_id:
                return {
                    "reply": "I can help cancel your reservation. Please provide the booking ID you'd like to cancel.",
                    "status": "COMPLETED",
                    "tool_calls": tool_calls,
                }
            if state.get("require_booking_approval", True):
                pending = PendingApproval(
                    action_type="CANCEL_BOOKING",
                    summary=f"Cancel booking {booking_id}?",
                    payload={"bookingId": booking_id, "customerId": customer_id, "reason": "Customer requested via chat"},
                )
                await self.backend.save_checkpoint(
                    state["execution_id"], business_id, state["conversation_id"], "approval_gate",
                    {"pending_approval": pending.model_dump()},
                )
                return {
                    "reply": f"Please confirm that you want to cancel booking `{booking_id}`. Once approved, I'll process the cancellation right away.",
                    "status": "PAUSED_APPROVAL",
                    "pending_approval": pending.model_dump(),
                    "tool_calls": tool_calls,
                }
            res, tc = await self.tools.cancel_booking(
                CancelBookingInput(booking_id=booking_id, business_id=business_id, customer_id=customer_id)
            )
            tool_calls.append(tc.model_dump())
            if res:
                return {
                    "reply": f"Your booking `{booking_id}` has been cancelled.",
                    "status": "COMPLETED",
                    "tool_calls": tool_calls,
                }
            return {
                "reply": f"I wasn't able to cancel that booking: {tc.result_summary}",
                "status": "COMPLETED",
                "tool_calls": tool_calls,
            }

        # 3. Availability or create booking — verify dates first
        check_in = entities.get("check_in_date")
        check_out = entities.get("check_out_date")
        guest_count = int(entities.get("guest_count", 2))
        rooms_req = int(entities.get("rooms_requested", 1))

        if not check_in or not check_out:
            return {
                "reply": (
                    "I'd be happy to check room availability and help you book! "
                    "Please share your **check-in date**, **check-out date** (YYYY-MM-DD), and number of **guests**."
                ),
                "status": "COMPLETED",
                "tool_calls": tool_calls,
            }

        if check_out <= check_in:
            return {
                "reply": "Your check-out date must be after your check-in date. Could you confirm the dates?",
                "status": "COMPLETED",
                "tool_calls": tool_calls,
            }

        rooms, tc = await self.tools.check_availability(
            AvailabilityInput(
                business_id=business_id,
                check_in_date=check_in,
                check_out_date=check_out,
                guest_count=guest_count,
                rooms_requested=rooms_req,
            )
        )
        tool_calls.append(tc.model_dump())

        if tc.status != "SUCCESS":
            return {
                "reply": "I couldn't reach our reservation system right now. Please try again in a moment or let me connect you with staff.",
                "status": "COMPLETED",
                "tool_calls": tool_calls,
            }

        if not rooms:
            return {
                "reply": (
                    f"Sorry, we don't have rooms available for {guest_count} guest(s) "
                    f"from {check_in} to {check_out}. Would you like to try different dates?"
                ),
                "status": "COMPLETED",
                "tool_calls": tool_calls,
            }

        # Format available options
        lines = [
            f"- **{r['roomName']}**: {currency} {r['estimatedTotalPrice']} total ({r['nights']} night(s), {r['availableRooms']} left)"
            for r in rooms[:5]
        ]

        if action == "create":
            chosen = rooms[0]
            idem_key = make_idempotency_key(state["execution_id"], chosen["roomId"], check_in, check_out)
            booking_payload = {
                "businessId": business_id,
                "roomId": chosen["roomId"],
                "roomName": chosen["roomName"],
                "customerId": customer_id,
                "checkInDate": check_in,
                "checkOutDate": check_out,
                "guestCount": guest_count,
                "roomsBooked": rooms_req,
                "estimatedTotalPrice": chosen["estimatedTotalPrice"],
                "idempotencyKey": idem_key,
            }
            if state.get("require_booking_approval", True):
                pending = PendingApproval(
                    action_type="CREATE_BOOKING",
                    summary=(
                        f"Book {rooms_req}x {chosen['roomName']} ({check_in} → {check_out}) "
                        f"for {guest_count} guest(s) — {currency} {chosen['estimatedTotalPrice']}"
                    ),
                    payload=booking_payload,
                )
                await self.backend.save_checkpoint(
                    state["execution_id"], business_id, state["conversation_id"], "approval_gate",
                    {"pending_approval": pending.model_dump()},
                )
                return {
                    "reply": (
                        f"Great news — **{chosen['roomName']}** is available!\n\n"
                        + "\n".join(lines)
                        + f"\n\nPlease confirm to finalize your booking for **{chosen['roomName']}** "
                        f"({check_in} to {check_out}, {currency} {chosen['estimatedTotalPrice']})."
                    ),
                    "status": "PAUSED_APPROVAL",
                    "pending_approval": pending.model_dump(),
                    "tool_calls": tool_calls,
                }

            booking, btc = await self.tools.create_booking(
                CreateBookingInput(
                    business_id=business_id,
                    room_id=chosen["roomId"],
                    customer_id=customer_id,
                    check_in_date=check_in,
                    check_out_date=check_out,
                    guest_count=guest_count,
                    rooms_booked=rooms_req,
                    idempotency_key=idem_key,
                )
            )
            tool_calls.append(btc.model_dump())
            if booking:
                return {
                    "reply": (
                        f"Your booking is confirmed! Confirmation ID: `{booking.get('id')}`\n"
                        f"Room: **{booking.get('roomName')}** | {check_in} to {check_out} | "
                        f"Total: {currency} {booking.get('totalPrice')}."
                    ),
                    "status": "COMPLETED",
                    "tool_calls": tool_calls,
                }
            return {
                "reply": f"I couldn't complete the booking: {btc.result_summary}",
                "status": "COMPLETED",
                "tool_calls": tool_calls,
            }

        return {
            "reply": (
                f"Here are our available rooms from {check_in} to {check_out} for {guest_count} guest(s):\n\n"
                + "\n".join(lines)
                + "\n\nWould you like me to reserve one of these for you?"
            ),
            "status": "COMPLETED",
            "tool_calls": tool_calls,
        }

    async def _support_node(self, state: AgentState) -> dict[str, Any]:
        subject = f"Guest inquiry: {state['message'][:80]}"
        ticket, tc = await self.tools.create_ticket(
            CreateTicketInput(
                business_id=state["business_id"],
                customer_id=state["customer_id"],
                subject=subject,
                description=state["message"],
                priority="HIGH" if any(w in state["message"].lower() for w in ("urgent", "charged twice", "broken", "fraud", "refund")) else "MEDIUM",
            )
        )
        tool_calls = list(state.get("tool_calls") or []) + [tc.model_dump()]
        if ticket:
            return {
                "reply": (
                    f"I've logged a support ticket (**`{ticket.get('id')}`**, priority: {ticket.get('priority')}) "
                    "for your issue. Our team will follow up with you promptly."
                ),
                "status": "COMPLETED",
                "tool_calls": tool_calls,
            }
        return {
            "reply": "I noted your issue, though our ticketing service is temporarily unavailable. A staff member will review this conversation directly.",
            "status": "COMPLETED",
            "tool_calls": tool_calls,
        }

    async def _escalation_node(self, state: AgentState) -> dict[str, Any]:
        if state.get("injection_blocked") and state.get("reply"):
            return {"status": "COMPLETED"}
        return {
            "reply": (
                "I've escalated your conversation to our human support team. "
                "A staff member will take over shortly — thank you for your patience."
            ),
            "status": "COMPLETED",
        }

    async def _responder_node(self, state: AgentState) -> dict[str, Any]:
        return {
            "status": state.get("status", "COMPLETED"),
        }

    async def run_chat(self, req: ChatRequest) -> ChatResponse:
        t0 = time.perf_counter()
        exec_id = req.execution_id or f"exec_{uuid.uuid4().hex}"
        req_id = req.request_id or request_id_var.get() or uuid.uuid4().hex

        request_id_var.set(req_id)
        execution_id_var.set(exec_id)

        context_msgs, new_summary = build_context_window(req.history, req.summary)

        initial: AgentState = {
            "execution_id": exec_id,
            "request_id": req_id,
            "business_id": req.business_id,
            "business_name": req.business_name,
            "conversation_id": req.conversation_id,
            "customer_id": req.customer_id,
            "customer_name": req.customer_name,
            "message": req.message,
            "context_messages": context_msgs,
            "summary": new_summary,
            "llm_provider": req.llm_provider,
            "llm_model": req.llm_model,
            "temperature": req.temperature,
            "bot_instructions": req.bot_instructions,
            "require_booking_approval": req.require_booking_approval,
            "currency": req.currency,
            "citations": [],
            "tool_calls": [],
            "pending_approval": None,
            "prompt_tokens": 0,
            "completion_tokens": 0,
            "error_reason": None,
        }

        try:
            final_state = await self.graph.ainvoke(initial)
            latency_ms = int((time.perf_counter() - t0) * 1000)
            intent_val = final_state.get("intent", IntentType.KNOWLEDGE.value)
            status_val = final_state.get("status", "COMPLETED")
            pt = int(final_state.get("prompt_tokens", 0))
            ct = int(final_state.get("completion_tokens", 0))
            cost = estimate_cost_usd(req.llm_model, pt, ct)

            AGENT_REQUESTS_TOTAL.labels(intent=intent_val, status=status_val, provider=req.llm_provider).inc()
            AGENT_LATENCY_SECONDS.labels(intent=intent_val).observe(latency_ms / 1000.0)

            pa_raw = final_state.get("pending_approval")
            pa = PendingApproval.model_validate(pa_raw) if pa_raw else None

            return ChatResponse(
                execution_id=exec_id,
                request_id=req_id,
                reply=final_state.get("reply", "How can I assist you today?"),
                intent=IntentType(intent_val),
                status=status_val,
                provider=req.llm_provider,
                model=req.llm_model,
                prompt_tokens=pt,
                completion_tokens=ct,
                total_tokens=pt + ct,
                estimated_cost_usd=cost,
                latency_ms=latency_ms,
                citations=[Citation.model_validate(c) for c in final_state.get("citations", [])],
                tool_calls=[ToolCallRecord.model_validate(tc) for tc in final_state.get("tool_calls", [])],
                pending_approval=pa,
                summary=new_summary,
            )
        except Exception as exc:
            latency_ms = int((time.perf_counter() - t0) * 1000)
            logger.exception("Agent execution failed", extra={"failure_reason": str(exc)})
            AGENT_REQUESTS_TOTAL.labels(intent="UNKNOWN", status="FAILED", provider=req.llm_provider).inc()
            return ChatResponse(
                execution_id=exec_id,
                request_id=req_id,
                reply="I ran into a temporary issue processing your request. Please try again or reach out to our team.",
                intent=IntentType.KNOWLEDGE,
                status="FAILED",
                provider=req.llm_provider,
                model=req.llm_model,
                latency_ms=latency_ms,
                error_reason=str(exc)[:300],
            )

    async def resume_approval(self, req: ResumeRequest) -> ChatResponse:
        t0 = time.perf_counter()
        req_id = req.request_id or uuid.uuid4().hex
        request_id_var.set(req_id)
        execution_id_var.set(req.execution_id)

        if not req.approved:
            note_part = f" ({req.decision_note})" if req.decision_note else ""
            return ChatResponse(
                execution_id=req.execution_id,
                request_id=req_id,
                reply=f"Understood — the action was declined{note_part} and no changes were made.",
                intent=IntentType.BOOKING,
                status="COMPLETED",
                provider=req.llm_provider,
                model=req.llm_model,
                latency_ms=int((time.perf_counter() - t0) * 1000),
            )

        payload = json.loads(req.payload_json or "{}")
        tool_calls: list[ToolCallRecord] = []

        if req.action_type == "CREATE_BOOKING":
            res, tc = await self.tools.create_booking(
                CreateBookingInput(
                    business_id=req.business_id,
                    room_id=payload["roomId"],
                    customer_id=payload["customerId"],
                    check_in_date=payload["checkInDate"],
                    check_out_date=payload["checkOutDate"],
                    guest_count=int(payload.get("guestCount", 1)),
                    rooms_booked=int(payload.get("roomsBooked", 1)),
                    idempotency_key=payload.get("idempotencyKey") or f"apr_{req.approval_id}",
                )
            )
            tool_calls.append(tc)
            reply = (
                f"Approved and confirmed! Your booking ID is `{res.get('id')}` for "
                f"**{res.get('roomName')}** ({res.get('checkInDate')} to {res.get('checkOutDate')}), "
                f"total {res.get('totalPrice')}."
                if res
                else f"Approval received, but booking could not be completed: {tc.result_summary}"
            )
        elif req.action_type == "CANCEL_BOOKING":
            res, tc = await self.tools.cancel_booking(
                CancelBookingInput(
                    booking_id=payload["bookingId"],
                    business_id=req.business_id,
                    customer_id=payload["customerId"],
                    reason=payload.get("reason", "Approved cancellation"),
                )
            )
            tool_calls.append(tc)
            reply = (
                f"Confirmed! Booking `{payload['bookingId']}` has been cancelled."
                if res
                else f"Approval received, but cancellation failed: {tc.result_summary}"
            )
        else:
            reply = f"Unsupported approval action type: {req.action_type}"

        return ChatResponse(
            execution_id=req.execution_id,
            request_id=req_id,
            reply=reply,
            intent=IntentType.BOOKING,
            status="COMPLETED",
            provider=req.llm_provider,
            model=req.llm_model,
            latency_ms=int((time.perf_counter() - t0) * 1000),
            tool_calls=tool_calls,
        )
