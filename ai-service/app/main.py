"""FastAPI entrypoint, routers, HMAC service auth middleware, streaming SSE, and health checks."""

import base64
import json
import logging
import tempfile
import uuid
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import Depends, FastAPI, Header, HTTPException, Request, Response
from fastapi.responses import JSONResponse, StreamingResponse

from app.config import get_settings
from app.graphs.agent_graph import AgentOrchestrator
from app.logging_config import configure_logging, request_id_var
from app.observability.telemetry import metrics_payload
from app.rag.service import RAGService
from app.schemas.models import ChatRequest, ChatResponse, RAGIngestRequest, RAGSearchRequest, ResumeRequest
from app.services.backend_client import verify_signature

settings = get_settings()
configure_logging(settings.log_level)
logger = logging.getLogger(__name__)

rag_service = RAGService()
orchestrator = AgentOrchestrator(rag_service=rag_service)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    logger.info("AI service starting (env=%s, provider=%s)", settings.environment, settings.default_llm_provider)
    yield
    logger.info("AI service shutting down")


app = FastAPI(
    title="Agentic Customer Operations AI Service",
    version="1.0.0",
    lifespan=lifespan,
)


@app.middleware("http")
async def request_id_middleware(request: Request, call_next):
    req_id = request.headers.get("X-Request-Id") or str(uuid.uuid4())
    request_id_var.set(req_id)
    response = await call_next(request)
    response.headers["X-Request-Id"] = req_id
    return response


async def require_internal_auth(
    request: Request,
    x_service_name: str | None = Header(default=None),
    x_service_timestamp: str | None = Header(default=None),
    x_service_signature: str | None = Header(default=None),
):
    if not settings.internal_auth_enabled:
        return
    body = (await request.body()).decode("utf-8")
    ok = verify_signature(
        secret=settings.internal_service_secret,
        service_name=x_service_name,
        timestamp=x_service_timestamp,
        signature=x_service_signature,
        method=request.method,
        path=request.url.path,
        body=body,
        allowed_skew=settings.allowed_skew_seconds,
    )
    if not ok:
        raise HTTPException(status_code=401, detail="Invalid or expired internal service signature")


@app.exception_handler(Exception)
async def unhandled_exception_handler(_request: Request, exc: Exception):
    logger.exception("Unhandled AI service error", extra={"failure_reason": str(exc)})
    return JSONResponse(
        status_code=500,
        content={"error": "Internal Server Error", "message": "An unexpected AI service error occurred"},
    )


@app.get("/")
async def root():
    return {
        "service": settings.app_name,
        "status": "UP",
        "llm_mode": (
            "gemini" if settings.gemini_api_key else ("openai" if settings.openai_api_key else "mock-deterministic")
        ),
        "model": settings.default_llm_model,
        "endpoints": {
            "health": "/health",
            "ready": "/ready",
            "metrics": "/metrics",
            "docs": "/docs",
        },
    }


@app.get("/health")
async def health():
    return {
        "status": "UP",
        "service": settings.app_name,
        "environment": settings.environment,
        "pgvector": rag_service.store.has_pgvector(),
        "llm_mode": (
            "gemini" if settings.gemini_api_key else ("openai" if settings.openai_api_key else "mock-deterministic")
        ),
    }


@app.get("/ready")
async def ready():
    return {"status": "READY"}


@app.get("/metrics")
async def metrics():
    payload, content_type = metrics_payload()
    return Response(content=payload, media_type=content_type)


@app.post("/internal/v1/agent/chat", response_model=ChatResponse, dependencies=[Depends(require_internal_auth)])
async def agent_chat(req: ChatRequest):
    return await orchestrator.run_chat(req)


@app.post("/internal/v1/agent/chat/stream", dependencies=[Depends(require_internal_auth)])
async def agent_chat_stream(req: ChatRequest):
    async def event_gen():
        resp = await orchestrator.run_chat(req)
        yield f"event: meta\ndata: {json.dumps({'execution_id': resp.execution_id, 'intent': resp.intent.value, 'status': resp.status})}\n\n"
        for token in resp.reply.split(" "):
            yield f"event: token\ndata: {json.dumps({'token': token + ' '})}\n\n"
        yield f"event: done\ndata: {resp.model_dump_json()}\n\n"

    return StreamingResponse(event_gen(), media_type="text/event-stream")


@app.post("/internal/v1/agent/resume", response_model=ChatResponse, dependencies=[Depends(require_internal_auth)])
async def agent_resume(req: ResumeRequest):
    return await orchestrator.resume_approval(req)


@app.post("/internal/v1/rag/search", dependencies=[Depends(require_internal_auth)])
async def rag_search(req: RAGSearchRequest):
    chunks = await rag_service.search(
        business_id=req.business_id,
        query=req.query,
        top_k=req.top_k,
        mode=req.mode,
        metadata_filter=req.metadata_filter or None,
    )
    return {
        "business_id": req.business_id,
        "query": req.query,
        "mode": req.mode,
        "pgvector": rag_service.store.has_pgvector(),
        "results": [
            {
                "chunk_id": c.chunk_id,
                "document_id": c.document_id,
                "file_name": c.file_name,
                "chunk_index": c.chunk_index,
                "heading": c.heading,
                "content": c.content,
                "vector_score": round(c.vector_score, 4),
                "keyword_score": round(c.keyword_score, 4),
                "combined_score": round(c.combined_score, 4),
                "metadata": c.metadata,
            }
            for c in chunks
        ],
    }


@app.post("/internal/v1/rag/ingest", dependencies=[Depends(require_internal_auth)])
async def rag_ingest(req: RAGIngestRequest):
    temp_path: Path | None = None
    try:
        file_path = req.file_path
        if req.content_base64:
            suffix = Path(req.file_name).suffix.lower() or ".txt"
            raw = base64.b64decode(req.content_base64)
            with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as tf:
                tf.write(raw)
                temp_path = Path(tf.name)
            file_path = str(temp_path)
        count = await rag_service.ingest_document(
            document_id=req.document_id,
            business_id=req.business_id,
            file_path=file_path,
            content_type=req.content_type,
            chunking_strategy=req.chunking_strategy,
        )
        return {"document_id": req.document_id, "status": "COMPLETED", "chunk_count": count}
    finally:
        if temp_path and temp_path.exists():
            temp_path.unlink(missing_ok=True)
