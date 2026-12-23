FROM python:3.12-slim
WORKDIR /app
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
RUN pip install --no-cache-dir \
    pydantic pydantic-settings httpx psycopg2-binary numpy \
    prometheus-client pypdfium2 redis python-dotenv
COPY ai-service/app ./ai-service/app
COPY worker ./worker
RUN useradd -m workeruser && chown -R workeruser:workeruser /app
USER workeruser
CMD ["python", "worker/ingestion/worker.py"]
