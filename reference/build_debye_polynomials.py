"""The polynomials U_k(p) of the uniform expansions of the modified Bessel functions for a large
order (DLMF 10.41.3 and 10.41.4), exactly, as the table `Bessel.scala` holds (docs/design.md, D-184).

Usage: python -I reference/build_debye_polynomials.py [K]

They follow from U_0 = 1 by the recurrence DLMF 10.41.9,

    U_{k+1}(p) = p² (1 - p²) U_k'(p) / 2 + (1/8) int_0^p (1 - 5 t²) U_k(t) dt,

in exact rational arithmetic. U_k(p) is p^k times a polynomial of degree k in p², so the table
holds, for each k up to K (14 unless given), the k + 1 coefficients of that polynomial from the
constant up, each rounded once to the nearest double. The first three are DLMF 10.41.10's.
"""
import sys
from fractions import Fraction as Fr


def multiply(a, b):
    out = [Fr(0)] * (len(a) + len(b) - 1)
    for i, x in enumerate(a):
        for j, y in enumerate(b):
            out[i + j] += x * y
    return out


def derivative(a):
    return [i * a[i] for i in range(1, len(a))] or [Fr(0)]


def integral(a):
    return [Fr(0)] + [a[i] / (i + 1) for i in range(len(a))]


def add(a, b):
    n = max(len(a), len(b))
    return [(a[i] if i < len(a) else 0) + (b[i] if i < len(b) else 0) for i in range(n)]


def polynomials(most):
    """U_0 .. U_most, each as its coefficients in powers of p from the constant up."""
    out = [[Fr(1)]]
    for _ in range(most):
        u = out[-1]
        first = [c / 2 for c in multiply([Fr(0), Fr(0), Fr(1), Fr(0), Fr(-1)], derivative(u))]
        second = [c / 8 for c in integral(multiply([Fr(1), Fr(0), Fr(-5)], u))]
        out.append(add(first, second))
    return out


def in_squares(k, u):
    """The coefficients of U_k(p) / p^k in powers of p², asserted to be all there is of it."""
    kept = [u[k + 2 * j] if k + 2 * j < len(u) else Fr(0) for j in range(k + 1)]
    assert all(c == 0 for i, c in enumerate(u) if i < k or (i - k) % 2 or (i - k) // 2 > k), k
    return kept


if __name__ == "__main__":
    most = int(sys.argv[1]) if len(sys.argv) > 1 else 14
    table = polynomials(most)
    # DLMF 10.41.10.
    assert in_squares(1, table[1]) == [Fr(3, 24), Fr(-5, 24)]
    assert in_squares(2, table[2]) == [Fr(81, 1152), Fr(-462, 1152), Fr(385, 1152)]
    assert in_squares(3, table[3]) == [Fr(30375, 414720), Fr(-369603, 414720),
                                       Fr(765765, 414720), Fr(-425425, 414720)]
    for k, u in enumerate(table):
        print("    IArray(" + ", ".join(repr(float(c)) for c in in_squares(k, u)) + "),")
