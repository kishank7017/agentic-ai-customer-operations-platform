## Internal Service-to-Service Authentication

Your FastAPI service should **never** be exposed to the public internet. Only Spring Boot should be able to talk to FastAPI, and only FastAPI should be able to call Spring Boot's internal tool endpoints.

### How to Secure Communication Between Services

1. **Private Network Isolation:** Run Spring Boot, FastAPI, PostgreSQL, and Redis inside the same private Docker network (and later a private VPC in the cloud). Only expose Spring Boot's port (e.g., `8080`) to the outside world; keep FastAPI's port (e.g., `8000`) internal-only.

2. **Short-Lived Service Tokens (or HMAC Signatures):**
   - **Recommended for V1 (Simple & Strong):** Use a **Service-to-Service JWT** signed with a shared secret (or asymmetric public/private keys) that expires in **60–300 seconds**, or sign every request using an **HMAC-SHA256 signature** header (`X-Service-Signature` + `X-Timestamp`) to prevent replay attacks.
   - Include a `service_name` (e.g., `spring-backend` or `fastapi-agent`) and strict **authorization scopes** (e.g., `scope: ["booking:read", "booking:write"]`) inside the token.

3. **Never Trust Client-Supplied IDs:** Even when FastAPI calls Spring Boot to execute a booking tool, Spring Boot must validate that the `conversation_id` and `customer_id` actually belong to the authenticated `business_id` in the database.

4. **Defensive Guardrails:** Enforce strict **HTTP timeouts** (e.g., 15–30 seconds for LLM calls, 5 seconds for booking APIs) and **request-size limits** on both services so a hanging LLM call or oversized payload cannot crash your backend.