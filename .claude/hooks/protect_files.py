"""PreToolUse hook: enforce the file conventions in CLAUDE.md for Claude's file-editing tools.

- deny: editing a Flyway migration that is already committed (append-only; fix forward)
- deny: editing generated build output under services/<service>/target/
- ask:  editing an Accepted ADR (immutable; superseding one legitimately changes its status line)

Covers Edit, Write, MultiEdit and NotebookEdit only. Writes made through a shell
(sed -i, redirection) are not seen here; Flyway checksum validation and CI are the backstop.

Fails closed: if this script can't decide, it blocks the edit (exit 2) and says why.
"""

import json
import os
import re
import subprocess
import sys
from pathlib import Path

MIGRATION = re.compile(r"^services/[^/]+/src/main/resources/db/migration/[^/]+$")
GENERATED = re.compile(r"^services/[^/]+/target/")
ADR = re.compile(r"^docs/adr/\d{4}-[^/]+\.md$")
ACCEPTED = re.compile(r"^\s*-?\s*\**Status:?\**:?\s*Accepted\b", re.IGNORECASE | re.MULTILINE)


def decide(decision: str, reason: str) -> None:
    print(json.dumps({
        "hookSpecificOutput": {
            "hookEventName": "PreToolUse",
            "permissionDecision": decision,
            "permissionDecisionReason": reason,
        }
    }))
    sys.exit(0)


def repo_relative(file_path: str, root: Path) -> str | None:
    """The path relative to the repo root with forward slashes, or None if it is outside the repo."""
    target = Path(file_path)
    if not target.is_absolute():
        target = root / target
    try:
        rel = os.path.relpath(os.path.realpath(target), os.path.realpath(root))
    except ValueError:  # another drive on Windows
        return None
    rel = rel.replace("\\", "/")
    if rel == ".." or rel.startswith("../"):
        return None
    return rel


def committed(rel: str, root: Path) -> bool:
    result = subprocess.run(
        ["git", "cat-file", "-e", f"HEAD:{rel}"],
        cwd=root, capture_output=True,
    )
    return result.returncode == 0


def main() -> None:
    event = json.load(sys.stdin)
    tool_input = event.get("tool_input") or {}
    file_path = tool_input.get("file_path") or tool_input.get("notebook_path")
    if not file_path:
        sys.exit(0)

    root = Path(os.environ.get("CLAUDE_PROJECT_DIR") or event.get("cwd") or os.getcwd())
    rel = repo_relative(file_path, root)
    if rel is None:
        sys.exit(0)

    if GENERATED.match(rel):
        decide("deny", f"{rel} is generated build output (e.g. from catalog-api.yaml). "
                       "Change the source (the OpenAPI spec or the build config) instead.")

    if MIGRATION.match(rel) and committed(rel, root):
        decide("deny", f"{rel} is a committed Flyway migration. Migrations are append-only "
                       "once applied: fix forward with a new migration (next V number).")

    if ADR.match(rel):
        adr = root / rel
        if adr.is_file() and ACCEPTED.search(adr.read_text(encoding="utf-8")):
            decide("ask", f"{rel} is an Accepted ADR and accepted ADRs are immutable. "
                          "Only a status change to 'Superseded by ...' is expected; "
                          "otherwise write a new ADR that supersedes it.")

    sys.exit(0)


if __name__ == "__main__":
    try:
        main()
    except SystemExit:
        raise
    except Exception as exc:  # fail closed, loudly
        print(f"protect_files hook failed, edit blocked: {exc!r}", file=sys.stderr)
        sys.exit(2)
