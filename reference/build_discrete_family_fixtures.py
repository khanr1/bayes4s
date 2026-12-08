"""References for the discrete families of docs/design.md, D-188: masses, moments, cells.

Usage: python -I reference/build_discrete_family_fixtures.py <out dir>

Writes `discrete_families.json`, in three parts.

`masses` holds, for each of Stan's ten `*_lpmf` named below, a list of points. A point has
integer arguments, `ints`, the variate first, and real ones, `args`, a vector parameter laid out
element by element. Each mass is written here as the list of terms its definition adds, in mpmath
at 50 significant digits, and a case holds:

- `value`, their sum, at as many more digits as the terms lose in cancelling: where they are
  1e100 and their sum is 2, at 150 digits and more;
- `scale`, the sum of their magnitudes: what the terms weigh before they cancel;
- `gradient`, the partial derivative in every real argument, by mpmath's `diff` of the same sum:
  a central difference of a step 1e-30 of the argument, asserted to agree with one of a step ten
  thousand times smaller, and taken at a smaller step where it does not. No derivative is typed;
- `gradient_scale`, for every real argument, the sum of the magnitudes of the partials of the
  terms. For the Poisson binomial it is what the two terms of the partial weigh: the mass is
  linear in each probability, `P(y) = (1 - theta_i) Q_i(y) + theta_i Q_i(y - 1)` with `Q_i` the
  law of the other trials, so its partial is `(Q_i(y - 1) - Q_i(y)) / P(y)`, and the weight is
  that quotient with a sum in place of the difference. `Q_i` is computed here from the other
  probabilities, by products of polynomials.

The arguments are doubles, and each is converted to mpmath exactly.

Each list of points is the ones chosen by hand, for the edges of a domain and the places where a
form loses its digits, and then points drawn from a fixed seed over the ranges written at
`drawn` below, which no one chose.

`laws` holds, for each family, a few parameter vectors with what a generator is judged by:

- `mean` and `variance` of the variate, each computed twice and asserted to agree to 1e-25: from
  the closed form, and by summing the mass written above over the support, which shares nothing
  with the closed form. On an infinite support the sum is mpmath's `nsum`. A moment that is
  infinite is `Infinity`, and one that does not exist `NaN`. Where a tail is too heavy for that
  sum to be taken to 25 digits — a beta negative binomial and a Yule-Simon law of a small shape —
  the mass is held instead to the mixture that defines the law, by quadrature at its first six
  values, and the mean to the quadrature of the mixture's;
- `sample_moments`, whether the fourth moment is finite, so that a sample's variance can be judged
  by its own standard error;
- `cells`, consecutive ranges of the support with the probability of each, from the same mass:
  values are gathered until a cell holds a hundredth, and the last cell is the rest of the
  support, `to` being `null` where that has no end. A value of no probability is in no cell;
- `chi_squared`, the 0.1 % point of a chi-squared law with one degree of freedom fewer than there
  are cells.

`log_beta` holds the logarithm of the beta function, which four of the masses are made of, at
pairs of arguments of which one is up to 1e100 times the other: `a`, `b` and `value`, from three
log-gammas formed with the digits their cancellation takes.

`large_dispersion` holds the two negative binomial masses the library had before these ten,
`neg_binomial_2` of a mean and a dispersion and `neg_binomial` of a shape and a rate, where the
dispersion is far above the count and both are the Poisson mass to many digits (D-189): cases
as those of `masses`, at every count, mean and dispersion of three short lists and at points
drawn from the same seed. Each value is asserted equal to the same mass from its three
log-gammas, formed with the digits they lose.

`digamma_difference` holds `psi(a + b) - psi(a)`, which the partial derivatives of those masses
are made of: `a`, `b` and `value`, down to arguments whose product is not a double, with a
negative increment, and at points drawn from the same seed. A value beyond the doubles is an
infinity.

SciPy is the second check of the masses. Where it has the family, its value at every point is
compared with mpmath's and the largest relative difference is written next to the cases; the
suites hold the library to mpmath only (CLAUDE.md: mpmath wins over SciPy).
"""

import json
import math
import pathlib
import random
import sys

import mpmath as mp
import numpy as np
import scipy
from scipy import stats

mp.mp.dps = 50
OUT = pathlib.Path(sys.argv[1])
OUT.mkdir(parents=True, exist_ok=True)


def f(x):
    """An mpmath number as the double nearest to it, the infinities included."""
    if mp.isnan(x):
        return math.nan
    if mp.isinf(x):
        return math.inf if x > 0 else -math.inf
    return float(x)


def M(x):
    return mp.mpf(x)


STEP = mp.mpf("1e-30")


def step(args, i, size=STEP):
    """The step of a central difference in argument `i`: `size` of the argument itself, or of the
    smallest of the others where it is zero, or of one where every argument is zero."""
    x = abs(M(args[i]))
    if x == 0:
        others = [abs(M(a)) for a in args if M(a) != 0]
        x = min(others + [mp.mpf(1)])
    return x * size


def digits(args, h):
    """The working precision of a difference of step `h`: 80 significant digits, as many more as
    the step is small, and as many again as the largest argument has above 1."""
    finite = [abs(M(a)) for a in args if mp.isfinite(M(a))]
    above = max(0, int(mp.ceil(mp.log10(max(finite + [mp.mpf(1)])))))
    return 80 + int(mp.ceil(abs(mp.log10(h)))) + above


def partial(fn, args, i, size=STEP):
    def along(t):
        moved = [M(a) for a in args]
        moved[i] = t
        return fn(moved)
    h = step(args, i, size)
    with mp.workdps(digits(args, h)):
        return mp.diff(along, M(args[i]), h=h)


def checked_partial(fn, args, i, weight):
    """`partial`, asserted to agree with the same difference at a step 1e4 times smaller, to 1e-24
    of the partial itself and of `weight`; taken at a smaller step where it does not."""
    for size in ("1e-30", "1e-60", "1e-90", "1e-120"):
        g = partial(fn, args, i, mp.mpf(size))
        finer = partial(fn, args, i, mp.mpf(size) * mp.mpf("1e-4"))
        if not (mp.isfinite(g) and mp.isfinite(finer)):
            return g
        if abs(g - finer) <= mp.mpf("1e-24") * (abs(g) + weight):
            return g
    raise AssertionError((args, i, g, finer))


# ---- pieces the masses share --------------------------------------------------------------------

def extra(*magnitudes):
    """As many more digits as the largest of the magnitudes has above 1, and ten."""
    largest = max([abs(M(m)) for m in magnitudes] + [mp.mpf(1)])
    return 10 + 2 * int(mp.ceil(mp.log10(largest)))


def lbeta(a, b):
    """`log B(a, b)`, from three log-gammas that cancel where one argument is large, formed with
    the digits that cancellation takes."""
    with mp.extradps(extra(a, b)):
        return +(mp.loggamma(a) + mp.loggamma(b) - mp.loggamma(a + b))


def log_rising(n, a):
    """`log C(n + a - 1, n)`, the logarithm of `a (a + 1) ... (a + n - 1) / n!`, for an integer
    `n >= 0` and a real `a > 0`: a difference of log-gammas, formed with the digits it loses."""
    if n == 0:
        return mp.mpf(0)
    with mp.extradps(extra(a, n)):
        return +(mp.loggamma(n + a) - mp.loggamma(a) - mp.loggamma(n + 1))


def log_choose(n, k):
    """`log C(n, k)` of two integers, from the integer itself."""
    return mp.log(mp.binomial(int(n), int(k)))


def normal_interval(a, b):
    """`Phi(b) - Phi(a)` for `a < b`, on the side of the mean where both tails are small, and
    with the digits the subtraction takes: forty more than the gap is narrow."""
    if a > 0:
        a, b = -b, -a
    narrow = max(0, int(mp.ceil(-mp.log10(b - a))))
    with mp.extradps(40 + 2 * narrow):
        if b <= 0:
            return +(mp.ncdf(b) - mp.ncdf(a))
        return +(1 - mp.ncdf(a) - mp.ncdf(-b))


def log_ncdf(z):
    """`log Phi(z)`, as `log1p(-Phi(-z))` above the mean, where `Phi` is all but one."""
    return mp.log1p(-mp.ncdf(-z)) if z > 0 else mp.log(mp.ncdf(z))


def poisson_binomial_pmf(thetas):
    """The law of a sum of independent trials, as the coefficients of the product of the
    polynomials `(1 - theta) + theta x`. The probabilities may lie outside [0, 1], which is what
    lets a derivative be taken at 0 and at 1."""
    coefficients = [mp.mpf(1)]
    for t in thetas:
        longer = [mp.mpf(0)] * (len(coefficients) + 1)
        for j, c in enumerate(coefficients):
            longer[j] += c * (1 - t)
            longer[j + 1] += c * t
        coefficients = longer
    return coefficients


# ---- the masses, each as the terms its definition adds ------------------------------------------

def bernoulli(ints, args):
    (n,), (theta,) = ints, args
    return [mp.log(theta)] if n == 1 else [mp.log1p(-theta)]


def neg_binomial_2_log(ints, args):
    """`C(n + phi - 1, n) (mu / (mu + phi))^n (phi / (mu + phi))^phi` at `mu = exp(eta)`, each
    quotient as the `log1p` of the other's."""
    (n,), (eta, phi) = ints, args
    return [log_rising(n, phi), -n * mp.log1p(phi * mp.exp(-eta)), -phi * mp.log1p(mp.exp(eta) / phi)]


def neg_binomial_2_log_as_stan(ints, args):
    """The same sum as Stan Math's file adds it, to assert the two agree."""
    (n,), (eta, phi) = ints, args
    with mp.extradps(extra(eta, phi, n) + 400):
        soft = mp.log1p(mp.exp(eta - mp.log(phi)))
        return +mp.fsum([log_rising(n, phi), n * eta, -phi * soft, -n * (mp.log(phi) + soft)])


def categorical(ints, args):
    (n,) = ints
    return [mp.log(args[n - 1])]


def categorical_logit(ints, args):
    """`beta_n - log sum exp(beta)`, as minus the `log1p` of the other categories' odds against
    this one: one term, which does not hide a mass that is all but one."""
    (n,) = ints
    own = args[n - 1]
    return [-mp.log1p(mp.fsum(mp.exp(b - own) for i, b in enumerate(args) if i != n - 1))]


def discrete_range(ints, args):
    y, lower, upper = ints
    return [-mp.log(upper - lower + 1)]


def hypergeometric(ints, args):
    n, draws, a, b = ints
    return [log_choose(a, n), log_choose(b, draws - n), -log_choose(a + b, draws)]


def ordered_probit(ints, args):
    (y,) = ints
    eta, cuts = args[0], args[1:]
    categories = len(cuts) + 1
    if y == 1:
        return [log_ncdf(cuts[0] - eta)]
    if y == categories:
        return [log_ncdf(eta - cuts[-1])]
    return [mp.log(normal_interval(cuts[y - 2] - eta, cuts[y - 1] - eta))]


def poisson_binomial(ints, args):
    (y,) = ints
    return [mp.log(poisson_binomial_pmf(args)[y])]


def beta_neg_binomial(ints, args):
    """`B(n + r, alpha + beta) / B(r, alpha)` times `C(n + beta - 1, n)`."""
    (n,), (r, alpha, beta) = ints, args
    return [lbeta(n + r, alpha + beta), -lbeta(r, alpha), log_rising(n, beta)]


def beta_neg_binomial_as_stan(ints, args):
    (n,), (r, alpha, beta) = ints, args
    with mp.extradps(extra(r, alpha, beta, n) + 40):
        return +mp.fsum([lbeta(n + r, alpha + beta), mp.loggamma(n + beta), -mp.loggamma(n + 1),
                         -lbeta(r, alpha), -mp.loggamma(beta)])


def yule_simon(ints, args):
    """`alpha B(n, alpha + 1)`."""
    (n,), (alpha,) = ints, args
    return [mp.log(alpha), lbeta(n, alpha + 1)]


def yule_simon_as_stan(ints, args):
    (n,), (alpha,) = ints, args
    with mp.extradps(extra(alpha, n) + 40):
        return +mp.fsum([mp.loggamma(n), mp.log(alpha), mp.loggamma(alpha + 1),
                         -mp.loggamma(n + alpha + 1)])


MASSES = {}


def poisson_binomial_gradient_scale(y, thetas):
    """For each trial, `(Q(y - 1) + Q(y)) / P(y)`, `Q` being the law of the other trials."""
    total = poisson_binomial_pmf(thetas)[y]
    weights = []
    for i in range(len(thetas)):
        others = poisson_binomial_pmf(thetas[:i] + thetas[i + 1:])
        below = others[y - 1] if y >= 1 else mp.mpf(0)
        here = others[y] if y < len(others) else mp.mpf(0)
        weights.append((below + here) / total)
    return weights


MOST_DIGITS = 4000


def summed(terms, ints, exact):
    """The sum of a mass's terms and the sum of their magnitudes, at a precision that leaves the
    sum fifty digits.

    Where the terms cancel, fifty digits of each leave fewer of their sum: the three terms of
    `beta_neg_binomial(2 | 1e100, 1e100, 1)` are 1e100 and their sum is -2.08, which at fifty
    digits is 1e50 of rounding and nothing else. The precision is doubled until the sum holds
    fifty digits of its own, or until `MOST_DIGITS`, beyond which a sum that is still nothing
    but rounding is 0."""
    digits = mp.mp.dps
    while True:
        with mp.workdps(digits):
            parts = terms(ints, exact)
            value = mp.fsum(parts)
            scale = mp.fsum(abs(t) for t in parts)
        if not mp.isfinite(value) or scale == 0:
            return value, scale
        if value != 0 and digits - int(mp.ceil(mp.log10(scale / abs(value)))) >= 50:
            return value, scale
        if value == 0 and digits > mp.mp.dps:
            # Nothing at two precisions: the terms cancel exactly.
            return value, scale
        if digits >= MOST_DIGITS:
            return mp.mpf(0), scale
        digits = 2 * digits + 20


def mass(name, terms, points, scipy_fn=None, same_as=None, into=None):
    """One mass: its cases, and SciPy's largest relative difference from them where SciPy has it.

    `same_as` is the same mass added as Stan Math's file adds it, or from the log-gammas of its
    definition; the two sums are asserted equal. `into` is where the record goes, `MASSES` unless
    it is given."""
    cases, differences, lost = [], [], []
    for ints, args in points:
        ints, args = list(ints), list(args)
        exact = [M(a) for a in args]
        value, scale = summed(terms, ints, exact)
        parts = terms(ints, exact)
        assert mp.isfinite(value), (name, ints, args)
        if same_as is not None:
            again = same_as(ints, exact)
            assert abs(again - value) <= mp.mpf("1e-40") * max(scale, mp.mpf(1)), (name, ints, args)
        total = lambda moved: mp.fsum(terms(ints, moved))
        gradient = [
            checked_partial(total, args, i, scale / max(mp.mpf(1), abs(exact[i])))
            for i in range(len(args))
        ]
        if name == "poisson_binomial":
            scales = poisson_binomial_gradient_scale(ints[0], exact)
            for g, w in zip(gradient, scales):
                assert abs(g) <= w * (1 + mp.mpf("1e-30")), (name, ints, args)
        else:
            count = len(parts)
            scales = [mp.fsum(abs(partial(lambda moved, k=k: terms(ints, moved)[k], args, i))
                              for k in range(count))
                      for i in range(len(args))]
        cases.append({
            "ints": ints,
            "args": args,
            "value": f(value),
            "scale": f(scale),
            "gradient": [f(g) for g in gradient],
            "gradient_scale": [f(w) for w in scales],
        })
        if scipy_fn is not None:
            with np.errstate(all="ignore"):
                theirs, ours = float(scipy_fn(ints, args)), f(value)
            if ours != 0.0 and math.isfinite(ours) and math.isfinite(theirs):
                differences.append(abs(theirs - ours) / abs(ours))
            elif math.isfinite(ours) != math.isfinite(theirs):
                lost.append({"ints": ints, "args": args, "scipy": repr(theirs)})
    print(f"  {name}_lpmf: {len(cases)} points", file=sys.stderr, flush=True)
    record = {"cases": cases}
    if scipy_fn is not None:
        record["scipy_max_relative_difference"] = max(differences) if differences else None
        record["scipy_not_finite_at"] = lost
    (MASSES if into is None else into)[name] = record


# ---- points no one chose ------------------------------------------------------------------------

DRAW = random.Random(20261208)


def uniform(low, high):
    return low + (high - low) * DRAW.random()


def log_uniform(low, high):
    """Ten to a uniform power between `low` and `high`."""
    return 10.0 ** uniform(low, high)


def whole(low, high):
    """An integer between `low` and `high`, both included."""
    return low + int(DRAW.random() * (high - low + 1))


def drawn(count, point):
    return [point() for _ in range(count)]


def drawn_neg_binomial_2_log():
    """A count up to ten thousand, a log mean between -12 and 12, a dispersion over fourteen
    decades."""
    count = whole(0, int(log_uniform(0.0, 4.0)))
    return ([count], [uniform(-12.0, 12.0), log_uniform(-4.0, 10.0)])


def drawn_categorical():
    """Two to eight probabilities over six decades, divided by their sum."""
    weights = [log_uniform(-6.0, 0.0) for _ in range(whole(2, 8))]
    total = math.fsum(weights)
    return ([whole(1, len(weights))], [w / total for w in weights])


def drawn_categorical_logit():
    """Two to nine log odds between -30 and 30."""
    beta = [uniform(-30.0, 30.0) for _ in range(whole(2, 9))]
    return ([whole(1, len(beta))], beta)


def drawn_hypergeometric():
    """Up to a hundred thousand of each colour, any number drawn, any count that can be."""
    a, b = whole(0, int(log_uniform(0.0, 5.0))), whole(0, int(log_uniform(0.0, 5.0)))
    draws = whole(0, a + b)
    return ([whole(max(0, draws - b), min(a, draws)), draws, a, b], [])


def drawn_ordered_probit_between():
    """Three categories, the second asked for: its middle up to 38 from the location, on either
    side, and its width over fourteen decades, from 1e-12 to 50."""
    eta = uniform(-5.0, 5.0)
    middle, gap = uniform(-38.0, 38.0), log_uniform(-12.0, 1.7)
    low = eta + middle - 0.5 * gap
    return ([2], [eta, low, low + gap])


def drawn_ordered_probit_end():
    """Two categories and either of them, the cut point up to 38 from the location."""
    eta = uniform(-5.0, 5.0)
    return ([whole(1, 2)], [eta, eta + uniform(-38.0, 38.0)])


def drawn_poisson_binomial():
    """One to sixty trials, each probability a uniform number cubed or one less it, any count."""
    def probability():
        cubed = DRAW.random() ** 3
        return cubed if DRAW.random() < 0.5 else 1.0 - cubed
    theta = [probability() for _ in range(whole(1, 60))]
    return ([whole(0, len(theta))], theta)


def drawn_beta_neg_binomial():
    """A count up to ten thousand, and three parameters over twelve decades each."""
    return ([whole(0, int(log_uniform(0.0, 4.0)))], [log_uniform(-3.0, 9.0) for _ in range(3)])


def drawn_yule_simon():
    """A count up to a million, a shape over sixteen decades."""
    return ([whole(1, int(log_uniform(0.0, 6.0)))], [log_uniform(-6.0, 10.0)])


mass("bernoulli", bernoulli, [
    ([1], [0.25]), ([0], [0.25]), ([1], [0.01]), ([0], [0.01]), ([1], [0.5]), ([0], [0.5]),
    # A probability next to an end: the mass of the likely outcome is all but one.
    ([0], [1e-20]), ([1], [1e-100]), ([0], [1e-100]), ([1], [0.999999999]), ([0], [0.999999999]),
    # At the ends themselves, the outcome that is certain.
    ([1], [1.0]), ([0], [0.0]),
], scipy_fn=lambda i, a: stats.bernoulli.logpmf(i[0], a[0]))

mass("neg_binomial_2_log", neg_binomial_2_log, [
    ([0], [1.5, 2.0]), ([3], [1.5, 2.0]), ([10], [2.3, 0.5]), ([7], [-1.0, 4.0]), ([12], [0.0, 1.0]),
    # A mean of 1e-13: all the mass at zero, and a count of two at 1e-27.
    ([0], [-30.0, 1.5]), ([2], [-30.0, 1.5]),
    # A dispersion so large that the law is the Poisson: three log-gammas of 1e9 and of 3e16.
    ([5], [2.0, 1e8]), ([5], [2.0, 1e15]), ([100], [5.0, 1e3]),
    # A log mean whose exponential is not a double, on either side.
    ([1000], [800.0, 3.0]), ([3], [-800.0, 2.0]), ([1], [700.0, 1e-5]),
    ([50], [3.9, 1e-3]), ([2000000], [14.5, 7.5]),
    # A mean far below a small dispersion, at a count of one: the partial in the dispersion is
    # what is left of `1 / phi` and `1 / (mu + phi)`, 0.04 from two numbers of 1e8. A count of
    # two beside it, where nothing cancels.
    ([1], [-40.0, 1e-8]), ([1], [-30.0, 1e-3]), ([2], [-25.0, 1e-6]), ([1], [-300.0, 1e-120]),
] + drawn(16, drawn_neg_binomial_2_log),
     scipy_fn=lambda i, a: stats.nbinom.logpmf(i[0], a[1], a[1] / (np.exp(a[0]) + a[1])),
    same_as=neg_binomial_2_log_as_stan)

mass("categorical", categorical, [
    ([1], [1.0]), ([1], [0.2, 0.3, 0.5]), ([2], [0.2, 0.3, 0.5]), ([3], [0.2, 0.3, 0.5]),
    ([1], [0.5, 0.5]), ([4], [0.25, 0.25, 0.25, 0.25]), ([7], [0.1] * 10),
    ([1], [1e-300, 1.0]), ([2], [1e-300, 1.0]), ([2], [0.999999, 1e-6]),
    ([1], [1.0, 0.0]), ([3], [0.125, 0.0, 0.875]),
] + drawn(6, drawn_categorical))

mass("categorical_logit", categorical_logit, [
    ([1], [0.0]), ([2], [0.2, -1.3, 2.4]), ([3], [0.2, -1.3, 2.4]), ([2], [1.0, 1.0, 1.0]),
    ([4], [0.1, 0.2, 0.3, 0.4, 0.5, 0.6]),
    # One category all but certain: its mass is 1.4e-11 from one, and the other's is 1.4e-11.
    ([1], [25.0, 0.0]), ([2], [25.0, 0.0]),
    # Log odds of 1e10, half a unit apart.
    ([1], [1e10 + 0.5, 1e10]), ([2], [1e10 + 0.5, 1e10]),
    # Exponentials beyond a double on both sides.
    ([1], [-800.0, 0.0, 800.0]), ([3], [-800.0, 0.0, 800.0]),
    ([1], [700.0, -700.0]), ([2], [700.0, -700.0]),
    ([1], [1e-100, 0.0]), ([5], [3.0, -2.0, 0.5, 7.25, -4.0, 1.0, 0.0, 2.5]),
] + drawn(10, drawn_categorical_logit))

mass("discrete_range", discrete_range, [
    ([2, 1, 6], []), ([0, 0, 0], []), ([-5, -10, 10], []), ([7, 7, 8], []), ([0, -1, 1], []),
    ([100, 1, 1000000], []),
    # Every integer a variate can be: 2^32 of them, which is beyond the largest.
    ([2147483647, -2147483648, 2147483647], []),
], scipy_fn=lambda i, a: stats.randint.logpmf(i[0], i[1], i[2] + 1))

mass("hypergeometric", hypergeometric, [
    ([5, 15, 10, 10], []), ([0, 5, 5, 20], []), ([3, 10, 3, 7], []), ([1, 1, 1, 1], []),
    ([2, 3, 4, 6], []), ([7, 12, 9, 30], []),
    # No draw, and a population of successes alone: the one outcome there is.
    ([0, 0, 5, 5], []), ([10, 10, 10, 0], []), ([2, 4, 2, 2], []),
    ([600, 1000, 1000000, 500000], []), ([50000, 100000, 1000000, 1000000], []),
    # A population beyond the largest integer.
    ([3, 6, 2000000000, 2000000000], []),
    # Twenty and more out of a billion: a coefficient whose beta function has two large
    # arguments, one many times the other.
    ([25, 40, 1000000000, 1000000000], []), ([30, 50, 2000000000, 100000000], []),
    ([64, 200, 440000000, 2147483647], []),
] + drawn(10, drawn_hypergeometric),
     scipy_fn=lambda i, a: stats.hypergeom.logpmf(i[0], i[2] + i[3], i[2], i[1]))

mass("ordered_probit", ordered_probit, [
    ([1], [0.0, 0.5]), ([2], [0.0, 0.5]),
    ([1], [1.2, -1.0, 0.0, 1.5]), ([2], [1.2, -1.0, 0.0, 1.5]), ([3], [1.2, -1.0, 0.0, 1.5]),
    ([4], [1.2, -1.0, 0.0, 1.5]),
    # No argument at 0, nor far from it: where a central difference measures a derivative.
    ([1], [0.4, -1.1, 0.3, 1.5]), ([2], [0.4, -1.1, 0.3, 1.5]), ([3], [0.4, -1.1, 0.3, 1.5]),
    ([4], [0.4, -1.1, 0.3, 1.5]), ([2], [-0.7, -2.0, -0.6]),
    # The end categories forty scales into a tail, on either side: 1e-350, and one less it.
    ([1], [40.0, 0.0]), ([2], [-40.0, 0.0]), ([1], [-9.0, 0.0]), ([2], [9.0, 0.0]),
    ([1], [-38.0, 0.0]),
    # A middle category in the upper tail, in the lower one, and deep in it.
    ([2], [-10.0, -1.0, 0.0, 1.0]), ([2], [10.0, -1.0, 0.0, 1.0]), ([2], [35.0, -1.0, 0.5]),
    ([2], [0.0, 1e5, 1e5 + 1.0]),
    # A middle category astride the mean: all but one, above a half, and below it.
    ([2], [0.3, -9.0, 9.0]), ([2], [0.0, -1.2, 1.1]), ([2], [0.0, -0.5, 0.25]),
    ([2], [0.0, -30.0, 0.125]),
    # Cut points close together: a mass that is the density times the gap.
    ([2], [0.0, 1.0, 1.0 + 1e-10]), ([2], [3.0, 0.0, 1e-10]), ([2], [30.0, 0.0, 1e-4]),
    ([2], [0.0, -1e-10, 1e-10]), ([2], [1.0, 0.999, 1.002]), ([2], [-25.0, 0.5, 0.5078125]),
    # On either side of where a narrow gap becomes a wide one.
    ([2], [0.0, 0.7, 1.19]), ([2], [0.0, 0.7, 1.2]), ([2], [0.0, 0.7, 1.21]),
    ([2], [0.0, 7.0, 7.0625]), ([2], [0.0, 7.0, 7.078125]),
] + drawn(40, drawn_ordered_probit_between) + drawn(8, drawn_ordered_probit_end))

SPREAD = [0.02 + 0.96 * ((7 * k) % 25) / 24 for k in range(25)]

mass("poisson_binomial", poisson_binomial, [
    ([0], [0.3]), ([1], [0.3]), ([2], [0.1, 0.5, 0.9, 0.3]), ([0], [0.1, 0.5, 0.9, 0.3]),
    ([4], [0.1, 0.5, 0.9, 0.3]), ([3], [0.5] * 6),
    # A trial that cannot succeed, and one that cannot fail.
    ([1], [0.0, 0.5]), ([1], [1.0, 0.5]), ([2], [1.0, 0.0, 0.25, 1.0]),
    ([10], SPREAD), ([0], SPREAD), ([25], SPREAD),
    # Far in a tail: ninety successes of a hundred trials at one in a thousand.
    ([90], [0.001] * 100), ([3], [1e-100, 0.5, 0.25, 1e-100]),
    ([60], [0.5 + 0.004 * ((11 * k) % 120 - 60) for k in range(120)]),
] + drawn(8, drawn_poisson_binomial),
     scipy_fn=lambda i, a: stats.poisson_binom.logpmf(i[0], a))

mass("beta_neg_binomial", beta_neg_binomial, [
    ([0], [2.0, 3.0, 1.5]), ([5], [2.0, 3.0, 1.5]), ([12], [0.5, 0.7, 4.0]),
    ([3], [10.0, 25.0, 8.0]), ([100], [3.5, 1.2, 6.0]), ([1], [1e-3, 1e-3, 1e-3]),
    # Each parameter large in turn, and the two of the mixing law together, where the law is the
    # negative binomial.
    ([7], [1e8, 2.0, 3.0]), ([7], [3.0, 2.0, 1e8]), ([7], [3.0, 1e8, 2.0]),
    ([4], [5.0, 1e8, 1e8]), ([3], [4.0, 1e15, 2e15]),
    ([1000000], [2.5, 3.5, 4.5]), ([0], [1e-100, 5.0, 2.0]), ([2], [1e100, 1e100, 1.0]),
    # Two parameters far below 1 and one far below the other. A partial is four digammas, of
    # which two have a pole there: in `alpha` they are `1 / alpha` and `1 / (alpha + beta)`, and
    # 0.001 is left of two numbers of 1e6. Each parameter in turn, then the three together, then
    # a count of zero, then the increment far below the argument in place of the reverse.
    ([3], [2.5, 1e-6, 1e-15]), ([2], [1e-5, 1e-14, 0.7]), ([4], [3.0, 1e-16, 1e-7]),
    ([1], [1e-200, 1e-180, 1e-190]), ([0], [1e-7, 1e-18, 2.0]), ([3], [1e-12, 1e-4, 5.0]),
    ([6], [1e-9, 1e-9, 1e-9]),
] + drawn(16, drawn_beta_neg_binomial),
     scipy_fn=lambda i, a: stats.betanbinom.logpmf(i[0], a[0], a[1], a[2]),
    same_as=beta_neg_binomial_as_stan)

mass("yule_simon", yule_simon, [
    ([1], [1.0]), ([2], [1.0]), ([5], [2.5]), ([4], [50.0]), ([17], [0.3]),
    ([1], [1e-8]), ([10], [1e-8]), ([1], [1e8]), ([3], [1e8]),
    ([1000000], [3.0]), ([2147483647], [0.5]), ([1], [1e-100]), ([2], [1e100]),
] + drawn(10, drawn_yule_simon),
     scipy_fn=lambda i, a: stats.yulesimon.logpmf(i[0], a[0]), same_as=yule_simon_as_stan)


# ---- the laws: moments and cells -----------------------------------------------------------------

LAWS = {}
SMALLEST_CELL = mp.mpf(1) / 100


def agree(a, b, what):
    assert abs(a - b) <= mp.mpf("1e-25") * max(mp.mpf(1), abs(b)), (what, a, b)


def chi_squared_point(degrees):
    """The 0.1 % point of a chi-squared law: the root of its distribution function at 0.999."""
    half = mp.mpf(degrees) / 2
    guess = degrees + 3.1 * math.sqrt(2.0 * degrees) + 4.0
    return mp.findroot(
        lambda x: mp.gammainc(half, 0, x / 2, regularized=True) - mp.mpf("0.999"), guess)


def law(name, terms, ints, params, first, last, mean, variance, sample_moments=True,
        simplex=False, mixture=None):
    """One parameter vector of one family: `terms(k)` is the mass at `k`, on the support from
    `first` to `last`, which is `None` where it has no end.

    `simplex` says that the masses are the parameters themselves, doubles that sum to one only
    to a rounding: they are then divided by their sum, which is asserted to be within 1e-15 of
    one. `mixture` is given for a law whose tail is too heavy to sum: the mass at `k` and the
    mean, each as the quadrature of the mixture that defines the law."""
    def pmf(k):
        return mp.exp(mp.fsum(terms(int(k))))

    if last is not None:
        support = range(first, last + 1)
        total = mp.fsum(pmf(k) for k in support)
        if simplex:
            assert abs(total - 1) <= mp.mpf("1e-15"), (name, params, total)
            raw = pmf
            pmf = lambda k: raw(k) / total
        else:
            agree(total, mp.mpf(1), (name, params, "the total mass"))
        m = mp.fsum(k * pmf(k) for k in support)
        v = mp.fsum((k - m) ** 2 * pmf(k) for k in support)
    elif mixture is not None:
        mixed_mass, mixed_mean = mixture
        for k in range(first, first + 6):
            agree(pmf(k), mixed_mass(k), (name, params, "the mixture's mass at", k))
        m = mixed_mean() if mp.isfinite(mean) else mean
        assert not mp.isfinite(variance), (name, params, "a variance that only a sum can check")
        v = variance
    else:
        agree(mp.nsum(pmf, [first, mp.inf]), mp.mpf(1), (name, params, "the total mass"))
        m = mp.nsum(lambda k: k * pmf(k), [first, mp.inf]) if mp.isfinite(mean) else mean
        v = (mp.nsum(lambda k: (k - m) ** 2 * pmf(k), [first, mp.inf])
             if mp.isfinite(variance) else variance)
    if mp.isfinite(mean):
        agree(m, mean, (name, params, "the mean"))
    if mp.isfinite(variance):
        agree(v, variance, (name, params, "the variance"))

    cells, start, held, k, below = [], None, mp.mpf(0), first, mp.mpf(0)
    while True:
        rest = 1 - below
        if (last is not None and k > last) or (last is None and rest < SMALLEST_CELL):
            break
        p = pmf(k)
        if p > 0:
            start = k if start is None else start
            held += p
        below += p
        if held >= SMALLEST_CELL:
            cells.append({"from": start, "to": k, "probability": held})
            start, held = None, mp.mpf(0)
        k += 1
    # What is left over is the last cell: the tail of an infinite support, or the few values
    # after the last full cell of a finite one. Smaller than a hundredth, it joins the one before.
    rest = 1 - mp.fsum(c["probability"] for c in cells)
    end = None if last is None else last
    if rest >= SMALLEST_CELL or not cells:
        cells.append({"from": start if start is not None else k, "to": end, "probability": rest})
    else:
        cells[-1]["to"] = end
        cells[-1]["probability"] += rest
    agree(mp.fsum(c["probability"] for c in cells), mp.mpf(1), (name, params, "the cells"))
    assert len(cells) >= 2, (name, params, "a law of one cell cannot be judged")
    print(f"  {name}({ints}, {[f(p) for p in params]}): {len(cells)} cells",
          file=sys.stderr, flush=True)
    LAWS.setdefault(name, []).append({
        "ints": list(ints),
        "params": [f(p) for p in params],
        "mean": f(mean),
        "variance": f(variance),
        "sample_moments": sample_moments,
        "cells": [{"from": c["from"], "to": c["to"], "probability": f(c["probability"])}
                  for c in cells],
        "chi_squared": f(chi_squared_point(len(cells) - 1)),
    })


def index_moments(masses, first=1):
    m = mp.fsum((first + i) * p for i, p in enumerate(masses))
    return m, mp.fsum((first + i - m) ** 2 * p for i, p in enumerate(masses))


for (theta,) in [(0.3,), (0.97,)]:
    theta = M(theta)
    law("bernoulli", lambda k: bernoulli([k], [theta]), [], [theta], 0, 1,
        theta, theta * (1 - theta))

for eta, phi in [(1.5, 2.0), (-2.0, 0.5), (4.0, 30.0)]:
    eta, phi = M(eta), M(phi)
    mu = mp.exp(eta)
    law("neg_binomial_2_log", lambda k: neg_binomial_2_log([k], [eta, phi]), [], [eta, phi],
        0, None, mu, mu + mu * mu / phi)

for thetas in [[0.1, 0.2, 0.05, 0.4, 0.25], [0.5, 0.0, 0.5], [0.02, 0.98]]:
    thetas = [M(t) for t in thetas]
    m, v = index_moments([t / mp.fsum(thetas) for t in thetas])
    law("categorical", lambda k: [mp.log(thetas[k - 1])] if thetas[k - 1] > 0 else [-mp.inf],
        [], thetas, 1, len(thetas), m, v, simplex=True)

for betas in [[0.2, -1.3, 2.4, 0.0], [2.0, -1.5]]:
    betas = [M(b) for b in betas]
    total = mp.fsum(mp.exp(b) for b in betas)
    m, v = index_moments([mp.exp(b) / total for b in betas])
    law("categorical_logit", lambda k: categorical_logit([k], betas), [], betas, 1, len(betas),
        m, v)

for lower, upper in [(-3, 8), (1, 6), (0, 1)]:
    width = upper - lower + 1
    law("discrete_range", lambda k: discrete_range([k, lower, upper], []), [lower, upper], [],
        lower, upper, mp.mpf(lower + upper) / 2, mp.mpf(width * width - 1) / 12)

# The last is a law whose smallest count has a mass of 1e-1533, below the doubles: a generator
# that walked up from it would start at nothing.
for draws, a, b in [(15, 10, 10), (5, 3, 40), (500, 2000, 1500), (20, 100000, 300), (7, 4, 5),
                    (5000, 100000, 100000)]:
    population = mp.mpf(a + b)
    law("hypergeometric", lambda k: hypergeometric([k, draws, a, b], []), [draws, a, b], [],
        max(0, draws - b), min(a, draws), draws * a / population,
        draws * a * b * (population - draws) / (population ** 2 * (population - 1)))

for eta, cuts in [(0.4, [-1.0, 0.0, 1.5]), (-2.0, [-0.5, 0.5]), (0.0, [-2.5, -1.0, 0.25, 0.3, 2.0])]:
    eta, cuts = M(eta), [M(c) for c in cuts]
    # The mean of a category is one more than the sum of the probabilities of being above each
    # cut point, and the second moment the same sum weighted by 2j + 1: neither reads a mass.
    above = [mp.ncdf(eta - c) for c in cuts]
    m = 1 + mp.fsum(above)
    second = 1 + mp.fsum((2 * (j + 1) + 1) * p for j, p in enumerate(above))
    law("ordered_probit", lambda k: ordered_probit([k], [eta] + cuts), [], [eta] + cuts,
        1, len(cuts) + 1, m, second - m * m)

for thetas in [[0.1, 0.5, 0.9, 0.3], SPREAD, [0.0, 1.0, 0.5, 0.25]]:
    thetas = [M(t) for t in thetas]
    masses = poisson_binomial_pmf(thetas)
    law("poisson_binomial",
        lambda k: [mp.log(masses[k])] if masses[k] > 0 else [-mp.inf], [], thetas,
        0, len(thetas), mp.fsum(thetas), mp.fsum(t * (1 - t) for t in thetas))

for r, alpha, beta, judged in [(2.0, 12.0, 3.0, True), (6.5, 20.0, 9.0, True),
                               # A mean and no variance: judged by its cells alone.
                               (3.0, 1.5, 2.0, False)]:
    r, alpha, beta = M(r), M(alpha), M(beta)
    variance = (r * beta * (r + alpha - 1) * (beta + alpha - 1) / ((alpha - 2) * (alpha - 1) ** 2)
                if alpha > 2 else mp.inf)

    # A negative binomial count of `r` successes whose probability of success is a beta variate.
    def mixing(p, r=r, alpha=alpha, beta=beta):
        return mp.exp((alpha - 1) * mp.log(p) + (beta - 1) * mp.log1p(-p) - lbeta(alpha, beta))

    def mixed_mass(k, r=r):
        return mp.quad(lambda p: mp.exp(log_rising(k, r) + r * mp.log(p) + k * mp.log1p(-p))
                       * mixing(p), [0, mp.mpf(1) / 2, 1])

    def mixed_mean(r=r):
        return mp.quad(lambda p: r * (1 - p) / p * mixing(p), [0, mp.mpf(1) / 2, 1])

    law("beta_neg_binomial", lambda k: beta_neg_binomial([k], [r, alpha, beta]), [],
        [r, alpha, beta], 0, None, r * beta / (alpha - 1), variance, sample_moments=judged,
        mixture=None if judged else (mixed_mass, mixed_mean))

for alpha, judged in [(12.0, True), (9.0, True), (1.5, False), (0.5, False)]:
    alpha = M(alpha)
    mean = alpha / (alpha - 1) if alpha > 1 else mp.inf
    variance = (alpha ** 2 / ((alpha - 1) ** 2 * (alpha - 2)) if alpha > 2
                else mp.inf if alpha > 1 else mp.nan)

    # One more than a geometric count whose probability of success is `exp(-w)`, `w` being an
    # exponential variate of rate `alpha`.
    def mixed_mass(k, alpha=alpha):
        return mp.quad(lambda w: alpha * mp.exp(-(alpha + 1) * w + (k - 1) * mp.log1p(-mp.exp(-w))),
                       [0, 1, 10, mp.inf])

    def mixed_mean(alpha=alpha):
        return mp.quad(lambda w: alpha * mp.exp(-(alpha - 1) * w), [0, 1, 10, mp.inf])

    law("yule_simon", lambda k: yule_simon([k], [alpha]), [], [alpha], 1, None, mean, variance,
        sample_moments=judged, mixture=None if judged else (mixed_mass, mixed_mean))

# ---- the logarithm of the beta function, where one argument is many times the other --------------

def drawn_log_beta():
    """One argument over six decades, the other over twelve."""
    return (log_uniform(0.0, 6.0), log_uniform(0.0, 12.0))


LOG_BETA = [
    {"a": a, "b": b, "value": f(lbeta(M(a), M(b)))}
    for a, b in [
        # Both above 20, the threshold of the Stirling forms, and one far above the other.
        (64.0, 4.4e8), (30.0, 1e6), (41.0, 2.5e6), (7190.0, 4.3e7), (20.0, 1e15), (25.5, 1e100),
        (5000.0, 5e15), (1e8, 1e9), (20.0, 20.0), (1e5, 1e5), (1e15, 1e15),
        # One below the threshold, or both.
        (19.999, 1e9), (300.0, 0.25), (0.001, 1e8), (3.0, 1e15), (2.5, 7.0), (1e-10, 1e-10),
    ] + drawn(16, drawn_log_beta)
]

# ---- the two negative binomials that existed, at a dispersion far above the count (D-189) --------

def neg_binomial_2(ints, args):
    """`C(n + phi - 1, n) (mu / (mu + phi))^n (phi / (mu + phi))^phi`, each quotient as the
    `log1p` of the other's."""
    (n,), (mu, phi) = ints, args
    return [log_rising(n, phi), -n * mp.log1p(phi / mu), -phi * mp.log1p(mu / phi)]


def neg_binomial_2_plain(ints, args):
    """The same mass from its three log-gammas and its two quotients, to assert the two agree."""
    (n,), (mu, phi) = ints, args
    with mp.extradps(extra(mu, phi, n) + 400):
        return +mp.fsum([mp.loggamma(n + phi), -mp.loggamma(phi), -mp.loggamma(n + 1),
                         n * mp.log(mu / (mu + phi)), phi * mp.log(phi / (mu + phi))])


def neg_binomial(ints, args):
    """`C(n + alpha - 1, n) (beta / (1 + beta))^alpha (1 / (1 + beta))^n`."""
    (n,), (alpha, beta) = ints, args
    return [log_rising(n, alpha), -alpha * mp.log1p(1 / beta), -n * mp.log1p(beta)]


def neg_binomial_plain(ints, args):
    (n,), (alpha, beta) = ints, args
    with mp.extradps(extra(alpha, beta, n) + 400):
        return +mp.fsum([mp.loggamma(n + alpha), -mp.loggamma(alpha), -mp.loggamma(n + 1),
                         alpha * mp.log(beta / (1 + beta)), -n * mp.log(1 + beta)])


def drawn_large_dispersion():
    """A count from 19 to ten thousand, a mean over nine decades, a dispersion over twenty-two."""
    return (whole(19, int(log_uniform(1.3, 4.0))), log_uniform(-3.0, 6.0), log_uniform(3.0, 25.0))


# A count of 5 takes the branch of `lbeta` that never lost a digit; the others take the one that
# did. The dispersions go from where the loss was below a rounding of the mass to where the mass
# was an infinity.
LARGE_DISPERSION_POINTS = [
    (count, mean, dispersion)
    for count in (5, 19, 40, 200)
    for mean in (0.5, 30.0, 5000.0)
    for dispersion in (1e6, 1e9, 1e12, 1e15, 1e17, 1e20)
] + drawn(12, drawn_large_dispersion)

LARGE_DISPERSION = {}

mass("neg_binomial_2", neg_binomial_2,
     [([count], [mean, dispersion]) for count, mean, dispersion in LARGE_DISPERSION_POINTS],
     scipy_fn=lambda i, a: stats.nbinom.logpmf(i[0], a[1], a[1] / (a[0] + a[1])),
     same_as=neg_binomial_2_plain, into=LARGE_DISPERSION)

# The shape is the dispersion, and the rate the double nearest the dispersion over the mean.
mass("neg_binomial", neg_binomial,
     [([count], [dispersion, dispersion / mean])
      for count, mean, dispersion in LARGE_DISPERSION_POINTS],
     scipy_fn=lambda i, a: stats.nbinom.logpmf(i[0], a[0], a[1] / (1.0 + a[1])),
     same_as=neg_binomial_plain, into=LARGE_DISPERSION)


# ---- a difference of two digammas (D-189) -------------------------------------------------------

def digamma_difference(a, b):
    """`psi(a + b) - psi(a)` of two doubles, with the digits the difference loses and the digits
    of the smaller argument that the sum would lose."""
    a, b = M(a), M(b)
    spread = int(mp.ceil(abs(mp.log10(abs(a) / abs(b))))) if b != 0 else 0
    with mp.extradps(40 + 2 * spread):
        return +(mp.digamma(a + b) - mp.digamma(a))


def drawn_digamma_difference():
    """An argument over two hundred and ten decades, an increment within six decades of it."""
    a = log_uniform(-200.0, 10.0)
    return (a, a * log_uniform(-6.0, 6.0))


DIGAMMA_DIFFERENCE = [
    {"a": a, "b": b, "value": f(digamma_difference(a, b))}
    for a, b in [
        # Arguments whose product is below the normal doubles, or is no double at all.
        (1e-180, 1e-200), (1e-170, 3e-170), (1e-300, 1e-300), (1e-160, 1e-160),
        (2e-155, 1e-155), (1e-200, 1e-150), (1e-160, -5e-161), (1e-320, 1e-320),
        # The difference itself beyond the doubles.
        (5e-324, 5e-324),
        # A small argument whose product with the sum is a normal double.
        (1e-154, 1e-150), (1e-100, 1e-100), (1e-150, -5e-151), (1e-10, 2.0), (1e-200, 2.0),
        # Arguments of a size, below the threshold of the series and astride it.
        (0.5, 0.25), (3.0, 4.0), (1.0, 1e-8), (19.5, 0.75), (20.0, 5.0), (7.3, 1e3),
        (5.0, -2.0), (30.0, -4.5),
        # Large arguments, where two digammas subtracted keep few digits or none.
        (1e5, 3.0), (1e9, 19.0), (1e15, 40.0), (1e8, 1e8), (1e3, 1e-10), (1e6, -3.0),
    ] + drawn(12, drawn_digamma_difference)
]

(OUT / "discrete_families.json").write_text(json.dumps({
    "provenance": f"mpmath {mp.__version__} at 50 significant digits, and at more where a "
                  f"sum's terms cancel, rounded to double; each "
                  f"mass the sum of its definition's terms; derivatives by mpmath.diff; moments "
                  f"and cells from sums of the same mass; SciPy {scipy.__version__} compared, "
                  f"not trusted",
    "masses": MASSES,
    "laws": LAWS,
    "log_beta": LOG_BETA,
    "large_dispersion": LARGE_DISPERSION,
    "digamma_difference": DIGAMMA_DIFFERENCE,
}, indent=1) + "\n")

for name, record in list(MASSES.items()) + list(LARGE_DISPERSION.items()):
    gap = record.get("scipy_max_relative_difference")
    if gap is not None:
        lost = len(record["scipy_not_finite_at"])
        print(f"{name:24s} SciPy differs from mpmath by at most {gap:.2e} relative"
              + (f", and is not finite at {lost} points" if lost else ""))
