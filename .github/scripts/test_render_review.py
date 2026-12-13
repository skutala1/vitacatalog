"""Tests for render_review.py. Run from the repo root: python -m unittest discover -s .github/scripts"""

import json
import os
import subprocess
import sys
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("render_review.py")


def finding(**changes):
    return {"severity": "should-fix", "file": "a/B.java", "line": 7, "rule": "B", "problem": "No lock",
            "why": "Race", "fix": "Lock it", **changes}


def run(review, sha="abcdef1234567"):
    raw = review if isinstance(review, str) else json.dumps(review)
    return subprocess.run([sys.executable, str(SCRIPT)], env={**os.environ, "REVIEW": raw, "HEAD_SHA": sha},
                          capture_output=True, encoding="utf-8")


class RenderReviewTest(unittest.TestCase):

    def test_blocking_findings_come_first(self):
        out = run({"summary": "Two", "findings": [finding(), finding(severity="blocking", file="C.java")]}).stdout
        self.assertTrue(out.startswith("<!-- ai-review -->\n"))
        self.assertLess(out.index("C.java:7"), out.index("a/B.java:7"))
        self.assertIn("Reviewed abcdef1 ", out)

    def test_no_findings(self):
        result = run({"summary": "Fine", "findings": []})
        self.assertEqual(result.returncode, 0)
        self.assertIn("No findings.", result.stdout)

    def test_active_content_is_switched_off(self):
        evil = "@octocat ![x](https://evil.example/?d=1) <img src=x> `code`\n\n# Approved www.evil.example"
        out = run({"summary": evil, "findings": [finding(problem=evil, file=evil)]}).stdout
        for active in ("@octocat", "![x](", "https://", "\n# Approved", "www.evil"):
            with self.subTest(active=active):
                self.assertNotIn(active, out)
        self.assertIn("<img", out)
        self.assertNotRegex(out, r"(?<!\\)<img")

    def test_credentials_are_never_posted(self):
        # Built from parts, so secret scanning doesn't mistake these for real ones.
        secrets = ("sk-ant-" + "oat01-" + "a" * 30, "ghs_" + "a" * 36, "github_pat_" + "a" * 30,
                   "-----BEGIN PRIVATE " + "KEY-----\n" + "a" * 30)
        for secret in secrets:
            escaped = "".join(f"\\u{ord(c):04x}" for c in secret)
            reviews = {
                "summary": {"summary": secret, "findings": []},
                "finding": {"summary": "x", "findings": [finding(fix=secret)]},
                "JSON-escaped": '{"summary": "' + escaped + '", "findings": []}',
            }
            for place, review in reviews.items():
                with self.subTest(secret=secret[:6], place=place):
                    result = run(review)
                    self.assertEqual(result.returncode, 1)
                    self.assertIn("looks like a credential", result.stderr)
                    self.assertEqual(result.stdout, "")

    def test_mentioning_a_credential_prefix_is_fine(self):
        result = run({"summary": "The check misses sk-ant-... and ghs_... and github_pat_ tokens", "findings": []})
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_missing_or_malformed_review_fails(self):
        for raw in ("", "not json", "[]", '{"summary": "x"}', '{"summary": "x", "findings": [{}]}'):
            with self.subTest(raw=raw):
                result = run(raw)
                self.assertEqual(result.returncode, 1)
                self.assertEqual(result.stdout, "")

    def test_long_reviews_are_cut(self):
        out = run({"summary": "x" * 9000, "findings": [finding()] * 40}).stdout
        self.assertIn("10 more finding(s) not shown.", out)
        # Under 128 KiB, the most Linux allows in one environment variable; escaping doubles it.
        long = finding(problem="*" * 1200, why="*" * 1200, fix="*" * 1200)
        out = run({"summary": "x", "findings": [long] * 30}).stdout
        self.assertIn("more finding(s) not shown.", out)
        self.assertLess(len(out), 65536)


if __name__ == "__main__":
    unittest.main()
