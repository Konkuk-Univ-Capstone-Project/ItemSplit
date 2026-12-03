FROM node:22-alpine AS build

WORKDIR /app

COPY package*.json ./
RUN npm ci

COPY . .
RUN npm run build

FROM nginx:1.27-alpine

COPY nginx/itemsplit-app.conf /etc/nginx/snippets/itemsplit-app.conf
COPY nginx.conf /etc/nginx/conf.d/default.conf
# Production templates are kept outside /etc/nginx/templates; the entrypoint script copies one in
# only when ITEMSPLIT_DOMAIN is set (docker-compose.prod.yml).
COPY nginx/templates/ /etc/nginx/itemsplit-templates/
COPY nginx/entrypoint/ /docker-entrypoint.d/
RUN chmod +x /docker-entrypoint.d/15-itemsplit-select-config.sh /docker-entrypoint.d/40-itemsplit-reload-certificates.sh
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 80 443
