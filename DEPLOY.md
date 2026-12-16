# Deploying Outreach Desk (Oracle Cloud Always Free / AWS EC2)

Outreach Desk packages both the **Angular UI** and **Spring Boot API** into a single Docker image (`Dockerfile`) with persistent volumes for the H2 database, encrypted SMTP key, resumes, and shared Admin PDFs + disk cache.

## 1. Choose a VM
- **Oracle Cloud Always Free (Best for \$0 forever):** Ubuntu 24.04 ARM Ampere A1 (recommended for PDFBox RAM) or AMD Micro.
- **AWS EC2 (Free 6–12 months depending on account age):** Ubuntu 24.04 `t4g.small` / `t3.small` (2 GB RAM) or `t3.micro` / `t2.micro` (1 GB RAM + swap below). Set a **\$1–\$5 AWS Budget alert** immediately.

### Open Firewall Ports
- Inbound: `22` (your IP only), `80`, `443`
- Outbound: Allow all (port **`587`** is required for Gmail/Outlook SMTP)

## 2. Optional 2 GB Swap (Recommended on 1 GB RAM VMs)
```bash
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

## 3. Install Docker & Configure `.env`
```bash
curl -fsSL https://get.docker.com | sh
sudo usermod -aG docker $USER
# Log out and back in, then clone your private repo:
git clone https://github.com/Astrionix/outreach-desk.git
cd outreach-desk
cp .env.example .env
```

Set at minimum in `.env`:
- `AUTH_TOKEN_SECRET`: random 32+ char string (`openssl rand -base64 32`) so sessions survive restarts
- `SMTP_ENCRYPTION_KEY`: random 32-byte Base64 string (`openssl rand -base64 32`)
- `ADMIN_SEED_USERNAME` / `ADMIN_SEED_PASSWORD`: your admin login (seeded once on first boot)
- `ALLOWED_ORIGINS`: `https://your-domain.com` (same-origin default works behind Caddy)

## 4. Start the App
```bash
docker compose up -d --build
docker compose logs -f
```

Verify outbound SMTP connectivity from the VM:
```bash
nc -zvw5 smtp.gmail.com 587
```

## 5. Free HTTPS with Caddy (Recommended)
```bash
sudo apt install -y caddy
sudo cp Caddyfile.example /etc/caddy/Caddyfile
sudo nano /etc/caddy/Caddyfile   # set your real domain
sudo systemctl reload caddy
```

> **Note:** On **AWS EC2 / Oracle Cloud**, Google may occasionally flag automated logins from cloud IP ranges — always click **Test SMTP Connection** in Settings and send 1 test email to yourself before launching a batch.
