#!/usr/bin/env bash
# Makes an access token for a local or throwaway catalog-service (ADR 0007). Never use this for a shared environment.
#
#   ./dev-token.sh [directory] [scopes]
#
# Creates a signing key in the directory if there is none, writes public.pem (for the service) and token (for the
# client) next to it, and prints the token. It is valid for 8 hours.
set -euo pipefail

dir=${1:-target/dev-auth}
scopes=${2:-catalog:read catalog:write catalog:admin}

base64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

mkdir -p "$dir"
[ -f "$dir/key.pem" ] || openssl genpkey -quiet -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$dir/key.pem"
openssl pkey -in "$dir/key.pem" -pubout -out "$dir/public.pem"

now=$(date +%s)
header=$(printf '{"alg":"RS256","typ":"JWT"}' | base64url)
claims=$(printf '{"sub":"dev-client","aud":"catalog-service","iat":%d,"exp":%d,"scope":"%s"}' \
  "$now" "$((now + 8 * 3600))" "$scopes" | base64url)
signature=$(printf '%s.%s' "$header" "$claims" | openssl dgst -sha256 -sign "$dir/key.pem" | base64url)
printf '%s.%s.%s\n' "$header" "$claims" "$signature" | tee "$dir/token"
