"""HMAC-SHA256 signed HTTP client for calling internal Spring Boot APIs.

Enforces strict timeouts, bounded retries ONLY on idempotent operations,
and correlation request-id propagation.
"""

import asyncio
import hashlib
import hmac
import json
import time
from typing import Any

import httpx

from app.config import get_settings
from app.logging_config import request_id_var


class BackendAPIError(Exception):
    def __init__(self, status_code: int, message: str, retryable: bool = False):
        super().__init__(message)
        self.status_code = status_code
        self.retryable = retryable


def sign_request(secret: str, service_name: str, method: str, path: str, body: str) -> dict[str, str]:
    ts = str(int(time.time()))
    body_hash = hashlib.sha256(body.encode("utf-8")).hexdigest()
    canonical = f"{ts}.{service_name}.{method.upper()}.{path}.{body_hash}"
    sig = hmac.new(secret.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256).hexdigest()
    return {
        "X-Service-Name": service_name,
        "X-Service-Timestamp": ts,
        "X-Service-Signature": sig,
        "X-Request-Id": request_id_var.get(),
        "Content-Type": "application/json",
    }


def verify_signature(
    secret: str,
    service_name: str | None,
    timestamp: str | None,
    signature: str | None,
    method: str,
    path: str,
    body: str,
    allowed_skew: int = 300,
) -> bool:
    if not service_name or not timestamp or not signature:
        return False
    try:
        ts = int(timestamp)
    except ValueError:
        return False
    if abs(int(time.time()) - ts) > allowed_skew:
        return False
    body_hash = hashlib.sha256(body.encode("utf-8")).hexdigest()
    canonical = f"{timestamp}.{service_name}.{method.upper()}.{path}.{body_hash}"
    expected = hmac.new(secret.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256).hexdigest()
    return hmac.compare_digest(expected, signature.lower())


class BackendClient:
    def __init__(self, base_url: str | None = None, secret: str | None = None):
        s = get_settings()
        self.base_url = (base_url or s.backend_base_url).rstrip("/")
        self.secret = secret or s.internal_service_secret
        self.timeout = s.backend_timeout_seconds
        self.max_retries = s.backend_max_retries

    async def _request(
        self,
        method: str,
        path: str,
        params: dict[str, Any] | None = None,
        json_body: dict[str, Any] | None = None,
        idempotent: bool = False,
    ) -> Any:
        body_str = json.dumps(json_body) if json_body is not None else ""
        attempts = (self.max_retries + 1) if idempotent else 1
        last_err: Exception | None = None

        for attempt in range(attempts):
            headers = sign_request(self.secret, "fastapi-agent", method, path, body_str)
            try:
                async with httpx.AsyncClient(timeout=self.timeout) as client:
                    resp = await client.request(
                        method,
                        f"{self.base_url}{path}",
                        params=params,
                        content=body_str.encode("utf-8") if body_str else None,
                        headers=headers,
                    )
                if 200 <= resp.status_code < 300:
                    return resp.json() if resp.content else {}
                retryable = resp.status_code >= 500 or resp.status_code == 429
                err = BackendAPIError(resp.status_code, resp.text[:300], retryable=retryable)
                if retryable and attempt < attempts - 1:
                    last_err = err
                    await asyncio.sleep(0.2 * (2**attempt))
                    continue
                raise err
            except (httpx.TimeoutException, httpx.ConnectError) as exc:
                last_err = BackendAPIError(503, f"Backend unavailable: {exc}", retryable=True)
                if attempt < attempts - 1:
                    await asyncio.sleep(0.2 * (2**attempt))
                    continue
                raise last_err from exc
        raise last_err or BackendAPIError(503, "Backend call failed")

    async def check_availability(self, payload: dict[str, Any]) -> list[dict[str, Any]]:
        return await self._request("POST", "/api/internal/v1/bookings/availability", json_body=payload, idempotent=True)

    async def create_booking(self, payload: dict[str, Any]) -> dict[str, Any]:
        # Only retry when an explicit idempotency key is set
        has_idem = bool(payload.get("idempotencyKey"))
        return await self._request("POST", "/api/internal/v1/bookings", json_body=payload, idempotent=has_idem)

    async def get_booking(self, booking_id: str, business_id: str, customer_id: str) -> dict[str, Any]:
        return await self._request(
            "GET",
            f"/api/internal/v1/bookings/{booking_id}",
            params={"businessId": business_id, "customerId": customer_id},
            idempotent=True,
        )

    async def cancel_booking(self, booking_id: str, payload: dict[str, Any]) -> dict[str, Any]:
        return await self._request("POST", f"/api/internal/v1/bookings/{booking_id}/cancel", json_body=payload, idempotent=False)

    async def lookup_customer(self, customer_id: str, business_id: str) -> dict[str, Any]:
        return await self._request(
            "GET",
            f"/api/internal/v1/customers/{customer_id}",
            params={"businessId": business_id},
            idempotent=True,
        )

    async def create_ticket(self, payload: dict[str, Any]) -> dict[str, Any]:
        return await self._request("POST", "/api/internal/v1/tickets", json_body=payload, idempotent=False)

    async def save_checkpoint(self, execution_id: str, business_id: str, conversation_id: str | None, node_name: str, state: dict[str, Any]) -> None:
        try:
            await self._request(
                "POST",
                "/api/internal/v1/checkpoints",
                json_body={
                    "executionId": execution_id,
                    "businessId": business_id,
                    "conversationId": conversation_id,
                    "nodeName": node_name,
                    "stateJson": json.dumps(state, default=str),
                },
                idempotent=True,
            )
        except Exception:
            pass  # Checkpointing failure must not block live chat
