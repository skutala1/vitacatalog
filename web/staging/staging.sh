#!/usr/bin/env bash
# Runs the staging setup on this machine. See README.md. Windows: run it in Git Bash.
#
#   ./staging.sh up      builds and starts everything, and waits until it works
#   ./staging.sh seed    adds sample products (again: skips the ones that exist)
#   ./staging.sh check   tests the running setup from the outside
#   ./staging.sh down    stops everything and keeps the data
set -euo pipefail
cd "$(dirname "$0")"
# Only BuildKit reads Dockerfile.dockerignore, which keeps secrets out of the build.
export DOCKER_BUILDKIT=1

make_secrets() {
  mkdir -p .secrets
  # The folder is closed to others. The files are readable, because the containers run as different users.
  chmod 700 .secrets
  [ -s .secrets/admin-password ] || openssl rand -hex 12 | tr -d '\r\n' > .secrets/admin-password
  [ -s .secrets/db-password ] || openssl rand -hex 24 | tr -d '\r\n' > .secrets/db-password
  new_certificate=false
  if [ ! -s .secrets/tls-key.pem ] || ! openssl x509 -in .secrets/tls-cert.pem -noout -checkend 604800 > /dev/null 2>&1; then
    cat > .secrets/tls.conf <<'CONF'
[req]
prompt = no
distinguished_name = name
x509_extensions = ext
[name]
CN = VitaCatalog staging
[ext]
subjectAltName = DNS:shop.localhost, DNS:admin.localhost
basicConstraints = critical, CA:FALSE
extendedKeyUsage = serverAuth
CONF
    openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 365 -config .secrets/tls.conf \
      -keyout .secrets/tls-key.pem -out .secrets/tls-cert.pem 2> /dev/null
    new_certificate=true
  fi
  chmod 644 .secrets/*
}

case "${1:-}" in
  up)
    make_secrets
    docker compose up --detach --build --wait
    # Compose doesn't notice that the content of a secret changed.
    if [ "$new_certificate" = true ]; then
      docker compose up --detach --wait --no-deps --force-recreate gateway
    fi
    echo
    echo "Storefront: https://shop.localhost:8443"
    echo "Admin:      https://admin.localhost:8443 (password: web/staging/.secrets/admin-password)"
    ;;
  seed)
    docker compose run --rm --no-deps tokens node tokens.mjs seed
    docker compose run --rm --no-deps --build seed
    ;;
  check) node check.mjs ;;
  down) docker compose down ;;
  *)
    sed -n '2,8p' "$0" >&2
    exit 1
    ;;
esac
