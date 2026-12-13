"""Render the AI review (JSON in $REVIEW) as a pull request comment on stdout.

The review is untrusted text: a pull request may have influenced it. So it can't mention people,
load images, add links or HTML, and a review that contains something like a credential is refused.

Linux limits an environment variable to 128 KiB. A longer review fails the step, and nothing is posted.
"""

import json
import os
import re
import sys

MARKER = "<!-- ai-review -->"  # ai-review.yml finds its earlier comment by this first line
MAX_FINDINGS = 30
MAX_TEXT = 1500
MAX_COMMENT = 60000  # GitHub refuses comments over 65536 characters
# Whole credentials only: a review may mention a prefix such as "sk-ant-" when it discusses code.
SECRET = re.compile(
    r"sk-ant-[A-Za-z0-9_-]{20}|gh[a-z]_[A-Za-z0-9]{20}|github_pat_[A-Za-z0-9_]{20}"
    r"|PRIVATE KEY-----\s*[A-Za-z0-9+/=]{20}")


def has_secret(value: object) -> bool:
    """Checks decoded values, because JSON escapes would hide a credential in the raw text."""
    if isinstance(value, dict):
        return any(has_secret(v) for v in value.values())
    if isinstance(value, list):
        return any(has_secret(v) for v in value)
    return bool(SECRET.search(str(value)))


def plain(value: object) -> str:
    """One line of text with Markdown, HTML, links and mentions switched off."""
    text = " ".join(str(value).split())
    if len(text) > MAX_TEXT:
        text = text[:MAX_TEXT] + "..."
    text = re.sub(r"([\\`*_\[\]<>#|~&])", r"\\\1", text)
    # A zero-width space stops @mentions and automatic links.
    return text.replace("@", "@​").replace("://", ":​//").replace("www.", "www​.")


def render(review: dict, sha: str) -> str:
    findings = sorted(review["findings"], key=lambda f: f["severity"] != "blocking")
    lines = [MARKER, "### AI review (advisory)", "", plain(review["summary"]), ""]
    if not findings:
        lines += ["No findings.", ""]
    shown = 0
    for f in findings[:MAX_FINDINGS]:
        item = [
            f"- **{plain(f['severity'])}** {plain(f['file'])}:{int(f['line'])} (rule {plain(f['rule'])}): {plain(f['problem'])}",
            f"  - Why: {plain(f['why'])}",
            f"  - Fix: {plain(f['fix'])}",
        ]
        if len("\n".join(lines + item)) > MAX_COMMENT:
            break
        lines += item
        shown += 1
    if shown < len(findings):
        lines.append(f"- {len(findings) - shown} more finding(s) not shown.")
    lines += ["", f"Reviewed {plain(sha[:7])} with the catalog-reviewer rules. It can be wrong, and it never blocks a merge (ADR 0006)."]
    return "\n".join(lines) + "\n"


def main() -> int:
    try:
        review = json.loads(os.environ.get("REVIEW", ""))
        if has_secret(review):
            print("The review contains something that looks like a credential; not posting it.", file=sys.stderr)
            return 1
        comment = render(review, os.environ.get("HEAD_SHA", ""))
    except (ValueError, KeyError, TypeError) as exc:
        print(f"The review is missing or malformed ({type(exc).__name__}); not posting it.", file=sys.stderr)
        return 1
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stdout.write(comment)
    return 0


if __name__ == "__main__":
    sys.exit(main())
