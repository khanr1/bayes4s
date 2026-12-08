"""References for the continuous families of docs/design.md, D-187: densities, moments, quantiles.

Usage: python -I reference/build_continuous_family_fixtures.py <out dir>

Writes `continuous_families.json`, in two parts.

`densities` holds, for each of Stan's eighteen `*_lpdf` named below, a list of points. Each density
is written here as the list of terms its definition adds, in mpmath at 50 significant digits, and a
case holds:

- `value`, their sum;
- `scale`, the sum of their magnitudes: what the terms weigh before they cancel. A density computed
  as a sum of terms cannot be more exact than a few units of roundoff of that, and the suite's
  tolerance is stated in it;
- `gradient`, the partial derivative in every argument, the variate first, by mpmath's `diff` of the
  same sum: a central difference of a step 1e-30 of the argument, asserted to agree with one of a
  step ten thousand times smaller to 1e-24 of the partial and of what the density weighs, and
  taken at a smaller step where it does not. No derivative here is typed;
- `gradient_scale`, for every argument, the sum of the magnitudes of the partials of the terms:
  what that partial weighs before its terms cancel, as `scale` is for the value. The suite holds
  a partial to the partial itself, and uses this weight for the one partial it lists whose terms
  cancel to sixteen digits at its arguments as doubles.

The arguments are doubles, and each is converted to mpmath exactly.

`laws` holds, for each family, a few parameter vectors with what a generator is judged by:

- `mean` and `variance`, each computed twice and asserted to agree to 1e-25: from the closed form,
  and by quadrature of the density written above, which shares nothing with the closed form;
- `quantiles` at `probabilities` 0.05, 0.10, ..., 0.95: nineteen edges that cut the line into
  twenty cells of equal probability, for a chi-squared test of the draws. Each is the inverse of
  the distribution function — in closed form, or by root finding on mpmath's incomplete gamma, beta
  or error function — and each is then checked against the density itself: the quadrature of the
  density up to the edge is asserted to be the probability to 1e-25.

The von Mises law is on a circle. Its entry holds no mean or variance but `centre`, the location
reduced to [0, 2 pi), and `mean_cosine`, the mean of `cos(y - mu)`, by quadrature; its quantiles
are those of the interval of length 2 pi around the centre, by root finding on the quadrature.

SciPy is the second check of the densities. Where it has the family, its value at every point is
compared with mpmath's and the largest relative difference is written next to the cases; the suites
hold the library to mpmath only (CLAUDE.md: mpmath wins over SciPy).
"""

import functools
import json
import math
import pathlib
import sys

import mpmath as mp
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
    smallest of the others where it is zero. A step that is a fraction of the argument stays
    inside the support at 1e-300 as it does at 1."""
    x = abs(M(args[i]))
    if x == 0:
        others = [abs(M(a)) for a in args if M(a) != 0]
        x = min(others) if others else mp.mpf(1)
    return x * size


def digits(args, h):
    """The working precision of a difference of step `h`: 80 significant digits, as many more as
    the step is small or large — at 1e-300 the two values of a density differ from the 330th
    digit, and a partial of one half would be read as zero with fewer — and as many again as the
    largest argument has above 1."""
    finite = [abs(M(a)) for a in args if mp.isfinite(M(a))]
    above = max(0, int(mp.ceil(mp.log10(max(finite + [mp.mpf(1)])))))
    return 80 + int(mp.ceil(abs(mp.log10(h)))) + above


def partial(fn, args, i, size=STEP):
    def along(t):
        moved = [M(a) for a in args]
        moved[i] = t
        return fn(*moved)
    h = step(args, i, size)
    with mp.workdps(digits(args, h)):
        return mp.diff(along, M(args[i]), h=h)


def checked_partial(fn, args, i, weight):
    """`partial`, asserted to agree with the same difference at a step 1e4 times smaller: the
    truncation error falls by 1e8 between the two, so their agreement bounds it.

    They agree to 1e-24 of what the suite holds a partial to: the partial itself, and `weight`,
    what the density's terms weigh over the argument. A step of 1e-30 of the argument leaves
    1e-60 of the terms of the partial, which is nothing against the partial unless the partial
    is the remainder of terms far larger than itself. A Weibull's in its scale, one scale from
    the origin, is `-1/sigma + 1/sigma`: exactly zero, from two numbers of 1e100 at a scale of
    1e-100, and 1e-60 of those is 1e40. The step is then taken smaller, down to 1e-240, which
    is what a scale of 1e-300 asks for.
    """
    for size in ("1e-30", "1e-60", "1e-90", "1e-120", "1e-180", "1e-240"):
        g = partial(fn, args, i, mp.mpf(size))
        finer = partial(fn, args, i, mp.mpf(size) * mp.mpf("1e-4"))
        if not (mp.isfinite(g) and mp.isfinite(finer)):
            return g
        if abs(g - finer) <= mp.mpf("1e-24") * (abs(g) + weight):
            return g
    raise AssertionError((args, i, g, finer))


def partial_scales(terms, args):
    """For each argument, the sum of the magnitudes of the partials of the definition's terms:
    what the partial of the density weighs before its terms cancel."""
    count = len(terms(*[M(a) for a in args]))
    return [mp.fsum(abs(partial(lambda *moved, k=k: terms(*moved)[k], args, i))
                    for k in range(count))
            for i in range(len(args))]


# ---- the densities, each as the terms its definition adds ---------------------------------------

LOG2 = mp.log(2)
LOG_PI = mp.log(mp.pi)
LOG_2PI = mp.log(2 * mp.pi)
SQRT2 = mp.sqrt(2)


def uniform(y, a, b):
    return [-mp.log(b - a)]


def double_exponential(y, mu, sigma):
    return [-LOG2, -mp.log(sigma), -abs(y - mu) / sigma]


def skew_double_exponential(y, mu, sigma, tau):
    side = (1 - tau) * (mu - y) if y < mu else tau * (y - mu)
    return [LOG2, mp.log(tau), mp.log(1 - tau), -mp.log(sigma), -2 * side / sigma]


def gumbel(y, mu, beta):
    z = (y - mu) / beta
    return [-mp.log(beta), -z, -mp.exp(-z)]


ASYMPTOTIC_FROM = mp.mpf("1e10")


def log_erfcx_cancelling(v):
    """`log(erfc(v)) + v^2`, formed with as many more digits as `v^2` has."""
    with mp.extradps(2 * max(0, int(mp.ceil(mp.log10(max(v, mp.mpf(1)))))) + 10):
        return +(mp.log(mp.erfc(v)) + v * v)


def log_erfcx_asymptotic(v):
    """`log erfcx(v)` from DLMF 7.12.1, `erfcx(v) ~ sum_k (-1)^k (2k - 1)!! / (2 v^2)^k` over
    `v sqrt(pi)`, summed until a term is below the working precision: from 1e10 that is a few
    terms, and the series is not yet near its smallest."""
    with mp.extradps(10):
        ratio = 1 / (2 * v * v)
        total, term, k = mp.mpf(1), mp.mpf(1), 0
        while abs(term) > mp.eps * mp.mpf("1e-10"):
            k += 1
            term = -term * (2 * k - 1) * ratio
            total += term
            assert k < 40, v
        return +(mp.log(total) - mp.log(v) - mp.log(mp.pi) / 2)


def log_erfcx(v):
    """`log(exp(v^2) erfc(v))` for `v >= 0`. The two cancel to `-log(v sqrt(pi))` at a large
    `v`; mpmath's `erfc` takes no argument beyond about 1e154, and from 1e10 the asymptotic
    series is used, which the assertion below holds to the cancelling form where both exist."""
    return log_erfcx_asymptotic(v) if v >= ASYMPTOTIC_FROM else log_erfcx_cancelling(v)


for _v in (ASYMPTOTIC_FROM, mp.mpf("3e11"), mp.mpf("1e40")):
    assert abs(log_erfcx_asymptotic(_v) - log_erfcx_cancelling(_v)) <= mp.mpf("1e-45"), _v


def exp_mod_normal_inner(y, mu, sigma, lam):
    return (mu + lam * sigma * sigma - y) / (SQRT2 * sigma)


def exp_mod_normal_defined(y, mu, sigma, lam):
    """The definition's terms: `lambda (mu - y) + lambda^2 sigma^2 / 2` and `log erfc(v)`."""
    inner = exp_mod_normal_inner(y, mu, sigma, lam)
    if inner >= ASYMPTOTIC_FROM:
        return None
    return [mp.log(lam), -LOG2, lam * (2 * mu + lam * sigma * sigma - 2 * y) / 2,
            mp.log(mp.erfc(inner))]


def exp_mod_normal(y, mu, sigma, lam):
    """The same sum. Where `v >= 0` the definition's last two terms are each `v^2` and more, and
    they cancel: there they are taken as the Gaussian's `-z^2 / 2` and `log erfcx(v)`."""
    inner = exp_mod_normal_inner(y, mu, sigma, lam)
    if inner >= 0:
        z = (y - mu) / sigma
        return [mp.log(lam), -LOG2, -z * z / 2, log_erfcx(inner)]
    return exp_mod_normal_defined(y, mu, sigma, lam)


def skew_normal(y, xi, omega, alpha):
    z = (y - xi) / omega
    return [-LOG_2PI / 2, -mp.log(omega), -z * z / 2, mp.log(mp.erfc(-alpha * z / SQRT2))]


def inv_gamma(y, alpha, beta):
    return [alpha * mp.log(beta), -mp.loggamma(alpha), -(alpha + 1) * mp.log(y), -beta / y]


def chi_square(y, nu):
    return [-(nu / 2) * LOG2, -mp.loggamma(nu / 2), (nu / 2 - 1) * mp.log(y), -y / 2]


def inv_chi_square(y, nu):
    return [-(nu / 2) * LOG2, -mp.loggamma(nu / 2), -(nu / 2 + 1) * mp.log(y), -1 / (2 * y)]


def scaled_inv_chi_square(y, nu, s):
    return [(nu / 2) * mp.log(nu / 2), -mp.loggamma(nu / 2), nu * mp.log(s),
            -(nu / 2 + 1) * mp.log(y), -nu * s * s / (2 * y)]


def weibull(y, alpha, sigma):
    return [mp.log(alpha), -mp.log(sigma), (alpha - 1) * mp.log(y / sigma), -(y / sigma) ** alpha]


def frechet(y, alpha, sigma):
    return [mp.log(alpha), alpha * mp.log(sigma), -(alpha + 1) * mp.log(y), -(y / sigma) ** (-alpha)]


def rayleigh(y, sigma):
    return [mp.log(y), -2 * mp.log(sigma), -y * y / (2 * sigma * sigma)]


def loglogistic(y, alpha, beta):
    return [mp.log(beta), -mp.log(alpha), (beta - 1) * mp.log(y / alpha),
            -2 * mp.log(1 + (y / alpha) ** beta)]


def pareto(y, y_min, alpha):
    return [mp.log(alpha), alpha * mp.log(y_min), -(alpha + 1) * mp.log(y)]


def pareto_type_2(y, mu, lam, alpha):
    return [mp.log(alpha), -mp.log(lam), -(alpha + 1) * mp.log(1 + (y - mu) / lam)]


def beta_proportion(y, mu, kappa):
    a, b = mu * kappa, (1 - mu) * kappa
    return [(a - 1) * mp.log(y), (b - 1) * mp.log(1 - y),
            -(mp.loggamma(a) + mp.loggamma(b) - mp.loggamma(a + b))]


@functools.lru_cache(maxsize=4096)
def log_bessel_i0(kappa, precision):
    """log I_0(kappa) at the working precision, kept: a quadrature of the von Mises density asks
    for it at every node, and it does not depend on the node."""
    return mp.log(mp.besseli(0, kappa))


def von_mises_defined(y, mu, kappa):
    """The definition's terms: `kappa cos(y - mu) - log(2 pi) - log I0(kappa)`."""
    return [kappa * mp.cos(mu - y), -LOG_2PI, -log_bessel_i0(M(kappa), mp.mp.prec)]


def von_mises(y, mu, kappa):
    """The same sum, with `kappa` moved from the first term to the last: `kappa cos` and `log I0`
    are each `kappa`, and what is left of them is `-2 kappa sin^2((y - mu) / 2)` and
    `-(log I0(kappa) - kappa)`."""
    half = mp.sin((y - mu) / 2)
    return [-LOG_2PI, -(log_bessel_i0(M(kappa), mp.mp.prec) - kappa), -2 * kappa * half * half]


def lpdf(terms):
    return lambda *args: mp.fsum(terms(*args))


DENSITIES = {}


def density(name, terms, points, scipy_fn=None, other=None):
    """One density: its cases, SciPy's largest relative difference from them where SciPy returns
    a number, and the points where it returns none — an overflow inside it, where the value is
    finite.

    `other` is the same density written as other terms, or `None` at a point where it cannot be
    evaluated. The two sums are asserted equal, and `scale` and `gradient_scale` are the smaller
    of the two: a density is held to the way of writing it that cancels least at each point.
    """
    cases, differences, lost = [], [], []
    total = lpdf(terms)
    for args in points:
        args = list(args)
        parts = terms(*[M(a) for a in args])
        value = mp.fsum(parts)
        scale = mp.fsum(abs(t) for t in parts)
        scales = partial_scales(terms, args)
        again = other(*[M(a) for a in args]) if other is not None else None
        if again is not None:
            weight = mp.fsum(abs(t) for t in again)
            assert abs(mp.fsum(again) - value) <= mp.mpf("1e-40") * weight, (name, args)
            scale = min(scale, weight)
            scales = [min(a, b) for a, b in zip(scales, partial_scales(other, args))]
        gradient = [
            f(checked_partial(total, args, i, scale / max(mp.mpf(1), abs(M(args[i])))))
            for i in range(len(args))
        ]
        cases.append({
            "args": args,
            "value": f(value),
            "scale": f(scale),
            "gradient": gradient,
            "gradient_scale": [f(w) for w in scales],
        })
        if scipy_fn is not None:
            theirs, ours = float(scipy_fn(*args)), f(value)
            if ours != 0.0 and math.isfinite(ours) and math.isfinite(theirs):
                differences.append(abs(theirs - ours) / abs(ours))
            elif math.isfinite(ours) != math.isfinite(theirs):
                lost.append({"args": args, "scipy": repr(theirs)})
    print(f"  {name}_lpdf: {len(cases)} points", file=sys.stderr, flush=True)
    record = {"cases": cases}
    if scipy_fn is not None:
        record["scipy_max_relative_difference"] = max(differences) if differences else None
        record["scipy_not_finite_at"] = lost
    DENSITIES[name] = record


density("uniform", uniform, [
    (0.0, -1e120, 1e120), (5e-121, 2e-121, 1e-120),
    # A width that is beyond the largest double, between two bounds that are not.
    (0.0, -1.5e308, 1.5e308),
    (1.5, 0.5, 3.0), (0.7, 0.1, 0.9), (-2.0, -5.0, 12.0),
    (0.3, 0.0, 1.0), (2.5, -1.0, 4.0), (5e-301, 2e-301, 1e-300), (0.0, -1e300, 1e300),
    (1e10 + 0.5, 1e10, 1e10 + 1.0), (-7.25, -7.5, -7.0),
], scipy_fn=lambda y, a, b: stats.uniform.logpdf(y, a, b - a))

density("double_exponential", double_exponential, [
    (3e-100, 1e-100, 1e-100), (1e120, 0.0, 1e120),
    (1.3, 0.2, 0.7), (0.4, 1.1, 3.0), (-6.0, -5.5, 0.1),
    (1.0, 0.0, 1.0), (-2.5, 0.5, 2.0), (0.5000000001, 0.5, 1e-8), (1e300, 0.0, 1e300),
    (-700.0, 3.0, 0.01), (3e-300, 1e-300, 1e-300), (2.5, 3.0, 0.25),
], scipy_fn=lambda y, mu, s: stats.laplace.logpdf(y, mu, s))

density("skew_double_exponential", skew_double_exponential, [
    (3e-100, 1e-100, 1e-100, 0.75),
    (1.2, 0.3, 0.8, 0.35), (-0.6, 0.4, 1.5, 0.7), (4.0, 3.5, 0.2, 0.55),
    (1.0, 0.0, 1.0, 0.5), (-1.0, 0.0, 1.0, 0.5), (2.0, 0.5, 2.0, 0.1), (-3.0, 0.5, 2.0, 0.9),
    (1e5, 0.0, 1.0, 1e-6), (-40.0, 0.0, 0.01, 0.999), (0.25, 3.0, 1e-3, 0.3),
    (3e-300, 1e-300, 1e-300, 0.75),
], scipy_fn=lambda y, mu, s, tau: stats.laplace_asymmetric.logpdf(
    y, math.sqrt(tau / (1 - tau)), mu, s / (2 * math.sqrt(tau * (1 - tau)))))

density("gumbel", gumbel, [
    (1e120, 0.0, 1e118),
    (0.6, 0.2, 1.3), (-1.0, 0.5, 2.5), (5.0, 4.0, 0.5),
    (0.0, 0.0, 1.0), (3.0, 1.0, 2.0), (-5.0, 0.0, 1.0), (-700.0, 0.0, 1.0), (800.0, 0.0, 1.0),
    (1e-8, 0.0, 1e-8), (-2.5, 4.0, 0.9), (1e300, 0.0, 1e298),
], scipy_fn=lambda y, mu, b: stats.gumbel_r.logpdf(y, mu, b))

density("exp_mod_normal", exp_mod_normal, [
    (1.5, 0.5, 0.8, 1.2), (-0.7, 0.3, 1.1, 0.6), (3.0, 1.0, 0.5, 2.0), (0.2, 0.9, 0.4, 5.0),
    (1.0, 0.0, 1.0, 1.0), (-2.0, 0.0, 1.0, 1.0), (5.0, 0.0, 1.0, 0.5), (0.3, -1.0, 2.0, 3.0),
    # The left tail, where the density is a Gaussian tail and erfc of the definition is below the
    # smallest double: -40 is 41 scales below the point where the two parts meet.
    (-40.0, 0.0, 1.0, 1.0), (0.0, 40.0, 1.0, 1.0),
    # The right tail, which is the exponential's.
    (30.0, 0.0, 1.0, 1.0), (600.0, 0.0, 1.0, 2.0),
    # An exponential a million and a hundred million times shorter than the Gaussian is wide: the
    # density is the Gaussian's, and `lambda^2 sigma^2 / 2` of the definition is 2e12 and 5e15.
    (0.3, 0.0, 2.0, 1e6), (1.0, 0.0, 1.0, 1e8),
    # `lambda sigma` beyond the largest double: the Gaussian, one scale above its mean.
    (1e200, 0.0, 1e200, 1e200),
    # A scale that is narrow, or wide, against the exponential's.
    (0.5, 0.0, 0.01, 100.0), (1.0, 0.0, 1.0, 100.0), (1.0, 0.0, 100.0, 0.01),
    (2.0, 1.0, 1e-3, 0.5),
], scipy_fn=lambda y, mu, s, lam: stats.exponnorm.logpdf(y, 1 / (s * lam), mu, s),
    other=exp_mod_normal_defined)

density("skew_normal", skew_normal, [
    (0.8, 0.3, 1.2, 1.5), (-0.4, 0.2, 0.9, -0.7), (2.0, 1.0, 0.6, 3.0),
    (0.5, 0.0, 1.0, 2.0), (-0.5, 0.0, 1.0, 2.0), (1.0, 0.5, 2.0, -3.0), (3.0, 0.0, 1.0, 0.0),
    # Deep in the thin side: alpha z is -60, then -200, where erfc of the definition has underflowed.
    (-6.0, 0.0, 1.0, 10.0), (10.0, 0.0, 1.0, -20.0),
    (1e-3, 0.0, 1e-3, 5.0), (25.0, 0.0, 1.0, 4.0), (-1.5, 2.0, 0.25, 0.5), (0.7, 0.0, 1.0, 1e-8),
], scipy_fn=lambda y, xi, omega, a: stats.skewnorm.logpdf(y, a, xi, omega))

density("inv_gamma", inv_gamma, [
    (1e-100, 2.0, 1e-100), (1e120, 2.0, 3.0),
    (0.8, 4.5, 2.0), (3.0, 1.5, 6.0),
    (1.0, 2.0, 3.0), (0.5, 0.5, 0.5), (10.0, 3.0, 1.0), (1e-5, 2.0, 3.0), (1e300, 2.0, 3.0),
    (2.0, 50.0, 100.0), (1e-300, 2.0, 1e-300), (0.37, 1e-3, 4.0), (3.5, 7.0, 1e-8),
], scipy_fn=lambda y, a, b: stats.invgamma.logpdf(y, a, scale=b))

density("chi_square", chi_square, [
    (1e-120, 2.0), (1e-100, 3.5),
    (0.7, 0.5), (6.0, 8.0), (12.0, 15.5),
    (1.0, 1.0), (2.5, 3.0), (0.01, 0.5), (100.0, 50.0), (1e-300, 2.0), (700.0, 4.0),
    (30.0, 30.0), (1e-10, 1e-3), (1e5, 7.5),
], scipy_fn=lambda y, nu: stats.chi2.logpdf(y, nu))

density("inv_chi_square", inv_chi_square, [
    (1e120, 2.0),
    (0.2, 6.5),
    (1.0, 1.0), (0.3, 3.0), (0.01, 50.0), (1e-5, 4.0), (1e300, 2.0), (0.05, 20.0),
    (4.0, 0.5), (1e-3, 1e-3),
], scipy_fn=lambda y, nu: stats.invgamma.logpdf(y, nu / 2, scale=0.5))

density("scaled_inv_chi_square", scaled_inv_chi_square, [
    (1e-80, 2.0, 1e-40),
    # `sigma^2` is beyond the largest double and `sigma^2 / y` is 1e10.
    (1e300, 4.0, 1e155),
    (0.9, 4.0, 1.1),
    (1.0, 1.0, 1.0), (0.5, 3.0, 0.7), (2.0, 10.0, 1.5), (1e10, 4.0, 1e5), (1e-200, 2.0, 1e-100),
    (0.4, 30.0, 0.6), (5.0, 0.5, 20.0), (1e-6, 3.0, 1.0),
], scipy_fn=lambda y, nu, s: stats.invgamma.logpdf(y, nu / 2, scale=nu * s * s / 2))

density("weibull", weibull, [
    # A quotient `y / sigma` beyond the largest double, and one below the smallest normal one,
    # where the logarithm of the quotient is the difference of two logarithms or nothing.
    (1e200, 0.001, 1e-200), (1e-160, 0.5, 1e155),
    (1e-100, 1.0, 1e-100), (1e120, 0.01, 1e110), (1e-100, 2.0, 1e-100),
    (1.7, 1.5, 2.5), (0.3, 0.8, 0.6), (4.0, 3.0, 5.0),
    (1.0, 1.0, 1.0), (0.5, 2.0, 1.0), (3.0, 0.5, 2.0), (1e-10, 0.3, 1.0), (50.0, 3.0, 10.0),
    (1e-300, 1.0, 1e-300), (2.0, 30.0, 1.0), (1e300, 0.01, 1e290), (0.9, 30.0, 1.0),
    (1e-250, 2.0, 1e-250),
], scipy_fn=lambda y, a, s: stats.weibull_min.logpdf(y, a, scale=s))

density("frechet", frechet, [
    # `y / sigma` is 1e-400.
    (1e-200, 0.001, 1e200),
    (1e-100, 1.0, 1e-100), (1e100, 2.0, 1e100),
    (1.6, 2.5, 1.2),
    (1.0, 1.0, 1.0), (0.5, 2.0, 1.0), (3.0, 0.5, 2.0), (0.1, 3.0, 1.0), (1e10, 0.3, 1.0),
    (0.5, 30.0, 1.0), (1e-300, 1.0, 1e-300), (1.1, 30.0, 1.0), (1e250, 2.0, 1e250),
], scipy_fn=lambda y, a, s: stats.invweibull.logpdf(y, a, scale=s))

density("rayleigh", rayleigh, [
    # `y / sigma` is 1e-400: its square is nothing and its logarithm is -921.
    (1e-200, 1e200),
    (1e-120, 1e-120),
    (0.6, 1.7), (5.0, 3.0),
    (1.0, 1.0), (0.1, 2.0), (30.0, 2.0), (1e-300, 1e-300), (1e150, 1e150), (1e-8, 1.0),
    (2.5, 0.75),
], scipy_fn=lambda y, s: stats.rayleigh.logpdf(y, scale=s))

density("loglogistic", loglogistic, [
    # `y / alpha` is 1e-400, and 1e400.
    (1e-200, 1e200, 0.001), (1e200, 1e-200, 0.002),
    (1e100, 1e100, 5.0), (1e-100, 2e-100, 3.0),
    (1.4, 1.6, 2.4), (0.8, 2.5, 5.0),
    (1.0, 1.0, 1.0), (0.5, 2.0, 3.0), (3.0, 0.5, 0.7), (1e-10, 1.0, 2.0), (1e10, 1.0, 2.0),
    (2.0, 1.0, 50.0), (0.5, 1.0, 50.0),
    # (y / alpha)^beta is 1e1000 here, and 1e-1000: beyond a double on either side.
    (1e10, 1.0, 100.0), (1e-10, 1.0, 100.0), (1e300, 1e300, 5.0), (1e-300, 2e-300, 3.0),
], scipy_fn=lambda y, a, b: stats.fisk.logpdf(y, b, scale=a))

density("pareto", pareto, [
    # `y / y_min` is 1e400.
    (1e200, 1e-200, 0.001),
    (1e120, 1.0, 0.5), (2e-100, 1e-100, 3.0),
    (2.0, 0.5, 3.0), (3.5, 3.0, 1.5), (0.4, 0.1, 0.8), (12.0, 4.0, 6.0),
    (1.5, 1.0, 2.0), (1e300, 1.0, 0.5), (2e-300, 1e-300, 3.0), (10.0, 0.1, 50.0),
    (1.0000001, 1.0, 1e6), (7.5, 2.5, 1e-3),
], scipy_fn=lambda y, y_min, a: stats.pareto.logpdf(y, a, scale=y_min))

density("pareto_type_2", pareto_type_2, [
    (1e120, 0.0, 1e-120, 0.25),
    (1.5, 0.1, 0.5, 3.0), (3.0, 1.0, 2.0, 0.8), (0.9, 0.2, 4.0, 5.0), (6.0, 0.5, 1.5, 1.2),
    (1.0, 0.0, 1.0, 1.0), (2.5, 0.5, 2.0, 3.0), (1e10, 0.0, 1.0, 0.5), (1e-10, 0.0, 1.0, 2.0),
    (-2.99999999, -3.0, 1e-3, 4.0), (5.0, -5.0, 1e5, 1e5), (1e300, 0.0, 1e-300, 0.25),
    (0.7, 0.2, 0.01, 40.0),
], scipy_fn=lambda y, mu, lam, a: stats.lomax.logpdf(y, a, mu, lam))

density("beta_proportion", beta_proportion, [
    (1e-100, 0.5, 0.5),
    (0.4, 0.5, 0.5), (0.85, 0.15, 4.5), (0.6, 0.7, 12.0),
    (0.5, 0.5, 2.0), (0.2, 0.3, 10.0), (0.999, 0.9, 5.0), (1e-6, 0.1, 1.0), (0.5, 0.5, 2000.0),
    (0.01, 0.01, 500.0), (0.999999999, 0.7, 4.0), (1e-300, 0.5, 0.5), (0.35, 1e-6, 1e3),
], scipy_fn=lambda y, mu, k: stats.beta.logpdf(y, mu * k, (1 - mu) * k))

density("von_mises", von_mises, [
    (0.9, 0.2, 1.5), (2.5, 3.0, 8.0),
    (0.0, 0.0, 1.0), (1.0, 0.5, 2.0), (-2.0, 1.0, 0.5), (3.0, 0.0, 50.0), (0.01, 0.0, 500.0),
    # The density has the period 2 pi: 10 is 0.575 from 3 + 2 pi, and -100 is far from anything.
    (10.0, 3.0, 5.0), (-100.0, 2.0, 3.0),
    (1.0, 0.0, 1e-10), (0.5, 0.5, 1e4), (2.0, -1.0, 1e-3), (0.3, 0.1, 30.0),
    # Either side of 30, and far above it: a concentration of 1e8 keeps an angle within 1e-4.
    (0.3, 0.1, 29.5), (-1.0, -1.2, 31.0), (0.50004, 0.5, 1e8), (1.0, 1.0, 1e12),
], scipy_fn=lambda y, mu, k: stats.vonmises.logpdf(y, k, mu), other=von_mises_defined)


# ---- the laws: moments and quantiles ------------------------------------------------------------

PROBABILITIES = [mp.mpf(k) / 20 for k in range(1, 20)]
TIGHT = mp.mpf("1e-25")


def agree(a, b, what):
    assert abs(a - b) <= TIGHT * max(abs(a), abs(b), mp.mpf(1)), (what, a, b)


def pieces(g, points):
    """The quadrature of `g` over each of consecutive intervals, at 60 digits and a higher degree than the
    default: a density with a power-law tail needs both.

    A finite end of the whole range may be an end where the density is infinite — a chi-squared of
    half a degree of freedom grows as x^-3/4 at 0 — and no quadrature in x gets closer to it than
    its precision allows, which leaves 1e-15 of the integral out. The interval next to such an end
    is integrated in t, with x at t^32 from the end: the integrand is then flat there.
    """
    def piece(a, b, first, last):
        if first and mp.isfinite(a):
            return mp.quad(lambda t: g(a + (b - a) * t ** 32) * (b - a) * 32 * t ** 31, [0, 1],
                           maxdegree=10)
        if last and mp.isfinite(b):
            return mp.quad(lambda t: g(b - (b - a) * t ** 32) * (b - a) * 32 * t ** 31, [0, 1],
                           maxdegree=10)
        return mp.quad(g, [a, b], maxdegree=10)
    with mp.workdps(60):
        cells = list(zip(points, points[1:]))
        return [piece(a, b, k == 0, k == len(cells) - 1) for k, (a, b) in enumerate(cells)]


def integral(g, points):
    return mp.fsum(pieces(g, points))


def integral_plain(g, points):
    """The quadrature of a bounded `g` over consecutive intervals, in its own variable."""
    with mp.workdps(60):
        return mp.fsum(mp.quad(g, [a, b], maxdegree=10) for a, b in zip(points, points[1:]))


def root(g, low, high):
    """The zero of an increasing `g` between `low` and `high`, to 50 digits: the interval is
    halved until it is a hundredth of its ends, and the Illinois method finishes."""
    with mp.workdps(60):
        a, b = M(low), M(high)
        assert g(a) < 0 < g(b), (low, high, g(a), g(b))
        while b - a > max(abs(a), abs(b)) / 100:
            m = (a + b) / 2
            if g(m) < 0:
                a = m
            else:
                b = m
        return mp.findroot(g, (a, b), solver="illinois", tol=mp.mpf("1e-52"), maxsteps=200)


def guarded(log_density):
    """The density of a log density, and 0 where it is below e^-100000: a quadrature over the whole
    line reaches points where a Gumbel's log density is minus the exponential of 1e300, a number
    mpmath can hold and cannot exponentiate."""
    def pdf(x):
        value = log_density(x)
        return mp.exp(value) if value > -100000 else mp.mpf(0)
    return pdf


LAWS = {}


def law(name, terms, params, lower, upper, mean, variance, quantile=None, cdf=None, bracket=None):
    """One parameter vector of a family, with its moments and its nineteen quantiles.

    `quantile(p)` is the inverse distribution function in closed form; where there is none, `cdf`
    is the distribution function and `bracket` an interval that holds every quantile. Either way
    the density's own quadrature up to each quantile is asserted to be its probability.
    """
    params = [M(p) for p in params]
    pdf = guarded(lambda x: mp.fsum(terms(x, *params)))
    if quantile is not None:
        edges = [quantile(p) for p in PROBABILITIES]
    else:
        edges = [root(lambda x: cdf(x) - p, *bracket) for p in PROBABILITIES]
    cuts = [M(lower)] + edges + [M(upper)]
    cells = pieces(pdf, cuts)
    for k, p in enumerate(PROBABILITIES):
        agree(mp.fsum(cells[:k + 1]), p, (name, params, "the probability below quantile", k))
    agree(mp.fsum(cells), mp.mpf(1), (name, params, "the total probability"))
    m = integral(lambda x: x * pdf(x), cuts)
    v = integral(lambda x: (x - m) ** 2 * pdf(x), cuts)
    agree(m, mean, (name, params, "the mean"))
    agree(v, variance, (name, params, "the variance"))
    print(f"  {name}({', '.join(str(f(p)) for p in params)})", file=sys.stderr, flush=True)
    LAWS.setdefault(name, []).append({
        "params": [f(p) for p in params],
        "mean": f(mean),
        "variance": f(variance),
        "probabilities": [f(p) for p in PROBABILITIES],
        "quantiles": [f(q) for q in edges],
    })


INF = mp.inf

for a, b in [(-1.0, 4.0), (0.0, 1e-3)]:
    a, b = M(a), M(b)
    law("uniform", uniform, [a, b], a, b, (a + b) / 2, (b - a) ** 2 / 12,
        quantile=lambda p: a + (b - a) * p)

for mu, sigma in [(0.5, 2.0), (-3.0, 0.25)]:
    mu, sigma = M(mu), M(sigma)
    law("double_exponential", double_exponential, [mu, sigma], -INF, INF, mu, 2 * sigma ** 2,
        quantile=lambda p: mu + sigma * mp.log(2 * p) if p < mp.mpf(1) / 2
        else mu - sigma * mp.log(2 * (1 - p)))

for mu, sigma, tau in [(0.5, 2.0, 0.1), (-1.0, 1.0, 0.5), (0.0, 1.0, 0.9)]:
    mu, sigma, tau = M(mu), M(sigma), M(tau)
    # Below the location lies a share tau of the mass, falling at the rate 2 (1 - tau) / sigma;
    # above it, the rest, at the rate 2 tau / sigma.
    law("skew_double_exponential", skew_double_exponential, [mu, sigma, tau], -INF, INF,
        mu + sigma * (1 - 2 * tau) / (2 * tau * (1 - tau)),
        sigma ** 2 * (1 - 2 * tau + 2 * tau ** 2) / (4 * tau ** 2 * (1 - tau) ** 2),
        quantile=lambda p: mu + sigma * mp.log(p / tau) / (2 * (1 - tau)) if p < tau
        else mu - sigma * mp.log((1 - p) / (1 - tau)) / (2 * tau))

for mu, beta in [(1.0, 2.0), (-0.5, 0.3)]:
    mu, beta = M(mu), M(beta)
    law("gumbel", gumbel, [mu, beta], -INF, INF, mu + mp.euler * beta, (mp.pi * beta) ** 2 / 6,
        quantile=lambda p: mu - beta * mp.log(-mp.log(p)))

for mu, sigma, lam in [(0.0, 1.0, 1.0), (2.0, 0.5, 4.0), (-1.0, 0.2, 0.5)]:
    mu, sigma, lam = M(mu), M(sigma), M(lam)

    def emg_cdf(x, mu=mu, sigma=sigma, lam=lam):
        # The normal's distribution function less the exponential's share of it.
        u = lam * (x - mu)
        v = lam * sigma
        return mp.ncdf((x - mu) / sigma) - mp.exp(-u + v * v / 2 + mp.log(mp.ncdf((x - mu) / sigma - v)))

    law("exp_mod_normal", exp_mod_normal, [mu, sigma, lam], -INF, INF, mu + 1 / lam,
        sigma ** 2 + 1 / lam ** 2, cdf=emg_cdf,
        bracket=(mu - 40 * sigma, mu + 40 * sigma + 200 / lam))

for xi, omega, alpha in [(0.0, 1.0, 2.0), (0.5, 2.0, -3.0), (-1.0, 0.5, 0.0), (0.0, 1.0, 25.0)]:
    xi, omega, alpha = M(xi), M(omega), M(alpha)
    delta = alpha / mp.sqrt(1 + alpha ** 2)

    def sn_cdf(x, xi=xi, omega=omega, alpha=alpha):
        # Azzalini's form of it, with Owen's T as its defining integral.
        z = (x - xi) / omega
        owen = mp.quad(lambda t: mp.exp(-z * z * (1 + t * t) / 2) / (1 + t * t), [0, alpha]) / (2 * mp.pi)
        return mp.ncdf(z) - 2 * owen

    law("skew_normal", skew_normal, [xi, omega, alpha], -INF, INF,
        xi + omega * delta * mp.sqrt(2 / mp.pi), omega ** 2 * (1 - 2 * delta ** 2 / mp.pi),
        cdf=sn_cdf, bracket=(xi - 40 * omega, xi + 40 * omega))

for alpha, beta in [(10.0, 3.0), (5.5, 0.5)]:
    alpha, beta = M(alpha), M(beta)
    law("inv_gamma", inv_gamma, [alpha, beta], 0, INF, beta / (alpha - 1),
        beta ** 2 / ((alpha - 1) ** 2 * (alpha - 2)),
        cdf=lambda x: mp.gammainc(alpha, beta / x, mp.inf, regularized=True),
        bracket=(mp.mpf("1e-6"), mp.mpf("1e6")))

for (nu,) in [(3.0,), (0.5,), (50.0,)]:
    nu = M(nu)
    law("chi_square", chi_square, [nu], 0, INF, nu, 2 * nu,
        cdf=lambda x: mp.gammainc(nu / 2, 0, x / 2, regularized=True),
        bracket=(mp.mpf("1e-40"), mp.mpf("1e4")))

for (nu,) in [(12.0,), (9.5,)]:
    nu = M(nu)
    law("inv_chi_square", inv_chi_square, [nu], 0, INF, 1 / (nu - 2),
        2 / ((nu - 2) ** 2 * (nu - 4)),
        cdf=lambda x: mp.gammainc(nu / 2, 1 / (2 * x), mp.inf, regularized=True),
        bracket=(mp.mpf("1e-6"), mp.mpf("1e6")))

for nu, s in [(12.0, 0.7), (6.5, 3.0)]:
    nu, s = M(nu), M(s)
    law("scaled_inv_chi_square", scaled_inv_chi_square, [nu, s], 0, INF, nu * s ** 2 / (nu - 2),
        2 * nu ** 2 * s ** 4 / ((nu - 2) ** 2 * (nu - 4)),
        cdf=lambda x: mp.gammainc(nu / 2, nu * s * s / (2 * x), mp.inf, regularized=True),
        bracket=(mp.mpf("1e-6"), mp.mpf("1e6")))

for alpha, sigma in [(2.0, 1.0), (0.7, 3.0), (12.0, 0.5)]:
    alpha, sigma = M(alpha), M(sigma)
    law("weibull", weibull, [alpha, sigma], 0, INF, sigma * mp.gamma(1 + 1 / alpha),
        sigma ** 2 * (mp.gamma(1 + 2 / alpha) - mp.gamma(1 + 1 / alpha) ** 2),
        quantile=lambda p: sigma * (-mp.log(1 - p)) ** (1 / alpha))

for alpha, sigma in [(10.0, 1.0), (6.0, 2.0)]:
    alpha, sigma = M(alpha), M(sigma)
    law("frechet", frechet, [alpha, sigma], 0, INF, sigma * mp.gamma(1 - 1 / alpha),
        sigma ** 2 * (mp.gamma(1 - 2 / alpha) - mp.gamma(1 - 1 / alpha) ** 2),
        quantile=lambda p: sigma * (-mp.log(p)) ** (-1 / alpha))

for (sigma,) in [(2.0,), (0.05,)]:
    sigma = M(sigma)
    law("rayleigh", rayleigh, [sigma], 0, INF, sigma * mp.sqrt(mp.pi / 2),
        (4 - mp.pi) * sigma ** 2 / 2, quantile=lambda p: sigma * mp.sqrt(-2 * mp.log(1 - p)))

for alpha, beta in [(1.0, 10.0), (2.0, 6.0)]:
    alpha, beta = M(alpha), M(beta)
    b = mp.pi / beta
    law("loglogistic", loglogistic, [alpha, beta], 0, INF, alpha * b / mp.sin(b),
        alpha ** 2 * (2 * b / mp.sin(2 * b) - (b / mp.sin(b)) ** 2),
        quantile=lambda p: alpha * (p / (1 - p)) ** (1 / beta))

for y_min, alpha in [(1.0, 10.0), (0.5, 6.0)]:
    y_min, alpha = M(y_min), M(alpha)
    law("pareto", pareto, [y_min, alpha], y_min, INF, alpha * y_min / (alpha - 1),
        y_min ** 2 * alpha / ((alpha - 1) ** 2 * (alpha - 2)),
        quantile=lambda p: y_min * (1 - p) ** (-1 / alpha))

for mu, lam, alpha in [(0.5, 2.0, 10.0), (0.0, 1.0, 6.0)]:
    mu, lam, alpha = M(mu), M(lam), M(alpha)
    law("pareto_type_2", pareto_type_2, [mu, lam, alpha], mu, INF, mu + lam / (alpha - 1),
        lam ** 2 * alpha / ((alpha - 1) ** 2 * (alpha - 2)),
        quantile=lambda p: mu + lam * ((1 - p) ** (-1 / alpha) - 1))

# A second shape below 1 is the awkward side of the beta generator. It is not taken smaller than
# a half: at shapes of 0.45 and 0.05 the five upper quantiles are within 1e-16 of 1, the last two
# are 1 as doubles, and twenty cells cannot be told apart.
for mu, kappa in [(0.3, 10.0), (0.9, 5.0), (0.5, 400.0)]:
    mu, kappa = M(mu), M(kappa)
    law("beta_proportion", beta_proportion, [mu, kappa], 0, 1, mu, mu * (1 - mu) / (1 + kappa),
        cdf=lambda x: mp.betainc(mu * kappa, (1 - mu) * kappa, 0, x, regularized=True),
        bracket=(mp.mpf("1e-60"), 1 - mp.mpf("1e-40")))

# The von Mises law, on the interval of length 2 pi around its centre.
VON_MISES = []
# A concentration of 0.3 is appended: its mean cosine, 0.148, is sixty standard errors from the
# uniform law's at a hundred thousand draws, where 0.01's is two.
for mu, kappa in [(0.0, 1.0), (2.5, 0.01), (-1.0, 50.0), (1.0, 0.0), (7.0, 4.0), (0.5, 400.0),
                  (-2.0, 0.3)]:
    mu, kappa = M(mu), M(kappa)
    centre = mu - 2 * mp.pi * mp.floor(mu / (2 * mp.pi))
    pdf = guarded(lambda x: mp.fsum(von_mises(x, mu, kappa)))
    # Where the density is concentrated the quadrature is told so: a tenth of the interval at a
    # time near the centre, at ten standard deviations of the Gaussian it is close to.
    width = mp.pi if kappa < 4 else min(mp.pi, 10 / mp.sqrt(kappa))
    marks = [centre - mp.pi] + [centre + width * mp.mpf(k) / 10 for k in range(-10, 11)] \
        + [centre + mp.pi]
    marks = sorted(set(marks))

    # The distribution function has no closed form. It is the quadrature of the density, taken
    # once over each interval between the marks; a quantile is then Newton's iteration from the
    # mark below it, whose derivative is the density itself.
    def plain(g, a, b):
        with mp.workdps(60):
            return mp.quad(g, [a, b], maxdegree=10)

    below = [mp.mpf(0)]
    for a, b in zip(marks, marks[1:]):
        below.append(below[-1] + plain(pdf, a, b))

    def vm_quantile(p, marks=marks, below=below, pdf=pdf):
        with mp.workdps(60):
            k = max(i for i, c in enumerate(below[:-1]) if c <= p)
            a, b = marks[k], marks[k + 1]
            x = a + (b - a) * (p - below[k]) / (below[k + 1] - below[k])
            for _ in range(80):
                move = (below[k] + plain(pdf, a, x) - p) / pdf(x)
                x -= move
                if abs(move) <= mp.mpf("1e-55"):
                    return x
            raise AssertionError(("von_mises", "Newton did not converge", p))

    edges = [vm_quantile(p) for p in PROBABILITIES]
    # Independently of the marks: the density between consecutive quantiles holds a twentieth.
    cuts = [centre - mp.pi] + edges + [centre + mp.pi]
    assert all(a < b for a, b in zip(cuts, cuts[1:])), ("von_mises", mu, kappa, "order")
    for k, (a, b) in enumerate(zip(cuts, cuts[1:])):
        inner = sorted(m for m in marks if a < m < b)
        agree(integral_plain(pdf, [a] + inner + [b]), mp.mpf(1) / 20,
              ("von_mises", mu, kappa, "the probability of cell", k))
    print(f"  von_mises({f(mu)}, {f(kappa)})", file=sys.stderr, flush=True)
    agree(integral_plain(pdf, marks), mp.mpf(1), ("von_mises", mu, kappa, "the total probability"))
    cosine = integral_plain(lambda x: mp.cos(x - mu) * pdf(x), marks)
    closed = mp.besseli(1, kappa) / mp.besseli(0, kappa)
    agree(cosine, closed, ("von_mises", mu, kappa, "I1/I0"))
    agree(integral_plain(lambda x: mp.sin(x - mu) * pdf(x), marks), mp.mpf(0), ("von_mises", "sine"))
    VON_MISES.append({
        "params": [f(mu), f(kappa)],
        "centre": f(centre),
        # The closed form, which the quadrature has just confirmed: at no concentration it is 0,
        # and the quadrature's is 5e-52.
        "mean_cosine": f(closed),
        "probabilities": [f(p) for p in PROBABILITIES],
        "quantiles": [f(q) for q in edges],
    })

(OUT / "continuous_families.json").write_text(json.dumps({
    "provenance": f"mpmath {mp.__version__} at 50 significant digits, rounded to double; each "
                  f"density the sum of its definition's terms; derivatives by mpmath.diff; "
                  f"moments and quantiles checked against the quadrature of the density; "
                  f"SciPy {scipy.__version__} compared, not trusted",
    "densities": DENSITIES,
    "laws": LAWS,
    "von_mises": VON_MISES,
}, indent=1) + "\n")

for name, record in DENSITIES.items():
    gap = record.get("scipy_max_relative_difference")
    if gap is not None:
        lost = len(record["scipy_not_finite_at"])
        print(f"{name:24s} SciPy differs from mpmath by at most {gap:.2e} relative"
              + (f", and is not finite at {lost} points" if lost else ""))
