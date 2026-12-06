"""Extract the names of Stan's functions from the sources of the Stan Functions Reference.

Usage:
    git clone --depth 1 --filter=blob:none --sparse https://github.com/stan-dev/docs ext/docs
    git -C ext/docs sparse-checkout set src/functions-reference
    python -I reference/extract_stan_function_index.py ext/docs 2.40 \
        > reference/stan/functions-index-2.40.txt

The output is the list `scripts/check-stan-coverage.py` holds appendix A of the manual against: one
name per line, sorted, nothing else. Names are facts; no sentence of the reference is copied, and
its text stays under its own licence (CC BY-ND 4.0) where it is.

Each documented signature in the reference's sources carries an index comment,
`<!-- <return type>; <name>; (<arguments>); -->`. The names are normalised as follows:

- operators (`operator+`, …) are dropped: Scala has its own, and they are not names;
- the chapters of deprecated and removed functions are skipped, and so is the generated index;
- `_lupdf` and `_lupmf` fold into `_lpdf` and `_lpmf`: the unnormalised forms are the same
  function to a constant (docs/design.md, D-45);
- a sampling statement, `normal ~`, folds into the `_lpdf` or `_lpmf` it stands for;
- a name documented with several signatures appears once;
- `_cdf`, `_lcdf`, `_lccdf` and `_rng` stay names of their own: each has a different home here.
"""

import pathlib
import re
import sys

SKIPPED = {"deprecated_functions.qmd", "removed_functions.qmd", "functions_index.qmd"}
ENTRY = re.compile(r"^<!--\s*[^;]+;\s*([A-Za-z_][A-Za-z0-9_]*)(\s*~)?\s*;")


def names(chapters: pathlib.Path) -> list[str]:
    found: set[str] = set()
    for chapter in sorted(chapters.glob("*.qmd")):
        if chapter.name in SKIPPED:
            continue
        for line in chapter.read_text(encoding="utf-8").splitlines():
            m = ENTRY.match(line.strip())
            if m is None:
                continue
            name, sampling = m.group(1), m.group(2)
            if sampling:
                continue  # its _lpdf or _lpmf is listed on its own
            name = re.sub(r"_lupdf$", "_lpdf", name)
            name = re.sub(r"_lupmf$", "_lpmf", name)
            found.add(name)
    return sorted(found)


def main() -> int:
    if len(sys.argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    checkout, version = pathlib.Path(sys.argv[1]), sys.argv[2]
    chapters = checkout / "src" / "functions-reference"
    if not chapters.is_dir():
        print(f"{chapters} does not exist: is {checkout} a stan-dev/docs clone?", file=sys.stderr)
        return 1
    print(f"# Stan {version}: function names from stan-dev/docs src/functions-reference,")
    print("# by reference/extract_stan_function_index.py. Do not edit: regenerate.")
    for name in names(chapters):
        print(name)
    return 0


if __name__ == "__main__":
    sys.exit(main())
