#!/usr/bin/env bash
# Give every service its own MySQL account that can only do what the service does.
# Safe to run again; run it after every migration that adds a table.
#
# Needs MYSQL_HOST, MYSQL_DATABASE, MYSQL_ROOT_PASSWORD, and a password for each
# account: DB_MIGRATOR_PASSWORD, DB_PRODUCTS_PASSWORD, DB_USER_PASSWORD,
# DB_NOTIFICATION_PASSWORD, DB_CHAT_PASSWORD.
#
#   db-accounts.sh migrator   before the migrations: the account that runs them
#   db-accounts.sh services   after the migrations: the accounts of the services
set -euo pipefail

db=${MYSQL_DATABASE:?}
export MYSQL_PWD=${MYSQL_ROOT_PASSWORD:?}
sql=''

account() { # name, password
  case $2 in *[\'\\]*) echo "The password of $1 must not contain quotes or backslashes" >&2; exit 1 ;; esac
  # Take back everything first, so a privilege removed below is really gone
  sql+="CREATE USER IF NOT EXISTS '$1'@'%' IDENTIFIED BY '$2';
        ALTER USER '$1'@'%' IDENTIFIED BY '$2';
        REVOKE ALL PRIVILEGES, GRANT OPTION FROM '$1'@'%';"
}

grant() { # name, privileges, tables...
  local name=$1 privileges=$2 table
  shift 2
  for table in "$@"; do
    sql+="GRANT ${privileges} ON \`${db}\`.\`${table}\` TO '${name}'@'%';"
  done
}

case ${1:-} in
  migrator)
    account auction_migrator "${DB_MIGRATOR_PASSWORD:?}"
    sql+="GRANT ALL PRIVILEGES ON \`${db}\`.* TO 'auction_migrator'@'%';"
    ;;
  services)
    account auction_products "${DB_PRODUCTS_PASSWORD:?}"
    # A bid is a record of what happened: nobody may change or delete one
    grant auction_products 'SELECT, INSERT' bids upgrade_requests
    grant auction_products 'SELECT, INSERT, UPDATE' products orders questions notifications
    grant auction_products 'SELECT, INSERT, UPDATE, DELETE' categories product_images product_bans watchlists \
      proxy_bids outbox_events
    grant auction_products 'SELECT' reviews
    # Not the password hashes
    grant auction_products 'SELECT (id, email, full_name, role, positive_reviews, negative_reviews)' users

    account auction_user "${DB_USER_PASSWORD:?}"
    grant auction_user 'SELECT, INSERT, UPDATE' users reviews
    grant auction_user 'SELECT, UPDATE' upgrade_requests
    grant auction_user 'SELECT' orders
    grant auction_user 'SELECT, INSERT, UPDATE, DELETE' refresh_tokens user_mfa mfa_recovery_codes

    account auction_notification "${DB_NOTIFICATION_PASSWORD:?}"
    grant auction_notification 'SELECT, INSERT, UPDATE, DELETE' notifications processed_events
    grant auction_notification 'SELECT (id, email, full_name)' users

    account auction_chat "${DB_CHAT_PASSWORD:?}"
    grant auction_chat 'SELECT, INSERT, UPDATE' conversations messages
    ;;
  *)
    echo "usage: $0 migrator|services" >&2
    exit 2
    ;;
esac

mysql -h "${MYSQL_HOST:?}" -P "${MYSQL_PORT:-3306}" -uroot <<< "$sql"
echo "Accounts updated: $1"
