# Deployment

To run the services on your own machine, see
[docs/SYSTEM.md](../docs/SYSTEM.md#8-chạy-ở-local). This page is about running the
images of a release, on a staging server for example.

## What a release is

`backend-vX.Y.Z` is one version of all five services. They are released together
because they share the gRPC contract and the database schema. The images are
`ghcr.io/nhannguyenus24/auction-<service>:X.Y.Z`; how to make a release is in
[.github/CI.md](../.github/CI.md#backend-releases).

An image runs as an unprivileged user in the `prod` profile. It has no default
passwords: a missing setting stops the service at startup.

## Start

[`deploy/compose.yml`](deploy/compose.yml) starts everything on one server:

```bash
cd backend
cp deploy/.env.example deploy/.env      # fill in every value
docker compose -f deploy/compose.yml up -d --wait
```

Before the services start, three jobs run once: create the database account for
migrations, migrate, and give every service its own account with only the rights
it needs ([`db-accounts.sh`](deploy/db-accounts.sh)).

Put a reverse proxy with TLS in front of the gateway (8080) and chat (8085, with
WebSocket). The proxy must set `X-Forwarded-For`, because the rate limits count
addresses. Do not publish any other port: gRPC is not encrypted, and the
management port 8081 asks for no login.

Three things to set up elsewhere:

- Stripe: a webhook to `https://<gateway>/api/webhooks/stripe` for
  `payment_intent.succeeded`; its signing secret is `STRIPE_WEBHOOK_SECRET`.
- `FRONTEND_URL` must be the exact origin of the site: it is the only one CORS allows.
  The site and the gateway must share a domain, such as `example.com` and
  `api.example.com`, or browsers do not send the refresh cookie.
- reCAPTCHA v2: `RECAPTCHA_SECRET_KEY` belongs to the site key the frontend was built with.

Each service may use `SERVICE_MEMORY` (768 MB). Five services, MySQL, Redis, RabbitMQ
and Prometheus need a server with about 6 GB.

## Upgrade and roll back

Set the `*_VERSION` lines in `deploy/.env` and run the same `up` command. Pin a
version there; `latest` changes under you.

- **Back up the database first** when a release has a new file in
  `products/src/main/resources/db/migration`. Migrations only go forward.
- A new release can need a new setting: compare `deploy/.env` with `deploy/.env.example`.
  `up` stops and names a setting that is missing.
- To roll back, set the old version and run `up` again. The migration stays.
  This works as long as migrations only add things. A release that removes or
  renames something says so in its notes, and needs the backup to go back.
- The gateway waits up to 10 seconds for a service that is restarting, so
  replacing `user` or `products` delays requests instead of failing them. When a
  service is down for longer, requests that need it fail at once.

## Back up and restore

```bash
deploy/backup.sh dump auction-$(date +%F).sql.gz   # while everything runs
```

Run it from a timer, and move the file to another place: it contains personal
data and is not encrypted. RabbitMQ and Redis need no backup. **Keep
`MFA_ENCRYPTION_KEY` too**, apart from the backups: without it, nobody with
two-step login can log in.

To restore, stop the services, replace the database, and start again:

```bash
docker compose -f deploy/compose.yml stop gateway products user notification chat
deploy/backup.sh restore auction-2026-01-31.sql.gz
docker compose -f deploy/compose.yml up -d --wait
```

Everything after the backup is lost, bids included. For less than that, turn on
the binary log and copy it away, or use a managed MySQL.

## Two-step login

In production an admin cannot use the admin pages without it: after the login
the site shows where to turn it on. `MFA_REQUIRED_ROLES` changes who needs it.

Somebody who lost the phone and the recovery codes needs you. Make sure it is
really them, then:

```sql
DELETE FROM mfa_recovery_codes WHERE user_id = ?;
DELETE FROM user_mfa WHERE user_id = ?;
```

## Check

```bash
deploy/smoke-test.sh
```

builds the images, starts the same setup with throwaway passwords, runs an
auction from registration to the closing mails and removes everything again. CI
runs it on every backend change. Two more tests use the same setup:

- `deploy/smoke-test.sh drill`: things break during auctions, a backup is restored
- `deploy/smoke-test.sh load`: 300 people bid at once (`LOAD_USERS` changes that)

| Where, inside the network | Tells |
| --- | --- |
| `:8081/actuator/health/liveness` | the process works |
| `:8081/actuator/health/readiness` | it can serve requests, so its database answers |
| `:8081/actuator/prometheus` | metrics |

Prometheus is part of the setup and collects them. Its
[alerts](../monitoring/prometheus/alerts.yml) are not sent anywhere yet: add an
Alertmanager with your own receiver.

## Before going live

- [ ] New secrets, not the ones that were ever committed to this repository
- [ ] TLS in front of the gateway and chat, no other port reachable
- [ ] A copy of `MFA_ENCRYPTION_KEY` somewhere safe
- [ ] A database backup, and one restore from it that worked
- [ ] A receiver for the alerts
- [ ] The Stripe webhook delivers (Stripe dashboard shows 200)
