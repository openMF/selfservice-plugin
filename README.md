# Mifos® Self Service Plugin for Apache Fineract®

[![Java CI](https://github.com/openMF/selfservice-plugin/actions/workflows/maven-build.yml/badge.svg)](https://github.com/openMF/selfservice-plugin/actions/workflows/maven-build.yml)
[![License: MPL 2.0](https://img.shields.io/badge/License-MPL_2.0-brightgreen.svg)](https://opensource.org/licenses/MPL-2.0)
![Java 5](https://img.shields.io/badge/Java-25-blue)
![Spring Boot 4](https://img.shields.io/badge/Spring_Boot-3-6DB33F)
![Self-service plugin 1.16.0-SNAPSHOT](https://img.shields.io/badge/Self--service_plugin-1.16.0--SNAPSHOT-orange)

A Spring Boot plugin that extends [Apache Fineract](https://fineract.apache.org/) to provide **self-service banking capabilities** to end users. It lets customers register, authenticate, view their accounts, transfer funds, and manage their financial products — all without staff intervention.

---

## Table of Contents

- [What Is This?](#what-is-this)
- [What Does It Do?](#what-does-it-do)
- [Architecture Overview](#architecture-overview)
- [Prerequisites](#prerequisites)
- [Getting Started](#getting-started)
  - [Build from Source](#build-from-source)
  - [Deploy with Fineract (Docker)](#deploy-with-fineract-docker)
  - [Deploy with Fineract (Tomcat)](#deploy-with-fineract-tomcat)
  - [Run with Docker Compose](#run-with-docker-compose)
  - [Install with an AI agent](#install-with-an-ai-agent)
- [API Reference](#api-reference)
- [Contributing](#contributing)
- [History](#history)
- [Important Notices](#important-notices)
- [License](#license)

---

## What Is This?

Apache Fineract is an open-source core banking platform. Out of the box, its APIs are designed for **back-office staff** — loan officers, tellers, and administrators. There is no built-in mechanism for a bank's actual *customers* to log in, check their balances, or initiate transfers themselves.

**This plugin bridges that gap.** It adds a complete set of customer-facing REST APIs (under `/v1/self/...`) that sit on top of Fineract's core. Think of it as the backend for a mobile banking app or a customer web portal.

> **Key point:** This is a *plugin*, not a standalone application. It ships as a JAR that you drop into your existing Fineract deployment. It extends Fineract at runtime — no forking, no patching of Fineract source code required.

## What Does It Do?

| Capability | Description |
|---|---|
| **Self-Registration & Enrollment** | Customers can sign up, receive a verification token (via email/SMS), and activate their account. |
| **Authentication** | Dedicated login endpoint with HTTP Basic Auth support, 2FA compatibility, and login attempt notifications. |
| **Password Recovery** | Request a password reset token and renew the password — all self-service. |
| **Client Profile** | View personal details, profile images, charges, and transaction history. |
| **Savings Accounts** | List savings accounts, view balances, transactions, charges, and apply for new savings products. |
| **Loan Accounts** | Browse loan details, repayment schedules, charges, guarantors, and apply for new loans. |
| **Share Accounts** | View share account holdings and apply for share products. |
| **Fund Transfers** | Transfer between own accounts or to third-party beneficiaries (with configurable daily/per-beneficiary limits). |
| **Beneficiary Management** | Add, update, and delete third-party transfer beneficiaries. |
| **Product Discovery** | Browse available savings, loan, and share products. |
| **Reports** | Run pre-configured financial reports scoped to the authenticated user. |
| **Surveys & Scorecards** | Participate in surveys and view scorecards. |
| **Notifications** | Event-driven email/SMS notifications for login activity and account activation (with cooldown and SMTP fallback). |

## Architecture Overview

```
┌─────────────────────────────────────────────────────────┐
│                   Client Applications                   │
│          (Mobile App / Web Portal / Chatbot)            │
└────────────────────────┬────────────────────────────────┘
                         │  HTTPS  /v1/self/*
                         ▼
┌─────────────────────────────────────────────────────────┐
│              Self Service Plugin (this repo)            │
│  ┌─────────────┐ ┌──────────┐ ┌──────────────────────┐  │
│  │ Registration│ │ Security │ │ Notifications        │  │
│  │ & Enrollment│ │ & Auth   │ │ (Email / SMS)        │  │
│  └─────────────┘ └──────────┘ └──────────────────────┘  │
│  ┌─────────────┐ ┌──────────┐ ┌──────────────────────┐  │
│  │ Clients     │ │ Savings  │ │ Loans                │  │
│  └─────────────┘ └──────────┘ └──────────────────────┘  │
│  ┌─────────────┐ ┌──────────┐ ┌──────────────────────┐  │
│  │ Shares      │ │ Transfers│ │ Products / Reports   │  │
│  └─────────────┘ └──────────┘ └──────────────────────┘  │
└────────────────────────┬────────────────────────────────┘
                         │  delegates to
                         ▼
┌─────────────────────────────────────────────────────────┐
│               Apache Fineract Core                      │
│        (fineract-provider, fineract-core, etc.)         │
│                   Multi-Tenant DB                       │
└─────────────────────────────────────────────────────────┘
```

**Tech stack:** Java 25 · Spring Boot 4 · Spring Security (Basic Auth + OAuth2) · JAX-RS · JPA/EclipseLink · Liquibase · Lombok · Swagger/OpenAPI

## Prerequisites

| Requirement | Version |
|---|---|
| Java (JDK) | **25** |
| Maven | 3.6+ (or use the included `./mvnw` wrapper) |
| Apache Fineract build used by Maven | `fineract.version` in [pom.xml](pom.xml) |
| Apache Fineract image used by integration tests | `fineract.it.image` in [pom.xml](pom.xml) |
| Database | PostgreSQL or MySQL (managed by Fineract) |

The Maven build resolves the Fineract artifacts specified by `fineract.version`.
Integration tests use the image specified by `fineract.it.image`. The plugin version
`1.16.0-SNAPSHOT` is separate from the Fineract build version.
Maven downloads the Fineract dependencies when you build the plugin. To deploy it, use a
compatible running Fineract instance (JAR or Docker).

## Getting Started

### Build from Source

```bash
git clone https://github.com/openMF/selfservice-plugin.git
cd selfservice-plugin
./mvnw clean package -Dmaven.test.skip=true
```

This produces a JAR at `target/selfservice-plugin-1.16.0-SNAPSHOT.jar`.

### Deploy with Fineract (Docker)

```bash
# Create a directory for plugin JARs
mkdir -p /opt/fineract/plugins

# Copy the built plugin
cp target/selfservice-plugin-*.jar /opt/fineract/plugins/

# Start Fineract with the plugin on the classpath
java -Dloader.path=/opt/fineract/plugins/ -jar fineract-provider.jar
```

### Deploy with Fineract (Tomcat)

```bash
# Copy the JAR into Fineract's library directory
cp target/selfservice-plugin-*.jar $TOMCAT_HOME/webapps/fineract-provider/WEB-INF/lib/

# Restart Tomcat
$TOMCAT_HOME/bin/shutdown.sh && $TOMCAT_HOME/bin/startup.sh
```

The plugin auto-registers its endpoints, runs its own Liquibase migrations against every configured tenant, and is ready to use — **no additional configuration needed**.

### Run with Docker Compose

[`docker-compose.yml`](docker-compose.yml) runs the plugin inside Fineract on your machine. You only
need Docker with Compose 2.23.1 or later (`docker compose version`), about 4 GB of memory for
Docker, and internet access for the images and Maven dependencies. Java and Maven run inside a
container.

```bash
git clone https://github.com/openMF/selfservice-plugin.git
cd selfservice-plugin
docker compose up -d
sh .agents/skills/selfservice-docker-compose/scripts/verify-install.sh
```

It starts PostgreSQL, builds the plugin JAR from your checkout, and starts `apache/fineract:develop`
with the JAR in `/app/plugins`. The Mifos plugins this one depends on (`savings-plugin`) go into
`/app/plugins` too; without them Fineract fails to start with a `ClassNotFoundException`.

With an empty Maven cache, `docker compose up -d` to all checks passing took 8 min 21 s on a
laptop, about 7.5 min of it the Maven build downloading dependencies. Later runs reuse the
`maven-repo` volume, and the build takes under a minute. The verify script waits for Fineract and
prints a PASS or FAIL line for health, the mounted JAR, the admin login, and the plugin's
`/v1/self/authentication` endpoint.

- API: `https://localhost:8443/fineract-provider/api/v1` (self-signed certificate, so `curl -k`),
  with the header `Fineract-Platform-TenantId: default`. Admin login: `mifos` / `password`.
- After changing the source: `docker compose up -d --force-recreate plugin-build fineract`.
- Stop: `docker compose down`. Delete the database too: `docker compose down -v`.

The `fineract` service sets these environment variables in `docker-compose.yml` (edit them there):

| Variable | Value |
|---|---|
| `FINERACT_HIKARI_JDBC_URL` | `jdbc:postgresql://db:5432/fineract_tenants` |
| `FINERACT_HIKARI_DRIVER_SOURCE_CLASS_NAME` | `org.postgresql.Driver` |
| `FINERACT_HIKARI_USERNAME` / `FINERACT_HIKARI_PASSWORD` | `postgres` / `postgres` |
| `FINERACT_DEFAULT_TENANTDB_HOSTNAME` / `FINERACT_DEFAULT_TENANTDB_PORT` | `db` / `5432` |
| `FINERACT_DEFAULT_TENANTDB_UID` / `FINERACT_DEFAULT_TENANTDB_PWD` | `postgres` / `postgres` |
| `FINERACT_DEFAULT_TENANTDB_CONN_PARAMS` | empty |
| `SPRING_MAIN_ALLOW_BEAN_DEFINITION_OVERRIDING` | `true` (the plugin replaces some Fineract beans) |
| `FINERACT_SERVER_SSL_ENABLED` / `FINERACT_SERVER_PORT` | `true` / `8443` |
| `JAVA_TOOL_OPTIONS` | `-Xmx2G` |
| `TZ` | `UTC` |

The `db` service sets `POSTGRES_USER`, `POSTGRES_PASSWORD` (both `postgres`) and `POSTGRES_DB`
(`fineract_tenants`), and creates the `fineract_default` tenant database on first start.

This is a local demo setup. The database password and the admin login are fixed defaults, and
Fineract listens on `127.0.0.1` only.

### Install with an AI agent

[`.agents/skills/selfservice-docker-compose/SKILL.md`](.agents/skills/selfservice-docker-compose/SKILL.md)
is an [Agent Skill](https://agentskills.io) that runs the Docker Compose install above, watches for
known failures, and checks the result with the verify script. It also covers stopping and
uninstalling. Run your agent from the repository root:

| Agent | Setup |
|---|---|
| OpenCode | None. OpenCode loads skills from `.agents/skills/` |
| Codex | None. Codex loads skills from `.agents/skills/` |
| Pi Agent | None. Pi loads skills from `.agents/skills/` once you trust the project |
| Claude Code | `mkdir -p .claude/skills && ln -s ../../.agents/skills/selfservice-docker-compose .claude/skills/` |
| Hermes Agent | `mkdir -p ~/.hermes/skills/devops && cp -r .agents/skills/selfservice-docker-compose ~/.hermes/skills/devops/` |

Then ask, for example: *"Install the self service plugin with Docker Compose"*, or *"Remove the
self service plugin Docker setup"*. The agent runs `docker compose` and `verify-install.sh`;
approve those when it asks.

The skill was tested with OpenCode and the local `gpt-oss:20b` model. The other rows use each
agent's documented skill location and were not run against this skill.

### Pre-Built JARs

Pre-built snapshots are published to JFrog Artifactory:

👉 [Download latest JAR](https://mifos.jfrog.io/ui/native/libs-snapshot-local/community/mifos/selfservice-plugin/1.16.0-SNAPSHOT/)

## Branch discovery rollout

Before relying on Savings branch closures or service deactivations, upgrade all
instances serving self-service office searches and drain older instances.
Older readers can still show disabled offices or inactive service assignments
even when the tenant data is unchanged. During rollback, route office searches
only to compatible instances or temporarily disable those routes until compatible
readers are available again.

## API Reference

All endpoints live under `/v1/self/`. Here's a summary of the available resources:

| Base Path | Resource | Methods |
|---|---|---|
| `/v1/self/registration` | Self-Registration & Enrollment | `POST` |
| `/v1/self/registration/shareholder` | Verification of the shareholders of a company, from the link of their e-mail (public) | `GET`, `POST`, `PUT`, `DELETE` |
| `/v1/self/registration/company-types` | Company types for entity self-enrollment (public) | `GET` |
| `/v1/self/authentication` | Login (HTTP Basic) | `POST` |
| `/v1/self/password` | Forgot Password / Reset | `POST` |
| `/v1/self/user` | Current User Profile (password change; step-up protected when enabled) | `PUT` |
| `/v1/self/userdetails` | Current User Details | `GET` |
| `/v1/self/clients` | Client Profile, Images, Charges, Transactions | `GET`, `POST`, `PUT`, `DELETE` |
| `/v1/self/savingsaccounts` | Savings Accounts & Transactions | `GET`, `POST` |
| `/v1/self/loans` | Loan Accounts, Charges, Guarantors | `GET`, `POST`, `PUT` |
| `/v1/self/shareaccounts` | Share Accounts | `GET`, `POST` |
| `/v1/self/accounttransfers` | Fund Transfers (Own + TPT) | `GET`, `POST` |
| `/v1/self/stepup` | Step-up (OTP) authentication for sensitive operations | `GET`, `POST` |
| `/v1/self/activity` | Activity history of the logged-in user (logins, transfers, beneficiary / profile / password changes, step-up) | `GET` |
| `/v1/self/faq` | Help section: frequently asked questions per channel (`MOBILE`, `WEB`) from `m_template`, and anonymous usage events | `GET`, `POST` |
| `/v1/self/support` | Contact requests to the areas of the institution (UNE, ARCO, customer service): e-mail, CRM webhook and folio | `GET`, `POST` |
| `/v1/self/chat` | Chat with an AI assistant and handover to a person, kept in Chatwoot | `GET`, `POST` |
| `/v1/self/transaction-profile` | Declared transaction profile: read, update with the PIN or a code, and history | `GET`, `PUT` |
| `/v1/self/beneficiaries/tpt` | Third-Party Transfer Beneficiaries | `GET`, `POST`, `PUT`, `DELETE` |
| `/v1/self/loanproducts` | Loan Products Catalog | `GET` |
| `/v1/self/savingsproducts` | Savings Products Catalog | `GET` |
| `/v1/self/products/share` | Share Products Catalog | `GET` |
| `/v1/self/runreports` | Self-Service Reports | `GET` |
| `/v1/self/surveys` | Surveys (SPM) | `GET` |
| `/v1/self/surveys/scorecards` | Survey Scorecards | `GET`, `POST` |

Full OpenAPI/Swagger documentation is available at runtime via the Fineract Swagger UI when the plugin is loaded.

A [Postman collection](api-reference/postman/) and a [Bruno collection](api-reference/bruno/) are also included for hands-on API exploration.

## Step-up (OTP) authentication

Sensitive operations can require a fresh one-time code (SMS or e-mail) before they are executed, so a stolen session cannot move money or change the password (US-E12-02). It is **disabled by default**: with the defaults the API behaves exactly as before.

### Enable it for a tenant

Everything is configured **per tenant** in the external service `SELF_SERVICE_STEP_UP` (tables `c_external_service` / `c_external_service_properties`, seeded and disabled by Liquibase). Nothing is read from environment variables, so enabling it for one tenant never changes another tenant.

1. Give the tenant its own HMAC key (at least 32 characters, random). It is used to hash the OTPs. Treat it like the other external-service secrets (SMTP, SMS): only administrators should be able to read the external service configuration.

   ```sql
   UPDATE c_external_service_properties SET value = '<long random value>'
   WHERE name = 'hmacSecret'
     AND external_service_id = (SELECT id FROM c_external_service WHERE name = 'SELF_SERVICE_STEP_UP');
   ```

   Until a usable key is set (the seeded placeholder is too short on purpose), challenges are refused with `error.msg.selfservice.stepup.misconfigured`.

2. Turn it on for the tenant:

   ```sql
   UPDATE c_external_service_properties SET value = 'true'
   WHERE name = 'enabled'
     AND external_service_id = (SELECT id FROM c_external_service WHERE name = 'SELF_SERVICE_STEP_UP');
   ```

   Other keys of the `SELF_SERVICE_STEP_UP` service (values outside the range fall back to the default):

   | Key | Default | Meaning |
   |---|---|---|
   | `enabled` | `false` | master switch |
   | `hmacSecret` | placeholder | key used to hash this tenant's OTPs (at least 32 characters) |
   | `protectedActions` | `TPT_TRANSFER,CONFIRM_TRANSFER,CHANGE_PASSWORD` | also available: `OWN_TRANSFER` (transfers between own accounts), `APPROVE_SECOND_SIGNATURE` (required for [dual approval](#dual-approval-entity-clients)) |
   | `channels` | `SMS,EMAIL` | channels offered to the user (the authenticator app has its own switch, see below) |
   | `otpLength` | `6` (4-8) | digits of the code |
   | `otpTtlSeconds` | `300` (60-900) | validity of a code |
   | `maxAttempts` | `5` (1-10) | wrong codes before the challenge is locked |
   | `lockoutSeconds` | `900` | how long a locked user/action must wait |
   | `resendCooldownSeconds` / `maxResends` | `60` / `3` | resend limits |
   | `grantTtlSeconds` | `120` (30-600) | validity of the token returned after verification |
   | `challengeRateLimit` / `challengeRateWindowSeconds` | `5` / `900` | challenges per user per window; one completed with a correct authenticator code does not count |
   | `retentionDays` | `30` | challenges are kept this long (audit trail) |
   | `invalidateSessionsOnPasswordChange` | follows `enabled` | revoke all sessions after a password change |

3. Make sure e-mail (SMTP) and/or SMS delivery works for the tenant: codes are sent through the self-service notification module (template `STEP_UP_OTP`, es-MX by default, English with an English `Accept-Language`).

### Flow

The client must authenticate with the **session token** returned by login, not with the user name and password. The self-service API treats that token as a bearer-like credential and, for compatibility, currently carries it in the `Authorization` header wrapped as `Basic base64(<token>)` (the `base64EncodedAuthenticationKey` of the login response). Step-up only needs a stable identifier of the session, resolved through `StepUpSessionResolver`: it already also recognises `Authorization: Bearer <token>`, so the planned OIDC based security model only has to plug in its own resolver. `user:password` Basic auth has no session and is rejected (`stepup.session.required`).

| Step | Request |
|---|---|
| 0 | `GET /v1/self/stepup/config` - enabled? protected actions, channels this user can use |
| 1 | `POST /v1/self/stepup/challenges` `{ "action": "TPT_TRANSFER", "channel": "SMS", "payload": { ...the operation about to be confirmed... } }` -> `201` with `challengeId`, `maskedDestination`, `expiresAt`, `attemptsRemaining`, `resendAvailableAt` (never the code) |
| 2 | `POST /v1/self/stepup/challenges/{id}/verify` `{ "otp": "123456" }` -> `200 { "stepUpToken": "...", "expiresAt": "..." }` |
| 2b | `POST /v1/self/stepup/challenges/{id}/resend` (cooldown and maximum apply; attempts are not reset) |
| 3 | the protected request with the header `X-Step-Up-Token: <stepUpToken>` |

The token works **once**, only for the same user, the same session, the same action and the **same payload**: the server recomputes the digest from the real request, so an approved code cannot execute a different transfer.

| Action | Protected request | Payload bound into the token |
|---|---|---|
| `TPT_TRANSFER` | `POST /v1/self/accounttransfers?type=tpt` | `fromAccountId, fromAccountType, toAccountId, toAccountType, transferAmount` |
| `OWN_TRANSFER` | `POST /v1/self/accounttransfers` | same as above |
| `CONFIRM_TRANSFER` | `POST /v1/self/accounttransfers/confirm` | `fromAccount, fromAccountType, toAccount, toAccountType, toPhoneNumber, transferType, currencyCode, transferAmount` |
| `CHANGE_PASSWORD` | `PUT /v1/self/user` | the action only (the password is never hashed or stored); all sessions are revoked afterwards |
| `APPROVE_SECOND_SIGNATURE` | `POST /v1/self/accounttransfers/approvals/{approvalId}?command=approve` | `approvalId` |

When step-up protects `CONFIRM_TRANSFER`, the older in-line transfer OTP is replaced: `/quote` no longer sends a code, `/confirm` expects the step-up token instead of `otp`, and `/otp/resend` answers `stepup.legacy.otp.disabled`.

### Errors

Errors use the usual Fineract body (`userMessageGlobalisationCode`, `defaultUserMessage`, `errors[]`) plus machine readable fields.

| Code (`error.msg.selfservice.stepup.`) | HTTP | Extra fields |
|---|---|---|
| `required` | 403 | `action` |
| `invalid` (unknown, expired, used, other user/session/action/payload) | 403 | |
| `session.required` | 403 | |
| `otp.invalid` | 400 | `attemptsRemaining` |
| `otp.expired`, `disabled`, `action.not.protected`, `channel.unavailable`, `legacy.otp.disabled`, `resend.unsupported`, `totp.disabled`, `totp.not.enrolled`, `totp.enrollment.missing` | 400 | |
| `totp.already.enrolled` | 409 | |
| `locked`, `resend.cooldown`, `resend.limit`, `rate.limited` | 429 | `retryAfterSeconds` (+ `Retry-After` header) |
| `misconfigured` | 500 | |

Browser clients served from another origin must allow the `X-Step-Up-Token` request header in the Fineract CORS configuration (`fineract.security.cors.allowed-headers`).

Step-up events (`ISSUED, RESENT, VERIFIED, FAILED, LOCKED, CONSUMED, REJECTED`) are published as Spring `StepUpEvent`s and the challenge rows are kept for `retentionDays`, so an activity feed can consume them.

### Authenticator app (TOTP)

A client can pair an authenticator app (Google Authenticator, Microsoft Authenticator, Authy, 1Password...) and use the 6-digit code of the app instead of an SMS or e-mail code for the same protected actions. SMS can be intercepted (SIM swap) and costs money; the app does neither. It is **disabled by default** and **per tenant**.

#### Enable it for a tenant

All keys belong to the same external service `SELF_SERVICE_STEP_UP` (Liquibase `089` adds them with safe defaults). Nothing is read from environment variables.

1. Give the tenant its own key (at least 32 characters, random). It protects the secrets of **this** tenant: the key of the AES-256-GCM encryption of the TOTP secrets and of the hash of the recovery codes is derived from it. Treat it like the other external-service secrets (SMTP, SMS, `hmacSecret`): only administrators should be able to read the external service configuration. Without a usable key (the seeded placeholder is too short on purpose) nobody can pair an app and the API answers `error.msg.selfservice.stepup.misconfigured`.

   ```sql
   UPDATE c_external_service_properties SET value = '<long random value>'
   WHERE name = 'totpEncryptionKey'
     AND external_service_id = (SELECT id FROM c_external_service WHERE name = 'SELF_SERVICE_STEP_UP');
   ```

   If this key is changed, the secrets already stored cannot be decrypted any more: those users have to be reset (see below) and pair again.

2. Turn it on. Step-up as a whole (`enabled`) must be on too:

   ```sql
   UPDATE c_external_service_properties SET value = 'true'
   WHERE name = 'totpEnabled'
     AND external_service_id = (SELECT id FROM c_external_service WHERE name = 'SELF_SERVICE_STEP_UP');
   ```

   | Key | Default | Meaning |
   |---|---|---|
   | `totpEnabled` | `false` | switch of the authenticator. It does not depend on `channels` |
   | `totpEncryptionKey` | placeholder | at least 32 characters, see above |
   | `totpIssuer` | `Mifos` | name the app shows next to the account (at most 40 characters) |
   | `totpWindowSteps` | `1` (0-2) | 30-second steps accepted either side of the current one (clock drift) |
   | `totpMaxFailures` | `5` (1-10) | wrong codes before the authenticator locks |
   | `totpLockoutSeconds` | `900` (60-86400) | how long it stays locked |
   | `recoveryCodeCount` | `10` (5-20) | recovery codes handed out |
   | `totpExclusive` | `true` | while a user has an active authenticator, SMS and e-mail codes are **not** offered (SIM-swap protection) |

   Digits (6), period (30 s) and SHA-1 are fixed: Google Authenticator ignores any other value, so a different setting would give codes the app can never match.

#### Pairing

All calls need the session token, like the rest of step-up, and act on the logged-in user only (there is no user id).

| Step | Request |
|---|---|
| 1 | `POST /v1/self/stepup/totp/enrollment` -> `201 { "secret", "otpauthUri", "issuer", "digits", "periodSeconds" }`. The secret is shown **once**; draw `otpauthUri` as a QR code in the client (never send it to a third party) and offer `secret` as text. Refused with `409 totp.already.enrolled` while an authenticator is active. |
| 2 | a step-up challenge for `MANAGE_AUTHENTICATOR` over SMS or e-mail (see Flow) -> `stepUpToken` |
| 3 | `POST /v1/self/stepup/totp/enrollment/confirm` `{ "code": "123456" }` with `X-Step-Up-Token` -> `200 { "recoveryCodes": [ "ABCDE-FGHJK", ... ] }`. The code of the app proves it holds the secret. The recovery codes are shown **once**. |
| | `GET /v1/self/stepup/totp` -> `{ "available", "status": "NONE\|PENDING\|ACTIVE", "recoveryCodesRemaining", "exclusive", "confirmedAt" }` |
| | `POST /v1/self/stepup/totp/recovery-codes` (with a step-up token) -> a new set; the old codes stop working |
| | `DELETE /v1/self/stepup/totp` (with a step-up token, because it is active) removes the authenticator and its recovery codes. Cancelling a pairing that was never confirmed needs no token. |

`MANAGE_AUTHENTICATOR` is protected whenever the authenticator is on, **whatever `protectedActions` says**: a tenant that saved its own list before this feature existed must not get an unprotected way to pair a stranger's phone. When step-up is off for the tenant nothing is checked, as for every other action.

#### Using it

The app is the channel `TOTP` of the normal challenges:

| Step | Request |
|---|---|
| 1 | `POST /v1/self/stepup/challenges` `{ "action": "...", "channel": "TOTP", "payload": {...} }` -> `201`. Nothing is sent or stored; there is no `maskedDestination`, and a resend is refused (`resend.unsupported`). |
| 2 | `POST /v1/self/stepup/challenges/{id}/verify` `{ "otp": "123456" }`, or `{ "recoveryCode": "ABCDE-FGHJK" }` when the phone is lost -> `200 { "stepUpToken" }` |
| 3 | the protected request with `X-Step-Up-Token`, exactly as with an SMS code |

`GET /v1/self/stepup/config` lists `TOTP` among `availableChannels` for a user who paired an app, and, with `totpExclusive`, lists **only** `TOTP` for that user.

Rules enforced by the server:

- **Replay:** each 30-second step is accepted once. A code that was used (or an older step) is refused.
- **Lock-out per user:** wrong codes count against the authenticator, not against a challenge, so opening new challenges never resets the count. After `totpMaxFailures` it is locked (`429 locked`, `Retry-After`) for `totpLockoutSeconds`, and neither the right code nor a recovery code is tried meanwhile.
- **Recovery codes** work once, only on a TOTP challenge, and are stored only as keyed hashes. They count as wrong attempts when they are wrong, so they cannot be guessed either.
- **Secrets:** the TOTP secret is stored AES-256-GCM encrypted (random nonce, the user id is bound in, so a row copied to another user does not decrypt). It is never logged, never put in an event, never returned again. Anybody who can read the database **and** the external service properties can decrypt it: that is the same trust level as the SMTP password in the same service.
- **Time:** codes use Unix time, never the tenant's local date.

#### Lost phone and lost recovery codes

A member of staff removes the pairing; the user falls back to SMS or e-mail codes and can pair a new app:

```
DELETE /v1/selfservice/users/{userId}/totp      (permission UPDATE_SELFSERVICEUSER, same office-hierarchy rule as the other user administration calls)
```

It answers `{ "removed": true|false }` and works even when the tenant has switched the authenticator off. The user sees `AUTHENTICATOR_RESET` in the activity history; the address of the staff member is **not** stored there.

#### Activity history

The history gets `AUTHENTICATOR_ENROLLED`, `AUTHENTICATOR_REMOVED`, `AUTHENTICATOR_RESET`, `AUTHENTICATOR_LOCKED`, `RECOVERY_CODES_REGENERATED` and `RECOVERY_CODE_USED`, so a user can spot an account takeover. Spring `TotpEvent`s carry the same facts, never a code, a secret or a hash.

Not in this version: security e-mails to the user when the authenticator is paired or removed, and a "required" mode that forces every client to pair one.

## Help section (FAQ)

The frequently asked questions of the apps live in each tenant's `m_template` table, like the notification texts, so every institution keeps its own answers up to date (limits, fees, regulation, new features) without a release.

| Template name | Content |
|---|---|
| `SELF_SERVICE_<CHANNEL>_FAQ_QUESTION_<n>` | question number `n` of the channel (`MOBILE`, `WEB`, ...) |
| `SELF_SERVICE_<CHANNEL>_FAQ_RESPONSE_<n>` | its answer: plain text, line breaks allowed, `• ` starts a list item |
| `..._QUESTION_<n>_EN`, `..._RESPONSE_<n>_EN` | optional English variant (any two-letter language works the same way) |

Liquibase `104` seeds five Spanish and English questions for `MOBILE`, each guarded by its name: later runs never overwrite a tenant's edits. **Review them per tenant before publishing**: answers 2, 3 and 5 state regulatory or product facts (DiMo / QR, line registration, SOFIPO and Prosofipo coverage) that are not true for every institution. Edit a text with the Fineract template API (`PUT /templates/{id}`), add a question with the next number, retire one by emptying its text.

```
GET /v1/self/faq?channel=MOBILE&locale=es        (self-service session)
→ { "channel": "MOBILE", "language": "ES", "items": [ { "key": "MOBILE_1", "number": 1, "question": "...", "answer": "..." } ] }
```

Only complete pairs are returned, ordered by number; a language variant is used when it exists, Spanish otherwise. Clients must render answers as **text**, never as HTML.

### Usage statistics

The app reports what people do so the catalog grows from real needs:

```
POST /v1/self/faq/events   { "channel": "MOBILE", "type": "VIEW|SEARCH|HELPFUL|NOT_HELPFUL", "key": "MOBILE_1", "query": "...", "resultCount": 0, "locale": "es" }   → 204
GET  /v1/selfservice/faq/stats?channel=MOBILE&days=30&limit=10      (permission READ_SELFSERVICE_FAQ_STATS)
```

- Events are **anonymous** (`m_selfservice_faq_event`): no user, no IP. Search text is normalized (lower case, no accents or punctuation, at most 80 characters) and every run of 3+ digits and every e-mail address is masked, so pasted account, card or phone numbers are never stored.
- `key` must be a published question; `query` is required for `SEARCH`. Unknown questions, empty phrases and more than 60 events per user in 10 minutes are silently not counted (the answer is still `204`).
- The statistics list the most opened questions (with their «Was this helpful?» answers), the most searched phrases and the searches that found nothing: the candidates for new questions. Events older than 400 days are deleted.

## Contact requests

`POST /v1/self/support/requests` sends a message to an area of the institution (`UNE`, `ARCO` or `CUSTOMER_SERVICE`) by e-mail, through the SMTP server of the tenant, and returns a folio. The request is stored first and retried until it goes out. It appears in the activity history as `SUPPORT_REQUEST_SENT`, `CHAT_STARTED`, and an event identified by the e-mail of the person can be posted to a CRM webhook, such as a Twenty workflow.

It is **off** until the tenant reviews the mailboxes and sets `enabled` to `true` in the external service `SELF_SERVICE_SUPPORT` (Liquibase `107`). Endpoints, properties, the event and its signature: [Contact requests](docs/src/content/docs/user-guide/configuration/support-requests.mdx).

## Transaction profile

`PUT /v1/self/transaction-profile` updates the operations a client expects to do with the account. It needs the transaction PIN or a verification code, keeps every change with its previous values, date, time and channel, and sends it to the transaction monitoring. Rules of each tenant decide which changes wait for a member of staff. Off by default; see [Transaction profile](docs/src/content/docs/user-guide/configuration/transaction-profile.mdx).

## Company shareholders

A company declares the people with 25 % or more when it enrols. Once its representative activates the access, each one gets an e-mail with a personal link to complete the identification and anti-money-laundering data in the online banking, and staff review it. Off until `SELF_SERVICE_SHAREHOLDERS` is configured (Liquibase `113`): [Company shareholders](docs/src/content/docs/user-guide/configuration/company-shareholders.mdx).

## Chat

`POST /v1/self/chat/conversations` opens a conversation in Chatwoot for the user and returns its folio and address; the messages go straight from the app to Chatwoot. The start appears in the activity history as `CHAT_STARTED` and is sent to the CRM of the contact requests. It is **off** until the external service `SELF_SERVICE_CHAT` is configured (Liquibase `108`): [Chat](docs/src/content/docs/user-guide/configuration/chat.mdx).

## Activity history

A client can see the logins and sensitive actions of their own account and spot unauthorised use (US-E12-05).

```
GET /v1/self/activity?limit=20&offset=0&type=LOGIN,TRANSFER_CONFIRMED
```

- Newest first, only the **logged-in user's own** events. There is no user id parameter.
- `limit` defaults to 20 and is capped by the tenant setting `maxPageSize`. `type` is an optional list. The answer is `{ "totalFilteredRecords": n, "pageItems": [ { "id", "type", "outcome", "occurredAt", "ipAddress", "details" } ] }`.
- `type`: `LOGIN`, `LOGIN_FAILED`, `LOGIN_NEW_DEVICE`, `LOGOUT`, `PASSWORD_CHANGED`, `PASSWORD_RESET`, `TRANSFER_CONFIRMED`, `BENEFICIARY_ADDED`, `BENEFICIARY_UPDATED`, `BENEFICIARY_DELETED`, `PROFILE_IMAGE_CHANGED`, `PROFILE_IMAGE_REMOVED`, `SINPE_SUBSCRIPTION_CHANGED`, `STEP_UP_REQUESTED`, `STEP_UP_VERIFIED`, `STEP_UP_LOCKED`, `AUTHENTICATOR_ENROLLED`, `AUTHENTICATOR_REMOVED`, `AUTHENTICATOR_RESET`, `AUTHENTICATOR_LOCKED`, `RECOVERY_CODES_REGENERATED`, `RECOVERY_CODE_USED`, `TRANSACTION_PIN_CREATED`, `TRANSACTION_PIN_CHANGED`, `TRANSACTION_PIN_RECOVERED`, `TRANSACTION_PIN_FAILED`, `TRANSACTION_PIN_LOCKED`, `TRANSACTION_PIN_RESET_REQUIRED`, `TRANSACTION_PIN_DISABLED`, `TRANSACTION_PIN_ENABLED`, `SUPPORT_REQUEST_SENT`. The client translates the code; no text is stored.
- **Where the address comes from:** the address of the connection (`getRemoteAddr()`). The plugin never reads `X-Forwarded-For` itself, because any client can write anything in that header and the history exists to show where an action really came from. Behind a reverse proxy, configure the trusted proxies of the server (for example `server.forward-headers-strategy=native` and `server.tomcat.remoteip.internal-proxies=<your proxies>`); then `getRemoteAddr()` is the real client. Without a trusted proxy the address of the proxy is shown. The same rule applies to the address kept with step-up challenges.
- **Privacy:** the IP address is stored and returned **masked** (`203.0.x.x`, IPv6 `2001:db8:x:x:x:x:x:x`); the full address is never kept. `details` is built from a whitelist per type (for a transfer: amount, currency when known, destination name, last 4 digits of the destination account). A password, PIN, OTP, token, e-mail, phone number or full account number never reaches the history.
- A wrong-password login is recorded at most **once per minute per user**, so a guessing attack cannot flood the feed. Wrong step-up codes are not listed one by one; the request, the successful verification and a lock-out are.
- Recording never breaks the action it describes: a failure to write is only logged. A transfer is listed only after it was committed.

### Configure it per tenant

The external service `SELF_SERVICE_ACTIVITY` (tables `c_external_service` / `c_external_service_properties`, seeded by Liquibase). Nothing is read from environment variables.

| Key | Default | Meaning |
|---|---|---|
| `enabled` | `true` | `false` stops recording (existing rows stay until purged) |
| `retentionDays` | `90` | how long the history is kept, `1`..`3650` (some regions need longer) |
| `maxPageSize` | `100` | largest page a client may ask for, `10`..`500` |

```sql
UPDATE c_external_service_properties SET value = '365'
WHERE name = 'retentionDays'
  AND external_service_id = (SELECT id FROM c_external_service WHERE name = 'SELF_SERVICE_ACTIVITY');
```

A nightly job (batch instances only, `mifos.self.service.activity.purge.enabled` / `.cron`) deletes older rows of every tenant using that tenant's own `retentionDays`.

## Dual approval (ENTITY clients)

A business (ENTITY) client can require a second signatory for large transfers (MX-489). It is off unless the tenant switches it on **and** a threshold row exists for the client, so every other tenant and client keeps the single-user flow.

- **Tenant switch:** service `SELF_SERVICE_DUAL_APPROVAL`, property `enabled` (default `false`, seeded by Liquibase 087). While it is `false` no transfer is held, whatever thresholds exist. Turning it off does not cancel transfers already held: they can still be approved or rejected.

```sql
UPDATE c_external_service_properties SET value = 'true' WHERE name = 'enabled'
  AND external_service_id = (SELECT id FROM c_external_service WHERE name = 'SELF_SERVICE_DUAL_APPROVAL');
```

- **Threshold:** set per client and currency in `m_selfservice_client_approval_threshold`. A transfer is held when its amount, **excluding the fee**, is **greater than or equal to** the threshold for the source account's currency. The currency is read from the account, not from the request. There is no tenant-wide threshold.
- **Signatories:** self-service users who may approve for a client are listed in `m_selfservice_entity_signatory` (`is_active = false` revokes them). The one-owner-per-client mapping (`unique_self_client`) is unchanged.
- **Approver OTP:** the tenant must have step-up enabled with `APPROVE_SECOND_SIGNATURE` in `protectedActions`. Otherwise a transfer that needs approval is refused (`validation.msg.transferapproval.approvalId.otp.not.configured`) instead of being held where nobody could approve it.
- **Another signatory:** the client needs at least one active signatory other than the initiator. Otherwise the transfer is refused (`validation.msg.transferapproval.approvalId.no.other.signatory`), because nobody could decide it.

Staff set up thresholds and signatories with the back-office API (MX-504), under `/v1/dualapproval/clients/{clientId}`. Only ENTITY clients are accepted.

| Request | Body | Permission |
|---|---|---|
| `GET /signatories` | | `READ_SSSIGNATORY` |
| `POST /signatories` | `{ "appUserId": 12 }`, an enabled self-service user | `CREATE_SSSIGNATORY` |
| `PUT /signatories/{id}` | `{ "active": false }` revokes, `true` restores | `UPDATE_SSSIGNATORY` |
| `GET /thresholds` | | `READ_SSAPPROVALTHRESHOLD` |
| `POST /thresholds` | `{ "currencyCode": "CRC", "amount": 1000000 }`, a currency of the organisation | `CREATE_SSAPPROVALTHRESHOLD` |
| `PUT /thresholds/{id}` | `{ "amount": 2000000 }` | `UPDATE_SSAPPROVALTHRESHOLD` |
| `DELETE /thresholds/{id}` | | `DELETE_SSAPPROVALTHRESHOLD` |

The permissions (Liquibase `114`), and their `_CHECKER` counterparts, are not granted to any role: give them to the staff roles that may assign signing authority. Staff only reach clients of their own office and the offices below it, and can only add or restore self-service users from those offices. Writes go through the command pipeline, so a tenant can require maker-checker for any of them (global `maker-checker` configuration plus the permission's maker-checker flag). Signatories are never deleted, only revoked. Revoking one answers `pendingApprovalsWithoutApprover`: held transfers that no active signatory other than their initiator can decide any more. They stay `PENDING` until a signatory is added or restored. Only a signatory change reports this: deactivating or deleting a user, or removing the permission from their role, can leave a transfer waiting the same way without saying so.

| Step | Who | Request |
|---|---|---|
| 1 | initiator | the usual prepare, quote and confirm. At or above the threshold, `/confirm` answers `{ "status": "PENDING_APPROVAL", "approvalId": 5 }` and no money moves |
| 2 | approver | `GET /v1/self/accounttransfers/approvals` lists pending transfers of the clients where they are an active signatory (`canDecide` is false for their own) |
| 3 | approver | step-up challenge for `APPROVE_SECOND_SIGNATURE` with `payload: { "approvalId": 5 }`, then verify |
| 4 | approver | `POST /v1/self/accounttransfers/approvals/5?command=approve` with `X-Step-Up-Token`, or `?command=reject` (no OTP) |

On approval the funds are checked again and the initiator's request is executed through the normal confirm path, as the initiator. The approval is committed before any money moves, so a transfer is sent **at most once**: if execution fails (for example after a PIN or SINPE gateway has already accepted it), the approval ends as `FAILED` and can never be approved again. Reconcile it against the gateway before the initiator submits a new transfer. The initiator cannot decide on their own transfer, a non-signatory gets the same `not.found` error as a missing approval, and a transfer can be decided only once, even under concurrent requests. The legacy `POST /v1/self/accounttransfers` refuses transfers that need a second signature (`dual.approval.required`).

## Contributing

Interested in contributing? We'd love your help. See the **[Contributing Guide](CONTRIBUTING.md)** for everything you need — development setup, running tests, code style, and project structure.

We recommend that you **Watch** and **Star** this project on GitHub to stay up to date.

## History

This plugin was extracted from the [Apache Fineract](https://github.com/apache/fineract) codebase. The self-service functionality was originally part of Fineract core and was [removed in this commit](https://github.com/apache/fineract/commit/5364ddbe121ae6d7f95e06cce20450e0fb479f42) to keep Fineract modular. This repository continues that work as a standalone, community-maintained plugin under the [Mifos Initiative](https://mifos.org/).

## Important Notices

- Mifos® is not affiliated with, endorsed by, or otherwise associated with the Apache Software Foundation® (ASF) or any of its projects.
- Apache Software Foundation® is a vendor-neutral organization; its projects are governed independently.
- Apache Fineract®, Fineract, Apache, the Apache® feather, and the Apache Fineract® project logo are either registered trademarks or trademarks of the Apache Software Foundation®.

## License

This project is licensed under the [Mozilla Public License 2.0](LICENSE).
