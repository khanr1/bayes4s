/*
 * Copyright 2026 bayes4s contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package bayes4s

import scala.annotation.targetName
import scala.reflect.ClassTag

/** Arithmetic on an abstract scalar, so that a log density is written once and read by several
  * interpreters: plain `Double` for values, a reverse-mode tape for gradients, dual numbers as an
  * exact oracle in the tests.
  *
  * The vectorised operations carry **default implementations in terms of the scalar ones**. That is
  * deliberate and it is what makes the tests meaningful: the defaults define what each primitive
  * means, the `Double` and `Dual` interpreters inherit them, and the reverse-mode interpreter
  * overrides them with versions that push a single node onto its tape. A suite then compares the
  * two, so an override that computed something else would be caught rather than trusted.
  *
  * `tag` is here rather than as a second context bound on every signature. An `IArray[A]` cannot be
  * built without knowing the runtime class of `A`, and the type class that knows how to add two
  * `A`s is the natural place to know what an `A` is: it keeps `DiffFn.apply[A: Real]` and every
  * model free of a bound that says nothing about the mathematics.
  * **Example.** A log density written once against `Real[A]`, then read two ways. Nothing here
  * mentions a derivative, and nothing here is written twice:
  *
  * ```scala
  * /** A Gaussian log density, summed over observations, with a Gaussian prior on the location.
  *   *
  *   * `ad` knows nothing about distributions — `LogDensity` lives a module above — so this is the
  *   * arithmetic itself, which is what `Real[A]` is for.
  *   */
  * def target(y: IArray[Double]): DiffFn = new DiffFn:
  *   def apply[A: Real](q: IArray[A]): A =
  *     val r = Real[A]
  *     val mu = q(0)
  *     val logSigma = q(1)
  *     val sigma = r.exp(logSigma)
  *     // `normalSum` is one node of the gradient tape whatever the length of `y`; the same sum
  *     // written as a loop is a node per observation.
  *     val likelihood = r.normalSum(y, r.filled(y.length)(mu), sigma)
  *     val prior = r.times(r.const(-0.5), r.times(mu, mu))
  *     r.plus(likelihood, prior)
  *
  * val observed = IArray(1.2, 0.8, 1.9, 1.1)
  *
  * // The `Double` interpreter: a number, with no tape at all.
  * val value: Double = Reverse.value(target(observed), IArray(1.0, 0.0))
  *
  * // The same text read by a reverse-mode tape: the value and every partial derivative.
  * val gradient: ValueAndGradient = Reverse.valueAndGradient(target(observed), IArray(1.0, 0.0))
  * val partials: IArray[Double] = gradient.gradient
  * ```
  *
  * **Example.** The two primitives a multilevel model needs. `vectorOf` builds a vector of the
  * interpreter's own scalar, and `gather` gives every observation its cluster's parameter at no
  * cost on the tape — its adjoint accumulates over a cluster's observations in one pass:
  *
  * ```scala
  * def clustered[A: Real](mu: A, tau: A, z: IArray[A], cluster: IArray[Int], y: IArray[Double]): A =
  *   val r = Real[A]
  *   val levels = r.vectorOf(z.length)(j => r.plus(mu, r.times(tau, z(j))))
  *   val standardised = r.sum(r.vectorOf(z.length)(j => r.times(r.const(-0.5), r.times(z(j), z(j)))))
  *   r.plus(r.normalSum(y, r.gather(levels, cluster), r.const(1.0)), standardised)
  * ```
  *
  * **Example.** A function the trait does not have, added with its derivative. The caller computes
  * the value and the partial derivatives from the arguments' values; `primitive1`, `primitive2`
  * and `primitiveN` make one primitive of them in every interpreter — the value alone for
  * `Double`, one node for the tape:
  *
  * ```scala
  * // log(cosh(x)), which overflows as written beyond 710; its derivative is tanh(x).
  * def logCosh[A: Real](a: A): A =
  *   val r = Real[A]
  *   val x = r.value(a)
  *   val abs = math.abs(x)
  *   r.primitive1(a, abs + math.log1p(math.exp(-2.0 * abs)) - math.log(2.0), math.tanh(x))
  *
  * // log(e^a + e^b), with a partial in each argument.
  * def logAddExp[A: Real](a: A, b: A): A =
  *   val r = Real[A]
  *   val (x, y) = (r.value(a), r.value(b))
  *   val m = math.max(x, y)
  *   val v = m + math.log(math.exp(x - m) + math.exp(y - m))
  *   r.primitive2(a, b, v, math.exp(x - v), math.exp(y - v))
  *
  * // Half the sum of squares, one node whatever the length.
  * def halfSquares[A: Real](xs: IArray[A]): A =
  *   val r = Real[A]
  *   val vs = xs.map(r.value)
  *   r.primitiveN(xs.length, i => xs(i), 0.5 * vs.map(v => v * v).sum, i => vs(i))
  * ```
  *
  * **Example.** Stan's scalar functions are members, each with its derivative, so a model calls them
  * as it calls `exp` (docs/design.md, D-181):
  *
  * ```scala
  * // The skew-normal distribution function, Phi(x) - 2 T(x, alpha), differentiable in both.
  * def skewNormalCdf[A: Real](x: A, alpha: A): A =
  *   val r = Real[A]
  *   r.minus(r.phi(x), r.times(r.const(2.0), r.owensT(x, alpha)))
  *
  * // Two unit normals mixed in the proportion theta, summed over the observations.
  * def mixture[A: Real](theta: A, mu1: A, mu2: A, y: IArray[Double]): A =
  *   val r = Real[A]
  *   def gaussian(obs: Double, mu: A): A = r.times(r.const(-0.5), r.square(r.minus(r.const(obs), mu)))
  *   r.sum(r.vectorOf(y.length)(i => r.logMix(theta, gaussian(y(i), mu1), gaussian(y(i), mu2))))
  *
  * // The mean of the positive parts: the gradient reaches only the elements above zero.
  * def positiveMean[A: Real](xs: IArray[A]): A =
  *   val r = Real[A]
  *   r.mean(r.vectorOf(xs.length)(i => r.fmax(xs(i), r.const(0.0))))
  *
  * // W0(x) solves w e^w = x; at x = 1 it is 0.567..., with the derivative W / (x (1 + W)).
  * val w0: DiffFn = new DiffFn:
  *   def apply[A: Real](q: IArray[A]): A = Real[A].lambertW0(q(0))
  * val omega: ValueAndGradient = Reverse.valueAndGradient(w0, IArray(1.0))
  *
  * // The chance that a Beta(a, b) proportion is below 0.3, with its derivatives in both shapes.
  * val below: DiffFn = new DiffFn:
  *   def apply[A: Real](q: IArray[A]): A = Real[A].incBeta(q(0), q(1), Real[A].const(0.3))
  * val atShapes: ValueAndGradient = Reverse.valueAndGradient(below, IArray(2.0, 5.0))
  *
  * // The chance that a Poisson count of mean z is below n: Q(n, z), differentiable in z.
  * def poissonBelow[A: Real](n: Int, z: A): A = Real[A].gammaQ(Real[A].const(n.toDouble), z)
  *
  * // The von Mises log density of an angle: its normaliser is log I_0 of the concentration, and
  * // the gradient in the concentration comes with it.
  * def vonMises[A: Real](angle: Double, mean: A, concentration: A): A =
  *   val r = Real[A]
  *   val normaliser = r.logModifiedBesselFirstKind(r.const(0.0), concentration)
  *   r.minus(
  *     r.times(concentration, r.cos(r.minus(r.const(angle), mean))),
  *     r.plus(r.const(math.log(2.0 * math.Pi)), normaliser)
  *   )
  *
  * // asin(x) = x 2F1(1/2, 1/2; 3/2; x²): Gauss's function, differentiable in its parameters too.
  * def arcsine[A: Real](x: A): A =
  *   val r = Real[A]
  *   r.times(x, r.hypergeometric2F1(r.const(0.5), r.const(0.5), r.const(1.5), r.square(x)))
  *
  * // The moment generating function of a Beta(a, b) proportion at t is Kummer's 1F1(a; a + b; t),
  * // with its derivatives in both shapes.
  * def betaMgf[A: Real](a: A, b: A, t: Double): A =
  *   val r = Real[A]
  *   r.hypergeometricPFq(r.vectorOf(1)(_ => a), r.vectorOf(1)(_ => r.plus(a, b)), r.const(t))
  * ```
  */
trait Real[A]:

  /** The runtime class of `A`, needed by every operation that returns a vector. */
  def tag: ClassTag[A]

  def const(x: Double): A
  def value(a: A): Double

  def plus(a: A, b: A): A
  def minus(a: A, b: A): A
  def times(a: A, b: A): A
  def div(a: A, b: A): A
  def negate(a: A): A

  def exp(a: A): A
  def expm1(a: A): A
  def log(a: A): A
  def log1p(a: A): A
  def sqrt(a: A): A
  def pow(a: A, p: Double): A

  def invLogit(a: A): A
  def logInvLogit(a: A): A
  def log1mInvLogit(a: A): A
  def log1pExp(a: A): A
  def lgamma(a: A): A

  /** log B(a, b), a primitive rather than three `lgamma`s.
    *
    * The three cancel: at a concentration of 1e6 the two large terms agree to seven digits and
    * `lgamma(a) + lgamma(b) - lgamma(a + b)` keeps nine of the twelve this library asserts. The
    * negative binomial and the beta-binomial are written through it, as the law layer is, and the
    * LKJ constant is a sum of these. Every interpreter implements it, so the well-conditioned
    * value is the one every interpreter sees.
    */
  def lbeta(a: A, b: A): A

  // --- the hook: a function with a known derivative, as a primitive ------------------------

  /** One argument: `result` is the function's value at `a`, `partial` its derivative there.
    *
    * The caller computes both from `value(a)`. `Double` returns `result`; the tape records one
    * node with one edge; the dual-number oracle applies the chain rule. The derivative is the
    * caller's, typed once: the hook only wires it, which is why a function added this way is
    * checked against central differences as well as against the oracle (docs/design.md, D-180).
    */
  def primitive1(a: A, result: Double, partial: Double): A

  /** Two arguments, with the partial derivative in each. */
  def primitive2(a: A, b: A, result: Double, pa: Double, pb: Double): A

  /** Any number of arguments, as one node: `parentAt(i)` is the `i`-th argument and
    * `partialAt(i)` the partial derivative in it, for `i` below `count`. The shape is the tape's
    * own, so a caller with several groups of arguments indexes into them rather than copying
    * them into one array.
    */
  def primitiveN(count: Int, parentAt: Int => A, result: Double, partialAt: Int => Double): A

  /** Whether this interpreter reads partial derivatives. Only `Double` does not, so a function
    * whose derivative costs more than its value can skip it on the value-only path.
    */
  def wantsPartials: Boolean = true

  // --- Stan's scalar functions (docs/design.md, D-181) --------------------------------------
  //
  // Concrete, every one: a composition of the primitives above, or one primitive through the
  // hook, so an interpreter has them all once it has the hook. A derivative typed here is held
  // to mpmath's differentiation of the function and to central differences (ScalarFunctionsSuite).

  /** One primitive of `f`, with `df(x, f(x))` as its derivative, which `Double` never computes. */
  final protected def lift1(a: A)(f: Double => Double)(df: (Double, Double) => Double): A =
    val x = value(a)
    val fx = f(x)
    primitive1(a, fx, if wantsPartials then df(x, fx) else 0.0)

  // branching on the value: a kink is Stan Math's convention, and a constant costs no edge

  /** `|a|`, Stan's `abs`: `a` itself above zero, `-a` below, a constant 0 at zero (its derivative
    * there is Stan's 0) and `NaN` with a `NaN` derivative at `NaN` (rev/fun/fabs.hpp).
    */
  def abs(a: A): A =
    val x = value(a)
    if x > 0.0 then a
    else if x < 0.0 then negate(a)
    else if x == 0.0 then const(0.0)
    else primitive1(a, Double.NaN, Double.NaN)

  /** The smaller of two, Stan's `fmin`: the other one when one is `NaN`, the second on a tie. */
  def fmin(a: A, b: A): A =
    val x = value(a)
    val y = value(b)
    if x.isNaN then if y.isNaN then primitive2(a, b, Double.NaN, Double.NaN, Double.NaN) else b
    else if y.isNaN then a
    else if x < y then a
    else b

  /** The larger of two, Stan's `fmax`: the other one when one is `NaN`, the second on a tie. */
  def fmax(a: A, b: A): A =
    val x = value(a)
    val y = value(b)
    if x.isNaN then if y.isNaN then primitive2(a, b, Double.NaN, Double.NaN, Double.NaN) else b
    else if y.isNaN then a
    else if x > y then a
    else b

  /** The positive difference, Stan's `fdim`: a constant 0 where `a <= b`, `a - b` elsewhere,
    * `NaN` included (rev/fun/fdim.hpp).
    */
  def fdim(a: A, b: A): A =
    if value(a) <= value(b) then const(0.0) else minus(a, b)

  /** The remainder of `a / b` truncated toward zero, as C's `fmod`, Stan's `fmod`; its partial in
    * `b` is `-trunc(a / b)` (rev/fun/fmod.hpp).
    */
  def fmod(a: A, b: A): A =
    val x = value(a)
    val y = value(b)
    primitive2(a, b, x % y, 1.0, if wantsPartials then -Elementary.trunc(x / y) else 0.0)

  /** Stan's `step`: 0 below zero, 1 otherwise, `NaN` included, as a constant. */
  def step(a: A): A = const(if value(a) < 0.0 then 0.0 else 1.0)

  /** Stan's `int_step`: 1 above zero, 0 otherwise, `NaN` included. */
  def intStep(a: A): Int = if value(a) > 0.0 then 1 else 0

  /** The largest integer not above `a`, as a constant: Stan's `floor`. */
  def floor(a: A): A = const(math.floor(value(a)))

  /** The smallest integer not below `a`, as a constant: Stan's `ceil`. */
  def ceil(a: A): A = const(math.ceil(value(a)))

  /** The nearest integer, halves away from zero, as a constant: Stan's `round`. */
  def round(a: A): A = const(Elementary.round(value(a)))

  /** The integer part, toward zero, as a constant: Stan's `trunc`. */
  def trunc(a: A): A = const(Elementary.trunc(value(a)))

  // powers and logarithms

  /** `a²`, Stan's `square`. */
  def square(a: A): A = times(a, a)

  /** `1 / a`, Stan's `inv`. */
  def inv(a: A): A = div(const(1.0), a)

  /** `1 / sqrt(a)`, Stan's `inv_sqrt`. */
  def invSqrt(a: A): A = div(const(1.0), sqrt(a))

  /** `1 / a²`, Stan's `inv_square`, with its derivative `-2 r / a` written from the value `r`: as
    * `1 / (a a)` composed, the derivative of `1/u` at `u = 1e200` underflows, and at `a = 1e100`
    * the gradient would be 0 rather than -2e-300.
    */
  def invSquare(a: A): A = lift1(a)(x => 1.0 / (x * x))((x, r) => -2.0 * r / x)

  /** The real cube root, Stan's `cbrt`. */
  def cbrt(a: A): A = lift1(a)(math.cbrt)((_, r) => 1.0 / (3.0 * r * r))

  /** `sqrt(a² + b²)` without overflow, Stan's `hypot`; its partials at the origin are Stan's 0/0
    * (rev/fun/hypot.hpp).
    */
  def hypot(a: A, b: A): A =
    val x = value(a)
    val y = value(b)
    val h = math.hypot(x, y)
    if wantsPartials then primitive2(a, b, h, x / h, y / h) else primitive2(a, b, h, 0.0, 0.0)

  /** `2^a`, Stan's `exp2`, exact where the result is a power of two. */
  def exp2(a: A): A = lift1(a)(x => math.pow(2.0, x))((_, r) => r * Real.Ln2)

  /** The base-2 logarithm, Stan's `log2`, exact at the powers of two. */
  def log2(a: A): A = lift1(a)(Real.log2)((x, _) => 1.0 / (x * Real.Ln2))

  /** The base-10 logarithm, Stan's `log10`. */
  def log10(a: A): A = lift1(a)(math.log10)((x, _) => 1.0 / (x * Real.Ln10))

  /** `log(1 - a)`, Stan's `log1m`. */
  def log1m(a: A): A = log1p(negate(a))

  /** `a log b`, and 0 where both are 0: Stan's `lmultiply`. At `(0, 0)` its partials are Stan's,
    * `log 0` and `0/0` (rev/fun/lmultiply.hpp).
    */
  def lmultiply(a: A, b: A): A =
    val x = value(a)
    val y = value(b)
    val result = if x == 0.0 && y == 0.0 then 0.0 else x * math.log(y)
    if wantsPartials then primitive2(a, b, result, math.log(y), x / y)
    else primitive2(a, b, result, 0.0, 0.0)

  /** `a b + c` with one rounding, Stan's `fma`. */
  def fma(a: A, b: A, c: A): A =
    val x = value(a)
    val y = value(b)
    primitiveN(
      3,
      i => if i == 0 then a else if i == 1 then b else c,
      java.lang.Math.fma(x, y, value(c)),
      i => if i == 0 then y else if i == 1 then x else 1.0
    )

  /** `a 2^n`, exactly, Stan's `ldexp`. */
  def ldexp(a: A, n: Int): A =
    lift1(a)(x => java.lang.Math.scalb(x, n))((_, _) => java.lang.Math.scalb(1.0, n))

  // trigonometric and hyperbolic

  /** Stan's `sin`. */
  def sin(a: A): A = lift1(a)(math.sin)((x, _) => math.cos(x))

  /** Stan's `cos`. */
  def cos(a: A): A = lift1(a)(math.cos)((x, _) => -math.sin(x))

  /** Stan's `tan`. */
  def tan(a: A): A = lift1(a)(math.tan)((_, t) => 1.0 + t * t)

  /** Stan's `asin`. */
  def asin(a: A): A = lift1(a)(math.asin)((x, _) => 1.0 / math.sqrt((1.0 - x) * (1.0 + x)))

  /** Stan's `acos`. */
  def acos(a: A): A = lift1(a)(math.acos)((x, _) => -1.0 / math.sqrt((1.0 - x) * (1.0 + x)))

  /** Stan's `atan`. */
  def atan(a: A): A = lift1(a)(math.atan)((x, _) => 1.0 / (1.0 + x * x))

  /** The angle of the point `(x, y)`, Stan's `atan2(y, x)`. */
  def atan2(y: A, x: A): A =
    val vy = value(y)
    val vx = value(x)
    val angle = math.atan2(vy, vx)
    if !wantsPartials then primitive2(y, x, angle, 0.0, 0.0)
    else
      val h = math.hypot(vx, vy)
      primitive2(y, x, angle, vx / h / h, -vy / h / h)

  /** Stan's `sinh`. */
  def sinh(a: A): A = lift1(a)(math.sinh)((x, _) => math.cosh(x))

  /** Stan's `cosh`. */
  def cosh(a: A): A = lift1(a)(math.cosh)((x, _) => math.sinh(x))

  /** Stan's `tanh`. */
  def tanh(a: A): A = lift1(a)(math.tanh) { (x, _) =>
    val c = math.cosh(x)
    1.0 / (c * c)
  }

  /** Stan's `asinh`. */
  def asinh(a: A): A = lift1(a)(Elementary.asinh)((x, _) => 1.0 / math.hypot(1.0, x))

  /** Stan's `acosh`, `NaN` below 1. */
  def acosh(a: A): A =
    lift1(a)(Elementary.acosh)((x, _) => 1.0 / (math.sqrt(x - 1.0) * math.sqrt(x + 1.0)))

  /** Stan's `atanh`, `±Inf` at `±1` and `NaN` beyond. */
  def atanh(a: A): A = lift1(a)(Elementary.atanh)((x, _) => 1.0 / ((1.0 - x) * (1.0 + x)))

  // the normal distribution, the error function and their relatives

  /** Stan's `erf`. */
  def erf(a: A): A =
    lift1(a)(Special.erf)((x, _) => Real.TwoOverSqrtPi * Special.expNegativeSquare(x))

  /** Stan's `erfc`, which keeps its digits where `1 - erf` would not. */
  def erfc(a: A): A =
    lift1(a)(Special.erfc)((x, _) => -Real.TwoOverSqrtPi * Special.expNegativeSquare(x))

  /** The inverse of [[erfc]], Stan's `inv_erfc`. */
  def invErfc(a: A): A =
    lift1(a)(Special.invErfc)(Special.invErfcDerivative)

  /** The standard normal cumulative distribution function, Stan's `Phi`. */
  def phi(a: A): A =
    lift1(a)(Special.phi)((x, _) => Special.gaussianKernel(x) / Real.SqrtTwoPi)

  /** Stan's `Phi_approx`: `inv_logit(0.07056 a³ + 1.5976 a)`, the logistic approximation of
    * [[phi]] of Bowling et al. (2009), as Stan writes it (prim/fun/Phi_approx.hpp).
    */
  def phiApprox(a: A): A =
    invLogit(plus(times(const(0.07056), pow(a, 3.0)), times(const(1.5976), a)))

  /** The standard normal quantile, Stan's `inv_Phi` and `std_normal_qf`. */
  def invPhi(a: A): A =
    lift1(a)(Special.invPhi)(Special.invPhiDerivative)

  /** The standard normal quantile of a log probability, Stan's `std_normal_log_qf`. */
  def stdNormalLogQf(a: A): A =
    lift1(a)(Special.stdNormalLogQf)(Special.stdNormalLogQfDerivative)

  /** `1 - exp(-exp(a))`, the inverse of the complementary log-log link, Stan's `inv_cloglog`,
    * written so that the left tail keeps its digits: `-expm1(-exp(a))`.
    */
  def invCloglog(a: A): A = negate(expm1(negate(exp(a))))

  /** `log(inv_logit(a) - inv_logit(b))`, for `a > b`: Stan's `log_inv_logit_diff`, and
    * `-log1p_exp(b)` at `a = +Inf` as Stan has it (prim/fun/log_inv_logit_diff.hpp).
    *
    * Stan writes `a - log1p_exp(a) + log1m_exp(b - a) - log1p_exp(b)`, whose first two terms
    * cancel when `a` is large: at `(30, -30)` it is 0.6% off. The same sum is written here as
    * `log_inv_logit(a) + log1m_exp(b - a) + log1m_inv_logit(b)`, three terms that do not cancel.
    */
  def logInvLogitDiff(a: A, b: A): A =
    if value(a) == Double.PositiveInfinity then negate(log1pExp(b))
    else plus(plus(logInvLogit(a), log1mExp(minus(b, a))), log1mInvLogit(b))

  /** The log of the mixture `theta e^lp1 + (1 - theta) e^lp2`, Stan's `log_mix`. `NaN` when
    * `theta` is outside `[0, 1]`; at 0 or 1, the other density alone, with finite partials.
    */
  def logMix(theta: A, lp1: A, lp2: A): A =
    val t = value(theta)
    if !(t >= 0.0 && t <= 1.0) then const(Double.NaN)
    else
      val l1 = value(lp1)
      val l2 = value(lp2)
      // Shifted by the larger density of positive weight, an argument and so exact: `l - m` is
      // then exact where the two are close, and the weights `e^(l - m) / S` keep their digits
      // where `e^(l - v)` would not, `v` carrying half an ulp of itself (513 u at v = -700).
      val m = if t == 0.0 then l2 else if t == 1.0 then l1 else math.max(l1, l2)
      val (v, partials) =
        if m.isNaN || m.isInfinite then
          val v = Real.logSumExp2(math.log(t) + l1, math.log1p(-t) + l2)
          val w1 = math.exp(l1 - v)
          val w2 = math.exp(l2 - v)
          (v, IArray(w1 - w2, t * w1, (1.0 - t) * w2))
        else
          val d1 = math.expm1(l1 - m)
          val d2 = math.expm1(l2 - m)
          val e1 = math.exp(l1 - m)
          val e2 = math.exp(l2 - m)
          // S, a sum of positive terms, divides the partials. Its log is log1p(S - 1) while S is
          // above 1/2, where S - 1 is a sum of terms at most 0 and keeps the digits `log S` loses
          // for a mixture near 0; below 1/2, `1 + (S - 1)` would cancel, and `log S` does not.
          val s = (if t > 0.0 then t * e1 else 0.0) + (if t < 1.0 then (1.0 - t) * e2 else 0.0)
          val below = (if t > 0.0 then t * d1 else 0.0) + (if t < 1.0 then (1.0 - t) * d2 else 0.0)
          (
            m + (if below > -0.5 then math.log1p(below) else math.log(s)),
            IArray(
              (d1 - d2) / s,
              if t == 0.0 then 0.0 else t * e1 / s,
              if t == 1.0 then 0.0 else (1.0 - t) * e2 / s
            )
          )
      primitiveN(
        3,
        i => if i == 0 then theta else if i == 1 then lp1 else lp2,
        v,
        i => if wantsPartials then partials(i) else 0.0
      )

  /** The log of the mixture `sum theta_i e^lambda_i`, Stan's `log_mix` of two vectors. `NaN` when
    * the lengths differ, a vector is empty, or a weight is outside `[0, 1]`.
    */
  def logMix(theta: IArray[A], lambda: IArray[A]): A =
    val k = theta.length
    val ts = theta.map(value)
    if k == 0 || lambda.length != k || !ts.forall(t => t >= 0.0 && t <= 1.0) then const(Double.NaN)
    else
      val ls = lambda.map(value)
      // Shifted by the largest density of positive weight, exact, as the two-component form is.
      val positive = (0 until k).filter(i => ts(i) > 0.0)
      val m = positive.foldLeft(Double.NegativeInfinity)((largest, i) => math.max(largest, ls(i)))
      val (v, ws) =
        if positive.isEmpty || m.isNaN || m.isInfinite then
          val v = LogExp.logSumExp(IArray.tabulate(k)(i => math.log(ts(i)) + ls(i)))
          (v, IArray.tabulate(k)(i => math.exp(ls(i) - v)))
        else
          val es = IArray.tabulate(k)(i => math.exp(ls(i) - m))
          val s = positive.foldLeft(0.0)((total, i) => total + ts(i) * es(i))
          (m + math.log(s), IArray.tabulate(k)(i => es(i) / s))
      primitiveN(
        2 * k,
        i => if i < k then theta(i) else lambda(i - k),
        v,
        i =>
          if !wantsPartials then 0.0
          else if i < k then ws(i)
          else if ts(i - k) == 0.0 then 0.0
          else ts(i - k) * ws(i - k)
      )

  /** The log loss of predicting `yHat` for an outcome `y` in {0, 1}, Stan's `binary_log_loss`:
    * `-log(yHat)` where `y` is not 0, `-log(1 - yHat)` where it is.
    */
  def binaryLogLoss(y: Int, yHat: A): A =
    if y != 0 then negate(log(yHat)) else negate(log1m(yHat))

  /** `log(a / (1 - a))`, Stan's `logit`; the value is [[LogExp.logit]]'s. */
  def logit(a: A): A = lift1(a)(LogExp.logit)((p, _) => 1.0 / (p * (1.0 - p)))

  /** `log(1 - exp(a))`, Stan's `log1m_exp`; the value is [[LogExp.log1mExp]]'s. */
  def log1mExp(a: A): A = lift1(a)(LogExp.log1mExp)((x, _) => -1.0 / math.expm1(-x))

  /** `log(exp(a) - exp(b))`, Stan's `log_diff_exp`: `-Inf` where they are equal, `NaN` where
    * `a < b`; the value is [[LogExp.logDiffExp]]'s, the partials Stan's (rev/fun/log_diff_exp.hpp).
    */
  def logDiffExp(a: A, b: A): A =
    val x = value(a)
    val y = value(b)
    val result = LogExp.logDiffExp(x, y)
    if wantsPartials then
      primitive2(a, b, result, -1.0 / math.expm1(y - x), -1.0 / math.expm1(x - y))
    else primitive2(a, b, result, 0.0, 0.0)

  // gamma and its relatives

  /** The gamma function, Stan's `tgamma`. */
  def tgamma(a: A): A = lift1(a)(Special.tgamma)((x, g) => g * Special.digamma(x))

  /** The derivative of [[lgamma]], Stan's `digamma`. */
  def digamma(a: A): A = lift1(a)(Special.digamma)((x, _) => Special.trigamma(x))

  /** The derivative of [[digamma]], Stan's `trigamma`. */
  def trigamma(a: A): A = lift1(a)(Special.trigamma)((x, _) => Special.tetragamma(x))

  /** The log of the multivariate gamma function of dimension `k`, Stan's `lmgamma`:
    * `k (k - 1) log(pi) / 4 + sum_j lgamma(a + (1 - j) / 2)`, `j` from 1 to `k`. `NaN` for a
    * negative `k`.
    */
  def lmgamma(k: Int, a: A): A =
    if k < 0 then const(Double.NaN)
    else if k == 0 then const(0.0)
    else
      val terms = vectorOf(k)(j => if j == 0 then lgamma(a) else lgamma(plus(a, const(-0.5 * j))))
      plus(const(k.toDouble * (k - 1) * Real.LogPi / 4.0), sum(terms))

  /** The beta function, Stan's `beta`: `exp(lbeta(a, b))`, with the partials
    * `B (psi(a) - psi(a + b))` and `B (psi(b) - psi(a + b))` each computed as one difference, which
    * keeps its digits when one argument is far smaller than the other.
    */
  def beta(a: A, b: A): A =
    val x = value(a)
    val y = value(b)
    val result = math.exp(Special.lbeta(x, y))
    if !wantsPartials then primitive2(a, b, result, 0.0, 0.0)
    else
      primitive2(
        a,
        b,
        result,
        -result * Special.digammaDifference(x, y),
        -result * Special.digammaDifference(y, x)
      )

  /** The log of the generalised binomial coefficient, Stan's `lchoose`; the value is
    * [[Special.lchoose]]'s, and the partials Stan's, `psi(n + 1) - psi(n - k + 1)` and
    * `psi(n - k + 1) - psi(k + 1)`, each computed as one difference so that it keeps its digits.
    */
  def lchoose(n: A, k: A): A =
    val x = value(n)
    val y = value(k)
    val result = Special.lchoose(x, y)
    if result.isNaN then const(Double.NaN)
    else if !wantsPartials then primitive2(n, k, result, 0.0, 0.0)
    else
      val dn =
        if x == -1.0 then if y == 0.0 then 0.0 else Double.NegativeInfinity
        else Special.digammaDifference(x + 1.0 - y, y)
      val dk =
        if y == 0.0 && x == -1.0 then Double.NegativeInfinity
        else if y == -1.0 then Double.PositiveInfinity
        else Special.digammaDifference(y + 1.0, x - 2.0 * y)
      primitive2(n, k, result, dn, dk)

  /** `a (a - 1) ... (a - n + 1)`, Stan's `falling_factorial`; 1 for `n = 0`, `NaN` for `n < 0`. */
  def fallingFactorial(a: A, n: Int): A =
    if n < 0 || value(a).isNaN then const(Double.NaN)
    else if n == 0 then const(1.0)
    else (1 until n).foldLeft(a)((product, i) => times(product, minus(a, const(i.toDouble))))

  /** `a (a + 1) ... (a + n - 1)`, Stan's `rising_factorial`; 1 for `n = 0`, `NaN` for `n < 0`. */
  def risingFactorial(a: A, n: Int): A =
    if n < 0 || value(a).isNaN then const(Double.NaN)
    else if n == 0 then const(1.0)
    else (1 until n).foldLeft(a)((product, i) => times(product, plus(a, const(i.toDouble))))

  /** `lgamma(a + 1) - lgamma(a - n + 1)`, Stan's `log_falling_factorial`, for `a > 0`. Written as
    * `lgamma(n) - lbeta(a - n + 1, n)` where both arguments of `lbeta` are positive, which does not
    * cancel when `a` is large.
    */
  def logFallingFactorial(a: A, n: A): A =
    val x = value(a)
    val m = value(n)
    if x.isNaN || m.isNaN || x <= 0.0 then const(Double.NaN)
    else
      val c = x - m + 1.0
      val result =
        if c > 0.0 && m > 0.0 then Special.lgamma(m) - Special.lbeta(c, m)
        else Special.lgamma(x + 1.0) - Special.lgamma(c)
      if wantsPartials then
        primitive2(a, n, result, Special.digammaDifference(c, m), Special.digamma(c))
      else primitive2(a, n, result, 0.0, 0.0)

  /** `lgamma(a + n) - lgamma(a)`, Stan's `log_rising_factorial`, for `a > 0`. Written as
    * `lgamma(n) - lbeta(a, n)` where `n` is positive, which does not cancel when `a` is large.
    */
  def logRisingFactorial(a: A, n: A): A =
    val x = value(a)
    val m = value(n)
    if x.isNaN || m.isNaN || x <= 0.0 then const(Double.NaN)
    else
      val result =
        if m > 0.0 then Special.lgamma(m) - Special.lbeta(x, m)
        else Special.lgamma(x + m) - Special.lgamma(x)
      if wantsPartials then
        primitive2(a, n, result, Special.digammaDifference(x, m), Special.digamma(x + m))
      else primitive2(a, n, result, 0.0, 0.0)

  // Lambert W and Owen's T

  /** The principal branch of the Lambert W function, Stan's `lambert_w0`; its derivative is
    * `W / (x (1 + W))`, 1 at 0 and `+Inf` at the branch point, with `1 + W` from the series near
    * the branch so that it keeps its digits.
    */
  def lambertW0(a: A): A =
    lift1(a)(Special.lambertW0) { (x, w) =>
      if x == 0.0 then 1.0 else w / (x * Special.lambertOnePlusW(x, w))
    }

  /** The lower branch of the Lambert W function, Stan's `lambert_wm1`; its derivative is
    * `W / (x (1 + W))`, `-Inf` at the branch point and at 0.
    */
  def lambertWm1(a: A): A =
    lift1(a)(Special.lambertWm1) { (x, w) =>
      if w == -1.0 || x == 0.0 then Double.NegativeInfinity
      else w / (x * Special.lambertOnePlusW(x, w))
    }

  /** Owen's T function, Stan's `owens_t`, with its partials `-phi(h) erf(a h / sqrt 2) / 2` and
    * `exp(-h² (1 + a²) / 2) / (2 pi (1 + a²))`.
    */
  def owensT(h: A, a: A): A =
    val x = value(h)
    val y = value(a)
    val result = Special.owensT(x, y)
    if !wantsPartials then primitive2(h, a, result, 0.0, 0.0)
    else
      val dh =
        if x == 0.0 then 0.0
        else -Special.gaussianKernel(x) / Real.SqrtTwoPi * Special.erf(y * x / math.sqrt(2.0)) / 2.0
      val da =
        if y.isInfinite then 0.0
        else
          Special.gaussianKernel(x) * Special.gaussianKernel(
            x * y
          ) / (2.0 * math.Pi * (1.0 + y * y))
      primitive2(h, a, result, dh, da)

  // functions of a vector: Stan returns a value on an empty one where it has one, NaN otherwise

  /** The arithmetic mean, Stan's `mean`; `NaN` for an empty vector. */
  def mean(xs: IArray[A]): A =
    if xs.length == 0 then const(Double.NaN) else div(sum(xs), const(xs.length.toDouble))

  /** The sample variance, divided by `n - 1`, Stan's `variance`: 0 for one element, `NaN` for
    * none. Two passes, the mean first, so that a large common offset does not cancel the digits.
    */
  def variance(xs: IArray[A]): A =
    xs.length match
      case 0 => const(Double.NaN)
      case 1 => const(0.0)
      case n =>
        val m = mean(xs)
        div(sum(vectorOf(n)(i => square(minus(xs(i), m)))), const(n - 1.0))

  /** The sample standard deviation, Stan's `sd`: 0 for one element, `NaN` for none. */
  def sd(xs: IArray[A]): A =
    xs.length match
      case 0 => const(Double.NaN)
      case 1 => const(0.0)
      case _ => sqrt(variance(xs))

  /** The product, Stan's `prod`; 1 for an empty vector. */
  def prod(xs: IArray[A]): A =
    if xs.length == 0 then const(1.0)
    else (1 until xs.length).foldLeft(xs(0))((product, i) => times(product, xs(i)))

  /** The smallest element, Stan's `min`: `+Inf` for an empty vector, the first `NaN` if there is
    * one, the first smallest otherwise, which then carries the gradient.
    */
  def min(xs: IArray[A]): A =
    if xs.length == 0 then const(Double.PositiveInfinity)
    else
      val nan = xs.indexWhere(x => value(x).isNaN)
      if nan >= 0 then xs(nan)
      else
        xs(
          (1 until xs.length).foldLeft(0)((best, i) =>
            if value(xs(i)) < value(xs(best)) then i else best
          )
        )

  /** The largest element, Stan's `max`: `-Inf` for an empty vector, the first `NaN` if there is
    * one, the first largest otherwise, which then carries the gradient.
    */
  def max(xs: IArray[A]): A =
    if xs.length == 0 then const(Double.NegativeInfinity)
    else
      val nan = xs.indexWhere(x => value(x).isNaN)
      if nan >= 0 then xs(nan)
      else
        xs(
          (1 until xs.length).foldLeft(0)((best, i) =>
            if value(xs(i)) > value(xs(best)) then i else best
          )
        )

  /** The sum of absolute values, Stan's `norm1`. */
  def norm1(xs: IArray[A]): A = sum(vectorOf(xs.length)(i => abs(xs(i))))

  /** The Euclidean norm, Stan's `norm2`, scaled by the largest element so that `(3e200, 4e200)`
    * is 5e200 rather than an overflow; its partials are `x_i / norm`.
    */
  def norm2(xs: IArray[A]): A =
    val vs = xs.map(value)
    val norm = Real.scaledNorm(vs)
    primitiveN(xs.length, i => xs(i), norm, i => if wantsPartials then vs(i) / norm else 0.0)

  /** The sum of squares, Stan's `dot_self`. */
  def dotSelf(xs: IArray[A]): A = dot(xs, xs)

  /** `sum (x_i - y_i)²`, Stan's `squared_distance`; `NaN` when the lengths differ. */
  def squaredDistance(xs: IArray[A], ys: IArray[A]): A =
    if xs.length != ys.length then const(Double.NaN)
    else dotSelf(vectorOf(xs.length)(i => minus(xs(i), ys(i))))

  /** The Euclidean distance, Stan's `distance`, scaled as [[norm2]]; `NaN` when the lengths
    * differ.
    */
  def distance(xs: IArray[A], ys: IArray[A]): A =
    val n = xs.length
    if ys.length != n then const(Double.NaN)
    else
      val ds = IArray.tabulate(n)(i => value(xs(i)) - value(ys(i)))
      val d = Real.scaledNorm(ds)
      primitiveN(
        2 * n,
        i => if i < n then xs(i) else ys(i - n),
        d,
        i => if !wantsPartials then 0.0 else if i < n then ds(i) / d else -ds(i - n) / d
      )

  /** `x_i - log_sum_exp(x)`, Stan's `log_softmax`. */
  def logSoftmax(xs: IArray[A]): IArray[A] =
    if xs.length == 0 then xs
    else
      val total = logSumExp(xs)
      vectorOf(xs.length)(i => minus(xs(i), total))

  /** `exp(x_i) / sum exp(x)`, Stan's `softmax`, as the exponential of [[logSoftmax]]. */
  def softmax(xs: IArray[A]): IArray[A] =
    val logs = logSoftmax(xs)
    vectorOf(logs.length)(i => exp(logs(i)))

  // --- the incomplete gamma and beta (docs/design.md, D-182) --------------------------------

  /** Stan's `gamma_p`: the regularized lower incomplete gamma function `P(a, z)`, with its partial
    * derivatives in both arguments, the shape included ([[Special.gammaP]] for the value).
    */
  def gammaP(a: A, z: A): A =
    val x = value(a)
    val y = value(z)
    val result = Special.gammaP(x, y)
    if !wantsPartials then primitive2(a, z, result, 0.0, 0.0)
    else primitive2(a, z, result, Incomplete.gammaPShape(x, y), Incomplete.gammaPArgument(x, y))

  /** Stan's `gamma_q`: `Q(a, z) = 1 - P(a, z)`, computed directly where it is the smaller; its
    * partial derivatives are exactly the negatives of [[gammaP]]'s.
    */
  def gammaQ(a: A, z: A): A =
    val x = value(a)
    val y = value(z)
    val result = Special.gammaQ(x, y)
    if !wantsPartials then primitive2(a, z, result, 0.0, 0.0)
    else
      primitive2(
        a,
        z,
        result,
        0.0 - Incomplete.gammaPShape(x, y),
        0.0 - Incomplete.gammaPArgument(x, y)
      )

  /** Stan's `inc_beta`: the regularized incomplete beta function `I_x(a, b)`, with its partial
    * derivatives in all three arguments ([[Special.incBeta]] for the value).
    */
  def incBeta(a: A, b: A, x: A): A =
    val (p, q, r) = (value(a), value(b), value(x))
    if !wantsPartials then
      primitiveN(3, i => Real.third(a, b, x, i), Special.incBeta(p, q, r), _ => 0.0)
    else
      val (result, da, db, dx) = Incomplete.incBetaWithGradient(p, q, r)
      primitiveN(3, i => Real.third(a, b, x, i), result, i => Real.third(da, db, dx, i))

  /** Stan's `inv_inc_beta`: the `x` with `I_x(a, b) = p`, with its partial derivatives in all
    * three arguments, by the implicit function theorem ([[Special.invIncBeta]] for the value).
    */
  def invIncBeta(a: A, b: A, p: A): A =
    val (s, t, u) = (value(a), value(b), value(p))
    if !wantsPartials then
      primitiveN(3, i => Real.third(a, b, p, i), Special.invIncBeta(s, t, u), _ => 0.0)
    else
      // The root and its partials from one solve: the partials need 1 - x as well as x, and near
      // 1 only the solve knows it.
      val (result, da, db, dp) = Incomplete.invIncBetaWithGradient(s, t, u)
      primitiveN(3, i => Real.third(a, b, p, i), result, i => Real.third(da, db, dp, i))

  // --- the Bessel functions (docs/design.md, D-184) -----------------------------------------

  /** Stan's `bessel_first_kind`: `J_v(x)` of integer order, with its derivative in `x`,
    * `(J_{v-1} - J_{v+1}) / 2` ([[Special.besselFirstKind]] for the value).
    */
  def besselFirstKind(v: Int, x: A): A =
    val (result, slope) = Bessel.firstKind(v, value(x))
    primitive1(x, result, slope)

  /** Stan's `bessel_second_kind`: `Y_v(x)` of integer order for `x > 0`, with its derivative in
    * `x`, `(Y_{v-1} - Y_{v+1}) / 2` ([[Special.besselSecondKind]] for the value and the domain).
    */
  def besselSecondKind(v: Int, x: A): A =
    val (result, slope) = Bessel.secondKind(v, value(x))
    primitive1(x, result, slope)

  /** Stan's `modified_bessel_first_kind`: `I_v(z)` of integer order, with its derivative in `z`
    * ([[Special.modifiedBesselFirstKind]] for the value).
    */
  def modifiedBesselFirstKind(v: Int, z: A): A =
    val (result, slope) = Bessel.modifiedFirstKind(v, value(z))
    primitive1(z, result, slope)

  /** Stan's `modified_bessel_second_kind`: `K_v(z)` of integer order for `z > 0`, with its
    * derivative in `z` ([[Special.modifiedBesselSecondKind]] for the value and the domain).
    */
  def modifiedBesselSecondKind(v: Int, z: A): A =
    val (result, slope) = Bessel.modifiedSecondKind(v, value(z))
    primitive1(z, result, slope)

  /** Stan's `log_modified_bessel_first_kind`: `log I_v(z)` for a real order `v >= -1` and
    * `z >= 0`, with its partial derivatives in both, the order included
    * ([[Special.logModifiedBesselFirstKind]] for the value and the domain).
    */
  def logModifiedBesselFirstKind(v: A, z: A): A =
    val (result, dv, dz) = Bessel.logModifiedFirstKind(value(v), value(z))
    primitive2(v, z, result, dv, dz)

  // --- the hypergeometric functions (docs/design.md, D-185) -----------------------------------

  /** Stan's `hypergeometric_1F0`: `(1 - z)^-a`, with its partial derivatives in `a` and `z`
    * ([[Special.hypergeometric1F0]] for the value and the domain).
    */
  def hypergeometric1F0(a: A, z: A): A =
    val result = HypergeometricFunctions.oneF0(value(a), value(z))
    primitive2(a, z, result.value, result.partial(0), result.partial(1))

  /** Stan's `hypergeometric_2F1`: Gauss's `2F1(a1, a2; b; z)`, with its partial derivatives in
    * all four arguments ([[Special.hypergeometric2F1]] for the value and the domain). The one in
    * a parameter that ends the series is `NaN` beyond 1, where the function of that parameter is
    * not real.
    */
  def hypergeometric2F1(a1: A, a2: A, b: A, z: A): A =
    val result =
      HypergeometricFunctions.twoF1(value(a1), value(a2), value(b), value(z), wantsPartials)
    primitiveN(4, i => Real.fourth(a1, a2, b, z, i), result.value, result.partial)

  /** Stan's `hypergeometric_3F2`: `3F2(a; b; z)` for three upper parameters and two lower ones,
    * with its partial derivatives in all six arguments ([[Special.hypergeometric3F2]] for the
    * value and the domain); `NaN` for any other number of parameters.
    */
  def hypergeometric3F2(a: IArray[A], b: IArray[A], z: A): A =
    if a.length != 3 || b.length != 2 then const(Double.NaN) else hypergeometricPFq(a, b, z)

  /** Stan's `hypergeometric_pFq`: the generalized hypergeometric function `pFq(a; b; z)`, with
    * its partial derivatives in every upper parameter, every lower one and `z`
    * ([[Special.hypergeometricPFq]] for the value and the domain). The one in a parameter that
    * ends the series is itself a series that does not end: it is given inside the unit circle
    * for `p = q + 1`, everywhere for `p <= q`, and is `NaN` elsewhere.
    */
  def hypergeometricPFq(a: IArray[A], b: IArray[A], z: A): A =
    val p = a.length
    val q = b.length
    val result = HypergeometricFunctions.pFq(a.map(value), b.map(value), value(z), wantsPartials)
    primitiveN(
      p + q + 1,
      i => if i < p then a(i) else if i < p + q then b(i - p) else z,
      result.value,
      result.partial
    )

  // --- vectorised primitives, with the defaults that define them ----------------------------

  def sum(xs: IArray[A]): A =
    xs.foldLeft(const(0.0))(plus)

  def cumulativeSum(xs: IArray[A]): IArray[A] =
    given ClassTag[A] = tag
    val running = xs.toList
      .scanLeft(const(0.0))(plus)
      .tail
    IArray.from(running)

  def logSumExp(xs: IArray[A]): A =
    if xs.length == 0 then const(Double.NegativeInfinity)
    else
      val largest = xs.foldLeft(Double.NegativeInfinity)((m, a) => math.max(m, value(a)))
      if largest == Double.NegativeInfinity then const(Double.NegativeInfinity)
      else if largest.isInfinite then const(Double.PositiveInfinity)
      else
        val shifted = sum(mapped(xs)(a => exp(minus(a, const(largest)))))
        plus(log(shifted), const(largest))

  /** The Poisson log mass summed over cells.
    *
    * A count of zero contributes `-rate` and nothing else: writing `k log(rate)` and relying on
    * `0 * log(0) = 0` gives `NaN`, and adding a small constant to the rate to avoid it — the
    * common workaround — moves the answer. The term is simply not formed, which also gives the
    * gradient its exact value of -1 at a rate of zero.
    */
  def poissonSum(ks: IArray[Int], rates: IArray[A]): A =
    val terms = (0 until ks.length).map { i =>
      val k = ks(i)
      if k == 0 then negate(rates(i))
      else
        minus(
          minus(times(const(k.toDouble), log(rates(i))), rates(i)),
          const(Special.lgammaPlusOne(k))
        )
    }
    terms.foldLeft(const(0.0))(plus)

  def poissonLogSum(ks: IArray[Int], logRates: IArray[A]): A =
    val terms = (0 until ks.length).map { i =>
      val k = ks(i)
      minus(
        minus(times(const(k.toDouble), logRates(i)), exp(logRates(i))),
        const(Special.lgammaPlusOne(k))
      )
    }
    terms.foldLeft(const(0.0))(plus)

  def normalSum(xs: IArray[A], mu: A, sigma: A): A =
    val terms = (0 until xs.length).map { i =>
      val z = div(minus(xs(i), mu), sigma)
      negate(times(const(0.5), times(z, z)))
    }
    val quadratic = terms.foldLeft(const(0.0))(plus)
    minus(quadratic, times(const(xs.length.toDouble), plus(log(sigma), const(Real.HalfLog2Pi))))

  /** Observations with a mean of their own, which is what a group effect gives every row. */
  def normalSum(ys: IArray[Double], mus: IArray[A], sigma: A): A =
    val terms = (0 until ys.length).map { i =>
      val z = div(minus(const(ys(i)), mus(i)), sigma)
      negate(times(const(0.5), times(z, z)))
    }
    val quadratic = terms.foldLeft(const(0.0))(plus)
    minus(quadratic, times(const(ys.length.toDouble), plus(log(sigma), const(Real.HalfLog2Pi))))

  /** A scale of its own for every observation. Annotated because `A` and `IArray[A]` erase to the
    * same thing, and the specification asks for both overloads.
    */
  @targetName("normalSumVaryingScale")
  def normalSum(ys: IArray[Double], mus: IArray[A], sigmas: IArray[A]): A =
    val terms = (0 until ys.length).map { i =>
      val z = div(minus(const(ys(i)), mus(i)), sigmas(i))
      minus(
        negate(times(const(0.5), times(z, z))),
        plus(log(sigmas(i)), const(Real.HalfLog2Pi))
      )
    }
    terms.foldLeft(const(0.0))(plus)

  /** Stable for a log odds of any size: never through the probability. */
  def bernoulliLogitSum(ks: IArray[Int], etas: IArray[A]): A =
    val terms = (0 until ks.length).map { i =>
      if ks(i) == 1 then logInvLogit(etas(i)) else log1mInvLogit(etas(i))
    }
    terms.foldLeft(const(0.0))(plus)

  def binomialLogitSum(ks: IArray[Int], ns: IArray[Int], etas: IArray[A]): A =
    val terms = (0 until ks.length).map { i =>
      val k = ks(i)
      val n = ns(i)
      plus(
        plus(
          times(const(k.toDouble), logInvLogit(etas(i))),
          times(const((n - k).toDouble), log1mInvLogit(etas(i)))
        ),
        const(Real.logBinomialCoefficient(n.toDouble, k.toDouble))
      )
    }
    terms.foldLeft(const(0.0))(plus)

  /** `values(index(i))` for each i, the primitive that gives every observation its group's
    * parameter. Its adjoint accumulates, for each group, the adjoints of all its observations.
    */
  def gather(values: IArray[A], index: IArray[Int]): IArray[A] =
    given ClassTag[A] = tag
    IArray.tabulate(index.length)(i => values(index(i)))

  def dot(xs: IArray[A], ys: IArray[A]): A =
    val terms = (0 until xs.length).map(i => times(xs(i), ys(i)))
    terms.foldLeft(const(0.0))(plus)

  def matVec(m: IArray[IArray[A]], x: IArray[A]): IArray[A] =
    given ClassTag[A] = tag
    IArray.tabulate(m.length)(i => dot(m(i), x))

  /** Solves `L z = b` for a lower triangular `L`, by forward substitution. */
  def lowerSolve(l: IArray[IArray[A]], b: IArray[A]): IArray[A] =
    given ClassTag[A] = tag
    val solved = (0 until b.length).foldLeft(Vector.empty[A]) { (z, i) =>
      val known = (0 until i).foldLeft(const(0.0))((acc, k) => plus(acc, times(l(i)(k), z(k))))
      z :+ div(minus(b(i), known), l(i)(i))
    }
    IArray.from(solved)

  /** A vector of the interpreter's scalar, built where the tag is known. */
  final def vector(xs: A*): IArray[A] =
    given ClassTag[A] = tag
    IArray.from(xs)

  final def vectorOf(n: Int)(f: Int => A): IArray[A] =
    given ClassTag[A] = tag
    IArray.tabulate(n)(f)

  final def filled(n: Int)(x: A): IArray[A] =
    given ClassTag[A] = tag
    IArray.fill(n)(x)

  /** The runtime class of a **row**, which is what a matrix of `A` is an array of.
    *
    * The compiler cannot synthesise this one. For an abstract `A` it has no way to know that a row
    * is a `double[]` rather than an `Object[]`, so `IArray.tabulate(n)(i => ...)` inside a generic
    * method builds an array of `Object` and a caller that has fixed `A` to `Double` — which is
    * every model read for its values rather than its gradient — fails the cast on the way out.
    * `tag.wrap` is the one place that knows: it turns the element's class into its array's.
    */
  final def rowTag: ClassTag[IArray[A]] = ClassTag(tag.wrap.runtimeClass)

  /** A matrix of the interpreter's scalar, by row and column. */
  final def matrixOf(rows: Int, cols: Int)(f: (Int, Int) => A): IArray[IArray[A]] =
    given ClassTag[IArray[A]] = rowTag
    IArray.tabulate(rows)(i => vectorOf(cols)(j => f(i, j)))

  /** A matrix built a row at a time, for rows that are computed rather than tabulated. */
  final def rowsOf(rows: Int)(f: Int => IArray[A]): IArray[IArray[A]] =
    given ClassTag[IArray[A]] = rowTag
    IArray.tabulate(rows)(f)

  /** `map` over an `IArray[A]`, which needs the tag and so cannot be the standard one. */
  final protected def mapped(xs: IArray[A])(f: A => A): IArray[A] =
    given ClassTag[A] = tag
    IArray.tabulate(xs.length)(i => f(xs(i)))

object Real:
  def apply[A](using r: Real[A]): Real[A] = r

  private[bayes4s] val HalfLog2Pi: Double = 0.5 * math.log(2.0 * math.Pi)

  private val Ln2: Double = math.log(2.0)
  private val Ln10: Double = math.log(10.0)
  private val LogPi: Double = math.log(math.Pi)
  private val SqrtTwoPi: Double = math.sqrt(2.0 * math.Pi)
  private val TwoOverSqrtPi: Double = 2.0 / math.sqrt(math.Pi)

  /** The base-2 logarithm, exact at the powers of two: outside `[1/2, 2]` the exponent is taken
    * out, and what is left, in `[1, 2)`, adds a fraction to a whole number without cancelling.
    */
  private def log2(x: Double): Double =
    if !(x > 0.0) || x.isInfinite || (x >= 0.5 && x <= 2.0) then math.log(x) / Ln2
    else
      val exponent = java.lang.Math.getExponent(x)
      val shift =
        if exponent < java.lang.Double.MIN_EXPONENT then java.lang.Double.MIN_EXPONENT else exponent
      val mantissa = java.lang.Math.scalb(x, -shift)
      if mantissa < 1.0 then
        // a subnormal: normalise what is left before splitting it
        val more = java.lang.Math.getExponent(mantissa)
        (shift + more) + math.log(java.lang.Math.scalb(mantissa, -more)) / Ln2
      else shift + math.log(mantissa) / Ln2

  /** `log(e^u + e^v)`, `-Inf` when both are. */
  private def logSumExp2(u: Double, v: Double): Double =
    val m = math.max(u, v)
    if m == Double.NegativeInfinity then m
    else m + math.log(math.exp(u - m) + math.exp(v - m))

  /** The Euclidean norm of doubles, scaled by the largest magnitude so that it cannot overflow. */
  private def scaledNorm(vs: IArray[Double]): Double =
    val largest = vs.foldLeft(0.0)((m, v) => math.max(m, math.abs(v)))
    if largest == 0.0 || largest.isNaN || largest.isInfinite then largest
    else
      largest * math.sqrt(vs.foldLeft(0.0) { (s, v) =>
        val r = v / largest; s + r * r
      })

  /** The `i`th of three, for a primitive of three arguments. */
  private def third[T](first: T, second: T, last: T, i: Int): T =
    if i == 0 then first else if i == 1 then second else last

  private def fourth[T](first: T, second: T, third: T, last: T, i: Int): T =
    if i == 0 then first else if i == 1 then second else if i == 2 then third else last

  private[bayes4s] def logBinomialCoefficient(n: Double, k: Double): Double =
    if k == 0.0 || k == n then 0.0 else -math.log(n + 1.0) - Special.lbeta(k + 1.0, n - k + 1.0)

  /** Values, with no tape: the interpreter a model is read by when only its value is wanted. */
  given double: Real[Double] with
    def tag: ClassTag[Double] = ClassTag.Double
    def const(x: Double): Double = x
    def value(a: Double): Double = a
    def plus(a: Double, b: Double): Double = a + b
    def minus(a: Double, b: Double): Double = a - b
    def times(a: Double, b: Double): Double = a * b
    def div(a: Double, b: Double): Double = a / b
    def negate(a: Double): Double = -a
    def exp(a: Double): Double = math.exp(a)
    def expm1(a: Double): Double = math.expm1(a)
    def log(a: Double): Double = math.log(a)
    def log1p(a: Double): Double = math.log1p(a)
    def sqrt(a: Double): Double = math.sqrt(a)
    def pow(a: Double, p: Double): Double = math.pow(a, p)
    def invLogit(a: Double): Double = LogExp.invLogit(a)
    def logInvLogit(a: Double): Double = LogExp.logInvLogit(a)
    def log1mInvLogit(a: Double): Double = LogExp.log1mInvLogit(a)
    def log1pExp(a: Double): Double = LogExp.log1pExp(a)
    def lgamma(a: Double): Double = Special.lgamma(a)
    def lbeta(a: Double, b: Double): Double = Special.lbeta(a, b)

    def primitive1(a: Double, result: Double, partial: Double): Double = result
    def primitive2(a: Double, b: Double, result: Double, pa: Double, pb: Double): Double = result
    def primitiveN(
        count: Int,
        parentAt: Int => Double,
        result: Double,
        partialAt: Int => Double
    ): Double = result
    override def wantsPartials: Boolean = false

    /** The one place the default is replaced for values: `LogExp` already does it better. */
    override def logSumExp(xs: IArray[Double]): Double = LogExp.logSumExp(xs)
