#!/usr/bin/env bash
# Works with the backups that scripts/backup-db.sh uploads. Run on the server.
#   scripts/restore-db.sh list                    list backups, oldest first
#   scripts/restore-db.sh download [KEY] [FILE]   save a backup (default: latest) to FILE (default: ./restore.dump)
#   scripts/restore-db.sh check [KEY]             restore a backup into a scratch database, compare row counts
#                                                 with the live database, then drop the scratch database
# KEY is the object name shown by list, e.g. backups/itemsplit-20261204T180000Z.dump.
# This script never writes to the live database. Replacing it is a manual procedure (docs/deployment.md).
set -euo pipefail
cd "$(dirname "$0")/.."

AWS_CLI_IMAGE=amazon/aws-cli:2.43.2
DB_CONTAINER=itemsplit-postgres
CHECK_DB=itemsplit_restore_check

env_value() { grep -m1 "^$1=" .env | cut -d= -f2- || true; }
BUCKET=$(env_value S3_BUCKET)
REGION=$(env_value AWS_REGION)
: "${BUCKET:?S3_BUCKET is not set in .env}"

aws() { docker run --rm -i "$AWS_CLI_IMAGE" --region "${REGION:-ap-northeast-2}" "$@"; }
in_db() { docker exec -i -e PGOPTIONS='-c client_min_messages=warning' "$DB_CONTAINER" sh -c "$1"; }

list_keys() { aws s3 ls "s3://$BUCKET/backups/" | awk '$4 ~ /\.dump$/ {print "backups/" $4}' | sort; }

resolve_key() {
  local key=${1:-}
  if [ -z "$key" ]; then
    key=$(list_keys | tail -1)
    [ -n "$key" ] || { echo "no backups found" >&2; exit 1; }
  fi
  echo "$key"
}

row_counts() {
  in_db "psql -v ON_ERROR_STOP=1 -U \"\$POSTGRES_USER\" -d $1 -tA -F ' ' -c \"
    select table_name,
           (xpath('/row/c/text()', query_to_xml(format('select count(*) as c from public.%I', table_name), false, true, '')))[1]::text
    from information_schema.tables
    where table_schema = 'public' and table_type = 'BASE TABLE'
    order by table_name\""
}

case "${1:-}" in
  list)
    list_keys
    ;;
  download)
    key=$(resolve_key "${2:-}")
    file=${3:-restore.dump}
    umask 077
    aws s3 cp "s3://$BUCKET/$key" - --only-show-errors > "$file"
    echo "saved $key to $file ($(stat -c %s "$file") bytes)"
    ;;
  check)
    key=$(resolve_key "${2:-}")
    echo "checking $key"
    umask 077
    work=$(mktemp -d)
    dump="$work/backup.dump"
    trap 'rm -rf "$work"; in_db "dropdb -U \"\$POSTGRES_USER\" --if-exists $CHECK_DB"' EXIT
    aws s3 cp "s3://$BUCKET/$key" - --only-show-errors > "$dump"
    in_db "dropdb -U \"\$POSTGRES_USER\" --if-exists $CHECK_DB && createdb -U \"\$POSTGRES_USER\" $CHECK_DB"
    in_db "pg_restore -U \"\$POSTGRES_USER\" -d $CHECK_DB --no-owner --exit-on-error" < "$dump"
    printf "%-34s %8s %8s\n" table backup live
    # '$POSTGRES_DB' is expanded inside the container: the live database name.
    # Process substitution hides query failures from set -e/pipefail. Check each
    # query as a foreground pipeline before comparing the complete table sets.
    row_counts "$CHECK_DB" | LC_ALL=C sort > "$work/backup-counts"
    row_counts '$POSTGRES_DB' | LC_ALL=C sort > "$work/live-counts"
    LC_ALL=C join -a 1 -a 2 -e MISSING -o '0,1.2,2.2' "$work/backup-counts" "$work/live-counts" \
      | awk '{printf "%-34s %8s %8s\n", $1, $2, $3}'
    echo "Counts are informational: the live database may have changed since the backup; MISSING means a table exists on only one side."
    echo "restore succeeded; scratch database $CHECK_DB will be dropped"
    ;;
  *)
    sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'
    exit 2
    ;;
esac
