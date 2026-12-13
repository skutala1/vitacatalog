#!/usr/bin/env bash
# Runs in the ZAP container: seed, scan, check coverage. Fails on findings or on missing coverage.
set -uo pipefail

# A second run without `down -v` appends to the same log: only read what this run adds.
log=/access-log/access.log
before=$(wc -l < "$log") || exit 3

python3 /dast/prepare.py /openapi/catalog-api.yaml /zap/wrk/openapi.yaml || exit 3

# -silent: no add-on updates or telemetry, so the pinned image decides which rules run.
zap-api-scan.py -t openapi.yaml -f openapi --hook /dast/zap_hooks.py \
  -r report.html -w report.md -J report.json -z "-silent"
scan=$?

tail -n "+$((before + 1))" "$log" > /tmp/access.log
python3 /dast/coverage.py /openapi/catalog-api.yaml /tmp/access.log | tee /zap/wrk/coverage.md
coverage=${PIPESTATUS[0]}

echo "ZAP exit code: $scan (0 clean, 1 or 2 findings, 3 error); coverage exit code: $coverage"
[ "$scan" -eq 0 ] && [ "$coverage" -eq 0 ]
