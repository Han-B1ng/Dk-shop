#!/usr/bin/env bash
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

# Allow a short restart window before the timer marks the service failed.
for attempt in 1 2 3; do
    if check_shop https://shop.hanb1ng.com; then
        exit 0
    fi
    if [[ "$attempt" != 3 ]]; then
        sleep 10
    fi
done
echo "HTTPS storefront, admin or API probe failed: shop.hanb1ng.com" >&2
exit 1
