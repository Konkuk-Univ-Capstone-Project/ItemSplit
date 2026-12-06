#!/bin/sh
# Production only. Without ITEMSPLIT_DOMAIN the image keeps its HTTP development config.
# Runs before the image's 20-envsubst-on-templates.sh, which renders the chosen template into conf.d.
set -eu

if [ -z "${ITEMSPLIT_DOMAIN:-}" ]; then
  exit 0
fi

mkdir -p /etc/nginx/templates
if [ -f "/etc/letsencrypt/live/${ITEMSPLIT_DOMAIN}/fullchain.pem" ]; then
  template=https.conf.template
  echo "itemsplit: certificate found for ${ITEMSPLIT_DOMAIN}, serving HTTPS"
else
  template=http-bootstrap.conf.template
  echo "itemsplit: no certificate for ${ITEMSPLIT_DOMAIN} yet, serving HTTP only"
fi
cp "/etc/nginx/itemsplit-templates/${template}" /etc/nginx/templates/default.conf.template
