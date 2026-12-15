#!/usr/bin/env bash
# Shared by the host scripts installed in /opt/shopbiuix/bin.
set -euo pipefail
umask 077

root=/opt/shopbiuix
shared=$root/shared
releases=$root/releases
current=$shared/current

lock_shop() {
    exec 9>"$shared/operations.lock"
    flock --exclusive --timeout 900 9
}

load_release() {
    local manifest=$1/images.env
    local -a lines
    mapfile -t lines < "$manifest" || return 1
    local prefix='ghcr\.io/[a-z0-9][a-z0-9._-]*/shopbiuix'
    [[ ${#lines[@]} == 2 &&
       ${lines[0]} =~ ^SHOP_BACKEND_IMAGE=${prefix}-backend@sha256:[a-f0-9]{64}$ &&
       ${lines[1]} =~ ^SHOP_WEB_IMAGE=${prefix}-web@sha256:[a-f0-9]{64}$ ]] || {
        echo "Invalid release image manifest" >&2
        return 1
    }
    export SHOP_BACKEND_IMAGE="${lines[0]#*=}"
    export SHOP_WEB_IMAGE="${lines[1]#*=}"
}

compose() {
    local release=$1
    shift
    load_release "$release" || return 1
    docker compose --project-name shopbiuix-prod --project-directory "$root" \
        --env-file "$shared/production.env" --file "$release/compose.yaml" "$@"
}

db_dump() {
    compose "$1" exec -T postgres sh -ec '
        export PGPASSWORD="$POSTGRES_PASSWORD"
        exec pg_dump -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
            --format=custom --no-owner --no-acl --lock-wait-timeout=10000
    '
}

check_shop() {
    local url=$1
    local -a request=(curl -fsS --connect-timeout 4 --max-time 12)
    local html
    html=$("${request[@]}" "$url/") || return 1
    [[ "$html" == *'id="app"'* && "$html" == *'src="/assets/'* ]] || return 1
    html=$("${request[@]}" "$url/admin/") || return 1
    [[ "$html" == *'id="app"'* && "$html" == *'src="/admin/assets/'* ]] || return 1
    [[ $("${request[@]}" "$url/api/v1/health") == OK ]] || return 1
    [[ $("${request[@]}" "$url/api/v1/site/simulated-orders") == false ]] || return 1
    "${request[@]}" "$url/api/v1/site/config" | jq -e '.name | strings | length > 0' >/dev/null
}
