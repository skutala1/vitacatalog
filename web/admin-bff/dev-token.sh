#!/usr/bin/env bash
# Makes the token that a local admin server uses for catalog-service, with catalog:read and catalog:write (ADR 0014).
# Never use this for a shared environment. Run catalog-service's own dev-token.sh first: it makes the signing key.
#
#   ./dev-token.sh [catalog-service directory]
#
# Writes .dev-auth/token, valid for 8 hours.
set -euo pipefail
cd "$(dirname "$0")"

catalog=${1:-../../services/catalog-service}
key=$catalog/target/dev-auth/key.pem
if [ ! -f "$key" ]; then
  echo "No signing key in $catalog/target/dev-auth: run ./dev-token.sh there first." >&2
  exit 1
fi

# catalog-service's script overwrites the token next to the key, so give it a copy of the key.
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$key" "$work/key.pem"
bash "$catalog/dev-token.sh" "$work" "catalog:read catalog:write" > /dev/null

mkdir -p .dev-auth
cp "$work/token" .dev-auth/token
echo "Wrote .dev-auth/token"
