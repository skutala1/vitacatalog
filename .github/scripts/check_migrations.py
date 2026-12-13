"""CI check: Flyway migrations that already exist on the base commit are append-only.

Usage: python3 .github/scripts/check_migrations.py <base-commit>

Fails if any migration present in <base-commit> was modified, deleted or renamed in HEAD.
Unlike the Claude Code hook (protect_files.py), it sees every change, however it was made.
Fails closed: if git can't compare the two commits, the check fails.
"""

import subprocess
import sys

MIGRATIONS = ":(top,glob)services/*/src/main/resources/db/migration/**"


def changed_migrations(base: str) -> list[str]:
    """Migrations from the base commit that HEAD changes, as 'STATUS path'."""
    # --no-renames reports a rename as a delete plus an add; the filter drops the add.
    result = subprocess.run(
        ["git", "diff", "--name-status", "--no-renames", "--diff-filter=a",
         "--end-of-options", base, "HEAD", "--", MIGRATIONS],
        capture_output=True, text=True, check=True,
    )
    return [line.replace("\t", " ") for line in result.stdout.splitlines()]


def main() -> int:
    if len(sys.argv) != 2 or not sys.argv[1]:
        print("usage: check_migrations.py <base-commit>", file=sys.stderr)
        return 2
    try:
        changed = changed_migrations(sys.argv[1])
    except subprocess.CalledProcessError as exc:
        print(f"Can't compare with {sys.argv[1]}: {exc.stderr.strip()}", file=sys.stderr)
        return 2
    if changed:
        print("Existing Flyway migrations are append-only; fix forward with a new one. Changed:")
        for line in changed:
            print(f"  {line}")
        return 1
    print("Existing migrations are unchanged.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
