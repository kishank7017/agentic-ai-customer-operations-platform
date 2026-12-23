#!/usr/bin/env bash
set -euo pipefail
# One-command cloud VM deployment using docker-compose.free.yml (Caddy auto-HTTPS + private internal network).

if [ ! -f .env ]; then
  echo "ERROR: .env not found. Create .env with DOMAIN, POSTGRES_PASSWORD, REDIS_PASSWORD, JWT_SECRET, INTERNAL_SERVICE_SECRET, GEMINI_API_KEY."
  exit 1
fi

echo "[1/4] Validating docker-compose.free.yml..."
docker compose -f docker-compose.free.yml config -q

echo "[2/4] Pulling base images and building services..."
docker compose -f docker-compose.free.yml up -d --build

echo "[3/4] Waiting for backend health..."
for i in $(seq 1 20); do
  if docker compose -f docker-compose.free.yml exec -T backend wget -qO- http://localhost:8080/actuator/health >/dev/null 2>&1; then
    echo "Backend healthy!"
    break
  fi
  sleep 3
done

echo "[4/4] Status:"
docker compose -f docker-compose.free.yml ps
echo ""
echo "Next checks:"
echo "  1. Open https://\$(grep '^DOMAIN=' .env | cut -d= -f2)"
echo "  2. Run backup test: docker compose -f docker-compose.free.yml exec -T postgres pg_dump -Fc -U postgres opsagent > /tmp/test.dump"
