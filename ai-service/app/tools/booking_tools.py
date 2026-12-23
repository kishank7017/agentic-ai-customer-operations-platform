"""Pydantic-validated agent tools wrapping internal Spring Boot APIs."""

import hashlib
import time
from typing import Any
from pydantic import BaseModel, Field

from app.observability.telemetry import TOOL_CALLS_TOTAL
from app.schemas.models import ToolCallRecord
from app.services.backend_client import BackendAPIError, BackendClient


class AvailabilityInput(BaseModel):
    business_id: str
    check_in_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    check_out_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    guest_count: int = Field(default=1, ge=1, le=20)
    rooms_requested: int = Field(default=1, ge=1, le=10)


class CreateBookingInput(BaseModel):
    business_id: str
    room_id: str
    customer_id: str
    check_in_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    check_out_date: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    guest_count: int = Field(default=1, ge=1, le=20)
    rooms_booked: int = Field(default=1, ge=1, le=10)
    idempotency_key: str = Field(min_length=4, max_length=128)


class LookupBookingInput(BaseModel):
    booking_id: str
    business_id: str
    customer_id: str


class CancelBookingInput(BaseModel):
    booking_id: str
    business_id: str
    customer_id: str
    reason: str = "Cancelled by customer request"


class CreateTicketInput(BaseModel):
    business_id: str
    customer_id: str
    subject: str = Field(min_length=3, max_length=255)
    description: str = Field(min_length=5, max_length=4000)
    priority: str = Field(default="MEDIUM", pattern="^(LOW|MEDIUM|HIGH|URGENT)$")


class LookupCustomerInput(BaseModel):
    customer_id: str
    business_id: str


def make_idempotency_key(execution_id: str, room_id: str, check_in: str, check_out: str) -> str:
    raw = f"{execution_id}:{room_id}:{check_in}:{check_out}"
    return "idem_" + hashlib.sha256(raw.encode("utf-8")).hexdigest()[:24]


class AgentTools:
    def __init__(self, client: BackendClient | None = None):
        self.client = client or BackendClient()

    async def check_availability(self, data: AvailabilityInput) -> tuple[list[dict[str, Any]], ToolCallRecord]:
        t0 = time.perf_counter()
        try:
            res = await self.client.check_availability({
                "businessId": data.business_id,
                "checkInDate": data.check_in_date,
                "checkOutDate": data.check_out_date,
                "guestCount": data.guest_count,
                "roomsRequested": data.rooms_requested,
            })
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="check_availability", status="SUCCESS").inc()
            return res, ToolCallRecord(
                tool_name="check_availability",
                arguments=data.model_dump(),
                status="SUCCESS",
                latency_ms=ms,
                result_summary=f"Found {len(res)} available room type(s)",
            )
        except Exception as exc:
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="check_availability", status="ERROR").inc()
            return [], ToolCallRecord(
                tool_name="check_availability",
                arguments=data.model_dump(),
                status="ERROR",
                latency_ms=ms,
                result_summary=str(exc)[:200],
            )

    async def create_booking(self, data: CreateBookingInput) -> tuple[dict[str, Any] | None, ToolCallRecord]:
        t0 = time.perf_counter()
        try:
            res = await self.client.create_booking({
                "businessId": data.business_id,
                "roomId": data.room_id,
                "customerId": data.customer_id,
                "checkInDate": data.check_in_date,
                "checkOutDate": data.check_out_date,
                "guestCount": data.guest_count,
                "roomsBooked": data.rooms_booked,
                "idempotencyKey": data.idempotency_key,
            })
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="create_booking", status="SUCCESS").inc()
            return res, ToolCallRecord(
                tool_name="create_booking",
                arguments=data.model_dump(),
                status="SUCCESS",
                latency_ms=ms,
                result_summary=f"Booking {res.get('id')} confirmed",
            )
        except BackendAPIError as exc:
            ms = int((time.perf_counter() - t0) * 1000)
            status = "DENIED" if exc.status_code == 403 else "ERROR"
            TOOL_CALLS_TOTAL.labels(tool_name="create_booking", status=status).inc()
            return None, ToolCallRecord(
                tool_name="create_booking",
                arguments=data.model_dump(),
                status=status,
                latency_ms=ms,
                result_summary=str(exc)[:200],
            )

    async def lookup_booking(self, data: LookupBookingInput) -> tuple[dict[str, Any] | None, ToolCallRecord]:
        t0 = time.perf_counter()
        try:
            res = await self.client.get_booking(data.booking_id, data.business_id, data.customer_id)
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="lookup_booking", status="SUCCESS").inc()
            return res, ToolCallRecord(
                tool_name="lookup_booking",
                arguments=data.model_dump(),
                status="SUCCESS",
                latency_ms=ms,
                result_summary=f"Status: {res.get('status')}",
            )
        except BackendAPIError as exc:
            ms = int((time.perf_counter() - t0) * 1000)
            status = "DENIED" if exc.status_code == 403 else "ERROR"
            TOOL_CALLS_TOTAL.labels(tool_name="lookup_booking", status=status).inc()
            return None, ToolCallRecord(
                tool_name="lookup_booking",
                arguments=data.model_dump(),
                status=status,
                latency_ms=ms,
                result_summary=str(exc)[:200],
            )

    async def cancel_booking(self, data: CancelBookingInput) -> tuple[dict[str, Any] | None, ToolCallRecord]:
        t0 = time.perf_counter()
        try:
            res = await self.client.cancel_booking(data.booking_id, {
                "businessId": data.business_id,
                "customerId": data.customer_id,
                "reason": data.reason,
            })
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="cancel_booking", status="SUCCESS").inc()
            return res, ToolCallRecord(
                tool_name="cancel_booking",
                arguments=data.model_dump(),
                status="SUCCESS",
                latency_ms=ms,
                result_summary=f"Booking {data.booking_id} cancelled",
            )
        except BackendAPIError as exc:
            ms = int((time.perf_counter() - t0) * 1000)
            status = "DENIED" if exc.status_code == 403 else "ERROR"
            TOOL_CALLS_TOTAL.labels(tool_name="cancel_booking", status=status).inc()
            return None, ToolCallRecord(
                tool_name="cancel_booking",
                arguments=data.model_dump(),
                status=status,
                latency_ms=ms,
                result_summary=str(exc)[:200],
            )

    async def create_ticket(self, data: CreateTicketInput) -> tuple[dict[str, Any] | None, ToolCallRecord]:
        t0 = time.perf_counter()
        try:
            res = await self.client.create_ticket({
                "businessId": data.business_id,
                "customerId": data.customer_id,
                "subject": data.subject,
                "description": data.description,
                "priority": data.priority,
            })
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="create_ticket", status="SUCCESS").inc()
            return res, ToolCallRecord(
                tool_name="create_ticket",
                arguments=data.model_dump(),
                status="SUCCESS",
                latency_ms=ms,
                result_summary=f"Ticket {res.get('id')} created",
            )
        except Exception as exc:
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="create_ticket", status="ERROR").inc()
            return None, ToolCallRecord(
                tool_name="create_ticket",
                arguments=data.model_dump(),
                status="ERROR",
                latency_ms=ms,
                result_summary=str(exc)[:200],
            )

    async def lookup_customer(self, data: LookupCustomerInput) -> tuple[dict[str, Any] | None, ToolCallRecord]:
        t0 = time.perf_counter()
        try:
            res = await self.client.lookup_customer(data.customer_id, data.business_id)
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="lookup_customer", status="SUCCESS").inc()
            return res, ToolCallRecord(
                tool_name="lookup_customer",
                arguments=data.model_dump(),
                status="SUCCESS",
                latency_ms=ms,
                result_summary=f"Customer {res.get('fullName', '')}",
            )
        except Exception as exc:
            ms = int((time.perf_counter() - t0) * 1000)
            TOOL_CALLS_TOTAL.labels(tool_name="lookup_customer", status="ERROR").inc()
            return None, ToolCallRecord(
                tool_name="lookup_customer",
                arguments=data.model_dump(),
                status="ERROR",
                latency_ms=ms,
                result_summary=str(exc)[:200],
            )
