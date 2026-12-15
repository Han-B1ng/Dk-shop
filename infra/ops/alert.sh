#!/usr/bin/env bash
set -euo pipefail

unit=${1:?missing systemd unit}
message="shopbiuix production on $(hostname): $unit failed"
logger -p daemon.err -t shopbiuix -- "$message"
if [[ -n ${SHOP_ALERT_WEBHOOK_URL:-} ]]; then
    payload=$(jq -cn --arg text "$message" '{text: $text}')
    # Feed the secret URL via curl config on stdin, keeping it out of argv.
    [[ "$SHOP_ALERT_WEBHOOK_URL" =~ ^https://[^[:space:]\"\\]+$ ]]
    printf 'url = "%s"\n' "$SHOP_ALERT_WEBHOOK_URL" |
        curl --config - --proto '=https' -fsS --retry 2 --max-time 10 \
            --header 'Content-Type: application/json' --data "$payload" --output /dev/null
fi
