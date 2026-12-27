#!/usr/bin/env bash
# Build every image, start the production setup with throwaway passwords, run an
# auction from registration to the closing mails, and remove everything again.
# Finds what unit tests cannot: a broken image, a missing setting of the prod
# profile, a database account without a right it needs.
#
# Usage: deploy/smoke-test.sh [--no-build] [smoke|load|drill]
#
#   smoke   the auction above, which CI runs for every change
#   load    hundreds of people bid at once, then every bid is accounted for
#   drill   RabbitMQ, Redis, products and MySQL fail during auctions; a backup is restored
set -euo pipefail
cd "$(dirname "$0")"

build=1
[ "${1:-}" = --no-build ] && build='' && shift
test=${1:-smoke}
[ -f "${test}_test.py" ] || { echo "No such test: $test" >&2; exit 2; }

work=$(mktemp -d)
export COMPOSE_PROJECT_NAME=auction-smoke
export GATEWAY_PORT=18080 CHAT_PORT=18085 MAIL_UI_PORT=18025 PROMETHEUS_PORT=19090
{
  # Every variable of .env.example with a random value, then the ones with a meaning
  grep -oE '^[A-Z_]+=' .env.example | while IFS= read -r name; do echo "${name}$(openssl rand -hex 32)"; done
  echo 'REGISTRY=auction-smoke'
  for service in GATEWAY USER PRODUCTS NOTIFICATION CHAT; do echo "${service}_VERSION=smoke"; done
  echo "GATEWAY_URL=http://localhost:${GATEWAY_PORT}"
  echo 'FRONTEND_URL=http://localhost:5173'
  echo 'MFA_REQUIRED_ROLES=admin'
  echo 'RECAPTCHA_SECRET_KEY=' # a script cannot solve one
  echo 'SERVICE_MEMORY=768m'
  echo 'MAIL_HOST=mailpit'
  echo 'MAIL_PORT=1025'
  echo 'MAIL_FROM_ADDRESS=auction@example.com'
} > "$work/env"
# Compose prefers the variables of this shell, such as a JWT_SECRET for local development
set -a
# shellcheck source=/dev/null
. "$work/env"
set +a

compose() { docker compose --env-file "$work/env" -f compose.yml -f compose.smoke.yml "$@"; }

finish() {
  local result=$?
  if [ "$result" -ne 0 ]; then
    compose ps --all || true
    compose logs --no-color --tail 80 gateway user products notification chat migrate db-services || true
  fi
  compose down --volumes --timeout 5 > /dev/null 2>&1 || true
  rm -rf "$work"
  exit "$result"
}
trap finish EXIT

[ -z "$build" ] || compose build --quiet
compose up --detach --wait --wait-timeout 240 --quiet-pull
python3 "${test}_test.py" "$work/env"

# An account that lacks a right shows up here even if nobody noticed the failure
if compose logs --no-color | grep -i 'command denied'; then
  echo 'A service was refused by the database, see db-accounts.sh' >&2
  exit 1
fi
echo "Test passed: $test"
