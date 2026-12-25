#!/usr/bin/env bash
# Back up the database of compose.yml, or put a backup back. RabbitMQ needs no
# backup: events wait in the table outbox_events until they are sent.
#
#   deploy/backup.sh dump backup.sql.gz      while everything runs
#   deploy/backup.sh restore backup.sql.gz   replaces the whole database
#
# COMPOSE_ARGS holds more arguments for docker compose, such as --env-file.
# Keep backups encrypted and somewhere else: they contain personal data.
set -euo pipefail
cd "$(dirname "$0")"

action=${1:-} file=${2:-}
if [ -z "$file" ]; then
  echo "usage: $0 dump|restore FILE.sql.gz" >&2
  exit 2
fi
case $file in /*) ;; *) file=$OLDPWD/$file ;; esac

read -ra args <<< "${COMPOSE_ARGS:-}"
compose() { docker compose -f compose.yml ${args[@]+"${args[@]}"} "$@"; }
# The password stays inside the container
in_mysql() { compose exec -T mysql bash -c "MYSQL_PWD=\$MYSQL_ROOT_PASSWORD $1"; }

case $action in
  dump)
    umask 077
    # One moment in time, without stopping anybody from bidding
    in_mysql 'mysqldump -uroot --single-transaction --quick --hex-blob --no-tablespaces auction' | gzip > "$file.part"
    # An interrupted dump looks fine otherwise. (Read to the end: pipefail and grep -q do not go together)
    if [ "$(gunzip -c "$file.part" | tail -n 1 | grep -c '^-- Dump completed')" != 1 ]; then
      echo 'The dump is incomplete' >&2
      exit 1
    fi
    mv "$file.part" "$file"
    echo "Saved $file"
    ;;
  restore)
    gunzip -t "$file"
    running=$(compose ps --services --status running | grep -E '^(gateway|products|user|notification|chat)$' || true)
    if [ -n "$running" ]; then
      echo "Stop these first, they would write into the restored database:" "${running//$'\n'/ }" >&2
      exit 1
    fi
    in_mysql 'mysql -uroot -e "DROP DATABASE IF EXISTS auction; CREATE DATABASE auction"'
    gunzip -c "$file" | in_mysql 'mysql -uroot auction'
    echo "Restored $file. Now run: docker compose -f deploy/compose.yml up -d --wait"
    ;;
  *)
    echo "usage: $0 dump|restore FILE.sql.gz" >&2
    exit 2
    ;;
esac
