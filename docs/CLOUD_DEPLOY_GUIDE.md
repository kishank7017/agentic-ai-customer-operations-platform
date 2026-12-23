# Free & Lowest-Cost Cloud Deployment Guide (Week 9 — Days 60–63)

This project runs **6 containers** (`caddy`, `frontend`, `backend`, `ai-service`, `worker`, `postgres` with `pgvector`, `redis`). Below are the best **\$0/month** and **lowest-cost** options to put the entire stack online with real HTTPS.

## Best Hosting Options Ranked

| Option | Monthly Cost | Specs | Best For |
|--------|--------------|-------|----------|
| **1. Oracle Cloud Always Free (Ampere A1)** | **\$0 / month forever** | Up to 4 ARM vCPU, 24 GB RAM, 200 GB disk | **Recommended.** Runs the entire Docker Compose stack comfortably with native `pgvector` and zero sleeping. |
| **2. AWS Free Tier / GCP `e2-micro`** | \$0 (12 mo / always) | 1 GB RAM | Too tight for Spring Boot + FastAPI + Postgres + Redis without swap. |
| **3. Hetzner Cloud `CAX11` (ARM)** | **~€3.79 / mo (~\$4)** | 2 vCPU, 4 GB RAM, 40 GB SSD | Easiest paid backup if Oracle Cloud signup has no A1 capacity. |
| **4. Split Free Tier** | \$0 / mo | Render (Web) + Neon (`pgvector`) + Upstash (Redis) + Vercel (Frontend) | No VM management, but free Render services sleep after 15 min idle. |

> **Free Domain Trick (No credit card):** If you don't own a domain, use **`<YOUR_SERVER_IP>.sslip.io`** (for example `129-154-23-45.sslip.io`). Caddy automatically issues a real, trusted **Let's Encrypt HTTPS certificate** for it!

---

## Step-by-Step: Deploy on Oracle Cloud Always Free (\$0/month) or Hetzner (~\$4/month)

### Step 1: Create the VM (5 minutes)
1. Provision an **Ubuntu 22.04/24.04** instance (ARM Ampere A1 with 2–4 OCPU & 12–24 GB RAM on Oracle Free Tier, or `CAX11` on Hetzner).
2. Open inbound firewall/security-list ports:
   - `22` (SSH — your IP only if possible)
   - `80` (HTTP — Let's Encrypt challenge + redirect)
   - `443` (HTTPS)
   - **Do NOT open** `5432`, `6379`, `8000`, or `8080` publicly!

### Step 2: Install Docker on the VM
```bash
ssh ubuntu@<SERVER_IP>
curl -fsSL https://get.docker.com | sh
sudo usermod -aG docker $USER
newgrp docker
sudo ufw allow 22/tcp && sudo ufw allow 80/tcp && sudo ufw allow 443/tcp && sudo ufw --force enable
```
*(On Oracle Ubuntu images, also allow 80/443 in `iptables` if blocked: `sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 80 -j ACCEPT && sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 443 -j ACCEPT`.)*

### Step 3: Clone Repo & Create Production `.env`
```bash
git clone https://github.com/kishank7017/agentic-ai-customer-operations-platform.git
cd agentic-ai-customer-operations-platform
git checkout develop   # or main after merging

cat > .env <<EOF
DOMAIN=$(curl -s ifconfig.me | tr '.' '-').sslip.io
POSTGRES_DB=opsagent
POSTGRES_USER=postgres
POSTGRES_PASSWORD=$(openssl rand -hex 24)
REDIS_PASSWORD=$(openssl rand -hex 24)
JWT_SECRET=$(openssl rand -hex 32)
INTERNAL_SERVICE_SECRET=$(openssl rand -hex 32)
GEMINI_API_KEY=<PASTE_YOUR_GEMINI_KEY>
GEMINI_MODEL=gemini-3.5-flash-lite
EOF
chmod 600 .env
```

### Step 4: Deploy with One Command (Auto-HTTPS!)
```bash
chmod +x infrastructure/deployment/deploy.sh
./infrastructure/deployment/deploy.sh
```
Caddy (`docker-compose.free.yml`) automatically obtains a Let's Encrypt TLS certificate and keeps `ai-service`, `postgres`, and `redis` on the private Docker `internal: true` network.

### Step 5: Verify Backups, Restore & Native `pgvector`
```bash
# Confirm pgvector extension is active
docker compose -f docker-compose.free.yml exec -T postgres psql -U postgres -d opsagent -c "\dx vector"

# Test backup & archive integrity
docker compose -f docker-compose.free.yml exec -T postgres pg_dump -Fc -U postgres opsagent > /tmp/opsagent.dump
docker compose -f docker-compose.free.yml exec -T postgres pg_restore --list - < /tmp/opsagent.dump | head -n 20

# Verify internal-only AI endpoint is blocked from public internet (MUST return 403)
curl -i https://<YOUR_DOMAIN>/api/internal/v1/customers/test

# Verify health
curl https://<YOUR_DOMAIN>/actuator/health
```

### Step 6: Daily Automated Backups (Cron)
```bash
(crontab -l 2>/dev/null; echo "0 3 * * * cd $PWD && docker compose -f docker-compose.free.yml exec -T postgres pg_dump -Fc -U postgres opsagent > backups/opsagent_\$(date +\%F).dump") | crontab -
```

### Step 7: Stranger Release Test (Incognito Browser)
1. Register a business on `https://<YOUR_DOMAIN>`, add a room, upload a policy PDF/DOCX/TXT.
2. Copy the `public_id` from **Chatbot & Widget**.
3. Open a separate demo hotel page pointing `widget.js` to `https://<YOUR_DOMAIN>` in an incognito window.
4. Ask a policy question (verify citation), ask for room availability, complete a booking confirmation, and confirm it appears inside the owner dashboard.
