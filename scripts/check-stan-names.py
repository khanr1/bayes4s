#!/usr/bin/env python3
"""Fails if a Scala name in appendix A of the manual no longer exists in the sources.

    python3 scripts/check-stan-names.py

Appendix A is the table a reader coming from Stan navigates by, and a table that has drifted from
the code is worse than no table: it sends them to a name that is not there. Every row names one or
more Stan functions and one Scala name, `Owner.member`; this looks the owner up in
`modules/*/src/main/scala` — an object, a trait, a class or an enum — and requires the member to be
defined in its body, as a def, a val, a given, a nested type or an enum case.

The owner matters. Matching the member alone, as this script first did, would let a row naming
`Cdf.normal` pass because `LogDensity` has a `normal` (docs/design.md, D-179).

It does not check the reverse direction. A function this library has and the table does not is not
an error — the table is for names Stan also has. `check-stan-coverage.py` checks that every Stan
name is accounted for.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

BEGIN = "<!-- stan-names:begin -->"
END = "<!-- stan-names:end -->"
# A row: one or more backticked Stan names, then one backticked Scala name.
ROW = re.compile(r"^\|\s*((?:`[^`]+`\s*,\s*)*`[^`]+`)\s*\|\s*`([^`]+)`\s*\|")
DECLARATION = re.compile(
    r"^(\s*)(?:(?:final|sealed|abstract|case|opaque|private\[\w+\]|private|protected)\s+)*"
    r"(?:object|trait|class|enum)\s+(\w+)\b"
)


def rows(appendix: Path) -> list[tuple[list[str], str]]:
    text = appendix.read_text(encoding="utf-8")
    if BEGIN not in text or END not in text:
        sys.exit(f"{appendix} has no table between {BEGIN} and {END}")
    body = text.split(BEGIN, 1)[1].split(END, 1)[0]
    found = []
    for line in body.splitlines():
        m = ROW.match(line.strip())
        if m:
            found.append((re.findall(r"`([^`]+)`", m.group(1)), m.group(2)))
    return found


def bodies(lines: list[str], owner: str) -> list[list[str]]:
    """The lines of every declaration of `owner`: those indented deeper than its first line."""
    found = []
    for i, line in enumerate(lines):
        m = DECLARATION.match(line)
        if m is None or m.group(2) != owner:
            continue
        indent = len(m.group(1))
        body = []
        for following in lines[i + 1 :]:
            if following.strip() == "":
                continue
            if len(following) - len(following.lstrip()) <= indent:
                break
            body.append(following)
        found.append(body)
    return found


def owns(sources: list[list[str]], qualified: str) -> bool:
    parts = qualified.split(".")
    if len(parts) < 2:
        return False
    owner, member = parts[-2], parts[-1]
    definition = re.compile(
        rf"^\s*(?:(?:override|final|inline|private\[\w+\]|lazy|implicit)\s+)*"
        rf"(?:def|val|given|object|class|trait|enum|type|case)\s+{re.escape(member)}\b"
    )
    return any(
        definition.match(line)
        for lines in sources
        for body in bodies(lines, owner)
        for line in body
    )


def main() -> int:
    root = Path(__file__).resolve().parent.parent
    appendix = root / "docs" / "manual" / "appendix-a-from-stan.md"
    sources = [
        path.read_text(encoding="utf-8").splitlines()
        for path in sorted(root.glob("modules/*/src/main/scala/**/*.scala"))
    ]
    table = rows(appendix)
    missing = [(stan, ours) for stan, ours in table if not owns(sources, ours)]
    if missing:
        print("appendix A names things that are not in the sources:", file=sys.stderr)
        for stan, ours in missing:
            print(f"  {', '.join(stan)} -> {ours}", file=sys.stderr)
        print(
            "\nEither the name changed and the table should follow, or the row is wrong.",
            file=sys.stderr,
        )
        return 1
    count = sum(len(stan) for stan, _ in table)
    print(f"appendix A: {count} Stan names, every one mapped to a member of what it names")
    return 0


if __name__ == "__main__":
    sys.exit(main())
