#!/usr/bin/env bash
# Dumps the production database and uploads it to s3://$S3_BUCKET/backups/.
# Run on the server: scripts/backup-db.sh. S3 access comes from the EC2 instance role.
set -euo pipefail
cd "$(dirname "$0")/.."

AWS_CLI_IMAGE=amazon/aws-cli:2.43.2
DB_CONTAINER=itemsplit-postgres

env_value() { grep -m1 "^$1=" .env | cut -d= -f2- || true; }
BUCKET=$(env_value S3_BUCKET)
REGION=$(env_value AWS_REGION)
: "${BUCKET:?S3_BUCKET is not set in .env}"
KEY="backups/itemsplit-$(date -u +%Y%m%dT%H%M%SZ).dump"

umask 077
DUMP=$(mktemp)
trap 'rm -f "$DUMP"' EXIT

docker exec "$DB_CONTAINER" sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom' > "$DUMP"
# Upload only a dump that pg_restore can read, so a failed run never leaves a broken latest backup.
docker exec -i "$DB_CONTAINER" pg_restore --list < "$DUMP" > /dev/null
docker run --rm -i "$AWS_CLI_IMAGE" --region "${REGION:-ap-northeast-2}" \
  s3 cp - "s3://$BUCKET/$KEY" --only-show-errors < "$DUMP"

echo "$(date -u +%FT%TZ) uploaded s3://$BUCKET/$KEY ($(stat -c %s "$DUMP") bytes)"
