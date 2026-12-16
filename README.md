# Outreach Desk

A full-stack recruiter outreach workspace built with **Java 17 + Spring Boot 3** (backend) and **Angular 18** (frontend). Manage recruiter contacts, extract and repair emails from daily job PDFs with a preview step, personalize outreach templates with your resume, automate schedules, and dispatch rate-limited batches safely via SMTP (Gmail / Outlook / custom).

---

## Features

- **Classic Navy Blue Workspace UI**: Full-viewport desktop shell with fixed header, full-height sidebar, bottom status bar, and an Overview readiness checklist with daily send quota tracking.
- **Self-Service Accounts & Role Isolation**:
  - Clean single-card **Sign in / Create account** authentication flow (`POST /api/auth/register`).
  - Each user gets an isolated workspace for contacts, SMTP credentials, resume, templates, schedules, and send logs.
  - Password changes immediately revoke older tokens via a SHA-256 password-version claim.
- **Universal PDF Email Extractor, Admin Library & Background Pre-Scan**:
  - Supports **Auto-Detect Roles** across all job roles (Python, .NET, Java, Frontend, Node.js, AI, Data, QA, etc.) with **place-wise and experience-wise** extraction, plus **All Emails (Any PDF)**.
  - Combines embedded `mailto:` hyperlink annotations, sorted full-text boilerplate filtering, single-pass PDFBox parsing, and line-wrap / truncated-domain repair (`.co` → `.com`, split hyphens, etc.).
  - Flags common **email domain typos** (`gmai.com`, `outlok.com`, `.cpm`, etc.) with one-click **Fix** in the preview modal.
  - **Admin → Admin PDFs** sidebar page lets admins upload/delete shared daily PDFs; uploaded PDFs are **background pre-scanned into a persistent disk JSON cache** (`pdf-archive/shared/.cache/`) and show `newForMeCount` badges in Contacts.
  - **Saved Target Profile** (`targetRoles`, `preferredLocations`, `yearsExperience` in Settings) powers one-click **Match My Profile**, plus a **Hide already-imported** toggle.
- **Multiple Named Email Templates**:
  - Create, switch, edit, delete, and mark a default template from the Composer template bar (`GET/POST/PUT/DELETE /api/templates`, auto-seeded with `Primary Outreach` and `Gentle Follow-Up`).
  - Pick any saved template per batch inside the **Pre-Send Review** modal.
- **Follow-Up Tracking, Pre-Send Checks & CSV Export**:
  - Track outcomes (`PENDING`, `SENT`, `REPLIED`, `INTERVIEWING`, `DO_NOT_CONTACT`, `FAILED`, `SKIPPED`); `DO_NOT_CONTACT` contacts are automatically excluded from sends.
  - Filter **Follow-up Due** (sent 5+ days ago with no reply) and launch a one-click **Follow-Up Batch**.
  - Pre-Send Review modal shows **remaining daily quota**, warns if no resume is uploaded, includes **Hide Generic** (`hr@`, `info@`, `careers@`, etc.), and offers an inline **Preview Sample**.
  - Formula-injection-safe **CSV Export** for filtered Contacts and History logs.
- **Streamlined Contacts, History & Settings UX**:
  - **`+ Add Contacts` slide-over drawer** (Admin PDFs, upload private PDF, Paste Emails, Upload `.txt`/`.csv`), **Edit Contact drawer**, live debounced search (`250ms`), and a floating selection action bar.
  - **History right-side slide-over drawer** for rendered email inspection with one-click **`Retry`** for failed sends.
  - **Admin shortcuts** (`Admin PDFs`, `Manage Users`) live cleanly inside the top-right account menu for admins (`Users` stays out of the sidebar).
  - **Gmail & Outlook SMTP presets**, delay configured in seconds, and collapsible **Advanced connection settings**.
- **Automation & Safety Guardrails**:
  - **Simulation Mode (Dry-Run)** is ON by default; dry runs log `SIMULATED` without marking contacts `SENT`.
  - Configurable **daily send cap** (default `50/day`, `0` = unlimited) and per-batch pacing delay (`0.5–60s`).
  - **Employer / Domain Blocklist** enforced on import, batch dispatch, test emails, and retries.
  - **Persistent Mail Scheduler** (`ONE_TIME`, `DAILY`, `WEEKLY`, `CRON`) with plain-English timing summaries, quick cron presets, concurrency locking, and stale-run recovery.
- **Security Hardening**:
  - Zero hardcoded secrets or personal defaults.
  - **AES-256-GCM encryption at rest** for SMTP passwords (`SmtpPasswordEncryptor`).
  - H2 console disabled by default (`H2_CONSOLE_ENABLED=false`) and restricted to `ADMIN`.
  - No `?token=` query-parameter auth; Bearer header only.

---

## Prerequisites

- **Java 17+** (JDK 17 or 21)
- **Maven 3.9+**
- **Node.js 18+ & npm**

---

## Quick Start

### 1. Configure Environment Variables (Optional for Local Dev)

Copy [`.env.example`](.env.example) for production deployments or customize defaults:

| Variable | Default | Description |
| --- | --- | --- |
| `SERVER_PORT` | `8080` | Backend HTTP port |
| `AUTH_TOKEN_SECRET` | ephemeral random key | HMAC-SHA256 signing key (set a 32+ char secret in production) |
| `SMTP_ENCRYPTION_KEY` | `./data/.smtp.key` | Base64 32-byte key or passphrase for AES-256-GCM SMTP password encryption |
| `ADMIN_SEED_USERNAME` | *(empty)* | Optional admin username (seeded only when password is also set) |
| `ADMIN_SEED_PASSWORD` | *(empty)* | Optional admin password |
| `DAILY_SEND_LIMIT` | `50` | Max live emails per user per day (`0` = unlimited) |
| `DAILY_LIMIT_ZONE` | `Asia/Kolkata` | Timezone used to reset the daily send counter |
| `ALWAYS_BLOCKED_DOMAINS` | *(empty)* | Optional comma-separated domains blocked for all users |
| `ALLOWED_ORIGINS` | `http://localhost:4200,http://localhost:8080` | Allowed CORS origins |
| `H2_CONSOLE_ENABLED` | `false` | Enables `/h2-console` (requires `ADMIN` role) |
| `MYSQL_URL` / `MYSQL_USER` / `MYSQL_PASSWORD` | *(empty)* | Used when running with `-Dspring-boot.run.profiles=mysql` |

> In local development, **no env vars are required**: Outreach Desk boots with embedded file-based **H2** (`backend/data/email_system_db`), auto-generates a gitignored AES key at `backend/data/.smtp.key`, and lets you create your first account via the **Sign Up** card.

### 2. Start the Backend (`http://localhost:8080`)

```powershell
cd backend
mvn spring-boot:run
```

*(Or double-click `start-backend.cmd` on Windows. For MySQL, set `MYSQL_URL`, `MYSQL_USER`, and `MYSQL_PASSWORD`, then run `mvn spring-boot:run "-Dspring-boot.run.profiles=mysql"`.)*

### 3. Start the Frontend (`http://localhost:4200`)

```powershell
cd frontend
npm install
npm start
```

Open **http://localhost:4200** and create an account using **Create user**.

---

## Testing & Build

```powershell
# Backend unit & integration tests
cd backend
mvn clean test

# Frontend production build
cd frontend
npm run build
```

---

## SMTP Setup (Gmail & Outlook)

1. Enable **2-Step Verification** on your Google or Microsoft account.
2. Generate a 16-character **App Password** (never use your regular login password).
3. Open **Settings** in Outreach Desk:
   - Click the **Gmail** (`smtp.gmail.com:587`, STARTTLS) or **Outlook** (`smtp.office365.com:587`, STARTTLS) preset.
   - Enter your email address and App Password (stored encrypted with AES-256-GCM).
   - Set your **Current Company Domain** so employer addresses are auto-blocked.
4. Click **Save Settings**, then **Test SMTP Connection**.
5. Uncheck **Simulation Mode (Dry-Run)** only when you are ready to send live emails.

---

## API Overview

- **Auth**: `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/auth/me`, `PUT /api/auth/me`
- **Contacts**: `GET /api/recruiters` (supports `search`, `location`, `experience`, `status`, `datewiseimport`, `followUpDue`), `POST /api/recruiters/bulk-import`, `PUT /api/recruiters/{id}`, `DELETE /api/recruiters/{id}`, `POST /api/recruiters/delete-selected`, `POST /api/recruiters/reset-status`, `POST /api/recruiters/refresh-companies`
- **PDF Import & Shared Library**: `GET /api/pdf-import/folder-files`, `GET /api/pdf-import/shared-files`, `POST /api/pdf-import/preview`, `POST /api/pdf-import/preview-folder`, `POST /api/pdf-import/preview-shared`, `POST /api/pdf-import/confirm`; `ADMIN`-only `POST /api/pdf-import/shared-upload`, `DELETE /api/pdf-import/shared-files/{fileName}`
- **Templates & Resume**: `GET/POST/PUT/DELETE /api/templates`, `POST /api/templates/{id}/default`, `GET/PUT /api/template`, `POST /api/template/reset`, `POST /api/template/preview`, `GET /api/resume`, `POST /api/resume/upload`
- **SMTP**: `GET/PUT /api/smtp`, `POST /api/smtp/test-connection`
- **Campaign & History**: `GET /api/campaign/stats`, `POST /api/campaign/send-test`, `POST /api/campaign/send-batch`, `GET /api/campaign/progress`, `POST /api/campaign/cancel`, `GET/DELETE /api/campaign/logs`, `POST /api/campaign/logs/{id}/retry`
- **Schedules**: `GET/POST /api/schedules`, `PUT/DELETE /api/schedules/{id}`, `POST /api/schedules/{id}/toggle`, `POST /api/schedules/{id}/run-now`
- **Admin Users** (`ADMIN` only): `GET/POST /api/admin/users`, `PUT/DELETE /api/admin/users/{id}`, `POST /api/admin/users/{id}/suspend`, `POST /api/admin/users/{id}/activate`

---

## Security Notes

- Do **not** commit `.env`, `*.key`, `db-dump/`, `*.sql`, personal resumes, or scraped recruiter PDFs/CSVs — they are excluded in [`.gitignore`](.gitignore).
- If you previously forked or imported a template containing plaintext credentials in its database dump, rotate those credentials immediately.
