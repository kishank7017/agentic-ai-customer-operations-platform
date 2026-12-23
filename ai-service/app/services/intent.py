"""Schema-validated intent classification into KNOWLEDGE, BOOKING, SUPPORT, ESCALATION."""

import re
from datetime import date, timedelta

from app.llm.base import TokenUsage
from app.llm.providers import get_llm_provider
from app.rag.security import detect_prompt_injection
from app.schemas.models import IntentClassification, IntentType

_ESCALATION_KW = re.compile(
    r"\b(human|agent|manager|staff|person|representative|escalate|speak to someone|talk to someone|legal|refund dispute|fraud)\b",
    re.I,
)
_BOOKING_KW = re.compile(
    r"\b(book|booking|reserve|reservation|room|suite|available|availability|check[- ]?in date|check[- ]?out date|cancel|stay|nights?|guests?|price per night)\b",
    re.I,
)
_SUPPORT_KW = re.compile(
    r"\b(ticket|issue|problem|broken|wifi not working|not working|dirty|leaking|noise|refund|billing|charged twice|missing|lost|ac not working|complaint|help me fix|cold|housekeeping|keycard|invoice)\b",
    re.I,
)


def extract_booking_entities(text: str) -> dict:
    entities: dict = {}
    dates = re.findall(r"\b(\d{4}-\d{2}-\d{2})\b", text)
    if len(dates) >= 2:
        entities["check_in_date"] = dates[0]
        entities["check_out_date"] = dates[1]
    elif len(dates) == 1:
        entities["check_in_date"] = dates[0]
    elif re.search(r"\btomorrow\b", text, re.I):
        entities["check_in_date"] = (date.today() + timedelta(days=1)).isoformat()
        nights_m = re.search(r"(\d+)\s+nights?", text, re.I)
        if nights_m:
            nights = int(nights_m.group(1))
            entities["check_out_date"] = (date.today() + timedelta(days=1 + nights)).isoformat()

    guests_m = re.search(r"(\d+)\s*(?:guests?|adults?|people|persons?)", text, re.I)
    if guests_m:
        entities["guest_count"] = int(guests_m.group(1))

    rooms_m = re.search(r"(\d+)\s*rooms?", text, re.I)
    if rooms_m:
        entities["rooms_requested"] = int(rooms_m.group(1))

    booking_id_m = re.search(
        r"\b([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\b", text, re.I
    )
    if booking_id_m:
        entities["booking_id"] = booking_id_m.group(1)

    if re.search(r"\bcancel\b", text, re.I):
        entities["action"] = "cancel"
    elif re.search(r"\b(status|lookup|check my booking|my reservation|find booking)\b", text, re.I):
        entities["action"] = "lookup"
    elif re.search(r"\b(book|reserve|make a booking|confirm)\b", text, re.I):
        entities["action"] = "create"
    elif re.search(r"\b(available|availability|free rooms?)\b", text, re.I):
        entities["action"] = "availability"
    return entities


def heuristic_classify(message: str) -> IntentClassification:
    injected, _ = detect_prompt_injection(message)
    entities = extract_booking_entities(message)

    if injected:
        return IntentClassification(
            intent=IntentType.ESCALATION,
            confidence=0.98,
            reasoning="Prompt injection or policy bypass attempt detected.",
            requires_tools=False,
            prompt_injection_detected=True,
            extracted_entities={},
        )
    if _ESCALATION_KW.search(message) and not re.search(r"\b(cancel my booking)\b", message, re.I):
        return IntentClassification(
            intent=IntentType.ESCALATION,
            confidence=0.90,
            reasoning="Customer requested human/manager escalation.",
            requires_tools=False,
            extracted_entities=entities,
        )
    if _SUPPORT_KW.search(message) and not re.search(r"\b(check availability|book a room|reserve|refund dispute|fraud)\b", message, re.I):
        return IntentClassification(
            intent=IntentType.SUPPORT,
            confidence=0.86,
            reasoning="Customer reported a support/service issue.",
            requires_tools=True,
            extracted_entities=entities,
        )
    if _BOOKING_KW.search(message):
        # Policy questions like "what is the check-in policy" or "spa massage discount if I book ahead" belong to KNOWLEDGE
        if re.search(r"\b(policy|time is check-in|what time|allowed|pets|parking|breakfast|wifi password|hours|included|deluxe rooms?|spa|massage|discount)\b", message, re.I) and "check_in_date" not in entities and not re.search(r"\b(cancel my|book a|reserve a|availability)\b", message, re.I):
            return IntentClassification(
                intent=IntentType.KNOWLEDGE,
                confidence=0.82,
                reasoning="Question is about hotel policy/FAQ rather than a reservation action.",
                requires_tools=False,
                extracted_entities=entities,
            )
        return IntentClassification(
            intent=IntentType.BOOKING,
            confidence=0.89,
            reasoning="Customer asked about room availability, reservation, lookup, or cancellation.",
            requires_tools=True,
            extracted_entities=entities,
        )
    if re.search(r"\bwhat\s+rooms?\b", message, re.I):
        return IntentClassification(
            intent=IntentType.BOOKING,
            confidence=0.84,
            reasoning="Customer asked about available room types.",
            requires_tools=True,
            extracted_entities=entities,
        )
    return IntentClassification(
        intent=IntentType.KNOWLEDGE,
        confidence=0.78,
        reasoning="General question routed to business knowledge RAG.",
        requires_tools=False,
        extracted_entities=entities,
    )


async def classify_intent(
    message: str,
    llm_provider: str | None = None,
    llm_model: str | None = None,
) -> tuple[IntentClassification, TokenUsage]:
    # Always run deterministic injection guardrail first (zero trust on LLM for security)
    injected, _ = detect_prompt_injection(message)
    if injected:
        return (
            IntentClassification(
                intent=IntentType.ESCALATION,
                confidence=0.99,
                reasoning="Blocked suspicious prompt injection attempt.",
                requires_tools=False,
                prompt_injection_detected=True,
            ),
            TokenUsage(),
        )

    provider = get_llm_provider(llm_provider, llm_model)
    if provider.provider_name == "mock":
        return heuristic_classify(message), TokenUsage()

    try:
        parsed, usage = await provider.structured_output(
            messages=[
                {
                    "role": "system",
                    "content": (
                        "Classify the hotel customer's message into exactly one intent: "
                        "KNOWLEDGE (FAQ/policies/amenities), BOOKING (availability/create/lookup/cancel reservation), "
                        "SUPPORT (complaints/broken items/billing issues/tickets), or ESCALATION (explicitly asks for a human/manager). "
                        "Extract check_in_date, check_out_date (YYYY-MM-DD), guest_count, rooms_requested, booking_id, and action "
                        "(availability|create|lookup|cancel) when present."
                    ),
                },
                {"role": "user", "content": message},
            ],
            schema=IntentClassification,
            temperature=0.0,
        )
        # Merge deterministic entity hints if LLM missed any
        hints = extract_booking_entities(message)
        for k, v in hints.items():
            parsed.extracted_entities.setdefault(k, v)
        return parsed, usage
    except Exception:
        # Graceful fallback to schema-validated heuristic classifier on malformed LLM output
        return heuristic_classify(message), TokenUsage()
