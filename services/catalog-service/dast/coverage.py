"""Did the scan get past the front door? Fails if it didn't.

A scan that only collects 400, 404, 409 and 412 responses finds nothing and looks clean. This reads
the service's own access log, so it doesn't depend on what ZAP says it sent. For every operation:
- the first request, which ZAP sends unmodified, must succeed: attacks are variations of it;
- operations with a query string or a body must get many requests: otherwise only the import ran;
- stale ETags (412), and conflicts (409) on creates, must be rare: they mean current_values.js
  isn't working.

Runs inside the ZAP image, which has PyYAML. Usage: coverage.py <spec.yaml> <access.log>
"""

import collections
import re
import sys

SETUP_AGENT = "dast-setup"  # seeding, ETag lookups and health checks, not scan traffic
METHODS = {"get", "put", "post", "delete", "patch"}
MAX_BLOCKED_SHARE = 0.05  # not zero: parallel scan threads can race for the same resource
MIN_ATTACKS = 50  # a good run sends over 100 to each operation that has input to attack


def operations(spec):
    """[(method, path pattern, operationId)]"""
    base = spec["servers"][0]["url"]
    found = []
    for path, item in spec["paths"].items():
        pattern = "".join("[^/]+" if part.startswith("{") else re.escape(part)
                          for part in re.split(r"(\{[^}]+\})", base + path))
        for method in METHODS & item.keys():
            found.append((method.upper(), re.compile(pattern), item[method]["operationId"]))
    return found


def collect(spec, lines):
    """{operationId: [status, ...]} in log order. Other paths and setup requests are left out."""
    known = operations(spec)
    statuses = {name: [] for _, _, name in known}
    for line in lines:
        parts = line.split()
        if len(parts) < 3 or parts[-1] == SETUP_AGENT:
            continue
        status, method, path = parts[:3]
        for known_method, pattern, name in known:
            if method == known_method and pattern.fullmatch(path):
                statuses[name].append(status)
                break
    return statuses


def traits(spec):
    """{operationId: (has input to attack, is a create)}"""
    found = {}
    for item in spec["paths"].values():
        for method in METHODS & item.keys():
            operation = item[method]
            has_input = "requestBody" in operation or any(
                p.get("in") == "query" or p.get("$ref", "").endswith(("/Limit", "/Cursor"))
                for p in operation.get("parameters", []))
            found[operation["operationId"]] = (has_input, "201" in operation.get("responses", {}))
    return found


def problem(statuses, has_input=False, is_create=False):
    if not statuses:
        return "NOT REACHED"
    if not statuses[0].startswith("2"):
        return f"FIRST REQUEST FAILED ({statuses[0]})"
    if has_input and len(statuses) < MIN_ATTACKS:
        return "NOT ATTACKED"
    if statuses.count("412") > MAX_BLOCKED_SHARE * len(statuses):
        return "STALE ETAGS"
    if is_create and statuses.count("409") > MAX_BLOCKED_SHARE * len(statuses):
        return "BLOCKED BY CONFLICTS"
    return ""


def check(spec, collected):
    """{operationId: problem, or an empty string}"""
    of = traits(spec)
    return {name: problem(statuses, *of[name]) for name, statuses in collected.items()}


def report(collected, problems):
    rows = ["## Scan coverage by operation", "",
            "| Operation | 2xx | 4xx | of which 409 | of which 412 | 5xx | Problem |", "|---|---:|---:|---:|---:|---:|---|"]
    for name, statuses in sorted(collected.items()):
        c = collections.Counter(s[0] for s in statuses)
        rows.append(f"| {name} | {c['2']} | {c['4']} | {statuses.count('409')} | {statuses.count('412')} "
                    f"| {c['5']} | {problems[name]} |")
    return "\n".join(rows)


def main(spec_path, log_path):
    import yaml  # only here, so that the tests run without it

    with open(spec_path, encoding="utf-8") as f:
        spec = yaml.safe_load(f)
    with open(log_path, encoding="utf-8", errors="replace") as f:
        collected = collect(spec, f)
    problems = check(spec, collected)
    print(report(collected, problems))
    return 1 if not problems or any(problems.values()) else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
