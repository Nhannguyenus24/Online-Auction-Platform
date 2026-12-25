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

Two things to set up elsewhere:

- Stripe: a webhook to `https://<gateway>/api/webhooks/stripe` for
  `payment_intent.succeeded`; its signing secret is `STRIPE_WEBHOOK_SECRET`.
- `FRONTEND_URL` must be the exact origin of the site: it is the only one CORS allows.

## Upgrade and roll back

Set the `*_VERSION` lines in `deploy/.env` and run the same `up` command. Pin a
version there; `latest` changes under you.

- **Back up the database first** when a release has a new file in
  `products/src/main/resources/db/migration`. Migrations only go forward.
- To roll back, set the old version and run `up` again. The migration stays.
  This works as long as migrations only add things. A release that removes or
  renames something says so in its notes, and needs the backup to go back.
- The gateway waits up to 10 seconds for a service that is restarting, so
  replacing `user` or `products` delays requests instead of failing them.

## Check

```bash
deploy/smoke-test.sh
```

builds the images, starts the same setup with throwaway passwords, runs an
auction from registration to the closing mails and removes everything again. CI
runs it on every backend change.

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
- [ ] A database backup, and one restore from it that worked
- [ ] A receiver for the alerts
- [ ] The Stripe webhook delivers (Stripe dashboard shows 200)
