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

import org.apache.commons.numbers.gamma.Erf
import org.apache.commons.numbers.gamma.Erfc
import org.apache.commons.numbers.gamma.Erfcx
import org.apache.commons.numbers.gamma.Gamma
import org.apache.commons.numbers.gamma.InverseErfc
import org.apache.commons.numbers.gamma.LogGamma

/** Special functions, total on the whole of `Double`.
  *
  * Outside their domain they return the documented IEEE value and never throw: `lgamma` is `+Inf`
  * at its poles, `digamma` is `NaN` at its own. Values are validated against mpmath at 50
  * significant digits.
  *
  * Apache Commons Numbers covers the positive half line. The negative half is reached by the
  * reflection formulae, whose only delicate part is the sine: `sin(pi x)` computed directly loses
  * most of its digits once `x` is large, so the argument is folded into a quarter period first.
  */
object Special:

  /** log |Gamma(x)|, `+Inf` at every pole. */
  def lgamma(x: Double): Double =
    if x.isNaN then Double.NaN
    else if x == Double.PositiveInfinity then Double.PositiveInfinity
    else if x == Double.NegativeInfinity then Double.PositiveInfinity
    else if x > 0.0 then LogGamma.value(x)
    else if isNonPositiveInteger(x) then Double.PositiveInfinity
    else
      // log|Gamma(x)| = log(pi) - log|sin(pi x)| - log|Gamma(1 - x)|
      val reflected = LogGamma.value(1.0 - x)
      LogPi - math.log(math.abs(sinPi(x))) - reflected

  /** `lgamma(k + 1.0)`, the log of `k!`, read from a table for the counts a likelihood sees most.
    *
    * Every Poisson term pays for one, and a nowcast's gradient for thousands. The table holds
    * exactly what `lgamma(k + 1.0)` returns, computed once by that function, so reading it is
    * calling it: the same double, to the last bit (docs/design.md, D-174). Outside the table,
    * negative counts included, it is the call itself.
    */
  private[bayes4s] def lgammaPlusOne(k: Int): Double =
    if k >= 0 && k < FactorialTableSize then logFactorials(k) else lgamma(k + 1.0)

  /** The same for a count held in a double, as a rejection sampler computes it. A double that is
    * not a whole number in the table, `NaN` among them, is the call itself.
    */
  private[bayes4s] def lgammaPlusOne(k: Double): Double =
    if k >= 0.0 && k < FactorialTableSize && k == math.rint(k) then logFactorials(k.toInt)
    else lgamma(k + 1.0)

  final private val FactorialTableSize = 1024

  private val logFactorials: IArray[Double] =
    IArray.tabulate(FactorialTableSize)(k => lgamma(k + 1.0))

  /** The derivative of `lgamma`, `NaN` at every pole: the two one-sided limits disagree there.
    *
    * Written here rather than taken from Commons Numbers, whose `Digamma` carries a relative error
    * of about 2e-10 near 1 and so misses the 1e-13 the reference asks for. The recurrence lifts the
    * argument above 20, where the Bernoulli series is good to the last bit.
    */
  def digamma(x: Double): Double =
    if x.isNaN then Double.NaN
    else if x == Double.PositiveInfinity then Double.PositiveInfinity
    else if x == Double.NegativeInfinity then Double.NaN
    else if x > 0.0 then digammaPositive(x)
    else if isNonPositiveInteger(x) then Double.NaN
    else
      // psi(x) = psi(1 - x) - pi / tan(pi x)
      digammaPositive(1.0 - x) - math.Pi * cosPi(x) / sinPi(x)

  /** log B(a, b), without the cancellation the textbook formula suffers.
    *
    * `lgamma(a) + lgamma(b) - lgamma(a + b)` is correct and useless once an argument is large: at
    * a = 300 the three terms are near 1400 and their sum is near -0.14, so eleven digits cancel and
    * nothing is left to spare. Subtracting Stirling's approximation first keeps every term the size
    * of the answer. This matters again later, where the negative binomial needs a dispersion of 1e8.
    */
  def lbeta(a: Double, b: Double): Double =
    if a.isNaN || b.isNaN then Double.NaN
    else if a <= 0.0 || b <= 0.0 then Double.NaN
    else if a.isInfinite || b.isInfinite then Double.NegativeInfinity
    else
      val small = math.min(a, b)
      val large = math.max(a, b)
      val total = small + large
      if large < StirlingThreshold then lgamma(small) + lgamma(large) - lgamma(total)
      else if small < StirlingThreshold then
        lgamma(small) + stirlingDiff(large) - stirlingDiff(total) +
          (large - 0.5) * math.log1p(-small / total) + small * (1.0 - math.log(total))
      else
        stirlingDiff(small) + stirlingDiff(large) - stirlingDiff(total) + 0.5 * Log2Pi +
          (small - 0.5) * math.log1p(-large / total) +
          (large - 0.5) * math.log1p(-small / total) - 0.5 * math.log(total)

  /** [[lbeta]], for two arguments of which one may be many times the other.
    *
    * Where both are above the threshold of Stirling's form, [[lbeta]] takes the logarithm of the
    * smaller one's share of their sum as `log1p(-large / total)`, and that share is what is left
    * of 1 once a number within 1e-7 of it has been taken away: at `(64, 4.4e8)` it has nine
    * digits, and `lbeta` is 7e-9 from its value of -1073. At `(20, 1e15)` it has two, and
    * `lbeta` is 0.016 away; at `(25.5, 1e100)` the quotient is 1, and `lbeta` is `-Inf` where
    * the value is -5815. Here the share is `log(small / total)`, which has all its digits, and
    * nothing else of that branch differs. Where the smaller argument is below the threshold, or
    * the larger is infinite, this is [[lbeta]], called; an argument that is not a number gives
    * `NaN` by either way.
    *
    * [[lbeta]] itself is left as it is, to the instruction: it is under the count laws a sampler
    * has already been run with, and its bits are the maintainer's to move (docs/design.md, D-182
    * and D-188).
    */
  private[bayes4s] def lbetaWide(a: Double, b: Double): Double =
    val small = math.min(a, b)
    val large = math.max(a, b)
    if small < StirlingThreshold || large.isInfinite then lbeta(a, b)
    else
      val total = small + large
      stirlingDiff(small) + stirlingDiff(large) - stirlingDiff(total) + 0.5 * Log2Pi +
        (small - 0.5) * math.log(small / total) +
        (large - 0.5) * math.log1p(-small / total) - 0.5 * math.log(total)

  /** The standard normal cumulative function, Stan's `Phi` (2.9) and the exact partner of
    * [[invPhi]].
    *
    * Written through `erfc` rather than `erf`, so that the left tail keeps its digits: at
    * `x = -10` the value is 7.6e-24, which `0.5 (1 + erf(x/sqrt 2))` computes as the difference of
    * two numbers near one and loses entirely.
    */
  def phi(x: Double): Double =
    if x.isNaN then Double.NaN else 0.5 * Erfc.value(-x / math.sqrt(2.0))

  /** The standard normal quantile, by Wichura's AS241.
    *
    * Accurate to about 1e-16 relative over the whole range the double can express, down to
    * p = 1e-300 and beyond. `erfinv(2p - 1)` is not used: it loses every digit below p of about
    * 1e-50, which is exactly where the rank normalisation of the diagnostics needs it.
    */
  def invPhi(p: Double): Double =
    if p.isNaN || p < 0.0 || p > 1.0 then Double.NaN
    else if p == 0.0 then Double.NegativeInfinity
    else if p == 1.0 then Double.PositiveInfinity
    else
      val q = p - 0.5
      if math.abs(q) <= 0.425 then
        val r = 0.180625 - q * q
        q * centralNumerator(r) / centralDenominator(r)
      else
        val tail = if q < 0.0 then p else 1.0 - p
        val r = math.sqrt(-math.log(tail))
        val value =
          if r <= 5.0 then
            val s = r - 1.6
            nearNumerator(s) / nearDenominator(s)
          else
            val s = r - 5.0
            farNumerator(s) / farDenominator(s)
        if q < 0.0 then -value else value

  @deprecated("renamed to invPhi, the Stan name (inv_Phi)", "0.1")
  def normalQuantile(p: Double): Double = invPhi(p)

  // --- Stan's scalar functions (docs/design.md, D-181) --------------------------------------

  /** The error function, Stan's `erf`: `2/sqrt(pi)` times the integral of `exp(-t²)` over
    * `[0, x]`. From Commons Numbers, held to a few units of roundoff by mpmath.
    */
  def erf(x: Double): Double = Erf.value(x)

  /** `1 - erf(x)` without the subtraction, Stan's `erfc`: `erfc(26)`, 5.6e-296, keeps its digits,
    * where `1 - erf(26)` is 0.
    */
  def erfc(x: Double): Double = Erfc.value(x)

  /** The inverse of [[erfc]] on `[0, 2]`, Stan's `inv_erfc`: `+Inf` at 0, `-Inf` at 2, `NaN`
    * outside.
    */
  def invErfc(z: Double): Double =
    if z.isNaN || z < 0.0 || z > 2.0 then Double.NaN
    else if z == 0.0 then Double.PositiveInfinity
    else if z == 2.0 then Double.NegativeInfinity
    else InverseErfc.value(z)

  /** The gamma function, Stan's `tgamma`. `NaN` at its poles, zero and the negative integers,
    * where the two one-sided limits are infinities of opposite signs; `+Inf` past 171.62.
    */
  def tgamma(x: Double): Double =
    if x.isNaN || x == Double.NegativeInfinity || isNonPositiveInteger(x) then Double.NaN
    else if x == Double.PositiveInfinity then Double.PositiveInfinity
    else Gamma.value(x)

  /** The derivative of [[digamma]], Stan's `trigamma`: `+Inf` at the poles, where both one-sided
    * limits are `+Inf`, and 0 at `+Inf`.
    *
    * Written from DLMF 5.15 as [[digamma]] is: the recurrence `psi'(x) = psi'(x + 1) + 1/x²` lifts
    * the argument above 20, where the asymptotic series 5.15.8 is exact to the last bit, and the
    * reflection 5.15.6, `psi'(1 - x) + psi'(x) = pi² / sin²(pi x)`, reaches the negative half line.
    */
  def trigamma(x: Double): Double =
    if x.isNaN || x == Double.NegativeInfinity then Double.NaN
    else if x == Double.PositiveInfinity then 0.0
    else if x > 0.0 then trigammaPositive(x)
    else if isNonPositiveInteger(x) then Double.PositiveInfinity
    else
      val s = sinPi(x)
      math.Pi * math.Pi / (s * s) - trigammaPositive(1.0 - x)

  /** The log of the binomial coefficient, generalised by the gamma function: Stan's `lchoose`,
    * `lgamma(n + 1) - lgamma(k + 1) - lgamma(n - k + 1)`, on Stan's domain `n >= -1`, `k >= -1`,
    * `n - k >= -1`, and `NaN` outside it.
    *
    * It follows Stan Math's `binomial_coefficient_log` (prim/fun/binomial_coefficient_log.hpp):
    * the smaller of `k` and `n - k` is used, 0 is exact at `k = 0`, and above `n = 9` the three
    * log-gammas, whose sum cancels, give way to `-lbeta(n - k + 1, k + 1) - log1p(n)`. `k = -1`,
    * where the coefficient is 0, is `-Inf`.
    */
  def lchoose(n: Double, k: Double): Double =
    if n.isNaN || k.isNaN then Double.NaN
    else if n > -1.0 && k > n / 2.0 + 1e-8 then lchoose(n, n - k)
    else if n < -1.0 || k < -1.0 || n + 1.0 - k < 0.0 then Double.NaN
    else if k == 0.0 then 0.0
    else if k == -1.0 then Double.NegativeInfinity
    else if n + 1.0 < 10.0 then lgamma(n + 1.0) - lgamma(k + 1.0) - lgamma(n + 1.0 - k)
    else -lbeta(n + 1.0 - k, k + 1.0) - math.log1p(n)

  /** The binomial coefficient of two integers, Stan's `choose`: 0 when `k > n`, as Stan has it
    * (prim/fun/choose.hpp); a [[BayesError.InvalidArgument]] for a negative argument, and a
    * [[BayesError.NumericalOverflow]] past `Int.MaxValue`, where Stan throws.
    *
    * The product `C(n - k + i, i) = C(n - k + i - 1, i - 1) (n - k + i) / i` is exact in `Long`
    * at every step, and it grows with `i`: the first step past `Int.MaxValue` is the answer's.
    */
  def choose(n: Int, k: Int): Either[BayesError, Int] =
    if n < 0 then Left(BayesError.InvalidArgument("Special.choose", "n", n.toDouble, "n >= 0"))
    else if k < 0 then Left(BayesError.InvalidArgument("Special.choose", "k", k.toDouble, "k >= 0"))
    else if k > n then Right(0)
    else
      val smaller = math.min(k, n - k)
      val exact = (1 to smaller).foldLeft(Option(1L)) { (running, i) =>
        running.flatMap { c =>
          val next = c * (n - smaller + i) / i
          if next > Int.MaxValue then None else Some(next)
        }
      }
      exact.map(_.toInt).toRight(BayesError.NumericalOverflow("Special.choose"))

  /** The principal branch of the Lambert W function, Stan's `lambert_w0`: the solution `w >= -1`
    * of `w e^w = x`, for `x >= -1/e`. At the double nearest `-1/e`, which lies just below it, `-1`;
    * below that, `NaN`.
    *
    * Near the branch point `w` is a series in `p = sqrt(2(e x + 1))` (Corless, Gonnet, Hare,
    * Jeffrey and Knuth, "On the Lambert W function", 1996, eq. 4.22), with `e x + 1` formed from
    * `e` split in two doubles so that its digits survive; elsewhere Halley's iteration on
    * `w e^w - x`, and above 3 Newton's on `w + log w = log x`, which cannot overflow.
    */
  def lambertW0(x: Double): Double =
    if x.isNaN || x < LambertBranch then Double.NaN
    else if x == LambertBranch then -1.0
    else if x == 0.0 || x == Double.PositiveInfinity then x
    else if x < -0.25 then
      val p = branchDistance(x)
      if p < 1e-3 then branchSeries(p) else halley(branchSeries(p), x, 0)
    else if x < 3.0 then
      val l = math.log1p(x)
      halley(l * (1.0 - math.log1p(l) / (2.0 + l)), x, 0)
    else
      val l1 = math.log(x)
      val l2 = math.log(l1)
      logNewton(l1 - l2 + l2 / l1, l1, 0)

  /** The lower branch of the Lambert W function, Stan's `lambert_wm1`: the solution `w <= -1` of
    * `w e^w = x`, for `-1/e <= x < 0`; `-Inf` at 0, `NaN` outside. The same methods as
    * [[lambertW0]], the series with `-p`, and Newton's on `w + log(-w) = log(-x)` near 0.
    */
  def lambertWm1(x: Double): Double =
    if x.isNaN || x < LambertBranch || x > 0.0 then Double.NaN
    else if x == LambertBranch then -1.0
    else if x == 0.0 then Double.NegativeInfinity
    else if x < -0.25 then
      val p = -branchDistance(x)
      if p > -1e-3 then branchSeries(p) else halley(branchSeries(p), x, 0)
    else
      val l1 = math.log(-x)
      val l2 = math.log(-l1)
      logNewton(l1 - l2 + l2 / l1, l1, 0)

  /** `1 + W(x)` for the branch whose value at `x` is `w`, which the derivative
    * `W / (x (1 + W))` divides by. Near the branch point `1 + w` would keep only the digits `w`
    * has beyond -1 — at `-1/e + 2e-15`, nine of sixteen — so there it is the series without its
    * leading -1; elsewhere `1 + w`.
    */
  private[bayes4s] def lambertOnePlusW(x: Double, w: Double): Double =
    if x < -0.25 && x >= LambertBranch then
      val p = branchDistance(x)
      if p < 1e-3 then branchSeriesAboveMinusOne(if w < -1.0 then -p else p) else 1.0 + w
    else 1.0 + w

  /** Owen's T function, Stan's `owens_t`: `T(h, a) = (1/2 pi)` times the integral over `[0, a]` of
    * `exp(-h² (1 + x²) / 2) / (1 + x²)`, the probability that `X > h` and `0 < Y < a X` for two
    * independent standard normals.
    *
    * For `|a| <= 1`, `exp(-h²/2)` is taken out of the integral and what is left is integrated by
    * 32-point Gauss-Legendre over `[0, min(|a|, 10/|h|)]`, beyond which the integrand is below
    * `e^-50` of its start. For `|a| > 1`, Owen's reduction (1956),
    * `T(h, a) = (Phi(h) Phi(-ah) + Phi(ah) Phi(-h)) / 2 - T(ah, 1/a)` for `h >= 0`, written with
    * the upper tails so that nothing near one is subtracted. Against mpmath the error is within
    * three units of roundoff beyond what the function's own conditioning makes of one rounding of
    * each argument.
    */
  def owensT(h: Double, a: Double): Double =
    if h.isNaN || a.isNaN then Double.NaN
    else if a == 0.0 || h.isInfinite then math.copySign(0.0, a)
    else if a.isInfinite then math.copySign(0.5 * phi(-math.abs(h)), a)
    else math.copySign(owensTPositive(math.abs(h), math.abs(a)), a)

  /** The standard normal quantile of a log probability, Stan's `std_normal_log_qf`: `inv_Phi(exp
    * lp)` without losing what `exp` loses. Above `log(1/2)` it is `-inv_Phi(-expm1(lp))`, whose
    * argument keeps the digits of `1 - p`; below `-700`, where `exp(lp)` approaches the subnormals,
    * Newton's method on `log Phi(x) = lp`, with `log Phi` from the asymptotic series of Mills' ratio
    * (DLMF 7.12.1). `+Inf` at 0, `-Inf` at `-Inf`, `NaN` above 0.
    */
  def stdNormalLogQf(lp: Double): Double =
    if lp.isNaN || lp > 0.0 then Double.NaN
    else if lp == 0.0 then Double.PositiveInfinity
    else if lp == Double.NegativeInfinity then Double.NegativeInfinity
    else if lp > LogHalf then -invPhi(-math.expm1(lp))
    else if lp >= FarLogProbability then invPhi(math.exp(lp))
    else farLogQuantile(lp)

  // --- derivatives the automatic differentiation needs, and nothing else does ---------------

  /** `psi''`, the derivative of [[trigamma]]: DLMF 5.15 again, `psi''(x) = psi''(x + 1) - 2/x³`
    * and the reflection `psi''(1 - x) - psi''(x) = 2 pi³ cos(pi x) / sin³(pi x)`. `NaN` at the
    * poles, where the one-sided limits are infinities of opposite signs.
    */
  private[bayes4s] def tetragamma(x: Double): Double =
    if x.isNaN || x == Double.NegativeInfinity then Double.NaN
    else if x == Double.PositiveInfinity then 0.0
    else if x > 0.0 then tetragammaPositive(x)
    else if isNonPositiveInteger(x) then Double.NaN
    else
      val s = sinPi(x)
      tetragammaPositive(1.0 - x) - 2.0 * math.Pi * math.Pi * math.Pi * cosPi(x) / (s * s * s)

  /** `psi(x + d) - psi(x)`, without the cancellation of the difference: at `x = 1e5, d = 3` the two
    * are near 11.5 and their difference is 3e-5, so subtracting them keeps five digits.
    *
    * The recurrence `psi(a + d) - psi(a) = psi(a + 1 + d) - psi(a + 1) + d / (a (a + d))` lifts
    * both arguments above 20, and there the asymptotic series is differenced term by term:
    * `log(b) - log(a)` is `log1p(d/a)`, and `b^-m - a^-m` is `a^-m expm1(-m log1p(d/a))`. Where an
    * argument is not positive, it is the plain difference.
    */
  private[bayes4s] def digammaDifference(x: Double, d: Double): Double =
    if !(x > 0.0 && x + d > 0.0) || x.isInfinite || d.isInfinite then digamma(x + d) - digamma(x)
    else
      @annotation.tailrec
      def lift(a: Double, shift: Double): Double =
        if a >= StirlingThreshold && a + d >= StirlingThreshold then
          shift + digammaLargeDifference(a, d)
        else lift(a + 1.0, shift + d / (a * (a + d)))
      lift(x, 0.0)

  /** `exp(-x²/2)`, with `x²` carried in two doubles: rounding `x²` first would cost `x²/2` units of
    * roundoff, 700 of them at `x = 37`. Beyond 40 it is 0.
    */
  private[bayes4s] def gaussianKernel(x: Double): Double =
    if !(math.abs(x) <= 40.0) then math.exp(-0.5 * x * x)
    else
      val square = x * x
      math.exp(-0.5 * square) * (1.0 - 0.5 * java.lang.Math.fma(x, x, -square))

  /** `exp(-x²)`, with `x²` carried in two doubles, as [[gaussianKernel]]. Beyond 28 it is 0. */
  private[bayes4s] def expNegativeSquare(x: Double): Double =
    if !(math.abs(x) <= 28.0) then math.exp(-x * x)
    else
      val square = x * x
      math.exp(-square) * (1.0 - java.lang.Math.fma(x, x, -square))

  /** Mills' ratio `R(x) = Phi(-x) / phi(x) = sqrt(pi/2) erfcx(x / sqrt 2)`, by Commons Numbers'
    * scaled complementary error function, which never forms `exp(x²/2)`.
    *
    * It is what the derivatives of the quantiles below are written with. `1/phi(x)` at the
    * quantile `x` of a tiny `p` would multiply the error of `x` by `x²` — 1400 at `p = 1e-300` —
    * where `R(|x|) / min(p, 1 - p)` is the same number, and as accurate as `x` is.
    */
  private[bayes4s] def millsRatio(x: Double): Double =
    SqrtHalfPi * Erfcx.value(x / math.sqrt(2.0))

  /** The derivative of [[invPhi]] at `p`, given its value `x`: `1/phi(x) = R(|x|) / min(p, 1 - p)`. */
  private[bayes4s] def invPhiDerivative(p: Double, x: Double): Double =
    millsRatio(math.abs(x)) / math.min(p, 1.0 - p)

  /** The derivative of [[invErfc]] at `z`, given its value `w`: `-(sqrt(pi)/2) exp(w²)`, which is
    * `-(sqrt(pi)/2) erfcx(|w|) / min(z, 2 - z)`.
    */
  private[bayes4s] def invErfcDerivative(z: Double, w: Double): Double =
    -0.5 * math.sqrt(math.Pi) * Erfcx.value(math.abs(w)) / math.min(z, 2.0 - z)

  /** The derivative of [[stdNormalLogQf]] at `lp`, given its value `x`: `Phi(x) / phi(x)`, which is
    * `R(-x)` below the median and `exp(lp) R(x) / (-expm1(lp))` above it.
    */
  private[bayes4s] def stdNormalLogQfDerivative(lp: Double, x: Double): Double =
    if x <= 0.0 then millsRatio(-x) else math.exp(lp) * millsRatio(x) / -math.expm1(lp)

  // --- the logarithm of erfc, for the densities that hold a normal tail (D-187) -----------------

  /** `log erfc(x)`, on the branch that keeps its digits at each `x`: `log1p(-erf(x))` about zero,
    * where `erfc` is near one and its logarithm is the small number; `log(erfcx(x)) - x²` above a
    * half, where `erfc` is small and, from 26.6, below the smallest double; `log(erfc(x))` below
    * minus a half, where `erfc` is between 1.5 and 2.
    *
    * It is the tail of the skew normal density and of the exponentially modified normal one,
    * which Stan Math writes as `log(erfc(x))` and returns as `-Inf` beyond 26.6.
    */
  private[bayes4s] def logErfc(x: Double): Double =
    if x.isNaN then Double.NaN
    else if x > 0.5 then math.log(Erfcx.value(x)) - x * x
    else if x >= -0.5 then math.log1p(-Erf.value(x))
    else math.log(Erfc.value(x))

  /** The derivative of [[logErfc]]: `-(2/sqrt pi) exp(-x²) / erfc(x)`, which is
    * `-(2/sqrt pi) / erfcx(x)` with nothing that underflows.
    */
  private[bayes4s] def logErfcDerivative(x: Double): Double = -TwoOverSqrtPi / Erfcx.value(x)

  /** `log erfcx(x)`, the logarithm of `exp(x²) erfc(x)`: what is left of `log erfc(x)` once its
    * `-x²` has been cancelled against another term by hand instead of by subtraction.
    */
  private[bayes4s] def logErfcx(x: Double): Double = math.log(Erfcx.value(x))

  /** The derivative of [[logErfcx]], `2x - (2/sqrt pi) / erfcx(x)`.
    *
    * The two terms agree to `1/(2x²)` of themselves, so from 2 it is Laplace's continued fraction
    * instead (DLMF 7.9.2), `sqrt(pi) erfcx(x) = 1/(x + (1/2)/(x + 1/(x + (3/2)/(x + ...))))`,
    * of which the derivative is minus the reciprocal of the part from the second `x`. Sixty
    * levels, taken from the bottom, are within a unit of roundoff of it from 2; the difference
    * itself is within 18 units below.
    */
  private[bayes4s] def logErfcxDerivative(x: Double): Double =
    if !(x >= LaplaceFrom) then 2.0 * x - TwoOverSqrtPi / Erfcx.value(x)
    else
      @annotation.tailrec
      def from(level: Int, below: Double): Double =
        if level < 2 then below else from(level - 1, x + 0.5 * level / below)
      -1.0 / from(LaplaceLevels, x)

  // --- the incomplete gamma and beta (D-182) ---------------------------------------------------

  /** The regularized lower incomplete gamma function `P(a, z) = gamma(a, z) / Gamma(a)`, Stan's
    * `gamma_p`, by Commons Numbers. `NaN` unless the shape `a` is positive and finite and
    * `z >= 0`, where Stan throws; 1 at `z = +Inf`.
    */
  def gammaP(a: Double, z: Double): Double = Incomplete.gammaP(a, z)

  /** The regularized upper incomplete gamma function `Q(a, z) = 1 - P(a, z)`, Stan's `gamma_q`,
    * computed directly where it is the smaller, so that it keeps its digits down to 1e-300.
    */
  def gammaQ(a: Double, z: Double): Double = Incomplete.gammaQ(a, z)

  /** The regularized incomplete beta function `I_x(a, b)`, Stan's `inc_beta`: by Commons Numbers
    * where both shapes are below 10, and from DLMF 8.17 where either is larger, where Commons
    * Numbers, like Boost and so Stan, loses up to 1e5 units of roundoff (D-182). `NaN` unless `a`
    * and `b` are positive and finite and `0 <= x <= 1`.
    */
  def incBeta(a: Double, b: Double, x: Double): Double = Incomplete.incBeta(a, b, x)

  /** The inverse of [[incBeta]] in `x`, Stan's `inv_inc_beta`: the double next to the `x` with
    * `I_x(a, b) = p`. `NaN` unless `a` and `b` are positive and finite and `0 <= p <= 1`.
    */
  def invIncBeta(a: Double, b: Double, p: Double): Double = Incomplete.invIncBeta(a, b, p)

  // --- the Bessel functions (D-184) ------------------------------------------------------------

  /** The Bessel function of the first kind `J_v(x)` of integer order, Stan's
    * `bessel_first_kind`, for every real `x`: `J_-v(x) = J_v(-x) = (-1)^v J_v(x)`. Written from
    * DLMF chapter 10 ([[Bessel]] says by which method where).
    */
  def besselFirstKind(v: Int, x: Double): Double = Bessel.firstKind(v, x)._1

  /** The Bessel function of the second kind `Y_v(x)` of integer order, Stan's
    * `bessel_second_kind`. `NaN` below 0 and `-Inf` at 0 (`+Inf` for an odd negative order), where
    * Stan throws; `-Inf` too where an order far above the argument overflows.
    */
  def besselSecondKind(v: Int, x: Double): Double = Bessel.secondKind(v, x)._1

  /** The modified Bessel function of the first kind `I_v(z)` of integer order, Stan's
    * `modified_bessel_first_kind`, for every real `z`: `I_-v = I_v` and
    * `I_v(-z) = (-1)^v I_v(z)`. It overflows beyond `z = 713`; [[logModifiedBesselFirstKind]] does
    * not.
    */
  def modifiedBesselFirstKind(v: Int, z: Double): Double = Bessel.modifiedFirstKind(v, z)._1

  /** The modified Bessel function of the second kind `K_v(z)` of integer order, Stan's
    * `modified_bessel_second_kind`. `NaN` below 0 and `+Inf` at 0, where Stan throws.
    */
  def modifiedBesselSecondKind(v: Int, z: Double): Double = Bessel.modifiedSecondKind(v, z)._1

  /** `log I_v(z)` for a real order `v >= -1` and `z >= 0`, Stan's
    * `log_modified_bessel_first_kind`; `NaN` outside, where Stan throws, and at an infinite order.
    * At `z = 0` it is 0 for `v = 0`, `-Inf` above it and at -1, and `+Inf` between.
    */
  def logModifiedBesselFirstKind(v: Double, z: Double): Double =
    Bessel.logModifiedFirstKind(v, z)._1

  // --- the hypergeometric functions (D-185) -----------------------------------------------------

  /** `1F0(a; ; z) = (1 - z)^-a`, Stan's `hypergeometric_1F0`, for every `z < 1` where Stan stops
    * at `|z| < 1`. At 1 it is the limit, and beyond 1 it is real only for `a` at 0 or a negative
    * integer, where it is a polynomial; `NaN` elsewhere.
    */
  def hypergeometric1F0(a: Double, z: Double): Double = HypergeometricFunctions.oneF0(a, z).value

  /** Gauss's hypergeometric function `2F1(a1, a2; b; z)`, Stan's `hypergeometric_2F1`, for
    * `z <= 1`, and at every `z` where `a1` or `a2` is 0 or a negative integer and the series
    * ends. Written from DLMF chapter 15 ([[HypergeometricFunctions]] says by which method where). `NaN`
    * beyond 1 otherwise, where `b` is 0 or a negative integer that the series reaches, and where
    * the arithmetic cannot vouch for a double; at 1 with `b <= a1 + a2`, the infinite limit.
    */
  def hypergeometric2F1(a1: Double, a2: Double, b: Double, z: Double): Double =
    HypergeometricFunctions.twoF1(a1, a2, b, z, partials = false).value

  /** `3F2(a; b; z)`, Stan's `hypergeometric_3F2`, for three upper parameters and two lower ones:
    * inside the unit circle, and at every `z` where the series ends. `NaN` for any other number
    * of parameters, and wherever [[hypergeometricPFq]] is.
    */
  def hypergeometric3F2(a: IArray[Double], b: IArray[Double], z: Double): Double =
    if a.length != 3 || b.length != 2 then Double.NaN
    else HypergeometricFunctions.pFq(a, b, z, partials = false).value

  /** The generalized hypergeometric function `pFq(a; b; z)`, Stan's `hypergeometric_pFq`: for
    * `p <= q` at every `z`, for `p = q + 1` inside the unit circle, and at every `z` where an
    * upper parameter is 0 or a negative integer and the series ends, which Stan refuses beyond
    * the unit circle and for `p > q + 1`. `NaN` elsewhere, and where the terms cancel beyond what
    * two doubles hold.
    */
  def hypergeometricPFq(a: IArray[Double], b: IArray[Double], z: Double): Double =
    HypergeometricFunctions.pFq(a, b, z, partials = false).value

  // --- internals ----------------------------------------------------------------------------

  private val LogPi: Double = math.log(math.Pi)
  private val Log2Pi: Double = math.log(2.0 * math.Pi)

  /** Above this argument the asymptotic series are exact to the last bit; below it, the recurrence
    * and the direct difference are.
    */
  private val StirlingThreshold: Double = 20.0

  /** psi for a positive argument: lift above the threshold by psi(z) = psi(z + 1) - 1/z, then use
    * the Bernoulli series, whose next unused term at z = 20 is below 1e-20.
    */
  private def digammaPositive(x: Double): Double =
    @annotation.tailrec
    def lift(z: Double, shift: Double): Double =
      if z >= StirlingThreshold then shift + digammaLarge(z) else lift(z + 1.0, shift - 1.0 / z)
    lift(x, 0.0)

  private val SqrtHalfPi: Double = math.sqrt(0.5 * math.Pi)
  private val TwoOverSqrtPi: Double = 2.0 / math.sqrt(math.Pi)

  /** From this argument the derivative of `log erfcx` is Laplace's continued fraction, to this
    * many levels.
    */
  private val LaplaceFrom: Double = 2.0
  final private val LaplaceLevels = 60
  private val LogHalf: Double = math.log(0.5)

  /** Below this log probability `exp` nears the subnormals, and the quantile is found on the log
    * scale.
    */
  private val FarLogProbability: Double = -700.0

  private def trigammaPositive(x: Double): Double =
    @annotation.tailrec
    def lift(z: Double, shift: Double): Double =
      if z >= StirlingThreshold then shift + trigammaLarge(z)
      else lift(z + 1.0, shift + 1.0 / (z * z))
    lift(x, 0.0)

  /** `1/z + 1/(2z²) + sum B_2k / z^(2k+1)`, k = 1 to 7 (DLMF 5.15.8). */
  private def trigammaLarge(z: Double): Double =
    val inv = 1.0 / z
    val inv2 = inv * inv
    val series = inv2 * inv * (1.0 / 6.0 + inv2 * (-1.0 / 30.0 + inv2 * (1.0 / 42.0 +
      inv2 * (-1.0 / 30.0 + inv2 * (5.0 / 66.0 + inv2 * (-691.0 / 2730.0 + inv2 * (7.0 / 6.0)))))))
    inv + 0.5 * inv2 + series

  private def tetragammaPositive(x: Double): Double =
    @annotation.tailrec
    def lift(z: Double, shift: Double): Double =
      if z >= StirlingThreshold then shift + tetragammaLarge(z)
      else lift(z + 1.0, shift - 2.0 / (z * z * z))
    lift(x, 0.0)

  /** `-(1/z² + 1/z³ + sum B_2k (2k + 1) / z^(2k+2))`, k = 1 to 7 (DLMF 5.15.8). */
  private def tetragammaLarge(z: Double): Double =
    val inv = 1.0 / z
    val inv2 = inv * inv
    val series = inv2 * inv2 * (0.5 + inv2 * (-1.0 / 6.0 + inv2 * (1.0 / 6.0 + inv2 * (-0.3 +
      inv2 * (5.0 / 6.0 + inv2 * (-691.0 / 210.0 + inv2 * 17.5))))))
    -(inv2 + inv2 * inv + series)

  /** `psi(a + d) - psi(a)` for `a` and `a + d` above 20, the series of [[digammaLarge]] differenced
    * term by term.
    */
  private def digammaLargeDifference(a: Double, d: Double): Double =
    val b = a + d
    val r = math.log1p(d / a)
    val inv2 = 1.0 / (a * a)
    // c_m (b^-m - a^-m) = c_m a^-m expm1(-m r), m = 2, 4, ..., 12
    val coefficients =
      List(-1.0 / 12.0, 1.0 / 120.0, -1.0 / 252.0, 1.0 / 240.0, -1.0 / 132.0, 691.0 / 32760.0)
    val powers = coefficients.indices.foldLeft((0.0, inv2)) { case ((sum, power), j) =>
      (sum + coefficients(j) * power * math.expm1(-2.0 * (j + 1) * r), power * inv2)
    }
    r + d / (2.0 * a * b) + powers._1

  // Lambert W ----------------------------------------------------------------------------------

  /** The double nearest `-1/e`, which lies 1.2e-17 below it: the branch point, to double precision. */
  private val LambertBranch: Double = -math.exp(-1.0)

  /** `e - math.E`: with it `e x + 1` keeps its digits where it nearly vanishes. */
  private val ELow: Double = 1.4456468917292502e-16

  /** `p = sqrt(2 (e x + 1))`, the distance from the branch point on the scale the series uses. */
  private def branchDistance(x: Double): Double =
    val q = java.lang.Math.fma(math.E, x, 1.0) + ELow * x
    if q > 0.0 then math.sqrt(2.0 * q) else 0.0

  /** `W = -1 + p - p²/3 + 11 p³/72 - 43 p⁴/540 + 769 p⁵/17280 - 221 p⁶/8505` (Corless et al.,
    * 1996, eq. 4.22): below `|p| = 1e-3` the first omitted term is below 1e-19 of the value.
    */
  private def branchSeries(p: Double): Double = -1.0 + branchSeriesAboveMinusOne(p)

  /** The same series without its leading -1: `1 + W`, with all its digits near the branch. */
  private def branchSeriesAboveMinusOne(p: Double): Double =
    p * (1.0 + p * (-1.0 / 3.0 + p * (11.0 / 72.0 + p * (-43.0 / 540.0 + p * (769.0 / 17280.0 +
      p * (-221.0 / 8505.0))))))

  /** Halley's iteration on `w e^w - x`, cubic: two or three steps from the starting points above. */
  @annotation.tailrec
  private def halley(w: Double, x: Double, step: Int): Double =
    val ew = math.exp(w)
    val f = w * ew - x
    val wp1 = w + 1.0
    val delta = f / (ew * wp1 - (w + 2.0) * f / (2.0 * wp1))
    val next = w - delta
    if delta.isNaN then w
    else if step >= 10 || math.abs(delta) <= Epsilon * math.abs(next) then next
    else halley(next, x, step + 1)

  /** Newton's iteration on `w + log|w| = l`, the log of `w e^w = x`, for `|x|` large or tiny. */
  @annotation.tailrec
  private def logNewton(w: Double, l: Double, step: Int): Double =
    val next = w - (w + math.log(math.abs(w)) - l) / (1.0 + 1.0 / w)
    if step >= 10 || math.abs(next - w) <= Epsilon * math.abs(next) then next
    else logNewton(next, l, step + 1)

  /** Twice the unit roundoff: an iteration whose step is below this of its value has converged. */
  private val Epsilon: Double = math.ulp(1.0)

  // Owen's T -----------------------------------------------------------------------------------

  private def owensTPositive(h: Double, a: Double): Double =
    if a <= 1.0 then owensTQuadrature(h, a)
    else
      val ah = a * h
      0.5 * (phi(h) * phi(-ah) + phi(ah) * phi(-h)) - owensTQuadrature(ah, 1.0 / a)

  private def owensTQuadrature(h: Double, a: Double): Double =
    val b = if h == 0.0 then a else math.min(a, 10.0 / h)
    val half = 0.5 * b
    val integral = half * (0 until GaussPoints).foldLeft(0.0) { (sum, i) =>
      val x = half * (gaussNodes(i) + 1.0)
      sum + gaussWeights(i) * gaussianKernel(h * x) / (1.0 + x * x)
    }
    gaussianKernel(h) * integral / (2.0 * math.Pi)

  final private val GaussPoints = 32

  /** The zeros of the Legendre polynomial `P_32`, by Newton's method from Tricomi's approximation
    * `cos(pi (i + 3/4) / (n + 1/2))` (DLMF 18.16.6), and their weights `2 / ((1 - x²) P_n'(x)²)`
    * (DLMF 3.5.19), computed once.
    */
  private val gaussNodes: IArray[Double] =
    IArray.tabulate(GaussPoints)(i =>
      legendreZero(math.cos(math.Pi * (i + 0.75) / (GaussPoints + 0.5)), 0)
    )

  private val gaussWeights: IArray[Double] = gaussNodes.map { x =>
    val derivative = legendre(x)._2
    2.0 / ((1.0 - x * x) * derivative * derivative)
  }

  /** `P_n(x)` and `P_n'(x)` by the three-term recurrence (DLMF 18.9.1) and 18.9.18. */
  private def legendre(x: Double): (Double, Double) =
    val (pn, previous) = (1 until GaussPoints).foldLeft((x, 1.0)) { case ((p, before), k) =>
      (((2.0 * k + 1.0) * x * p - k * before) / (k + 1.0), p)
    }
    (pn, GaussPoints * (x * pn - previous) / (x * x - 1.0))

  @annotation.tailrec
  private def legendreZero(x: Double, step: Int): Double =
    val (p, derivative) = legendre(x)
    val next = x - p / derivative
    if step >= 100 || math.abs(next - x) <= 1e-16 then next else legendreZero(next, step + 1)

  // the normal quantile far in the tail ---------------------------------------------------------

  /** Newton's method on `log Phi(x) = lp`, from `x² = -2 lp - log(-4 pi lp)`, which is where
    * `log Phi(x) = -x²/2 - log(-x) - log(2 pi)/2` puts it.
    */
  private def farLogQuantile(lp: Double): Double =
    @annotation.tailrec
    def newton(x: Double, step: Int): Double =
      val next = x - (farLogPhi(x) - lp) * millsSeries(x) / -x
      if step >= 20 || math.abs(next - x) <= Epsilon * math.abs(next) then next
      else newton(next, step + 1)
    newton(-math.sqrt(-2.0 * lp - math.log(-4.0 * math.Pi * lp)), 0)

  /** `log Phi(x)` for `x` below -37, from Mills' ratio. */
  private def farLogPhi(x: Double): Double =
    -0.5 * x * x - math.log(-x) - 0.5 * Log2Pi + math.log1p(millsSeries(x) - 1.0)

  /** `-x Phi(x) / phi(x) = 1 - 1/x² + 3/x⁴ - 15/x⁶ + ...` (DLMF 7.12.1), to eight terms: at
    * `|x| = 37` the first omitted term is below 1e-17.
    */
  private def millsSeries(x: Double): Double =
    val inv2 = 1.0 / (x * x)
    1.0 + inv2 * (-1.0 + inv2 * (3.0 + inv2 * (-15.0 + inv2 * (105.0 + inv2 * (-945.0 +
      inv2 * (10395.0 + inv2 * -135135.0))))))

  private def digammaLarge(z: Double): Double =
    val inv = 1.0 / z
    val inv2 = inv * inv
    val series = inv2 * (-1.0 / 12.0 + inv2 * (1.0 / 120.0 + inv2 * (-1.0 / 252.0 +
      inv2 * (1.0 / 240.0 + inv2 * (-1.0 / 132.0 + inv2 * (691.0 / 32760.0))))))
    math.log(z) - 0.5 * inv + series

  /** lgamma(z) minus Stirling's approximation of it: a quantity of order 1/(12z), which is where
    * all the precision of [[lbeta]] lives.
    */
  private def stirlingDiff(z: Double): Double =
    if z < StirlingThreshold then lgamma(z) - stirlingApproximation(z)
    else
      val inv = 1.0 / z
      val inv2 = inv * inv
      inv * (1.0 / 12.0 + inv2 * (-1.0 / 360.0 + inv2 * (1.0 / 1260.0 +
        inv2 * (-1.0 / 1680.0 + inv2 * (1.0 / 1188.0)))))

  private def stirlingApproximation(z: Double): Double =
    0.5 * Log2Pi + (z - 0.5) * math.log(z) - z

  private def isNonPositiveInteger(x: Double): Boolean = x <= 0.0 && x == math.rint(x)

  /** sin(pi x), folded around the **nearest integer** rather than around a period.
    *
    * The distinction decides three digits. Near an integer the sine is small, and it is only its
    * relative accuracy that matters: computing it as `cos(pi (0.5 - r))` with an argument close to
    * pi/2 costs the absolute error of that argument, which at x = -0.001 is 5e-14 of a result of
    * 0.003. Folding to the small fractional part keeps the argument small and the sine exact.
    */
  private def sinPi(x: Double): Double =
    val n = math.rint(x)
    val f = x - n
    val value =
      if math.abs(f) <= 0.25 then math.sin(math.Pi * f)
      else math.copySign(math.cos(math.Pi * (0.5 - math.abs(f))), f)
    if isEven(n) then value else -value

  private def cosPi(x: Double): Double =
    val n = math.rint(x)
    val f = x - n
    val value =
      if math.abs(f) <= 0.25 then math.cos(math.Pi * f)
      else math.sin(math.Pi * (0.5 - math.abs(f)))
    if isEven(n) then value else -value

  private def isEven(n: Double): Boolean = n.toLong % 2L == 0L

  private def poly(coefficients: List[Double], x: Double): Double =
    coefficients.foldLeft(0.0)((acc, c) => acc * x + c)

  // Coefficients of AS241 (Wichura 1988), as used by R's qnorm.
  private def centralNumerator(r: Double): Double = poly(
    List(2509.0809287301226727, 33430.575583588128105, 67265.770927008700853, 45921.953931549871457,
      13731.693765509461125, 1971.5909503065514427, 133.14166789178437745, 3.387132872796366608),
    r
  )

  private def centralDenominator(r: Double): Double = poly(
    List(5226.495278852854561, 28729.085735721942674, 39307.89580009271061, 21213.794301586595867,
      5394.1960214247511077, 687.1870074920579083, 42.313330701600911252, 1.0),
    r
  )

  private def nearNumerator(r: Double): Double = poly(
    List(7.7454501427834140764e-4, 0.0227238449892691845833, 0.24178072517745061177,
      1.27045825245236838258, 3.64784832476320460504, 5.7694972214606914055, 4.6303378461565452959,
      1.42343711074968357734),
    r
  )

  private def nearDenominator(r: Double): Double = poly(
    List(1.05075007164441684324e-9, 5.475938084995344946e-4, 0.0151986665636164571966,
      0.14810397642748007459, 0.68976733498510000455, 1.6763848301838038494, 2.05319162663775882187,
      1.0),
    r
  )

  private def farNumerator(r: Double): Double = poly(
    List(2.01033439929228813265e-7, 2.71155556874348757815e-5, 0.0012426609473880784386,
      0.026532189526576123093, 0.29656057182850489123, 1.7848265399172913358, 5.4637849111641143699,
      6.6579046435011037772),
    r
  )

  private def farDenominator(r: Double): Double = poly(
    List(2.04426310338993978564e-15, 1.4215117583164458887e-7, 1.8463183175100546818e-5,
      7.868691311456132591e-4, 0.0148753612908506148525, 0.13692988092273580531,
      0.59983220655588793769, 1.0),
    r
  )
