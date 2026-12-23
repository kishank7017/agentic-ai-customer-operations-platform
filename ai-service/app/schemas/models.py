"""Pydantic v2 API and domain schemas."""

from enum import Enum
from typing import Any
from pydantic import BaseModel, Field, field_validator


class IntentType(str, Enum):
    KNOWLEDGE = "KNOWLEDGE"
    BOOKING = "BOOKING"
    SUPPORT = "SUPPORT"
    ESCALATION = "ESCALATION"


class IntentClassification(BaseModel):
    intent: IntentType
    confidence: float = Field(ge=0.0, le=1.0)
    reasoning: str = Field(max_length=500)
    requires_tools: bool = False
    prompt_injection_detected: bool = False
    extracted_entities: dict[str, Any] = Field(default_factory=dict)


class HistoryMessage(BaseModel):
    role: str = Field(pattern="^(user|assistant|staff|system)$")
    content: str = Field(max_length=8000)


class Citation(BaseModel):
    document_id: str
    file_name: str
    chunk_index: int
    heading: str | None = None
    excerpt: str
    score: float


class ToolCallRecord(BaseModel):
    tool_name: str
    arguments: dict[str, Any] = Field(default_factory=dict)
    status: str  # SUCCESS, ERROR, PAUSED_APPROVAL, DENIED
    latency_ms: int = 0
    result_summary: str = ""


class PendingApproval(BaseModel):
    action_type: str
    summary: str
    payload: dict[str, Any]


class ChatRequest(BaseModel):
    execution_id: str | None = None
    request_id: str | None = None
    business_id: str = Field(min_length=1, max_length=128)
    business_name: str = "Our Hotel"
    conversation_id: str = Field(min_length=1, max_length=128)
    customer_id: str = Field(min_length=1, max_length=128)
    customer_name: str = "Guest"
    message: str = Field(min_length=1, max_length=4000)
    history: list[HistoryMessage] = Field(default_factory=list)
    summary: str = ""
    llm_provider: str = "gemini"
    llm_model: str = "gemini-2.5-flash"
    temperature: float = Field(default=0.2, ge=0.0, le=1.5)
    bot_name: str = "AI Concierge"
    bot_instructions: str = ""
    require_booking_approval: bool = True
    currency: str = "INR"

    @field_validator("message")
    @classmethod
    def strip_message(cls, v: str) -> str:
        cleaned = v.strip()
        if not cleaned:
            raise ValueError("message must not be blank")
        return cleaned


class ResumeRequest(BaseModel):
    execution_id: str
    approval_id: str
    request_id: str | None = None
    business_id: str
    conversation_id: str | None = None
    customer_id: str | None = None
    action_type: str
    payload_json: str = "{}"
    approved: bool
    decision_note: str = ""
    llm_provider: str = "gemini"
    llm_model: str = "gemini-2.5-flash"


class ChatResponse(BaseModel):
    execution_id: str
    request_id: str
    reply: str
    intent: IntentType
    status: str  # COMPLETED, PAUSED_APPROVAL, FAILED, INTERRUPTED
    provider: str
    model: str
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0
    estimated_cost_usd: float = 0.0
    latency_ms: int = 0
    citations: list[Citation] = Field(default_factory=list)
    tool_calls: list[ToolCallRecord] = Field(default_factory=list)
    pending_approval: PendingApproval | None = None
    summary: str | None = None
    error_reason: str | None = None


class RAGSearchRequest(BaseModel):
    business_id: str = Field(min_length=1, max_length=128)
    query: str = Field(min_length=1, max_length=2000)
    top_k: int = Field(default=5, ge=1, le=20)
    mode: str = Field(default="hybrid", pattern="^(vector|keyword|hybrid)$")
    metadata_filter: dict[str, Any] = Field(default_factory=dict)


class RAGIngestRequest(BaseModel):
    document_id: str
    business_id: str
    file_name: str
    file_path: str = ""
    content_type: str = "text/plain"
    chunking_strategy: str = Field(default="recursive", pattern="^(fixed|recursive|overlapping|heading)$")
    content_base64: str | None = None
