"""Tests for protect_files.py, run against this repo's real state.

Run from the repo root: python -m unittest discover -s .claude/hooks -v
"""

import json
import os
import subprocess
import sys
import unittest
from pathlib import Path

HOOK = Path(__file__).with_name("protect_files.py")
ROOT = HOOK.parents[2]
MIGRATIONS = "services/catalog-service/src/main/resources/db/migration"


def run_hook(payload, project_dir=ROOT):
    env = {**os.environ, "CLAUDE_PROJECT_DIR": str(project_dir)}
    stdin = payload if isinstance(payload, str) else json.dumps(payload)
    return subprocess.run([sys.executable, str(HOOK)], input=stdin, capture_output=True,
                          text=True, env=env, cwd=ROOT)


def edit(path, tool="Edit"):
    key = "notebook_path" if tool == "NotebookEdit" else "file_path"
    return {"hook_event_name": "PreToolUse", "tool_name": tool, "tool_input": {key: path}}


class ProtectFilesTest(unittest.TestCase):

    def decision(self, result):
        self.assertEqual(result.returncode, 0, result.stderr)
        if not result.stdout.strip():
            return None
        return json.loads(result.stdout)["hookSpecificOutput"]["permissionDecision"]

    def test_committed_migration_is_denied(self):
        for tool in ("Edit", "Write", "MultiEdit"):
            with self.subTest(tool=tool):
                result = run_hook(edit(f"{MIGRATIONS}/V1__catalog_schema.sql", tool))
                self.assertEqual(self.decision(result), "deny")
                self.assertIn("fix forward", result.stdout)

    def test_committed_migration_is_denied_by_absolute_windows_path(self):
        absolute = str(ROOT / MIGRATIONS / "V1__catalog_schema.sql")
        self.assertEqual(self.decision(run_hook(edit(absolute))), "deny")

    def test_new_migration_is_allowed(self):
        self.assertIsNone(self.decision(run_hook(edit(f"{MIGRATIONS}/V999__not_committed.sql", "Write"))))

    def test_generated_code_is_denied(self):
        path = "services/catalog-service/target/generated-sources/openapi/src/main/java/X.java"
        self.assertEqual(self.decision(run_hook(edit(path, "Write"))), "deny")

    def test_accepted_adr_asks(self):
        result = run_hook(edit("docs/adr/0005-lock-product-row-for-cross-row-invariants.md"))
        self.assertEqual(self.decision(result), "ask")

    def test_new_adr_is_allowed(self):
        self.assertIsNone(self.decision(run_hook(edit("docs/adr/0999-not-written-yet.md", "Write"))))

    def test_ordinary_files_are_allowed(self):
        for path in ("README.md", "services/catalog-service/src/main/java/dev/vitacatalog/catalog/ClockConfig.java",
                     "services/catalog-service/src/main/resources/openapi/catalog-api.yaml"):
            with self.subTest(path=path):
                self.assertIsNone(self.decision(run_hook(edit(path))))

    def test_path_traversal_is_resolved(self):
        sneaky = f"docs/../{MIGRATIONS}/V1__catalog_schema.sql"
        self.assertEqual(self.decision(run_hook(edit(sneaky))), "deny")

    def test_notebook_edit_uses_notebook_path(self):
        self.assertEqual(self.decision(run_hook(edit(f"{MIGRATIONS}/V1__catalog_schema.sql", "NotebookEdit"))), "deny")

    def test_files_outside_the_repo_are_ignored(self):
        self.assertIsNone(self.decision(run_hook(edit(str(ROOT.parent / "elsewhere.txt")))))

    def test_malformed_input_fails_closed(self):
        result = run_hook("not json")
        self.assertEqual(result.returncode, 2)
        self.assertIn("edit blocked", result.stderr)


if __name__ == "__main__":
    unittest.main()
