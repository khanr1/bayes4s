#!/usr/bin/env python3
"""Fails unless every function of Stan's is accounted for in appendix A of the manual.

    python3 scripts/check-stan-coverage.py [--through-phase N]

The names are Stan's own, extracted from its Functions Reference into
`reference/stan/functions-index-<version>.txt` by `reference/extract_stan_function_index.py`.
Appendix A holds three lists, each between its own markers:

- `stan-names`: mapped to this library, `` | `name` | `Owner.member` | `` — whose Scala side
  `check-stan-names.py` checks;
- `stan-planned`: not yet here, `` | `name` | phase N | ``, the phases of docs/design.md, D-179;
- `stan-out-of-scope`: deliberately not here, `` | `name` | why | ``.

A row may hold several backticked names. A name may be a pattern: `stem_*` stands for `stem_`
followed by one of lpdf, lpmf, cdf, lcdf, lccdf or rng — so `normal_*` does not swallow
`normal_id_glm_lpdf` — and `*_cdf` for every name ending in `_cdf` (likewise for the other five).

It fails when:

- a Stan name is in none of the three lists;
- a Stan name is in two of them. A name listed exactly takes precedence over a pattern, so only two
  exact listings, or two patterns with no exact listing, conflict;
- a listed name or pattern matches no Stan name, unless it is one of Stan's analysis functions,
  which are not part of the language and so not in the reference;
- with `--through-phase N`, a planned row belongs to phase N or an earlier one: a phase that has
  closed has delivered what it planned, or the row says where it went.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

SUFFIXES = ("lpdf", "lpmf", "cdf", "lcdf", "lccdf", "rng")
LISTS = ("stan-names", "stan-planned", "stan-out-of-scope")
# Stan's names outside the language: CmdStan's and the analysis code's diagnostics.
OUTSIDE_THE_LANGUAGE = {"rhat", "ess_bulk", "ess_tail", "mcse_mean", "mcse_sd", "autocovariance"}
ROW = re.compile(r"^\|\s*((?:`[^`]+`\s*,\s*)*`[^`]+`)\s*\|\s*([^|]+?)\s*\|")


def index(root: Path) -> tuple[str, list[str]]:
    files = sorted(
        (root / "reference" / "stan").glob("functions-index-*.txt"),
        key=lambda p: [int(x) for x in re.findall(r"\d+", p.stem)],
    )
    if not files:
        sys.exit("reference/stan holds no functions-index-<version>.txt")
    latest = files[-1]
    names = [
        line.strip()
        for line in latest.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.startswith("#")
    ]
    return latest.name, names


def block(text: str, name: str) -> list[tuple[list[str], str]]:
    begin, end = f"<!-- {name}:begin -->", f"<!-- {name}:end -->"
    if begin not in text or end not in text:
        sys.exit(f"appendix A has no list between {begin} and {end}")
    body = text.split(begin, 1)[1].split(end, 1)[0]
    found = []
    for line in body.splitlines():
        m = ROW.match(line.strip())
        if m:
            found.append((re.findall(r"`([^`]+)`", m.group(1)), m.group(2).strip()))
    return found


def matches(entry: str, name: str) -> bool:
    if entry.endswith("_*"):
        stem = entry[:-2]
        return any(name == f"{stem}_{s}" for s in SUFFIXES)
    if entry.startswith("*_"):
        suffix = entry[2:]
        return suffix in SUFFIXES and name.endswith(f"_{suffix}")
    return entry == name


def main(argv: list[str]) -> int:
    through = None
    if argv[:1] == ["--through-phase"] and len(argv) == 2:
        through = int(argv[1])
    elif argv:
        print(__doc__, file=sys.stderr)
        return 2
    root = Path(__file__).resolve().parent.parent
    source, names = index(root)
    text = (root / "docs" / "manual" / "appendix-a-from-stan.md").read_text(encoding="utf-8")
    lists = {name: block(text, name) for name in LISTS}

    problems: list[str] = []
    for name in names:
        exact = {l for l in LISTS for entries, _ in lists[l] if name in entries}
        patterns = {
            l
            for l in LISTS
            for entries, _ in lists[l]
            for e in entries
            if "*" in e and matches(e, name)
        }
        if len(exact) > 1:
            problems.append(f"{name} is listed in {', '.join(sorted(exact))}")
        elif not exact and len(patterns) > 1:
            problems.append(f"{name} is matched by patterns in {', '.join(sorted(patterns))}")
        elif not exact and not patterns:
            problems.append(f"{name} is in no list")

    for l in LISTS:
        for entries, _ in lists[l]:
            for e in entries:
                if e in OUTSIDE_THE_LANGUAGE:
                    continue
                if not any(matches(e, n) for n in names):
                    problems.append(f"{e} ({l}) matches no name of {source}")

    phases = []
    for entries, where in lists["stan-planned"]:
        m = re.fullmatch(r"phase (\d+)", where)
        if m is None:
            problems.append(f"{', '.join(entries)}: '{where}' is not 'phase N'")
            continue
        phases.append(int(m.group(1)))
        if through is not None and int(m.group(1)) <= through:
            problems.append(f"{', '.join(entries)} is still planned for phase {m.group(1)}")

    if problems:
        print(f"appendix A does not account for {source}:", file=sys.stderr)
        for p in problems:
            print(f"  {p}", file=sys.stderr)
        return 1

    def covered(l: str) -> int:
        return sum(
            1
            for n in names
            if any(n in entries for entries, _ in lists[l])
            or (
                not any(n in entries for other in LISTS for entries, _ in lists[other])
                and any(matches(e, n) for entries, _ in lists[l] for e in entries if "*" in e)
            )
        )

    print(
        f"{source}: {len(names)} Stan names — {covered('stan-names')} here, "
        f"{covered('stan-planned')} planned, {covered('stan-out-of-scope')} out of scope"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
