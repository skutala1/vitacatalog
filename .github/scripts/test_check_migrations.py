"""Tests for check_migrations.py, each in a throwaway git repository.

Run from the repo root: python -m unittest discover -s .github/scripts
"""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("check_migrations.py")
MIGRATIONS = Path("services/catalog-service/src/main/resources/db/migration")


class CheckMigrationsTest(unittest.TestCase):

    def setUp(self):
        tmp = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
        self.addCleanup(tmp.cleanup)
        self.repo = Path(tmp.name)
        self.v1 = self.repo / MIGRATIONS / "V1__schema.sql"
        self.v1.parent.mkdir(parents=True)
        self.git("init", "-q")
        self.v1.write_text("create table a (id int);\n")
        (self.repo / "README.md").write_text("one\n")
        self.commit()

    def git(self, *args):
        subprocess.run(["git", "-c", "user.name=test", "-c", "user.email=test@example.com",
                        "-c", "commit.gpgsign=false", *args],
                       cwd=self.repo, check=True, capture_output=True)

    def commit(self):
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "change")

    def check(self, base="HEAD^1", cwd=None):
        return subprocess.run([sys.executable, str(SCRIPT), base], cwd=cwd or self.repo,
                              capture_output=True, text=True)

    def test_new_migration_and_other_edits_pass(self):
        self.v1.with_name("V2__more.sql").write_text("create table b (id int);\n")
        (self.repo / "README.md").write_text("two\n")
        self.commit()
        self.assertEqual(self.check().returncode, 0)

    def test_modified_migration_fails(self):
        self.v1.write_text("create table a (id bigint);\n")
        self.commit()
        result = self.check()
        self.assertEqual(result.returncode, 1)
        self.assertIn("M services/catalog-service", result.stdout)

    def test_deleted_migration_fails(self):
        self.v1.unlink()
        self.commit()
        self.assertEqual(self.check().returncode, 1)

    def test_renamed_migration_fails(self):
        self.v1.rename(self.v1.with_name("V1__renamed.sql"))
        self.commit()
        self.assertEqual(self.check().returncode, 1)

    def test_change_is_found_from_a_subdirectory(self):
        self.v1.write_text("changed\n")
        self.commit()
        self.assertEqual(self.check(cwd=self.repo / "services").returncode, 1)

    def test_unknown_base_fails_closed(self):
        for base in ("0" * 40, "no-such-ref", ""):
            with self.subTest(base=base):
                self.assertEqual(self.check(base).returncode, 2)


if __name__ == "__main__":
    unittest.main()
