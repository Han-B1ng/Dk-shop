#!/usr/bin/env bash
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

if [[ ${1:-} == --locked ]]; then
    shift
else
    lock_shop
fi
release=${1:-$current}
backups=$shared/backups
mkdir -p "$backups"
draft=$(mktemp "$backups/.shop.XXXXXXXX")
trap 'rm -f -- "$draft"' EXIT

db_dump "$release" > "$draft"
test -s "$draft"
compose "$release" exec -T postgres pg_restore --list < "$draft" >/dev/null
archive="$backups/shop-$(date -u +%Y%m%dT%H%M%SZ)-${draft##*.}.dump"
mv -- "$draft" "$archive"
find "$backups" -maxdepth 1 -type f -name 'shop-*.dump' -mtime +13 -delete
printf '%s\n' "$archive"
