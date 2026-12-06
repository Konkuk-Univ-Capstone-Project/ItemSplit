#!/bin/sh
# Production only. certbot renews certificates in its own container; reload nginx every 6 hours
# so a renewed certificate is picked up without restarting the container.
set -eu

if [ -z "${ITEMSPLIT_DOMAIN:-}" ]; then
  exit 0
fi

(while sleep 21600; do nginx -s reload; done) &
