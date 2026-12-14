# syntax=docker/dockerfile:1
# All images of the staging setup, one target each. Build context: the repo root. See README.md.

FROM node:26-alpine@sha256:86e5f875d14818ce8131f24a3e8936c20694140045b8f03b645e60534852424e AS node

FROM eclipse-temurin:21-jdk-alpine@sha256:c07bb82e004a166b5d3d63b84ad70e2e822f228505e2e0c0b8dfdc2890d22f13 AS catalog-build
WORKDIR /build
COPY services/catalog-service/ ./
# The tests need Docker and run in CI.
RUN --mount=type=cache,target=/root/.m2 sh mvnw --batch-mode -q package -DskipTests \
  && cp target/catalog-service-*-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70 AS catalog-service
COPY --from=catalog-build /app.jar /app.jar
USER 10001
CMD ["java", "-XX:MaxRAMPercentage=60", "-jar", "/app.jar"]

# Node runs the TypeScript files directly. The generated types are only needed by the type check.
FROM node AS bff
WORKDIR /app
COPY web/bff/package.json web/bff/package-lock.json web/bff/.npmrc ./
RUN npm ci --omit=dev
COPY web/bff/src ./src
USER node
CMD ["node", "src/main.ts"]

FROM node AS admin-bff
WORKDIR /app
COPY web/admin-bff/package.json web/admin-bff/package-lock.json web/admin-bff/.npmrc ./
RUN npm ci --omit=dev
COPY web/admin-bff/src ./src
USER node
CMD ["node", "src/main.ts"]

# The sites take their types from the specs next to them, so the folders keep their places.
FROM node AS specs
WORKDIR /repo
COPY services/catalog-service/src/main/resources/openapi services/catalog-service/src/main/resources/openapi
COPY web/bff/openapi web/bff/openapi
COPY web/admin-bff/openapi web/admin-bff/openapi

FROM specs AS storefront-build
WORKDIR /repo/web/storefront
COPY web/storefront/package.json web/storefront/package-lock.json web/storefront/.npmrc ./
RUN npm ci
COPY web/storefront ./
RUN npm run build

FROM specs AS admin-build
WORKDIR /repo/web/admin
COPY web/admin/package.json web/admin/package-lock.json web/admin/.npmrc ./
RUN npm ci
COPY web/admin ./
RUN npm run build

FROM nginxinc/nginx-unprivileged:stable-alpine@sha256:f5116ed4606f3eb015dd4a8e28cb9b351476dc0ad4bc6e9f93b19cec130cdf03 AS gateway
COPY web/staging/gateway/ /etc/nginx/
COPY --from=storefront-build /repo/web/storefront/dist /sites/storefront
COPY --from=admin-build /repo/web/admin/dist /sites/admin
ENTRYPOINT ["nginx", "-g", "daemon off;"]
CMD []

FROM node AS tokens
WORKDIR /app
COPY web/staging/tokens/tokens.mjs ./
# New volumes copy the owner of these folders.
RUN mkdir -p /keys /public /tokens/read /tokens/write /tokens/seed && chown -R node:node /keys /public /tokens
USER node
CMD ["node", "tokens.mjs"]

FROM node AS seed
WORKDIR /app
COPY web/bff/package.json web/bff/package-lock.json web/bff/.npmrc ./
RUN npm ci
COPY web/bff/scripts ./scripts
USER node
CMD ["node", "scripts/seed.ts", "/tokens/seed/token"]
