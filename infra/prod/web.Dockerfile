FROM node:22-bookworm-slim AS build
WORKDIR /build
COPY package.json package-lock.json ./
COPY apps/admin/package.json apps/admin/
COPY apps/storefront/package.json apps/storefront/
COPY packages/api-client/package.json packages/api-client/
RUN npm ci
COPY apps apps
COPY packages packages
RUN npm run build

FROM nginx:alpine
COPY infra/prod/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /build/apps/storefront/dist/ /usr/share/nginx/html/
COPY --from=build /build/apps/admin/dist/ /usr/share/nginx/html/admin/
RUN find /usr/share/nginx/html -type f \( -name '*.js' -o -name '*.css' -o -name '*.html' -o -name '*.svg' \) -exec gzip -9 -k {} +
