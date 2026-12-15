#!/usr/bin/env bash
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
lock_shop

backup=${1:-}
if [[ -z "$backup" ]]; then
    shopt -s nullglob
    archives=("$shared/backups"/shop-*.dump)
    if (( ${#archives[@]} == 0 )); then
        echo "No backup available to verify" >&2
        exit 1
    fi
    backup=${archives[${#archives[@]}-1]}
fi
test -s "$backup"

# Reuse the exact running PostgreSQL image. The restore has its own anonymous
# volume and no network access, published ports, or production mounts.
db_id=$(compose "$current" ps -q postgres)
image=$(docker inspect --format '{{.Image}}' "$db_id")
sandbox=$(docker run --rm -d --network none --memory 256m \
    --env POSTGRES_DB=restore_check --env POSTGRES_HOST_AUTH_METHOD=trust \
    --label shopbiuix.restore-check=true "$image" -c listen_addresses=127.0.0.1)
trap 'docker stop -t 5 "$sandbox" >/dev/null' EXIT
ready=false
for ((attempt=1; attempt<=30; attempt++)); do
    if docker exec "$sandbox" pg_isready -h 127.0.0.1 -U postgres -d restore_check >/dev/null; then
        ready=true
        break
    fi
    sleep 2
done
[[ "$ready" == true ]] || { echo "Restore database did not start" >&2; exit 1; }
docker exec -i "$sandbox" pg_restore -h 127.0.0.1 -U postgres -d restore_check \
    --exit-on-error --single-transaction --no-owner --no-acl < "$backup"
result=$(docker exec "$sandbox" psql -X -h 127.0.0.1 -U postgres -d restore_check \
    -v ON_ERROR_STOP=1 -Atc "
    SELECT
        EXISTS (SELECT 1 FROM site_config WHERE id = 1)
        AND EXISTS (SELECT 1 FROM flyway_schema_history WHERE version = '2'
            AND script = 'V2__production_site.sql' AND success)
        AND EXISTS (SELECT 1 FROM users WHERE role = 'ADMIN')
        AND NOT EXISTS (SELECT 1 FROM products
            WHERE slug IN ('sample-template', 'mock-api') AND status = 'PUBLISHED')
        AND NOT EXISTS (SELECT 1 FROM shop_orders)
        AND NOT EXISTS (SELECT 1 FROM order_payments);
")
[[ "$result" == t ]] || { echo "Restored production invariants failed" >&2; exit 1; }
printf 'Verified restore of %s\n' "$backup"
