"""References for the scalar functions of docs/design.md, D-181: values and partial derivatives.

Usage: python -I reference/build_scalar_function_fixtures.py <out dir>

Writes `scalar_functions.json`. Every value is computed by mpmath at 50 significant digits from
the function's mathematical definition, and every partial derivative by mpmath's `diff`, which
differentiates that definition numerically at the same precision. So no derivative here is typed
twice: the library's derivatives are written by hand, these are not (D-180 says why that matters).
The arguments are doubles, and each is converted to mpmath exactly.

Next to each gradient, `gradient_conditioning` holds, for each partial `g_i`, the sum
`sum_j |x_j dg_i/dx_j|` from mpmath's second derivatives: what one rounding of each argument does
to that partial. It scales the tolerance on a partial as the gradient scales the one on a value.

SciPy is the second check. Where it has the function, its value at every point is compared with
mpmath's and the largest relative difference is written next to the cases; the suites hold the
library to mpmath only (CLAUDE.md: mpmath wins over SciPy).

Three functions are not written from a closed form, because mpmath has none:

- Owen's T is its defining integral, by mpmath's quadrature, split where the integrand bends;
- the log-scale normal quantile solves log Phi(x) = lp by root finding on mpmath's own Phi;
- the inverse of erfc solves erfc(w) = z the same way: erfinv(1 - z) would lose z below 1e-50,
  even at 50 digits.

The Bessel functions of D-184 are mpmath's own for `J` and `Y`. `I` is its ascending series and
`K` the recurrence in the order from mpmath's `K_0` and `K_1`, each asserted to agree with mpmath's
function at a few points: mpmath's own are too slow, or fail, at the largest orders.

The hypergeometric functions of D-185 are mpmath's `hyper`, asserted to agree with the series
summed term by term and, for 2F1 below 0, with Pfaff's transformation of it. A polynomial is given
its degree `n` as an argument that is not differentiated, the upper parameter being `-n`.

The functions on vectors are written as scalars a suite can differentiate: `log_softmax` and
`softmax` as the weighted sum of their components with the weights 1, 2, 3, ... ; `distance` and
`squared_distance` take their two vectors one after the other.
"""

import json
import math
import pathlib
import sys

import mpmath as mp
import numpy as np
import scipy
from scipy import special as sp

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


def step(x, size=STEP):
    """The step of a central difference at `x`: `size` times it below 1, `size` above.

    mpmath's default step is absolute, and at 1e-300 it would step across zero; a step relative to
    a large argument would be wider than the period of sin at 1e22. mpmath's `diff` evaluates at
    twice the working precision plus 20 bits, which resolves `x + h` once the working precision
    holds the digits of `x` above 1 (`digits`).

    A central difference is off by h² times the third derivative over 6, so near a singularity the
    step must be small against the distance to it. Lambert W at -0.36787944117144 is 2.3e-15 from
    its branch point, and a step of 1e-20 left an error of 1e-13 there; 1e-30 leaves 1e-31.
    `checked_partial` holds the step to one ten thousand times smaller.
    """
    x = M(x)
    return abs(x) * size if 0 < abs(x) < 1 else size


def digits(args, base):
    """`base` significant digits, plus as many as the largest finite argument has above 1."""
    finite = [abs(M(a)) for a in args if mp.isfinite(M(a))]
    return base + max(0, int(mp.ceil(mp.log10(max(finite + [mp.mpf(1)])))))


def partial(fn, args, i, size=STEP):
    """The partial derivative in argument `i`, at mpmath's working precision, unrounded."""
    def along(t):
        moved = [M(a) for a in args]
        moved[i] = t
        return fn(*moved)
    return mp.diff(along, M(args[i]), h=step(args[i], size))


def checked_partial(fn, args, i):
    """`partial`, asserted to agree to 1e-24 with the same difference at a step 1e4 times smaller:
    the truncation error falls by 1e8 between the two, so their agreement bounds it."""
    g = partial(fn, args, i)
    finer = partial(fn, args, i, STEP * mp.mpf("1e-4"))
    if mp.isfinite(g) and mp.isfinite(finer):
        assert abs(g - finer) <= mp.mpf("1e-24") * abs(g), (args, i, g, finer)
    return g


def partials(fn, args, real):
    """The partial derivative in each real argument, by mpmath's numerical differentiation: a
    central difference of step 1e-30 (relative below 1), evaluated by mpmath at more than 100
    digits, is good to more than 24 digits, far beyond the double it is rounded to."""
    with mp.workdps(digits(args, 50)):
        return [f(checked_partial(fn, args, i)) for i in real]


def partial_conditioning(fn, args, real):
    """For each partial derivative `g_i`, `sum_j |x_j dg_i/dx_j|`: what one rounding of each
    argument does to it, as `sum_j |x_j df/dx_j|` is for the value.

    It is the scale of the tolerance on a partial derivative, as the gradient is of the tolerance
    on a value, so two or three digits of it are plenty; the second derivatives are differences of
    the first, nested, and symmetric, so each pair is formed once.
    """
    with mp.workdps(digits(args, 30)):
        second = {}
        for a, i in enumerate(real):
            for j in real[a:]:
                if M(args[j]) == 0 and M(args[i]) == 0:
                    second[(i, j)] = mp.mpf(0)
                    continue
                def first_along(t, i=i, j=j):
                    moved = [M(x) for x in args]
                    moved[j] = t
                    return partial(fn, moved, i)
                second[(i, j)] = mp.diff(first_along, M(args[j]), h=step(args[j]))
        def h(i, j):
            return second[(i, j)] if (i, j) in second else second[(j, i)]
        return [f(mp.fsum(abs(M(args[j]) * h(i, j)) for j in real)) for i in real]


FUNCTIONS = {}


def entry(name, fn, points, real=None, scipy_fn=None, gradient=True, tail=None):
    """One function: its cases, and SciPy's largest relative difference from them.

    `tail`, when given, maps a case's arguments to `(g, sign)`: the derivatives are `sign` times
    those of `g`, which is the function itself or its complement `1 - fn`. A regularized incomplete
    function near 1 is `1 - t` for a tail `t` of 1e-300, and `1 - t` is 1 at any precision a
    difference can afford, so its derivatives are those of the tail, negated.
    """
    cases = []
    differences = []
    for args in points:
        args = list(args)
        positions = list(range(len(args))) if real is None else real
        value = fn(*[M(a) for a in args])
        case = {"args": args, "value": f(value)}
        if gradient:
            g, sign = (fn, 1) if tail is None else tail(*args)
            case["gradient"] = [sign * d for d in partials(g, args, positions)]
            case["gradient_conditioning"] = partial_conditioning(g, args, positions)
        cases.append(case)
        if scipy_fn is not None:
            theirs = float(scipy_fn(*args))
            ours = f(value)
            if ours != 0.0 and math.isfinite(ours) and math.isfinite(theirs):
                differences.append(abs(theirs - ours) / abs(ours))
    # `real` lists the positions of the real arguments; null when every argument is real, which a
    # function of a vector needs, its cases having different lengths.
    record = {"real": real, "cases": cases}
    if scipy_fn is not None:
        record["scipy_max_relative_difference"] = max(differences) if differences else None
    FUNCTIONS[name] = record


def ncdf(x):
    return mp.ncdf(x)


# ---- branching on the value: the derivative is 0 or 1 away from the kinks ------------------------
entry("abs", lambda x: abs(x), [(0.5,), (-3.0,), (1e-300,), (-1e300,)])
entry("fmin", lambda a, b: mp.mpf(min(a, b)), [(1.0, 2.0), (2.0, 1.0), (-3.0, 5.0), (5.0, -3.0)])
entry("fmax", lambda a, b: mp.mpf(max(a, b)), [(1.0, 2.0), (2.0, 1.0), (-3.0, 5.0), (5.0, -3.0)])
entry("fdim", lambda a, b: mp.mpf(max(a - b, 0)), [(3.0, 1.0), (1.0, 3.0), (-2.5, -7.0)])


def fmod(a, b):
    q = a / b
    return a - (mp.floor(q) if q >= 0 else mp.ceil(q)) * b


entry("fmod", fmod, [(7.5, 2.0), (-7.5, 2.0), (7.5, -2.0), (1e10 + 0.5, 3.0), (0.3, 0.1)],
      scipy_fn=math.fmod)


def half_away(x):
    return mp.sign(x) * mp.floor(abs(x) + mp.mpf(1) / 2)


rounding = [(2.5,), (-2.5,), (0.5,), (-0.5,), (0.49999999999999994,), (1.7,), (-1.7,), (1e300,)]
# No derivative: the functions are constant between jumps, Stan gives them the derivative 0 (which
# ScalarConventionsSuite checks), and mpmath's differentiation would measure a jump at a half
# integer, or at 1e300, where every double is an integer, the identity.
entry("floor", mp.floor, rounding, scipy_fn=np.floor, gradient=False)
entry("ceil", mp.ceil, rounding, scipy_fn=np.ceil, gradient=False)
entry("round", half_away, rounding, gradient=False)
entry("trunc", lambda x: mp.floor(x) if x >= 0 else mp.ceil(x), rounding, scipy_fn=np.trunc,
      gradient=False)

# ---- powers, logarithms and the rest of the elementary functions ---------------------------------
entry("square", lambda x: x * x, [(1.5,), (-3e100,), (1e-160,)])
entry("inv", lambda x: 1 / x, [(4.0,), (-0.125,), (1e-300,)])
entry("inv_sqrt", lambda x: 1 / mp.sqrt(x), [(4.0,), (1e-300,), (7.3e10,)])
entry("inv_square", lambda x: 1 / (x * x), [(4.0,), (-0.3,), (1e100,)])
# The real cube root: mpmath's cbrt is the principal complex root, not the real one, below zero.
entry("cbrt", lambda x: mp.sign(x) * mp.cbrt(abs(x)), [(27.0,), (-8.0,), (1e-300,), (2.0,), (-5e200,)], scipy_fn=np.cbrt)
entry("hypot", lambda x, y: mp.sqrt(x * x + y * y),
      [(3.0, 4.0), (1e-300, 1e-300), (1e300, 1e300), (-2.0, 0.5)], scipy_fn=np.hypot)
entry("exp2", lambda x: mp.mpf(2) ** x, [(10.0,), (-0.5,), (1000.5,), (-1070.0,), (0.1,)],
      scipy_fn=np.exp2)
entry("log2", lambda x: mp.log(x, 2), [(8.0,), (0.1,), (1e-300,), (3.0,)], scipy_fn=np.log2)
entry("log10", mp.log10, [(1000.0,), (0.2,), (1e-300,), (7.0,)], scipy_fn=np.log10)
entry("log1m", lambda x: mp.log(1 - x), [(0.5,), (1e-20,), (-3.0,), (0.999999,)],
      scipy_fn=lambda x: np.log1p(-x))
entry("lmultiply", lambda a, b: a * mp.log(b), [(2.0, 3.0), (-1.5, 0.25), (1e-3, 1e10)])
entry("fma", lambda a, b, c: a * b + c,
      [(2.0, 3.0, 4.0), (0.1, 10.0, -1.0), (1e16, 1.0000000000000002, -1e16)])
entry("ldexp", lambda x, n: x * mp.mpf(2) ** n,
      [(1.5, 10), (3.0, -1074), (1.0, 1023), (0.75, -3)], real=[0], scipy_fn=np.ldexp)

# ---- trigonometric and hyperbolic ------------------------------------------------------------------
angles = [(0.5,), (-1.2,), (1e-8,), (3.0,), (100.0,), (1e5,), (1e22,)]
entry("sin", mp.sin, angles, scipy_fn=np.sin)
entry("cos", mp.cos, angles, scipy_fn=np.cos)
entry("tan", mp.tan, angles, scipy_fn=np.tan)
entry("asin", mp.asin, [(0.5,), (-0.9,), (1e-10,), (0.999999,)], scipy_fn=np.arcsin)
entry("acos", mp.acos, [(0.5,), (-0.9,), (1e-10,), (0.999999,)], scipy_fn=np.arccos)
entry("atan", mp.atan, [(0.5,), (-3.0,), (1e-10,), (1e10,)], scipy_fn=np.arctan)
entry("atan2", mp.atan2, [(1.0, 1.0), (-1.0, -1.0), (1e-300, 1.0), (3.0, -4.0), (0.5, 1e10)],
      scipy_fn=np.arctan2)
entry("sinh", mp.sinh, [(0.5,), (-2.0,), (1e-10,), (20.0,), (700.0,)], scipy_fn=np.sinh)
entry("cosh", mp.cosh, [(0.5,), (-2.0,), (1e-10,), (20.0,), (700.0,)], scipy_fn=np.cosh)
entry("tanh", mp.tanh, [(0.5,), (-2.0,), (1e-10,), (20.0,), (-15.0,)], scipy_fn=np.tanh)
entry("asinh", mp.asinh, [(1e-10,), (0.5,), (-3.0,), (1e10,), (1e300,), (-1e-300,)],
      scipy_fn=np.arcsinh)
entry("acosh", mp.acosh, [(1.0000000001,), (1.5,), (10.0,), (1e300,)], scipy_fn=np.arccosh)
entry("atanh", mp.atanh, [(1e-10,), (0.5,), (-0.99,), (0.999999999,)], scipy_fn=np.arctanh)

# ---- the normal distribution, erf and its relatives -----------------------------------------------
entry("erf", mp.erf, [(-6.0,), (-2.0,), (-0.5,), (1e-10,), (0.3,), (1.0,), (3.0,)], scipy_fn=sp.erf)
entry("erfc", mp.erfc, [(-3.0,), (-0.5,), (1e-10,), (0.3,), (1.0,), (6.0,), (26.0,)],
      scipy_fn=sp.erfc)


def inv_erfc(z):
    z = M(z)
    if z == 1:
        return mp.mpf(0)
    lower = z < 1
    t = z if lower else 2 - z
    guess = mp.sqrt(-mp.log(t)) if t < mp.mpf("0.1") else mp.mpf("0.5")
    w = mp.findroot(lambda u: mp.log(mp.erfc(u)) - mp.log(t), guess)
    return w if lower else -w


entry("inv_erfc", inv_erfc,
      [(1e-300,), (1e-20,), (1e-5,), (0.3,), (1.0,), (1.5,), (1.999,), (1.9999999999,)],
      scipy_fn=sp.erfcinv)
entry("Phi", ncdf, [(-38.0,), (-20.0,), (-5.0,), (-1.0,), (0.0,), (0.5,), (3.0,), (8.5,)],
      scipy_fn=sp.ndtr)
entry("Phi_approx", lambda x: 1 / (1 + mp.exp(-(mp.mpf("0.07056") * x ** 3 + mp.mpf("1.5976") * x))),
      [(-20.0,), (-3.0,), (0.0,), (1.0,), (5.0,)])


def inv_phi(p):
    p = M(p)
    if p == mp.mpf(1) / 2:
        return mp.mpf(0)  # exactly; root finding would stop at a residual of 1e-58
    lower = p < mp.mpf(1) / 2
    q = p if lower else 1 - p
    guess = -mp.sqrt(-2 * mp.log(q)) if q < mp.mpf("0.1") else mp.mpf("-0.5")
    x = mp.findroot(lambda t: mp.log(ncdf(t)) - mp.log(q), guess)
    return x if lower else -x


entry("inv_Phi", inv_phi, [(1e-300,), (1e-10,), (0.025,), (0.5,), (0.9,), (1 - 1e-10,)],
      scipy_fn=sp.ndtri)


def log_qf(lp):
    lp = M(lp)
    if lp > mp.log(mp.mpf(1) / 2):
        return -inv_phi(-mp.expm1(lp))
    guess = -mp.sqrt(-2 * lp) if lp < -3 else mp.mpf("-0.5")
    return mp.findroot(lambda t: mp.log(ncdf(t)) - lp, guess)


entry("std_normal_log_qf", log_qf,
      [(-1e5,), (-800.0,), (-50.0,), (-10.0,), (math.log(0.025),), (math.log(0.5),), (-1e-5,),
       (-1e-20,)],
      scipy_fn=lambda lp: sp.ndtri_exp(lp))
entry("inv_cloglog", lambda x: 1 - mp.exp(-mp.exp(x)), [(-40.0,), (-5.0,), (0.0,), (1.0,), (3.0,)])


def sigmoid(x):
    return 1 / (1 + mp.exp(-x))


entry("log_inv_logit_diff", lambda x, y: mp.log(sigmoid(x) - sigmoid(y)),
      [(2.0, 1.0), (0.5, -0.5), (30.0, -30.0), (-20.0, -25.0)])
entry("log_mix", lambda t, a, b: mp.log(t * mp.exp(a) + (1 - t) * mp.exp(b)),
      [(0.3, -1.0, -2.0), (0.999, -1000.0, -1.0), (1e-10, 5.0, -5.0), (0.5, 0.0, -1e-10),
       (0.5, -700.0, -700.5), (0.5, -10000.0, -10000.5)])


def log_mix_vector(*args):
    k = len(args) // 2
    return mp.log(mp.fsum(args[i] * mp.exp(args[k + i]) for i in range(k)))


entry("log_mix_vector", log_mix_vector,
      [(0.2, 0.3, 0.5, -1.0, -2.0, -0.5), (0.9, 0.1, -700.0, -720.0),
       (1e-10, 0.9999999999, 5.0, -5.0), (0.9, 0.1, -10000.0, -10020.0)])
entry("binary_log_loss", lambda y, p: -mp.log(p) if y else -mp.log(1 - p),
      [(1, 0.3), (0, 0.3), (1, 1e-10), (0, 1 - 1e-10)], real=[1])
entry("logit", lambda p: mp.log(p / (1 - p)), [(1e-300,), (0.25,), (0.5,), (0.999,)],
      scipy_fn=sp.logit)
entry("log1m_exp", lambda x: mp.log(-mp.expm1(x)),
      [(-800.0,), (-1.0,), (-0.6931471805599453,), (-1e-10,)])
entry("log_diff_exp", lambda a, b: mp.log(mp.exp(a) - mp.exp(b)),
      [(1.0, 0.0), (0.0, -1e-10), (1000.0, 999.0), (-1.0, -700.0)])

# ---- gamma and its relatives ---------------------------------------------------------------------
entry("tgamma", mp.gamma,
      [(0.001,), (0.5,), (1.0,), (1.5,), (5.0,), (10.5,), (170.5,), (-0.5,), (-1.5,), (-10.3,)],
      scipy_fn=sp.gamma)
entry("digamma", mp.digamma, [(1e-3,), (0.5,), (1.0,), (2.5,), (10.0,), (1e5,), (-0.5,), (-2.3,)],
      scipy_fn=sp.digamma)
entry("trigamma", lambda x: mp.psi(1, x),
      [(1e-3,), (0.5,), (1.0,), (2.5,), (10.0,), (100.0,), (1e5,), (-0.5,), (-1.5,), (-2.3,)],
      scipy_fn=lambda x: sp.polygamma(1, x))


def lmgamma(k, x):
    k = int(k)
    return k * (k - 1) * mp.log(mp.pi) / 4 + mp.fsum(mp.loggamma(x + mp.mpf(1 - j) / 2)
                                                    for j in range(1, k + 1))


entry("lmgamma", lmgamma, [(1, 2.5), (3, 4.2), (5, 10.0), (10, 100.0)], real=[1],
      scipy_fn=lambda k, x: sp.multigammaln(x, int(k)))
entry("beta", mp.beta, [(0.5, 0.5), (2.0, 3.0), (1e-3, 1e3), (50.0, 60.0)], scipy_fn=sp.beta)


def lchoose(n, k):
    return mp.loggamma(n + 1) - mp.loggamma(k + 1) - mp.loggamma(n - k + 1)


entry("lchoose", lchoose,
      [(10.0, 3.0), (10.0, 7.0), (50.5, 20.25), (1e5, 3.0), (1000.0, 999.5), (5.0, 0.0),
       (0.5, 0.25)],
      scipy_fn=lambda n, k: -math.log(n + 1) - sp.betaln(n - k + 1, k + 1))


def falling(x, n):
    return mp.fprod(x - i for i in range(int(n))) if int(n) > 0 else mp.mpf(1)


def rising(x, n):
    return mp.fprod(x + i for i in range(int(n))) if int(n) > 0 else mp.mpf(1)


entry("falling_factorial", falling, [(5.0, 2), (5.5, 3), (2.5, 4), (10.0, 0), (-2.5, 3)], real=[0],
      scipy_fn=lambda x, n: sp.poch(x - n + 1, n))
entry("rising_factorial", rising, [(5.0, 2), (0.5, 4), (-2.5, 3), (3.7, 0)], real=[0],
      scipy_fn=lambda x, n: sp.poch(x, n))
entry("log_falling_factorial", lambda x, n: mp.loggamma(x + 1) - mp.loggamma(x - n + 1),
      [(5.0, 2.0), (5.5, 3.5), (100.0, 50.5)])
entry("log_rising_factorial", lambda x, n: mp.loggamma(x + n) - mp.loggamma(x),
      [(5.0, 2.0), (0.5, 4.5), (100.0, 0.25)])

# ---- Lambert W and Owen's T ------------------------------------------------------------------------
entry("lambert_w0", lambda x: mp.lambertw(x, 0).real,
      [(-0.36787944117144,), (-0.3,), (-1e-10,), (0.0,), (0.5,), (1.0,), (10.0,), (1e10,), (1e300,)],
      scipy_fn=lambda x: sp.lambertw(x, 0).real)
entry("lambert_wm1", lambda x: mp.lambertw(x, -1).real,
      [(-0.36787944117144,), (-0.3,), (-0.1,), (-1e-10,), (-1e-300,)],
      scipy_fn=lambda x: sp.lambertw(x, -1).real)


def owens_t(h, a):
    """T(h, a) = exp(-h²/2) / (2 pi) * integral over [0, a] of exp(-h² x² / 2) / (1 + x²).

    The factor exp(-h²/2) is taken out of the integral: left in, at h = 20, it fooled the
    quadrature's error estimate by 5e-10 relative, which `series` below caught.
    """
    h, a = M(h), M(a)
    if a == 0:
        return mp.mpf(0)
    sign = 1 if a > 0 else -1
    a = abs(a)
    integrand = lambda x: mp.exp(-h * h * x * x / 2) / (1 + x * x)
    knots = [mp.mpf(0)]
    if h != 0:
        knots += [k / abs(h) for k in (mp.mpf("0.5"), 1, 2, 4, 8, 16) if k / abs(h) < a]
    decade = mp.mpf(1)
    while decade < a:
        if decade > knots[-1]:
            knots.append(decade)
        decade *= 10
    knots.append(a)
    return sign * mp.exp(-h * h / 2) * mp.quad(integrand, knots, maxdegree=10) / (2 * mp.pi)


def owens_t_series(h, a):
    """Owen (1956), a second method: for |a| <= 1, the alternating series
    T(h, a) = 1/(2 pi) sum_j (-1)^j a^(2j+1)/(2j+1) Q(j+1, h²/2), Q the regularised upper
    incomplete gamma, summed at 150 digits so that its cancellation costs nothing; at a = 1,
    Phi(h) (1 - Phi(h)) / 2; for |a| > 1,
    Owen's reduction T(h, a) = Phi(h)/2 + Phi(ah)/2 - Phi(h) Phi(ah) - T(ah, 1/a) - [h < 0]/2.
    """
    with mp.workdps(150):
        h, a = M(h), M(a)
        if a < 0:
            return -owens_t_series(h, -a)
        if a == 1:
            return ncdf(h) * (1 - ncdf(h)) / 2  # exactly; the series barely converges at a = 1
        if a > 1:
            reduced = (ncdf(h) + ncdf(a * h)) / 2 - ncdf(h) * ncdf(a * h) - owens_t_series(a * h, 1 / a)
            return reduced - (mp.mpf(1) / 2 if h < 0 else 0)
        q = h * h / 2
        total, partial, term = mp.mpf(0), mp.mpf(0), mp.exp(-q)
        for j in range(6000):
            partial += term
            step = (-1) ** j * a ** (2 * j + 1) / (2 * j + 1) * partial
            total += step
            term *= q / (j + 1)
            if j > q and abs(step) < mp.mpf(10) ** -140 * abs(total):
                break
        return total / (2 * mp.pi)


OWENS_POINTS = [(0.0, 0.5), (0.5, 0.5), (1.0, 0.2), (2.0, 0.9), (5.0, 0.99), (10.0, 0.5),
                (0.3, 2.0), (1.0, 10.0), (3.0, 1e6), (-1.0, 0.5), (1.0, -0.5), (0.1, 1.0),
                (20.0, 0.5)]
for h, a in OWENS_POINTS:
    one, other = owens_t(h, a), owens_t_series(h, a)
    assert abs(one - other) <= mp.mpf(10) ** -30 * abs(other), (h, a, one, other)

entry("owens_t", owens_t, OWENS_POINTS, scipy_fn=sp.owens_t)

# ---- incomplete gamma and beta (D-182) ------------------------------------------------------------
# Written from their series and fractions rather than taken from mpmath's `gammainc` and `betainc`:
# `gammainc` stops converging once `diff` moves a large shape off an integer (a = 1e4 + 1e-35), and
# `betainc` takes 76 seconds a value at a = b = 1e4. Each definition is asserted below to agree with
# mpmath's own function to 1e-40 wherever that function answers in a second.


def lower_series(a, z):
    """P(a, z) = z^a e^-z / Gamma(a + 1) sum_k z^k / (a + 1)_k (DLMF 8.7.1, 8.2.7): positive terms,
    summed until they fall below the working precision and decrease."""
    if z == 0:
        return mp.mpf(0)
    s, t, k = mp.mpf(1), mp.mpf(1), 0
    eps = mp.mpf(2) ** (-mp.mp.prec - 10)
    while True:
        k += 1
        t *= z / (a + k)
        s += t
        if t < eps * s and k > z - a:
            break
    return mp.exp(a * mp.log(z) - z - mp.loggamma(a + 1)) * s


def upper_fraction(a, z):
    """Q(a, z) = z^a e^-z / Gamma(a) times Legendre's continued fraction (DLMF 8.9.2), in its even
    contraction 1/(z + 1 - a - 1(1 - a)/(z + 3 - a - 2(2 - a)/(z + 5 - a - ...))), by Lentz. Used
    only where `by_series` is false."""
    tiny = mp.mpf(10) ** (-4 * mp.mp.dps)
    eps = mp.mpf(2) ** (-mp.mp.prec - 10)
    fraction, c, d, n = tiny, tiny, mp.mpf(0), 0
    while True:
        n += 1
        an = mp.mpf(1) if n == 1 else -(n - 1) * (n - 1 - a)
        bn = z + 2 * n - 1 - a
        d = bn + an * d
        d = tiny if d == 0 else d
        c = bn + an / c
        c = tiny if c == 0 else c
        d = 1 / d
        fraction *= c * d
        if abs(c * d - 1) < eps:
            break
    return mp.exp(a * mp.log(z) - z - mp.loggamma(a)) * fraction


def by_series(a, z):
    """Where P comes from its series: below the shape, and wherever z <= 1.1, where Legendre's
    fraction converges like exp(-4 sqrt(n z)) and would need a million terms at z = 0.001."""
    return z < a or z <= mp.mpf("1.1")


def gamma_p(a, z):
    return lower_series(a, z) if by_series(a, z) else 1 - upper_fraction(a, z)


def gamma_q(a, z):
    return 1 - lower_series(a, z) if by_series(a, z) else upper_fraction(a, z)


def gamma_p_tail(a, z):
    """What to differentiate for P: its series where it is used, minus Q's fraction elsewhere."""
    return (lower_series, 1) if by_series(M(a), M(z)) else (upper_fraction, -1)


def gamma_q_tail(a, z):
    return (lower_series, -1) if by_series(M(a), M(z)) else (upper_fraction, 1)


def beta_series(a, b, x):
    """I_x(a, b) = x^a (1 - x)^b / (a B(a, b)) 2F1(a + b, 1; a + 1; x) (DLMF 8.17.8 with Euler's
    transformation 15.8.1), the hypergeometric function by mpmath's `hyp2f1`, which transforms near
    x = 1: summed term by term, it needs 1.6 million terms at (1e5, 10, 0.9999). `beta_sum` sums
    it where that takes fewer than 20000 terms, as a check.

    It is evaluated with ten guard digits: at 53 digits or fewer, `hyp2f1(2e6, 1, 1e6 + 1, 0.4998)`,
    half a standard deviation from the mean of two shapes of 1e6, does not finish in minutes, and
    at 56 it takes 8 ms."""
    if x == 0:
        return mp.mpf(0)
    with mp.workdps(mp.mp.dps + 10):
        w = mp.hyp2f1(a + b, 1, a + 1, x)
    return beta_prefix(a, b, x) * w


def beta_prefix(a, b, x):
    return mp.exp(a * mp.log(x) + b * mp.log1p(-x) - mp.log(a) - mp.log(mp.beta(a, b)))


def beta_sum(a, b, x, most=20000):
    """The same, its positive terms summed until they fall below the working precision and
    decrease; None where that takes more than `most` terms."""
    s, t, k = mp.mpf(1), mp.mpf(1), 0
    eps = mp.mpf(2) ** (-mp.mp.prec - 10)
    while k < most:
        t *= (a + b + k) / (a + 1 + k) * x
        k += 1
        s += t
        if t < eps * s and (a + b + k) * x < a + 1 + k:
            return beta_prefix(a, b, x) * s
    return None


def inc_beta(a, b, x):
    """The series below the mean, the complement of its mirror image above it."""
    return beta_series(a, b, x) if x * (a + b) <= a else 1 - beta_series(b, a, 1 - x)


def inc_beta_tail(a, b, x):
    if M(x) * (M(a) + M(b)) <= M(a):
        return beta_series, 1
    return (lambda s, t, u: beta_series(t, s, 1 - u)), -1


def inv_inc_beta(a, b, p):
    """The x with I_x(a, b) = p, by Newton's method on log I in log x (on the mirror image when
    p > 1/2), from SciPy's double as the start, to the working precision."""
    if p > mp.mpf(1) / 2:
        return 1 - inv_inc_beta(b, a, 1 - p)
    density = lambda x: mp.exp((a - 1) * mp.log(x) + (b - 1) * mp.log1p(-x) - mp.log(mp.beta(a, b)))
    start = float(sp.betaincinv(float(a), float(b), float(p)))
    t = mp.log(mp.mpf(start) if 0 < start < 1 else mp.mpf("0.5"))
    target = mp.log(p)
    eps = mp.mpf(2) ** (-mp.mp.prec + 20)
    for _ in range(200):
        x = mp.exp(t)
        value = inc_beta(a, b, x)
        step = (mp.log(value) - target) * value / (x * density(x))
        t -= step
        if abs(step) < eps:
            return mp.exp(t)
    raise AssertionError(("inv_inc_beta did not converge", a, b, p))


def agrees(name, ours, theirs, args):
    assert abs(ours - theirs) <= mp.mpf("1e-40") * abs(theirs), (name, args, ours, theirs)


# Shapes over twelve decades. For each, arguments in the far left tail, about the mean, and in the
# far right tail, the tails reaching 1e-300 where the shape allows; and points on either side of
# where an implementation is likely to change method (z = a, z = a + sqrt(a), z = 1.1).
GAMMA_POINTS = [
    (1e-6, 1e-8), (1e-6, 0.5), (1e-6, 30.0),
    (1e-3, 1e-3), (1e-3, 1.0), (1e-3, 20.0),
    (0.5, 1e-300), (0.5, 0.25), (0.5, 0.5), (0.5, 3.0), (0.5, 650.0), (0.37, 0.8),
    (0.3, 1.1), (1.05, 1.1), (1.2, 1.1), (1.0, 1e-5), (1.0, 1.0), (1.0, 700.0),
    (2.5, 0.01), (2.5, 2.5), (3.7, 2.2), (4.0, 5.99), (4.0, 6.0), (2.5, 10.0), (2.5, 300.0),
    (10.0, 0.5), (10.0, 9.5), (10.0, 10.0), (10.0, 12.0), (10.0, 60.0), (7.3, 15.1), (30.0, 1e-6),
    (50.0, 50.0), (100.0, 20.0), (100.0, 90.0), (100.0, 100.0), (100.0, 109.9), (100.0, 110.0),
    (100.0, 250.0), (123.4, 98.7),
    (2000.0, 1000.0), (1000.0, 1700.0), (2468.0, 2500.0),
    (1e4, 8000.0), (1e4, 9900.0), (1e4, 1e4), (1e4, 10099.0), (1e4, 10101.0), (1e4, 11500.0),
    (1e6, 970000.0), (1e6, 999000.0), (1e6, 1e6), (1e6, 1005000.0), (1e6, 1030000.0),
    # The density z^(a - 1) e^-z / Gamma(a) where its exponent is near 690, and where z^a e^-z /
    # Gamma(a + 1), of which it is a / z times, is subnormal.
    (1e-6, 1e-300), (10.0, 1e-31),
]
for a, z in GAMMA_POINTS:
    try:
        tail_mp = mp.gammainc(a, 0, z, regularized=True) if z < a else \
            mp.gammainc(a, z, mp.inf, regularized=True)
    except mp.libmp.NoConvergence:
        continue
    with mp.workdps(60):
        agrees("gamma", gamma_p(M(a), M(z)) if z < a else gamma_q(M(a), M(z)), tail_mp, (a, z))
entry("gamma_p", gamma_p, GAMMA_POINTS, scipy_fn=sp.gammainc, tail=gamma_p_tail)
entry("gamma_q", gamma_q, GAMMA_POINTS, scipy_fn=sp.gammaincc, tail=gamma_q_tail)

BETA_POINTS = [
    (0.5, 0.5, 0.001), (0.5, 0.5, 0.5), (0.5, 0.5, 0.999),
    (1.0, 1.0, 0.3), (2.0, 3.0, 0.4), (2.0, 3.0, 0.9), (2.0, 3.0, 1e-100),
    (3.7, 1.3, 0.2), (3.7, 1.3, 0.95), (0.1, 5.0, 0.01), (5.0, 0.1, 0.99),
    (0.01, 0.01, 0.5), (0.001, 0.002, 0.3), (0.01, 100.0, 0.001),
    (10.0, 10.0, 0.1), (10.0, 10.0, 0.5), (10.0, 10.0, 0.95),
    (100.0, 200.0, 0.05), (100.0, 200.0, 0.2), (100.0, 200.0, 0.333), (100.0, 200.0, 0.36),
    (100.0, 200.0, 0.6), (1000.0, 1000.0, 0.45), (1000.0, 1000.0, 0.51),
    (1e4, 1e4, 0.42), (1e4, 1e4, 0.49), (1e4, 1e4, 0.5), (1e4, 1e4, 0.505), (1e4, 1e4, 0.56),
    (1e4, 1.0, 0.9999), (1.0, 1e4, 1e-4), (1e5, 10.0, 0.9999), (10.0, 1e5, 2e-5),
    (0.5, 50.0, 1e-6), (50.0, 0.5, 0.999999), (20.0, 1000.0, 0.5),
    (10.0, 1e5, 4.2e-4), (1e5, 10.0, 0.99958), (3.0, 1e6, 1.2e-5), (1e6, 1e6, 0.5004),
    # One shape near 0 and the other large: I is near 1, and dI/db of the order of the small shape,
    # until b x is near 1, beyond the reach of the fraction of the mirror image.
    (1e-6, 1e5, 1.5e-8), (1e-6, 1e5, 2e-5), (1e-4, 1e5, 5.1e-8), (1e-3, 1e3, 2e-4),
    (1e-3, 1e5, 2e-5), (1e5, 1e-6, 0.99999998),
    # I below 1/2 at every double below 1.
    (1e5, 1e-6, 0.99999999999),
    # Near the mean of a small shape and a large one, where Boost's algorithm, in SciPy as in
    # Commons Numbers, loses up to 1e5 units of roundoff.
    (2.0, 1e6, 2.7071e-6), (30.0, 1e6, 3.2738e-5), (10.0, 1e5, 1.158e-4), (1e5, 1e6, 0.0905),
    # Where x^a (1 - x)^b / B(a, b) is subnormal, and a derivative a few hundred times it, or the
    # density, x^-1 times it, is not.
    (1.0, 1.0, 1e-320), (2.0, 3.0, 1e-160),
]


def standardised(a, b, k):
    """The double k standard deviations from the mean of Beta(a, b)."""
    return float(a / (a + b) + k * math.sqrt(a * b / ((a + b) ** 2 * (a + b + 1))))


# Either side of two standard deviations from the mean of large shapes, where the sums of the
# derivatives begin to cancel and an implementation may change from a series to a fraction.
BETA_POINTS += [(a, b, standardised(a, b, k)) for a, b in [(100.0, 1e4), (1e4, 100.0), (1e4, 1e4)]
                for k in (-2.01, -1.99, 1.99, 2.01)]
# Half a standard deviation above the mean of two shapes of 1e6, where the fraction's beta_m keeps
# its digits only as 1 - t s_m; and a small I on the mirror side, where 1 - I would keep few.
BETA_POINTS += [(1e6, 1e6, standardised(1e6, 1e6, 0.5)), (10.0, 1e-6, 0.95)]
for a, b, x in BETA_POINTS:
    tail, _ = inc_beta_tail(a, b, x)
    with mp.workdps(60):
        summed = beta_sum(M(a), M(b), M(x)) if tail is beta_series else \
            beta_sum(M(b), M(a), 1 - M(x))
        if summed is not None:
            agrees("inc_beta", tail(M(a), M(b), M(x)), summed, (a, b, x))
    if a + b <= 2000:
        agrees("inc_beta", inc_beta(M(a), M(b), M(x)),
               mp.betainc(a, b, 0, x, regularized=True), (a, b, x))
entry("inc_beta", inc_beta, BETA_POINTS, scipy_fn=sp.betainc, tail=inc_beta_tail)

INVERSE_POINTS = [
    (0.5, 0.5, 0.25), (1.0, 1.0, 0.37), (2.0, 3.0, 0.5), (2.0, 3.0, 1e-10), (2.0, 3.0, 0.999999),
    (3.7, 1.3, 0.9), (10.0, 10.0, 0.5), (10.0, 10.0, 1e-50), (0.1, 5.0, 0.3), (5.0, 0.1, 0.7),
    (100.0, 200.0, 0.01), (100.0, 200.0, 0.99), (1000.0, 1000.0, 0.5), (1e4, 10.0, 0.5),
    (0.5, 50.0, 1e-5), (0.01, 0.01, 0.6), (1e4, 1e4, 1e-100),
    (10.0, 1e5, 0.999), (1e5, 10.0, 1e-3), (3.0, 1e6, 0.5),
    # A root below the least double; one above 1/2 with p above 1/2; and two subnormal roots, one
    # where I is no straight line between neighbouring doubles.
    (1e-3, 1e5, 0.3), (2.0, 1e6, 0.6), (1.0, 2.0, 1e-320), (0.5, 1.0, 1e-160),
]
for a, b, p in INVERSE_POINTS:
    with mp.workdps(60):
        x = inv_inc_beta(M(a), M(b), M(p))
        agrees("inv_inc_beta", inc_beta(M(a), M(b), x), M(p), (a, b, p))
entry("inv_inc_beta", inv_inc_beta, INVERSE_POINTS, scipy_fn=sp.betaincinv)

# ---- Bessel functions (D-184) -------------------------------------------------------------------
# J and Y of integer order are mpmath's own, which is given the precision and the terms that a
# large order or argument needs: J_100(3000) is a sum of terms of the size of exp(3000). The
# modified function of the first kind and real order is its ascending series, whose terms are
# positive for an order above -1, where it takes fewer than 500000 terms, and mpmath's function
# beyond. The one of the second kind is mpmath's K_0 and K_1 and the recurrence in the order, whose
# terms are positive: mpmath's own K_1000(600) takes four seconds a value and its K_5000(6000)
# fails after three minutes. Each is asserted to agree with mpmath's function where both answer.

BESSEL = dict(maxprec=10 ** 6, maxterms=10 ** 7)


def bessel_j(n, x):
    return mp.besselj(int(n), x, **BESSEL)


def bessel_y(n, x):
    return mp.bessely(int(n), x, **BESSEL)


def bessel_i_terms(v, z, most=500000):
    """The ascending series of I_v(z) for v >= -1 and z > 0 (DLMF 10.25.2), as `(first, rest)` with
    I_v(z) = (z/2)^v (first + rest): the first term 1/Gamma(v + 1), which is 0 at v = -1, and the sum
    of the others, each positive. None where that takes more than `most` terms."""
    q = z * z / 4
    eps = mp.mpf(2) ** (-mp.mp.prec - 10)
    first = mp.rgamma(v + 1)
    t = q * mp.rgamma(v + 2)
    rest, k = t, 1
    while k < most:
        k += 1
        t *= q / (k * (v + k))
        rest += t
        if t < eps * rest and k * (v + k) > 2 * q:
            return first, rest
    return None


def bessel_i(v, z):
    if z == 0:
        return mp.mpf(1) if v == 0 else (mp.mpf(0) if v > 0 or v == -1 else mp.inf)
    with mp.workdps(mp.mp.dps + 10):
        terms = bessel_i_terms(v, z)
        if terms is None:
            return mp.besseli(v, z, **BESSEL)
        return mp.exp(v * mp.log(z / 2)) * (terms[0] + terms[1])


def modified_first(n, z):
    """I_n of integer order, for every real z: I_-n = I_n and I_n(-z) = (-1)^n I_n(z)."""
    n = abs(int(n))
    return bessel_i(mp.mpf(n), z) if z >= 0 else (-1) ** n * bessel_i(mp.mpf(n), -z)


def modified_second(n, z):
    """K_n from K_0 and K_1 by K_{k+1} = K_{k-1} + (2k/z) K_k (DLMF 10.29.1); K_-n = K_n."""
    below, at = mp.besselk(0, z), mp.besselk(1, z)
    if int(n) == 0:
        return below
    for k in range(1, abs(int(n))):
        below, at = at, below + 2 * k / z * at
    return at


def log_modified_first(v, z):
    """log I_v(z). Where the series answers, the logarithm of its first term and log1p of the rest
    over it: at (0, 1e-300) the sum is 1 + 2.5e-601, which is 1 at any working precision, and the
    derivative in z of the logarithm of that would be 0, where it is z/2."""
    with mp.workdps(mp.mp.dps + 10):
        terms = bessel_i_terms(v, z)
        if terms is None:
            return mp.log(mp.besseli(v, z, **BESSEL))
        first, rest = terms
        # Below -1 the first term is negative, and the sum is still positive.
        scaled = mp.log(first) + mp.log1p(rest / first) if first > rest else mp.log(first + rest)
        return v * mp.log(z / 2) + scaled


for v, z in [(0, 0.5), (0, 30.0), (1, 2.0), (2.7, 1.9), (10, 50.0), (-0.3, 2.0), (-1, 3.0),
             (20, 200.0), (50, 60.0), (123.4, 98.7)]:
    with mp.workdps(60):
        agrees("bessel_i", bessel_i(M(v), M(z)), mp.besseli(M(v), M(z), **BESSEL), (v, z))
        agrees("log_bessel_i", log_modified_first(M(v), M(z)),
               mp.log(mp.besseli(M(v), M(z), **BESSEL)), (v, z))
for n, z in [(0, 0.5), (1, 3.0), (2, 2.0), (-3, 1.7), (10, 0.1), (20, 20.0), (50, 60.0),
             (100, 30.0)]:
    with mp.workdps(60):
        agrees("bessel_k", modified_second(n, M(z)), mp.besselk(n, M(z)), (n, z))

# The doubles nearest a zero and an extremum of each oscillating function, where the value is what
# is left of two terms that cancel, and the derivative is too.
J0_ZERO, J0_EXTREMUM = float(mp.besseljzero(0, 1)), float(mp.besseljzero(1, 1))
J1_EXTREMUM = float(mp.besseljzero(1, 1, derivative=1))
J0_FAR_ZERO, J0_FAR_EXTREMUM = float(mp.besseljzero(0, 318)), float(mp.besseljzero(1, 318))
J5_FAR_EXTREMUM = float(mp.besseljzero(5, 95, derivative=1))
Y0_ZERO, Y0_EXTREMUM = float(mp.besselyzero(0, 1)), float(mp.besselyzero(1, 1))
Y0_FAR_ZERO, Y0_FAR_EXTREMUM = float(mp.besselyzero(0, 318)), float(mp.besselyzero(1, 318))
Y5_FAR_EXTREMUM = float(mp.besselyzero(5, 95, derivative=1))

# Orders 0 to 2000 and arguments from 1e-300 to 1e5, on either side of where an implementation is
# likely to change method: a small argument (1e-5), the large-argument expansion (25, and an order
# whose square is four times the argument), an order near the argument, and an order far above it,
# where J underflows and Y overflows: at 1 they are 5e-284 and -4e280 at order 140, and 0 and -Inf
# at 300.
OSCILLATING = [
    (0, 1e-300), (0, 1e-8), (0, 9e-6), (0, 1.1e-5), (0, 0.5), (0, 7.5), (0, 24.9), (0, 25.1),
    (0, 100.0), (0, 1000.0), (0, 1e5),
    (1, 1e-8), (1, 0.3), (1, 12.0), (1, 30.0), (1, 1e4),
    (2, 1e-6), (2, 1.0), (2, 20.0), (2, 50.0), (-3, 4.2), (-2, 4.2),
    (5, 0.01), (5, 6.0), (5, 24.0), (5, 26.0), (5, 300.0),
    (10, 1e-3), (10, 9.0), (10, 20.0), (10, 25.0), (10, 26.0), (10, 100.0),
    (11, 30.0), (30, 28.0), (30, 40.0), (30, 220.0), (30, 230.0),
    (100, 1.0), (100, 90.0), (100, 110.0), (100, 3000.0), (140, 1.0), (300, 1.0),
    (1000, 1000.0), (2000, 1500.0),
]
entry("bessel_first_kind", bessel_j, OSCILLATING + [
    (0, J0_ZERO), (0, J0_EXTREMUM), (1, J0_EXTREMUM), (1, J1_EXTREMUM), (0, J0_FAR_ZERO),
    (0, J0_FAR_EXTREMUM), (5, J5_FAR_EXTREMUM), (0, -3.7), (1, -2.5), (3, -4.2), (4, -30.0),
], real=[1], scipy_fn=lambda n, x: sp.jv(int(n), x))
entry("bessel_second_kind", bessel_y, OSCILLATING + [
    (0, Y0_ZERO), (0, Y0_EXTREMUM), (1, Y0_EXTREMUM), (0, Y0_FAR_ZERO), (0, Y0_FAR_EXTREMUM),
    (5, Y5_FAR_EXTREMUM),
], real=[1], scipy_fn=lambda n, x: sp.yn(int(n), x))

# Orders 0 to 5000 and arguments from 1e-320 to 6000: on either side of the large-argument
# expansion (30, and an order whose square is twice the argument) and of the large-order one (20,
# and an argument a quarter of the order); at order 10 and argument 8, where a large-order
# expansion begun too early is furthest off; where I_n or K_n is subnormal, 0 or infinite and its
# derivative is not; and at the last arguments before I overflows and K underflows.
MODIFIED = [
    (0, 1e-300), (0, 1e-8), (0, 0.5), (0, 0.99), (0, 1.01), (0, 3.0), (0, 19.9), (0, 20.1),
    (0, 29.9), (0, 30.1), (0, 100.0), (0, 700.0),
    (1, 1e-8), (1, 0.7), (1, 1.0), (1, 15.0), (1, 31.0), (1, 500.0),
    (2, 1e-160), (2, 2.0), (2, 40.0), (-3, 1.7),
    (5, 1e-3), (5, 5.0), (5, 12.4), (5, 12.6), (5, 100.0), (10, 0.1), (10, 49.9), (10, 50.1),
    (10, 8.0), (10, 600.0), (8, 29.9), (8, 30.5), (15, 60.0), (19, 30.5), (19, 100.0), (19, 180.4),
    (19, 180.6),
    (20, 4.9), (20, 5.1), (20, 20.0), (20, 200.0), (20, 700.0),
    (50, 1.0), (50, 12.0), (50, 13.0), (50, 60.0), (50, 500.0),
    (100, 1e-3), (100, 30.0), (100, 700.0), (300, 100.0), (1000, 600.0), (5000, 6000.0),
]
entry("modified_bessel_first_kind", modified_first, MODIFIED + [
    (1, 1e-320), (0, 713.0), (3, 720.0), (0, -2.5), (1, -2.5), (4, -40.0),
], real=[1], scipy_fn=lambda n, z: sp.iv(int(n), z))
entry("modified_bessel_second_kind", modified_second, MODIFIED + [
    (0, 740.0), (0, 760.0), (3, 0.05),
], real=[1], scipy_fn=lambda n, z: sp.kn(int(n), z))

# Real orders from -1 to 1e6, with the same changes of method; order 1/2, where the function is
# sinh; and order 0 at 12.48, where the derivative in the order, -K_0/I_0, is 1e-11.
LOG_MODIFIED = [
    (0.0, 1e-300), (0.0, 1e-8), (0.0, 0.5), (0.0, 3.0), (0.0, 12.48), (0.0, 29.9), (0.0, 30.1),
    (0.0, 1e3), (0.0, 1e5), (0.0, 1e10),
    (0.5, 0.1), (0.5, 10.0), (0.5, 100.0), (1.0, 1e-8), (1.0, 2.0), (1.0, 40.0), (1.5, 0.3),
    (2.7, 1.9), (3.3, 12.0), (5.0, 5.0), (5.0, 12.4), (5.0, 12.6), (10.0, 0.1), (10.0, 49.9),
    (10.0, 8.0), (10.0, 50.1), (10.0, 1e4), (8.0, 30.5), (12.5, 45.0),
    (19.9, 1.0), (19.9, 150.0), (19.9, 199.0), (19.9, 250.0), (20.0, 1e-6), (20.0, 1.0),
    (20.0, 20.0), (20.0, 200.0), (20.0, 5000.0), (20.1, 0.5),
    (50.0, 1e-300), (50.0, 12.0), (50.0, 60.0), (50.0, 500.0), (123.4, 98.7), (1000.0, 1e-3),
    (1000.0, 600.0), (1000.0, 1e6), (1e5, 3e4), (1e6, 1e6),
    (-0.5, 0.1), (-0.5, 10.0), (-0.5, 100.0), (-0.3, 1e-8), (-0.3, 2.0), (-0.9, 0.7),
    (-0.999999, 0.5), (-1.0, 0.5), (-1.0, 3.0), (-1.0, 40.0), (-0.99, 45.0),
]


def scipy_log_modified_first(v, z):
    scaled = sp.ive(v, z)
    return float(np.log(scaled) + z) if scaled > 0 else math.nan


entry("log_modified_bessel_first_kind", log_modified_first, LOG_MODIFIED,
      scipy_fn=scipy_log_modified_first)

# ---- hypergeometric functions (D-185) -----------------------------------------------------------
# pFq(a; b; z) is mpmath's `hyper`, which sums the series where it converges, raises its working
# precision until the terms that cancel are resolved, and continues 2F1 beyond the unit circle.
# Three things are asserted of it here, since the suites hold the library to nothing else: that it
# agrees with the series summed term by term at 160 digits, at the points inside the unit circle;
# that 2F1 at a negative argument agrees with Pfaff's transformation of it (DLMF 15.8.1), which
# mpmath evaluates by another route; and that it is real.

HYPER = dict(maxprec=10 ** 5, maxterms=10 ** 7)


def real_part(x, args):
    assert mp.im(x) == 0, ("not real", args, x)
    return mp.re(x)


def hyper(a, b, z):
    return real_part(mp.hyper(list(a), list(b), z, **HYPER), (a, b, z))


def summed(a, b, z, most=10 ** 6):
    """The series itself (DLMF 16.2.1) at 160 digits, to a term below 1e-70 of the sum: enough
    where the terms cancel by 40 digits, as they do at -0.999."""
    with mp.workdps(160):
        term, total = mp.mpf(1), mp.mpf(1)
        for k in range(most):
            below = (k + 1) * mp.fprod(M(x) + k for x in b)
            ratio = mp.fprod(M(x) + k for x in a) * M(z) / below
            term = term * ratio
            total += term
            if term == 0 or (abs(term) < mp.mpf("1e-70") * abs(total) and abs(ratio) < 1):
                return total
        raise ValueError(("the series did not settle", a, b, z))


def one_f0(a, z):
    """1F0(a; ; z) = (1 - z)^-a (DLMF 15.4.6)."""
    return (1 - z) ** (-a)


def two_f1(a, b, c, z):
    return hyper((a, b), (c,), z)


def two_f1_at_one(a, b, c):
    return two_f1(a, b, c, mp.mpf(1))


def three_f2(a1, a2, a3, b1, b2, z):
    return hyper((a1, a2, a3), (b1, b2), z)


# The shapes of the cases of `hypergeometric_pFq`, by their number of arguments: the upper
# parameters, the lower ones, then z.
PFQ_SHAPES = {2: (0, 1), 3: (1, 1), 4: (1, 2), 5: (2, 2), 7: (3, 3), 8: (4, 3)}
def p_f_q(*args):
    p, q = PFQ_SHAPES[len(args)]
    return hyper(args[:p], args[p:p + q], args[-1])


def polynomial(p, q):
    """pFq(-n, a_2, ..., a_p; b; z) as a function of the degree n, the other parameters and z."""
    def fn(n, *rest):
        return hyper((-int(n),) + rest[:p - 1], rest[p - 1:p - 1 + q], rest[-1])
    return fn


# 1F0: exponents of both signs and of every size, and arguments from -1e10 to within 1e-12 of 1,
# where Stan stops at -1; the power overflowing, and underflowing.
ONE_F0 = [
    (1.0, 0.5), (2.5, 0.3), (0.5, -0.5), (-0.5, 0.75), (-3.0, 0.9), (-1.0, -2.5), (10.0, 0.9),
    (50.0, 0.999999), (0.0, 0.3), (2.0, 0.0), (1.5, 1e-8), (1.5, -1e-8), (3.0, -1.0),
    (0.25, -1000.0), (7.5, -1e10), (-7.5, -1e10), (1e-10, 0.5), (300.0, 0.999999),
    (-300.0, 0.999999), (2.0, 0.999999999999), (1e5, 1e-3), (-1e5, -1e-3), (100.0, -1e5),
]
entry("hypergeometric_1F0", one_f0, ONE_F0)
for a, z in [(1.0, 0.5), (2.5, 0.3), (-0.5, 0.75), (3.0, -0.9)]:
    agrees("1F0", one_f0(M(a), M(z)), summed((a,), (), z), (a, z))

# 2F1 below 1. Positive parameters, where every term is positive; parameters of both signs, where
# the terms cancel; a lower parameter below 0; either side of -1, and far below it, where the
# function is continued, and with an upper parameter of 287, where one transformation overflows
# and the other does not, with one of 120, where the first gives the value and the second two of
# the derivatives, and with parameters of 1000 and 0.013, whose difference no double holds;
# near 1, where the series is slow; and polynomials inside the unit circle and below it, where the
# derivative in the parameter that ends the series is a series that does not end.
TWO_F1 = [
    (1.0, 1.0, 2.0, 0.5), (0.5, 0.5, 1.5, 0.25), (1.0, 2.0, 3.0, 0.9), (2.5, 1.5, 4.0, 0.99),
    (2.5, 1.5, 4.0, 0.999), (0.1, 0.2, 0.3, 0.7), (10.0, 20.0, 30.0, 0.5), (30.0, 40.0, 50.5, 0.95),
    (1e-8, 1.0, 1.0, 0.5), (1.0, 1.0, 1000.0, 0.999), (100.0, 1.0, 101.0, 0.5),
    (2.0, 3.0, 4.0, 0.0), (1.0, 2.0, 3.0, 1e-10), (3.0, 4.0, 5.0, -1e-12),
    (-0.5, 0.5, 1.0, 0.8), (-2.5, 3.0, 1.5, 0.6), (-10.5, 2.0, 3.0, 0.4), (3.0, -7.3, -2.5, 0.3),
    (-0.1, -0.2, -0.3, 0.5), (12.5, -6.5, 2.25, 0.7),
    (1.0, 1.0, 2.0, -1.0), (1.0, 1.0, 2.0, -0.5), (0.5, 1.0, 1.5, -1.0), (2.0, 3.0, 4.0, -3.0),
    (2.5, 1.5, 4.0, -50.0), (7.5, 1.32, 1.397, -204.0), (1.0, 2.0, 3.0, -5.0),
    (0.1, 0.2, 0.3, -1000.0), (2.0, 0.5, 5.0, -2e4), (-2.5, 3.0, 1.5, -0.7),
    (-0.5, -1.5, 2.5, -8.0), (3.0, -7.3, -2.5, -0.4), (20.0, 0.5, 30.0, -15.0),
    (4.0, 9.5, 2.5, -0.999), (4.0, 9.5, 2.5, -1.001), (287.5, 0.5, 206.25, -155.5),
    (10.0, 0.013, 1000.0, -1000.0), (-0.013, 10.0, 1000.0, -1000.0),
    (120.5, 3.5, 244.5, -375.0),
    (-2.0, 3.0, 4.0, 0.5), (-5.0, 2.5, 1.5, -0.9), (1.5, -3.0, 2.0, 0.3), (-10.0, 20.0, 3.0, 0.2),
    (-3.0, 2.5, 1.5, -4.0), (2.0, -4.0, 3.5, -1.0), (-6.0, 1.5, 2.5, -300.0),
]
entry("hypergeometric_2F1", two_f1, TWO_F1,
      scipy_fn=lambda a, b, c, z: sp.hyp2f1(a, b, c, z))
for a, b, c, z in TWO_F1:
    with mp.workdps(60):
        if 0 < abs(z) < 1:
            agrees("2F1", two_f1(M(a), M(b), M(c), M(z)), summed((a, b), (c,), z), (a, b, c, z))
        if z < 0:
            w = M(z) / (M(z) - 1)
            agrees("2F1 by Pfaff", two_f1(M(a), M(b), M(c), M(z)),
                   (1 - M(z)) ** (-M(a)) * two_f1(M(a), M(c) - M(b), M(c), w), (a, b, c, z))

# 2F1 at 1 (Gauss's sum, for c > a + b): near 1 with a lower parameter of 2000; large; of either
# sign; with c - a - b small, where it is large; 0, where c - b is a negative integer; and with
# c - a within 1e-3 of one, where the derivatives are the reciprocal of that distance.
AT_ONE = [
    (1.0, 1.0, 3.0), (0.5, 0.5, 1.5), (0.1, 0.2, 5.0), (1e-3, 1.5, 2000.0),
    (-0.0835, -1.752, 12.42), (2.5, 3.5, 6.5), (2.0, 3.0, 5.000001), (-0.5, -0.5, 1.0),
    (-2.5, 1.5, 0.5), (-1.5, -2.5, -0.75), (-3.3, 0.7, -1.2), (10.5, 20.25, 31.0),
    (300.0, 200.0, 600.0), (1.0, 2.0, 4.5), (0.25, 0.75, 3.0),
    (1.2757376764813353, -2.005630123542339, -0.7253226287016907), (1.5, 1e-9, 4.5),
]
entry("hypergeometric_2F1_at_one", two_f1_at_one, AT_ONE,
      scipy_fn=lambda a, b, c: sp.hyp2f1(a, b, c, 1.0))
for a, b, c in AT_ONE:
    with mp.workdps(60):
        gauss = mp.gammaprod([M(c), M(c) - M(a) - M(b)], [M(c) - M(a), M(c) - M(b)])
        assert abs(two_f1_at_one(M(a), M(b), M(c)) - gauss) <= mp.mpf("1e-40") * max(abs(gauss), 1)

# Polynomials, 2F1(-n, b; c; z), at every z: beyond 1, at 1, far below -1; with terms that cancel
# by ten digits; with a lower parameter that is a negative integer beyond the degree; and of
# degree 25 at 0.75, where the library declines the derivative in the parameter that ends it.
TWO_F1_POLYNOMIAL = [
    (2, 3.0, 4.0, 0.5), (3, 2.5, 1.5, 2.0), (5, 1.5, 2.5, 10.0), (4, 2.0, -7.0, 0.6),
    (4, 2.0, -7.0, 3.0), (10, 20.0, 3.0, 0.9), (20, 4.5, 2.5, 0.99), (30, 12.5, 7.5, -40.0),
    (3, 2.0, 5.0, 1.0), (50, 10.0, 12.0, 1.0), (6, 8.5, 2.0, 1.0), (2, 3.0, 4.0, -1.0),
    (1, 5.0, 3.0, 1e6), (0, 5.0, 3.0, 0.7), (8, -3.5, 2.5, 1.5), (40, 1.0, 1.0, 0.5),
    (25, 9.5, 4.0, 0.75),
]
entry("hypergeometric_2F1_polynomial", polynomial(2, 1), TWO_F1_POLYNOMIAL, real=[1, 2, 3])

# 3F2 inside the unit circle, where its series converges: the same kinds of points.
THREE_F2 = [
    (1.0, 1.0, 1.0, 2.0, 2.0, 0.5), (1.0, 2.0, 3.0, 4.0, 5.0, 0.9),
    (0.5, 1.5, 2.5, 3.5, 4.5, -0.8), (1.0, 1.0, 1.0, 2.0, 2.0, 0.99),
    (0.1, 0.2, 0.3, 0.4, 0.5, 0.7), (10.0, 20.0, 30.0, 40.5, 25.5, 0.6),
    (-0.5, 0.5, 1.5, 2.0, 3.0, -0.95), (-2.5, 3.0, 1.2, 1.5, -0.7, 0.4),
    (1.0, 2.0, 3.0, 4.0, 5.0, 1e-9), (1.0, 2.0, 3.0, 4.0, 5.0, 0.0),
    (2.0, 3.0, 4.0, 50.0, 60.0, -0.999), (-3.0, 2.0, 1.5, 2.5, 3.5, 0.8),
    (1.5, -2.0, 4.0, 0.5, 3.0, -0.6), (1.0, 1.0, 1.0, 2.0, 2.0, 0.999),
]
entry("hypergeometric_3F2", three_f2, THREE_F2)
for args in THREE_F2:
    with mp.workdps(60):
        if 0 < abs(args[5]) < 1:
            agrees("3F2", three_f2(*[M(x) for x in args]), summed(args[:3], args[3:5], args[5]),
                   args)

# Polynomials, 3F2(-n, a2, a3; b1, b2; z), at every z; those at 1 with a negative lower parameter
# are the ones a beta-binomial distribution function is made of. The last is one where the library
# declines the derivative in the parameter that ends it.
THREE_F2_POLYNOMIAL = [
    (3, 2.0, 1.5, 2.5, 3.5, 2.0), (5, 1.0, 4.5, 3.0, -7.5, 1.0), (10, 1.0, 6.5, 4.0, -15.25, 1.0),
    (4, 2.5, 3.5, 1.5, 2.5, -30.0), (8, 1.5, 2.5, 3.5, 4.5, 0.9), (2, 0.5, 0.25, 1.5, 2.5, 1e4),
    (0, 1.0, 2.0, 3.0, 4.0, 0.5), (20, 1.0, 30.5, 22.0, -40.5, 1.0), (6, 1.0, 2.0, 3.0, 4.0, -1.0),
    (21, 1.0, 5.5, 1.75, -37.5, -0.98),
]
entry("hypergeometric_3F2_polynomial", polynomial(3, 2), THREE_F2_POLYNOMIAL,
      real=[1, 2, 3, 4, 5])

# The other shapes: 0F1, 1F1, 1F2, 2F2 and 3F3, whose series converge everywhere, at arguments of
# both signs, the negative ones as far as the terms cancel by ten digits, and 1F1 with parameters
# of 500 and 0.013, whose difference no double holds; and 4F3 inside the unit circle.
P_F_Q = [
    (1.5, 2.0), (1.0, -30.0), (2.5, 400.0), (0.5, -100.0), (3.0, 0.0), (-1.5, 2.0),
    (1.0, 2.0, 0.5), (0.5, 1.5, -4.0), (2.5, 1.5, 30.0), (1.0, 2.0, -60.0), (-0.5, 0.5, 10.0),
    (10.0, 20.5, -100.0), (3.0, 7.0, 600.0), (-3.0, 2.5, 5.0), (0.3, -1.5, 2.0), (1e-5, 1.0, 1.0),
    (2.0, 9.0, -700.0), (0.013, 500.0, -600.0),
    (1.0, 1.5, 2.5, -20.0), (0.5, 1.5, 1.5, 3.0), (2.0, 3.0, 4.0, 100.0), (1.0, 2.0, 3.0, 0.0),
    (1.0, 1.0, 2.0, 2.0, -3.0), (0.5, 1.5, 2.5, 3.5, 10.0), (1.0, 2.0, 3.0, 4.0, -15.0),
    (1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 2.5), (0.5, 0.5, 0.5, 1.5, 1.5, 1.5, -5.0),
    (1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 0.5), (0.5, 1.5, 2.5, 3.5, 2.0, 3.0, 4.0, -0.9),
    (-2.0, 1.5, 2.5, 3.5, 2.0, 3.0, 4.0, 0.7),
]
entry("hypergeometric_pFq", p_f_q, P_F_Q)
for args in P_F_Q:
    p, q = PFQ_SHAPES[len(args)]
    with mp.workdps(60):
        if args[-1] != 0 and abs(args[-1]) <= 100:
            agrees("pFq", p_f_q(*[M(x) for x in args]), summed(args[:p], args[p:p + q], args[-1]),
                   args)

# Polynomials of the shapes whose series converges nowhere else, 2F0 and 3F1, and 4F3 on and
# beyond the unit circle. The first argument is the degree n, the first upper parameter being -n.
entry("hypergeometric_2F0_polynomial", polynomial(2, 0),
      [(3, 1.5, 0.2), (5, 2.0, -0.5), (4, 0.5, 3.0), (10, 1.0, -0.01), (0, 2.0, 5.0)],
      real=[1, 2])
entry("hypergeometric_3F1_polynomial", polynomial(3, 1),
      [(3, 1.5, 2.5, 2.0, 0.4), (6, 1.0, 2.0, 3.0, -2.0), (2, 0.5, 4.0, -3.5, 1.0)],
      real=[1, 2, 3, 4])
entry("hypergeometric_4F3_polynomial", polynomial(4, 3), [
    (4, 1.5, 2.5, 3.5, 2.0, 3.0, 4.0, 3.0), (6, 1.0, 1.0, 1.0, 2.0, 2.0, 2.0, -10.0),
    (3, 0.5, 1.5, 2.5, 1.0, 2.0, 3.0, 1.0), (12, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, -1.0),
], real=[1, 2, 3, 4, 5, 6, 7])

# ---- functions of a vector, as scalars ----------------------------------------------------------
vectors = [(1.5, -2.0, 3.25, 0.5), (1e8, 1e8 + 1, 1e8 + 2), (2.0,), (-0.3, 0.7)]
entry("mean", lambda *x: mp.fsum(x) / len(x), vectors, scipy_fn=lambda *x: np.mean(x))


def variance(*x):
    if len(x) == 1:
        return mp.mpf(0)
    m = mp.fsum(x) / len(x)
    return mp.fsum((t - m) ** 2 for t in x) / (len(x) - 1)


entry("variance", variance, [v for v in vectors if len(v) > 1],
      scipy_fn=lambda *x: np.var(x, ddof=1))
entry("sd", lambda *x: mp.sqrt(variance(*x)), [v for v in vectors if len(v) > 1],
      scipy_fn=lambda *x: np.std(x, ddof=1))
entry("prod", lambda *x: mp.fprod(x), vectors, scipy_fn=lambda *x: np.prod(x))
entry("norm1", lambda *x: mp.fsum(abs(t) for t in x), vectors)
entry("norm2", lambda *x: mp.sqrt(mp.fsum(t * t for t in x)), vectors + [(3e200, 4e200)],
      scipy_fn=lambda *x: np.linalg.norm(x))
entry("dot_self", lambda *x: mp.fsum(t * t for t in x), vectors)
entry("min", lambda *x: mp.mpf(min(x)), vectors, scipy_fn=lambda *x: np.min(x))
entry("max", lambda *x: mp.mpf(max(x)), vectors, scipy_fn=lambda *x: np.max(x))


def halves(fn):
    def apply(*x):
        k = len(x) // 2
        return fn(x[:k], x[k:])
    return apply


pairs = [(1.0, 2.0, 3.0, 4.0, 6.0, 8.0), (1e8, -1e8, 1e8 + 1, -1e8 + 3), (0.5, -0.25)]
entry("squared_distance", halves(lambda x, y: mp.fsum((a - b) ** 2 for a, b in zip(x, y))), pairs)
entry("distance", halves(lambda x, y: mp.sqrt(mp.fsum((a - b) ** 2 for a, b in zip(x, y)))), pairs,
      scipy_fn=halves(lambda x, y: float(np.linalg.norm(np.subtract(x, y)))))


def weighted(component):
    def apply(*x):
        return mp.fsum((i + 1) * component(x, i) for i in range(len(x)))
    return apply


def lse(x):
    """log sum exp, shifted by the first element: the same function, and for one element exactly
    that element, so that the derivative of a constant is exactly 0 rather than mpmath's noise."""
    return x[0] + mp.log(mp.fsum(mp.exp(t - x[0]) for t in x))


soft = [(1.0, 2.0, 3.0), (-1000.0, -1001.0, -999.5, -1000.25), (0.5,), (30.0, -30.0)]
entry("log_softmax", weighted(lambda x, i: x[i] - lse(x)), soft)
entry("softmax", weighted(lambda x, i: mp.exp(x[i] - lse(x))), soft)

(OUT / "scalar_functions.json").write_text(json.dumps({
    "provenance": f"mpmath {mp.__version__} at 50 significant digits, rounded to double; "
                  f"derivatives, and the second derivatives of gradient_conditioning, by "
                  f"mpmath.diff; SciPy {scipy.__version__} compared, not trusted",
    "functions": FUNCTIONS,
}, indent=1) + "\n")

for name, record in FUNCTIONS.items():
    gap = record.get("scipy_max_relative_difference")
    if gap is not None:
        print(f"{name:22s} SciPy differs from mpmath by at most {gap:.2e} relative")
