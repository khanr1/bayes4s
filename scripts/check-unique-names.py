#!/usr/bin/env python3
"""Fails if two modules define the same top-level name in the same package.

    python3 scripts/check-unique-names.py

The modules are compiled one by one, and each sees only the modules it depends on. Two of them
that do not depend on each other can therefore both define `bayes4s.Name`, and the compiler has
nothing to say: each module's own tests pass. A program with both on its classpath loads one of
the two classes under that name and calls it with the other's methods, which fails when the call
is made, with `NoSuchMethodError`, and not before.

That is how a law named `Pareto` in `distributions` met the fit named `Pareto` in `diagnostics`
(`docs/design.md`, D-187). This script reads the sources and refuses the second definition.

It counts what becomes a class file of its own: a top-level `object`, `class`, `trait` or `enum`,
and the object the compiler makes of a file that holds top-level definitions, which is named for
the file. The main sources are compared with each other, since they are what is published, and
the test sources with each other and with the main ones, since a module's tests may depend on
another's.
"""

from __future__ import annotations

import re
import sys
from collections import defaultdict
from pathlib import Path

PACKAGE = re.compile(r"^package\s+([\w.]+)\s*$", re.M)
MODIFIERS = (
    r"(?:(?:final|sealed|abstract|open|case|implicit|lazy|inline|transparent|opaque|infix"
    r"|private(?:\[\w+\])?|protected(?:\[\w+\])?)\s+)*"
)
CLASS_LIKE = re.compile(rf"^{MODIFIERS}(?:object|class|trait|enum)\s+(\w+)", re.M)
LOOSE = re.compile(rf"^{MODIFIERS}(?:def|val|var|given|type|extension|export)\b", re.M)
MODULE = re.compile(r"^modules/([^/]+)/src/([^/]+)/scala/")


def names_of(path: Path) -> list[str]:
    """The top-level names of one source file, qualified by its package."""
    text = path.read_text(encoding="utf-8")
    package = ".".join(PACKAGE.findall(text))
    names = CLASS_LIKE.findall(text)
    if LOOSE.search(text):
        names.append(path.stem + "$package")
    return [f"{package}.{name}" if package else name for name in names]


def main() -> int:
    root = Path(__file__).resolve().parent.parent
    where: dict[str, set[tuple[str, str, str]]] = defaultdict(set)
    files = 0
    for path in sorted(root.glob("modules/*/src/*/scala/**/*.scala")):
        relative = str(path.relative_to(root))
        match = MODULE.match(relative)
        if match is None:
            continue
        files += 1
        module, kind = match.group(1), match.group(2)
        for name in names_of(path):
            where[name].add((module, "main" if kind == "main" else "test", relative))

    clashes = []
    for name, sites in sorted(where.items()):
        modules = {module for module, _, _ in sites}
        if len(modules) > 1:
            clashes.append((name, sorted(sites)))

    if clashes:
        for name, sites in clashes:
            print(f"{name} is defined in more than one module:", file=sys.stderr)
            for _, kind, relative in sites:
                print(f"  {relative} ({kind})", file=sys.stderr)
        print(
            f"{len(clashes)} name(s) defined in more than one module: only one of the definitions "
            "is loaded where both are on a classpath. Rename one (see docs/design.md, D-187).",
            file=sys.stderr,
        )
        return 1

    print(f"{len(where)} top-level names in {files} files, none defined in two modules")
    return 0


if __name__ == "__main__":
    sys.exit(main())
