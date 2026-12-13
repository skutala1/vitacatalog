"""Hooks for zap-api-scan.py: load current_values.js before the spec is imported."""

SCRIPT = "current_values.js"


def zap_tuned(zap):
    engine = next(e.split(" : ")[1] for e in zap.script.list_engines if "Graal.js" in e)
    for result in (zap.script.load(SCRIPT, "httpsender", engine, "/dast/" + SCRIPT),
                   zap.script.enable(SCRIPT)):
        if result != "OK":
            raise RuntimeError(f"ZAP did not load {SCRIPT}: {result}")
