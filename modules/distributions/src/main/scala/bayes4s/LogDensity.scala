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

import scala.annotation.tailrec
import scala.annotation.targetName

import bayes4s.syntax.*

/** Log densities written against `Real[A]`: evaluated as values, differentiated by the tape,
  * checked against dual numbers, from one definition.
  *
  * Normalising constants are included, as in Stan's `*_lpdf`. The out-of-domain contract is the
  * one the laws already follow, read on this layer:
  *
  *   - a variate outside the support gives `-Inf`, which is what lets a sampler reject a proposal
  *     instead of crashing on it;
  *   - an **invalid parameter gives `NaN`** rather than an exception or a plausible number. The
  *     sampler treats a `NaN` log density as a rejected, divergent proposal, which is what makes a
  *     badly specified model visible instead of silently wandering. The same argument gives
  *     `Left(InvalidArgument)` from the smart constructor of the corresponding law, and the 361
  *     invalid cases of Stan Math test both layers.
  *
  * "Invalid" is the same rule throughout the library and slightly stricter than Stan's, which
  * rejects an infinite scale for some laws and not for others: here every parameter must be
  * finite, and a scale must in addition be strictly positive.
  *
  * Each function is written as the formula it is, through the operators of `bayes4s.syntax`, and
  * it is the same formula the law layer evaluates in `Double` — which is what carries the Stan
  * Math and mpmath validation of phases 1 and 1b over to the layer the models are written
  * against.
  * **Example.**
  * Every density takes its parameters in Stan's order and returns a log density. Inside a model the
  * scalar is `A`, so constants are lifted:
  *
  * ```scala
  * //{
  * import bayes4s.syntax.*
  * //}
  * // At `Double`, for a quick check at the REPL.
  * val atDouble: Double = LogDensity.normal(1.5, 0.0, 1.0)
  *
  * /** The same calls inside a model's prior, where the scalar is whatever the interpreter wants. */
  * def prior[A: Real](mu: A, sigma: A): A =
  *   LogDensity.normal(mu, 0.0.lift[A], 5.0.lift[A]) +
  *     LogDensity.halfNormal(sigma, 1.0.lift[A])
  *
  * // Outside the support it is -Inf rather than an exception, which is what lets a sampler reject a
  * // proposal instead of crashing on it.
  * val impossible: Double = LogDensity.halfNormal(-1.0, 1.0)
  * ```
  */
object LogDensity:

  // --- the continuous families ----------------------------------------------------------------

  def normal[A: Real](x: A, mu: A, sigma: A): A =
    if !finite(mu) || !scale(sigma) then nan
    else
      val z = (x - mu) / sigma
      -(z * z * 0.5) - log(sigma) - Laws.HalfLog2Pi

  def halfNormal[A: Real](x: A, sigma: A): A =
    if !scale(sigma) then nan
    else if below(x, 0.0) then outside(x)
    else
      val z = x / sigma
      Laws.HalfLog2OverPi.lift[A] - log(sigma) - z * z * 0.5

  def logNormal[A: Real](x: A, mu: A, sigma: A): A =
    if !finite(mu) || !scale(sigma) then nan
    else if !above(x, 0.0) then outside(x)
    else
      val logX = log(x)
      val z = (logX - mu) / sigma
      -(z * z * 0.5) - log(sigma) - Laws.HalfLog2Pi - logX

  /** Shape and **rate**, as in Stan. */
  def gamma[A: Real](x: A, shape: A, rate: A): A =
    if !positive(shape) || !positive(rate) then nan
    else if below(x, 0.0) then outside(x)
    else if value(x) == 0.0 then
      // The density at the boundary is not a limit to be guessed: it diverges below shape 1, is
      // the rate itself at shape 1, and vanishes above.
      if value(shape) < 1.0 then infinite
      else if value(shape) == 1.0 then log(rate)
      else negativeInfinite
    else shape * log(rate) - lgamma(shape) + (shape - 1.0) * log(x) - rate * x

  def beta[A: Real](x: A, alpha: A, beta: A): A =
    if !positive(alpha) || !positive(beta) then nan else betaWithin(x, alpha, beta)

  /** The beta density for shapes already known to be valid, so that the proportion
    * parameterisation is this formula and not a second copy of it.
    */
  private def betaWithin[A: Real](x: A, alpha: A, beta: A): A =
    if below(x, 0.0) || above(x, 1.0) then outside(x)
    else if value(x) == 0.0 then boundary(alpha, alpha, beta)
    else if value(x) == 1.0 then boundary(beta, alpha, beta)
    else (alpha - 1.0) * log(x) + (beta - 1.0) * log1p(-x) - lbeta(alpha, beta)

  private def boundary[A: Real](exponent: A, alpha: A, beta: A): A =
    if value(exponent) < 1.0 then infinite
    else if value(exponent) == 1.0 then -lbeta(alpha, beta)
    else negativeInfinite

  def logistic[A: Real](x: A, mu: A, sigma: A): A =
    if !finite(mu) || !scale(sigma) then nan
    else
      val z = (x - mu) / sigma
      -z - log(sigma) - log1pExp(-z) * 2.0

  def studentT[A: Real](x: A, nu: A, mu: A, sigma: A): A =
    if !positive(nu) || !finite(mu) || !scale(sigma) then nan
    else studentTAt(x, nu, mu, sigma)

  /** The Student-t without its parameter checks, so that the half law is the full law plus `log 2`
    * and not a second copy of the formula.
    */
  private def studentTAt[A: Real](x: A, nu: A, mu: A, sigma: A): A =
    val z = (x - mu) / sigma
    val half = (nu + 1.0) * 0.5
    lgamma(half) - lgamma(nu * 0.5) - log(nu) * 0.5 - Laws.HalfLogPi - log(sigma) -
      half * log1p(z * z / nu)

  def cauchy[A: Real](x: A, mu: A, sigma: A): A =
    if !finite(mu) || !scale(sigma) then nan
    else
      val z = (x - mu) / sigma
      -Laws.LogPi.lift[A] - log(sigma) - log1p(z * z)

  def halfStudentT[A: Real](x: A, nu: A, sigma: A): A =
    if !positive(nu) || !scale(sigma) then nan
    else if below(x, 0.0) then outside(x)
    else Laws.Log2.plusLifted(studentTAt(x, nu, 0.0.lift[A], sigma))

  def halfCauchy[A: Real](x: A, sigma: A): A =
    if !scale(sigma) then nan
    else if below(x, 0.0) then outside(x)
    else
      val z = x / sigma
      Laws.Log2.lift[A] - Laws.LogPi - log(sigma) - log1p(z * z)

  /** Rate parameterisation, as in Stan, where the argument is called `beta`. */
  def exponential[A: Real](x: A, rate: A): A =
    if !positive(rate) then nan
    else if below(x, 0.0) then outside(x)
    else log(rate) - rate * x

  // --- the continuous families of docs/design.md, D-187 ----------------------------------------
  //
  // Each is Stan's density of the same name, its arguments in Stan's order. Where the form
  // differs from the one Stan Math writes, the Scaladoc says which digits the difference keeps.
  // No law here puts mass at an infinity: an infinite variate gives `-Inf`, where Stan throws
  // for some of these and not for others.

  /** Stan's `uniform_lpdf`: `-log(beta - alpha)` on the closed interval `[alpha, beta]`, both
    * bounds included as in Stan, and `NaN` unless `alpha < beta`.
    */
  def uniform[A: Real](x: A, alpha: A, beta: A): A =
    if !finite(alpha) || !finite(beta) || !(value(alpha) < value(beta)) then nan
    else if value(x).isNaN then nan
    else if below(x, value(alpha)) || above(x, value(beta)) then negativeInfinite
    else if (value(beta) - value(alpha)).isInfinite then
      // Two bounds of opposite signs near the largest double: the width is taken by halves.
      -(log(beta * 0.5 - alpha * 0.5) + Laws.Log2)
    else -log(beta - alpha)

  /** Stan's `double_exponential_lpdf`, the Laplace density of location `mu` and scale `sigma`.
    * At `x = mu` the density has a corner, and its derivative in `x` and in `mu` is 0 there, as
    * Stan Math's is (`double_exponential_lpdf.hpp`).
    */
  def doubleExponential[A: Real](x: A, mu: A, sigma: A): A =
    if !finite(mu) || !scale(sigma) then nan
    else if atInfinity(x) then negativeInfinite
    else -(abs(x - mu) / sigma) - log(sigma) - Laws.Log2

  /** Stan's `skew_double_exponential_lpdf`: a double exponential whose two sides decay at
    * different rates, `2 (1 - tau) / sigma` below `mu` and `2 tau / sigma` above, so that `tau`
    * is the probability of being below `mu`. At `tau = 1/2` it is [[doubleExponential]].
    *
    * `tau` is strictly between 0 and 1, where Stan allows both ends: at either end one side has
    * no decay at all and the function is not a density. The corner at `x = mu` is Stan Math's
    * (`skew_double_exponential_lpdf.hpp`), with a derivative of 0 in `x` and in `mu`.
    */
  def skewDoubleExponential[A: Real](x: A, mu: A, sigma: A, tau: A): A =
    if !finite(mu) || !scale(sigma) || !(value(tau) > 0.0 && value(tau) < 1.0) then nan
    else if atInfinity(x) then negativeInfinite
    else
      val at = value(x)
      val centre = value(mu)
      val side =
        if at < centre then (-tau + 1.0) * (mu - x)
        else if at > centre then tau * (x - mu)
        else if at == centre then 0.0.lift[A]
        else nan
      Laws.Log2.lift[A] + log(tau) + log1p(-tau) - log(sigma) - side / sigma * 2.0

  /** Stan's `gumbel_lpdf`, the law of the largest of many: location `mu`, scale `beta`. */
  def gumbel[A: Real](x: A, mu: A, beta: A): A =
    if !finite(mu) || !scale(beta) then nan
    else if atInfinity(x) then negativeInfinite
    else
      val z = (x - mu) / beta
      // A quotient that has overflowed below: the double exponential there is beyond any double.
      if value(z) == Double.NegativeInfinity then negativeInfinite
      else -log(beta) - z - exp(-z)

  /** Stan's `exp_mod_normal_lpdf`: the sum of a normal of location `mu` and scale `sigma` and
    * an independent exponential of rate `lambda`.
    *
    * Stan Math writes it as `log(lambda/2) + lambda (mu + lambda sigma²/2 - x) + log erfc(v)`
    * with `v = (lambda sigma - z) / sqrt 2` and `z = (x - mu) / sigma`. Below the point where the
    * normal and the exponential meet, `v >= 0`, the last two terms are `v² - z²/2` and
    * `-v² + log erfcx(v)`: they cancel, the more so the narrower the normal is against the
    * exponential, and from `v = 26.6` the second is `-Inf`. The `v²` is cancelled here by hand,
    * which leaves `log(lambda/2) - z²/2 + log erfcx(v)`, every term of one sign. Above that
    * point nothing cancels and the form is Stan's.
    */
  def expModNormal[A: Real](x: A, mu: A, sigma: A, lambda: A): A =
    if !finite(mu) || !scale(sigma) || !positive(lambda) then nan
    else if value(x).isNaN then nan
    else if atInfinity(x) then negativeInfinite
    else
      val z = (x - mu) / sigma
      val rate = lambda * sigma
      if value(rate) == Double.PositiveInfinity then
        // An exponential too short to be told from none: what is left is the normal.
        -(z * z * 0.5) - log(sigma) - Laws.HalfLog2Pi
      else
        val v = (rate - z) * InvSqrt2
        if value(v) >= 0.0 then log(lambda) - Laws.Log2 - z * z * 0.5 + logErfcx(v)
        else
          // Stan's two terms, kept apart: written as `rate (rate / 2 - z)` their partials in
          // `sigma` would be two numbers of `lambda z` that cancel to `lambda² sigma`. Only
          // where `rate²` is beyond a double are they taken together, and the sum is `-Inf`.
          val exponent =
            if value(rate) > SquareOverflows then rate * (rate * 0.5 - z)
            else lambda * (mu - x) + rate * rate * 0.5
          log(lambda) - Laws.Log2 + exponent + logErfc(v)

  /** Stan's `skew_normal_lpdf`: location `xi`, scale `omega` and shape `alpha`, the normal at
    * `alpha = 0` and skewed to the right above it.
    *
    * `-log(2 pi)/2 - log(omega) - z²/2 + log erfc(-alpha z / sqrt 2)`, with the last term kept
    * where Stan Math's `log(erfc(...))` loses it: on the thin side of a strongly skewed law
    * `erfc` is below the smallest double from an argument of 26.6, and the density is not zero.
    */
  def skewNormal[A: Real](x: A, xi: A, omega: A, alpha: A): A =
    if !finite(xi) || !scale(omega) || !finite(alpha) then nan
    else if value(x).isNaN then nan
    else if atInfinity(x) then negativeInfinite
    else
      val z = (x - xi) / omega
      if value(z).isInfinite then negativeInfinite
      else -(z * z * 0.5) - log(omega) - Laws.HalfLog2Pi + logErfc(alpha * z * -InvSqrt2)

  /** Stan's `inv_gamma_lpdf`: the law of the reciprocal of a gamma of shape `alpha` and rate
    * `beta`, so `beta` is a scale here.
    */
  def invGamma[A: Real](x: A, alpha: A, beta: A): A =
    if !positive(alpha) || !positive(beta) then nan
    else if !above(x, 0.0) || atInfinity(x) then outside(x)
    else alpha * log(beta) - lgamma(alpha) - (alpha + 1.0) * log(x) - beta / x

  /** Stan's `chi_square_lpdf`: a gamma of shape `nu / 2` and rate one half. At zero the density
    * is the gamma's: infinite below two degrees of freedom, one half at two, zero above.
    */
  def chiSquare[A: Real](x: A, nu: A): A =
    if !positive(nu) then nan
    else if below(x, 0.0) || atInfinity(x) then outside(x)
    else if value(x) == 0.0 then
      if value(nu) < 2.0 then infinite
      else if value(nu) == 2.0 then -Laws.Log2.lift[A]
      else negativeInfinite
    else
      val half = nu * 0.5
      (half - 1.0) * log(x) - x * 0.5 - half * Laws.Log2 - lgamma(half)

  /** Stan's `inv_chi_square_lpdf`: the law of the reciprocal of a chi-squared of `nu` degrees of
    * freedom.
    */
  def invChiSquare[A: Real](x: A, nu: A): A =
    if !positive(nu) then nan
    else if !above(x, 0.0) || atInfinity(x) then outside(x)
    else
      val half = nu * 0.5
      -(half * Laws.Log2) - lgamma(half) - (half + 1.0) * log(x) - inv(x) * 0.5

  /** Stan's `scaled_inv_chi_square_lpdf`: `nu sigma²` over a chi-squared of `nu` degrees of
    * freedom, the conjugate prior of a normal variance. `sigma²` is never formed alone:
    * `sigma (sigma / x)` is the same number where `sigma²` would have overflowed.
    */
  def scaledInvChiSquare[A: Real](x: A, nu: A, sigma: A): A =
    if !positive(nu) || !scale(sigma) then nan
    else if !above(x, 0.0) || atInfinity(x) then outside(x)
    else
      val half = nu * 0.5
      half * log(half) - lgamma(half) + nu * log(sigma) - (half + 1.0) * log(x) -
        half * sigma * (sigma / x)

  /** Stan's `weibull_lpdf`: shape `alpha` and scale `sigma`. At zero the density is infinite
    * below a shape of 1, `1 / sigma` at it, the exponential's, and zero above.
    */
  def weibull[A: Real](x: A, alpha: A, sigma: A): A =
    if !positive(alpha) || !scale(sigma) then nan
    else if below(x, 0.0) || atInfinity(x) then outside(x)
    else if value(x) == 0.0 then
      if value(alpha) < 1.0 then infinite
      else if value(alpha) == 1.0 then -log(sigma)
      else negativeInfinite
    else
      val l = logQuotient(x, sigma)
      log(alpha) - log(sigma) + (alpha - 1.0) * l - exp(alpha * l)

  /** Stan's `frechet_lpdf`: the law of the reciprocal of a Weibull variate, shape `alpha` and
    * scale `sigma`.
    */
  def frechet[A: Real](x: A, alpha: A, sigma: A): A =
    if !positive(alpha) || !scale(sigma) then nan
    else if !above(x, 0.0) || atInfinity(x) then outside(x)
    else
      val l = logQuotient(x, sigma)
      log(alpha) - log(sigma) - (alpha + 1.0) * l - exp(-(alpha * l))

  /** Stan's `rayleigh_lpdf`: the length of a vector of two independent normals of scale
    * `sigma`. `x²` and `sigma²` are never formed: the quotient is squared.
    */
  def rayleigh[A: Real](x: A, sigma: A): A =
    if !scale(sigma) then nan
    else if !above(x, 0.0) || atInfinity(x) then outside(x)
    else
      val z = x / sigma
      logQuotient(x, sigma) - log(sigma) - z * z * 0.5

  /** Stan's `loglogistic_lpdf`: the law of the exponential of a logistic variate, with scale
    * `alpha`, its median, and shape `beta`.
    *
    * The definition holds `(x / alpha)^beta`, which is beyond a double from a few hundred
    * decades either way. It is never formed: `log(1 + (x / alpha)^beta)` is `log1pExp` of
    * `beta log(x / alpha)`, which is exact where the power is not a number.
    */
  def logLogistic[A: Real](x: A, alpha: A, beta: A): A =
    if !scale(alpha) || !positive(beta) then nan
    else if below(x, 0.0) || atInfinity(x) then outside(x)
    else if value(x) == 0.0 then
      if value(beta) < 1.0 then infinite
      else if value(beta) == 1.0 then -log(alpha)
      else negativeInfinite
    else
      val l = logQuotient(x, alpha)
      log(beta) - log(alpha) + (beta - 1.0) * l - log1pExp(beta * l) * 2.0

  /** Stan's `pareto_lpdf`: the power law above `yMin` with tail index `alpha`. At `x = yMin`,
    * which belongs to the support, the density is `alpha / yMin`.
    */
  def pareto[A: Real](x: A, yMin: A, alpha: A): A =
    if !scale(yMin) || !positive(alpha) then nan
    else if value(x).isNaN then nan
    else if below(x, value(yMin)) || atInfinity(x) then negativeInfinite
    else log(alpha) - log(x) - alpha * logQuotient(x, yMin)

  /** Stan's `pareto_type_2_lpdf`, the Lomax law moved to `mu`: scale `lambda` and tail index
    * `alpha`, on `x >= mu`.
    */
  def paretoType2[A: Real](x: A, mu: A, lambda: A, alpha: A): A =
    if !finite(mu) || !scale(lambda) || !positive(alpha) then nan
    else if value(x).isNaN then nan
    else if below(x, value(mu)) || atInfinity(x) then negativeInfinite
    else log(alpha) - log(lambda) - (alpha + 1.0) * log1pQuotient(x - mu, lambda)

  /** Stan's `beta_proportion_lpdf`: the beta law by its mean `mu`, strictly between 0 and 1, and
    * its precision `kappa`, which is the beta of shapes `mu kappa` and `(1 - mu) kappa`.
    */
  def betaProportion[A: Real](x: A, mu: A, kappa: A): A =
    if !(value(mu) > 0.0 && value(mu) < 1.0) || !positive(kappa) then nan
    else betaWithin(x, mu * kappa, (-mu + 1.0) * kappa)

  /** Stan's `von_mises_lpdf`: the density on the circle of an angle about `mu` with
    * concentration `kappa`, as a function of period `2 pi` on the whole line. `kappa = 0` is the
    * uniform law on the circle, as in Stan.
    *
    * Stan Math writes `kappa cos(mu - x) - log(2 pi) - log I_0(kappa)`, whose first and last
    * terms are both near `kappa` at a high concentration and cancel near the mode. Here each has
    * `kappa` taken out of it: `cos(d) - 1` is `-2 sin²(d / 2)`, and `log I_0(kappa) - kappa` is
    * the logarithm of the scaled Bessel function, which is computed as such.
    */
  def vonMises[A: Real](x: A, mu: A, kappa: A): A =
    if !finite(mu) || !finite(kappa) || value(kappa) < 0.0 then nan
    else if atInfinity(x) then negativeInfinite
    else
      val half = sin((x - mu) * 0.5)
      -Laws.Log2Pi.lift[A] - logScaledBesselZero(kappa) - kappa * (half * half) * 2.0

  /** `log(x / scale)` for two positive numbers, as one node: the logarithm of the quotient,
    * which is exact to a rounding where the two are close, or the difference of the logarithms
    * where the quotient itself is beyond a double or below the normal ones.
    *
    * Its partials are `1/x` and `-1/scale`, written as such. Left to the quotient they would be
    * `1/scale` and `-x/scale²` over `x/scale`, and `x/scale²` leaves the doubles long before
    * either argument does.
    */
  private def logQuotient[A: Real](x: A, scale: A): A =
    val top = value(x)
    val bottom = value(scale)
    val quotient = top / bottom
    val result =
      if quotient >= java.lang.Double.MIN_NORMAL && quotient < Double.PositiveInfinity then
        math.log(quotient)
      else math.log(top) - math.log(bottom)
    Real[A].primitive2(x, scale, result, 1.0 / top, -1.0 / bottom)

  /** `log(1 + excess / scale)` for `excess >= 0` and a positive scale, as one node: `log1p` of
    * the quotient, or the difference of the logarithms where the quotient is beyond a double and
    * is its own `1 + quotient`. Its partials are `1 / (scale + excess)` and
    * `-excess / (scale (scale + excess))`, in which nothing is squared.
    */
  private def log1pQuotient[A: Real](excess: A, scale: A): A =
    val top = value(excess)
    val bottom = value(scale)
    val quotient = top / bottom
    val result =
      if quotient == Double.PositiveInfinity then math.log(top) - math.log(bottom)
      else math.log1p(quotient)
    val total = bottom + top
    Real[A].primitive2(excess, scale, result, 1.0 / total, -(top / total) / bottom)

  /** [[Special.logErfc]] as one node, with its derivative. */
  private def logErfc[A: Real](a: A): A =
    val r = Real[A]
    val v = value(a)
    r.primitive1(
      a,
      Special.logErfc(v),
      if r.wantsPartials then Special.logErfcDerivative(v) else 0.0
    )

  /** [[Special.logErfcx]] as one node, with its derivative. */
  private def logErfcx[A: Real](a: A): A =
    val r = Real[A]
    val v = value(a)
    r.primitive1(
      a,
      Special.logErfcx(v),
      if r.wantsPartials then Special.logErfcxDerivative(v) else 0.0
    )

  /** `log I_0(kappa) - kappa` as one node, with its derivative `I_1 / I_0 - 1`. */
  private def logScaledBesselZero[A: Real](kappa: A): A =
    val (result, slope) = Bessel.logModifiedFirstKindZeroScaled(value(kappa))
    Real[A].primitive1(kappa, result, slope)

  private val InvSqrt2: Double = 1.0 / math.sqrt(2.0)

  /** Above this a square is beyond the largest double. */
  private val SquareOverflows: Double = 1e154

  /** Categories from 1 to `cuts.length + 1`, as in Stan and in the book.
    *
    * A middle category is the difference of two logistic functions, and the form that difference
    * is written in is the whole of its numerical content. Subtracting the two probabilities — the
    * way the definition reads — loses 1.3e-5 relative for the second of four categories at a log
    * odds of 30, where both probabilities are within 1e-13 of one. The identity used instead is
    * Stan's `log_inv_logit_diff`, with `a = eta - cuts(k-2)` and `b = eta - cuts(k-1)`:
    *
    * {{{log(invLogit(a) - invLogit(b)) = logInvLogit(a) + log(1 - exp(b - a)) + log1mInvLogit(b)}}}
    *
    * Every term is computed where it keeps its digits, the gap `a - b` is the difference of the two
    * cut points and never of two numbers that nearly agree, and nothing in it can overflow: the
    * mirror identity through `expm1(a - b)` is equally exact and `expm1` overflows above 710, which
    * is how `LogDensityTotalitySuite` found it.
    *
    * Equal cut points are allowed, and leave their category exactly no mass: that is the correct
    * limit and keeps the function total, where Stan refuses them. Cut points that **decrease** are
    * not an ordering at all and give `NaN`, as does a category outside `1..K` getting `-Inf`.
    */
  def orderedLogistic[A: Real](k: Int, eta: A, cuts: IArray[A]): A =
    val categories = cuts.length + 1
    if !finite(eta) || !increasing(cuts) then nan
    else if k < 1 || k > categories then negativeInfinite
    else orderedCategory(k, eta, cuts)

  /** The log mass of every category in turn: `orderedLogistic(k, eta, cuts)` for `k` from 1 to
    * `cuts.length + 1`, with the arguments checked once instead of once per category.
    *
    * A model that reads a whole delay distribution asks for every category of the same cut points,
    * and checking that they increase costs as much as a category does: asked one at a time, the
    * checks are the square of the number of categories and most of the work. The categories
    * themselves are computed exactly as [[orderedLogistic]] computes them, in the same order, so a
    * tape records the same nodes and gives the same gradient to the last bit.
    */
  private[bayes4s] def orderedLogisticAll[A: Real](eta: A, cuts: IArray[A]): IArray[A] =
    val r = Real[A]
    val categories = cuts.length + 1
    // Each cut point is read from the interpreter's array once, and its value once: every
    // category reads two of them, and the checks read them all.
    val held = Vector.tabulate(cuts.length)(j => cuts(j))
    val at = doublesOf(cuts.length)(j => value(held(j)))
    if !finite(eta) || !increasingValues(at) then r.vectorOf(categories)(_ => nan)
    else
      // Two neighbouring categories read the cut point between them at the same log odds, one as
      // `log1mInvLogit` and the next as `logInvLogit`, and the two take one exponential and one
      // logarithm. Both are computed here, once per cut point (docs/design.md, D-183).
      val level = value(eta)
      val odds = doublesOf(cuts.length)(j => level - at(j))
      val decays = doublesOf(cuts.length)(j => LogExp.decay(odds(j)))
      val logs = doublesOf(cuts.length)(j => math.log1p(decays(j)))
      r.vectorOf(categories)(i => orderedCategoryShared(i + 1, eta, held, odds, decays, logs))

  /** Category `k` of `1..cuts.length + 1`, for arguments already known to be an ordering. */
  private def orderedCategory[A: Real](k: Int, eta: A, cuts: IArray[A]): A =
    val categories = cuts.length + 1
    if k == 1 then log1mInvLogit(eta - cuts(0))
    else if k == categories then logInvLogit(eta - cuts(categories - 2))
    else
      logInvLogit(eta - cuts(k - 2)) + log1mExpNegative(cuts(k - 1) - cuts(k - 2)) +
        log1mInvLogit(eta - cuts(k - 1))

  /** [[orderedCategory]], with the exponential and the logarithm each cut point's two terms share
    * handed in: `decays(j)` and `logs(j)` are `LogExp.decay` and its `log1p` at `odds(j)`, the log
    * odds at cut point `j`. Every term is the node [[orderedCategory]] pushes, in the same place,
    * holding the same doubles.
    */
  private def orderedCategoryShared[A: Real](
      k: Int,
      eta: A,
      cuts: Vector[A],
      odds: IArray[Double],
      decays: IArray[Double],
      logs: IArray[Double]
  ): A =
    val categories = cuts.length + 1
    if k == 1 then logBelow(eta - cuts(0), odds(0), decays(0), logs(0))
    else if k == categories then
      val last = categories - 2
      logAbove(eta - cuts(last), odds(last), decays(last), logs(last))
    else
      logAbove(eta - cuts(k - 2), odds(k - 2), decays(k - 2), logs(k - 2)) +
        log1mExpNegative(cuts(k - 1) - cuts(k - 2)) +
        logBelow(eta - cuts(k - 1), odds(k - 1), decays(k - 1), logs(k - 1))

  /** `logInvLogit(x)` as the one node it is, from the exponential and the logarithm computed for
    * log odds of `at`. An interpreter whose difference is another number than `at` gets the term
    * computed from scratch.
    */
  private def logAbove[A: Real](x: A, at: Double, decay: Double, log: Double): A =
    val v = value(x)
    if v == at then
      Real[A].primitive1(x, LogExp.logInvLogitGiven(v, log), LogExp.invLogitGiven(-v, decay))
    else logInvLogit(x)

  /** `log1mInvLogit(x)`, in the same way. */
  private def logBelow[A: Real](x: A, at: Double, decay: Double, log: Double): A =
    val v = value(x)
    if v == at then
      Real[A].primitive1(x, LogExp.log1mInvLogitGiven(v, log), -LogExp.invLogitGiven(v, decay))
    else log1mInvLogit(x)

  /** Stan's `ordered_probit`: categories from 1 to `cuts.length + 1`, of which category `k` is
    * where a normal variate of mean `eta` and unit scale falls between cut points `k - 1` and
    * `k`, the first and the last being the two half lines.
    *
    * Each category is one node, with its derivative in `eta` and in the one or two cut points it
    * reads. Its value is [[NormalInterval]]'s, which never subtracts two cumulative
    * probabilities: Stan Math takes the logarithm of the difference of two of their logarithms,
    * and between two cut points 1e-10 apart that difference has six digits.
    *
    * The conventions are the ordered logistic's. Equal cut points are allowed and leave their
    * category no mass, where Stan refuses them; cut points that decrease, a location that is not
    * finite and an empty vector of cut points give `NaN`; a category outside `1..K` gives `-Inf`.
    */
  def orderedProbit[A: Real](k: Int, eta: A, cuts: IArray[A]): A =
    val categories = cuts.length + 1
    if !finite(eta) || !increasing(cuts) then nan
    else if k < 1 || k > categories then negativeInfinite
    else
      val r = Real[A]
      val level = value(eta)
      if k == 1 then
        val x = value(cuts(0)) - level
        val slope = if r.wantsPartials then NormalInterval.slopeBelow(x) else 0.0
        r.primitive2(eta, cuts(0), NormalInterval.logBelow(x), -slope, slope)
      else if k == categories then
        val last = cuts(categories - 2)
        val x = level - value(last)
        val slope = if r.wantsPartials then NormalInterval.slopeBelow(x) else 0.0
        r.primitive2(eta, last, NormalInterval.logBelow(x), slope, -slope)
      else
        val low = cuts(k - 2)
        val high = cuts(k - 1)
        val lower = value(low)
        val upper = value(high)
        val mass =
          NormalInterval.between(lower - level, upper - level, upper - lower, r.wantsPartials)
        if mass.log == Double.NegativeInfinity then negativeInfinite
        else
          r.primitiveN(
            3,
            i => if i == 0 then eta else if i == 1 then low else high,
            mass.log,
            i => if i == 0 then mass.atLocation else if i == 1 then mass.atLower else mass.atUpper
          )

  /** `f(0)`, ..., `f(n - 1)`, computed in that order into a fresh array that is wrapped on the way
    * out: a `tabulate` of doubles that does not box them.
    */
  private def doublesOf(n: Int)(f: java.util.function.IntToDoubleFunction): IArray[Double] =
    val out = new Array[Double](n)
    java.util.Arrays.setAll(out, f)
    IArray.unsafeFromArray(out)

  /** `log(1 - exp(-gap))` for a non-negative gap, by the branch that keeps its digits on each side:
    * `log(-expm1(-gap))` while the gap is small enough for `1 - exp(-gap)` to cancel, `log1p` of
    * a tiny `exp(-gap)` once it is not. A gap of zero gives `-Inf`, an infinite gap gives zero, and
    * nothing in between overflows.
    */
  private def log1mExpNegative[A: Real](gap: A): A =
    if value(gap) < Laws.Log2 then log(-expm1(-gap)) else log1p(-exp(-gap))

  // --- the multivariate families --------------------------------------------------------------

  /** The multivariate Gaussian given the Cholesky factor of its covariance.
    *
    * `l` is a plain lower triangular matrix here rather than the `Cholesky` of `core.linalg`,
    * because in a model its entries are parameters: the invariant cannot be carried by a type that
    * was built once. It is checked instead, and a matrix that is not a factor — an entry above the
    * diagonal, a pivot that is not positive — gives `NaN`.
    */
  def multiNormalCholesky[A: Real](y: IArray[A], mu: IArray[A], l: IArray[IArray[A]]): A =
    val n = mu.length
    if y.length != n || !isFactor(l, n) || !mu.toList.forall(finite) then nan
    else
      val r = Real[A]
      val deviation = r.vectorOf(n)(i => y(i) - mu(i))
      val z = r.lowerSolve(l, deviation)
      val logDeterminant = r.sum(r.vectorOf(n)(i => log(l(i)(i))))
      -(0.5 * n * Laws.Log2Pi).lift[A] - logDeterminant - r.dot(z, z) * 0.5

  /** The LKJ prior on the Cholesky factor of a correlation matrix.
    *
    * The density is the constant plus a weighted sum of the logs of the diagonal: the weight
    * `2(eta - 1) + K - i - 1` is the exponent of the determinant and the Jacobian of `Sigma = L L'`
    * together. The off-diagonal entries do not appear at all, and their gradient is exactly zero.
    */
  def lkjCorrCholesky[A: Real](l: IArray[IArray[A]], eta: A): A =
    val n = l.length
    if n < 2 || !isFactor(l, n) || !positive(eta) then nan
    else
      val r = Real[A]
      val weighted = r.vectorOf(n)(i => log(l(i)(i)) * ((eta - 1.0) * 2.0 + (n - i - 1).toDouble))
      lkjLogConstant(n, eta) + r.sum(weighted)

  /** LKJ on a correlation **matrix**, Stan's `lkj_corr_lpdf`.
    *
    * `logConstant(K, eta) + (eta - 1) log det R`. The Cholesky form above is what a model should
    * declare — it is cheaper and cannot leave the set of valid correlation matrices — and this is
    * for evaluating the density at a matrix you already have, which is what the `rethinking`
    * facade's `dlkjcorr` does.
    *
    * The determinant comes from a Cholesky factorisation written in `Real[A]` rather than from
    * `core.linalg`, so that the density is differentiable like every other one here. A matrix that
    * is not symmetric, has a diagonal other than one, or is not positive definite is `NaN`: those
    * are invalid parameters, not impossible observations.
    */
  def lkjCorr[A: Real](r: IArray[IArray[A]], eta: A): A =
    val n = r.length
    if n < 2 || !isCorrelation(r, n) || !positive(eta) then nan
    else
      logDeterminant(r, n) match
        case None => nan
        case Some(logDet) => lkjLogConstant(n, eta) + (eta - 1.0.lift[A]) * logDet

  /** Symmetric, unit diagonal, and every entry finite. Positive definiteness is the Cholesky's
    * business, because a matrix can satisfy all three and still not be a correlation matrix.
    */
  private def isCorrelation[A: Real](r: IArray[IArray[A]], n: Int): Boolean =
    r.length == n && (0 until n).forall { i =>
      r(i).length == n && (0 until n).forall { j =>
        if i == j then value(r(i)(j)) == 1.0
        else finite(r(i)(j)) && math.abs(value(r(i)(j)) - value(r(j)(i))) <= 1e-12
      }
    }

  /** `log det` by Cholesky, or nothing when the matrix is not positive definite.
    *
    * The loop is the textbook one, written as a fold over an immutable vector of rows: the factor
    * is small — a correlation matrix in a model has a handful of dimensions — so the allocation
    * costs less than the mutation would be worth, and nothing has to be annotated.
    */
  private def logDeterminant[A: Real](r: IArray[IArray[A]], n: Int): Option[A] =
    val real = Real[A]
    val built = (0 until n).foldLeft(Option(Vector.empty[IArray[A]])) { (sofar, i) =>
      sofar.flatMap { rows =>
        val row = (0 to i).foldLeft(Option(Vector.empty[A])) { (made, j) =>
          made.flatMap { entries =>
            if j < i then
              // `L(i,j) = (A(i,j) - sum_k<j L(i,k) L(j,k)) / L(j,j)`, over the rows already built.
              val inner =
                (0 until j).foldLeft(real.const(0.0))((sum, k) => sum + entries(k) * rows(j)(k))
              Some(entries :+ (r(i)(j) - inner) / rows(j)(j))
            else
              // `L(i,i) = sqrt(A(i,i) - sum_k<i L(i,k)^2)`, over this row — which is the one being
              // built, so the sum is of `entries` against itself and not against a row that does
              // not exist yet.
              val inner =
                (0 until i).foldLeft(real.const(0.0))((sum, k) => sum + entries(k) * entries(k))
              val pivot = r(i)(i) - inner
              if value(pivot) <= 0.0 || !finite(pivot) then None
              else Some(entries :+ real.sqrt(pivot))
          }
        }
        row.map(entries => rows :+ Real[A].vectorOf(entries.length)(k => entries(k)))
      }
    }
    built.map(rows => real.sum(real.vectorOf(n)(i => log(rows(i)(i)))) * 2.0)

  /** The log normalising constant, by the product form of Theorem 5 of Lewandowski, Kurowicka and
    * Joe (2009), which needs no separate branch at `eta = 1`.
    */
  private def lkjLogConstant[A: Real](dimension: Int, eta: A): A =
    val r = Real[A]
    val terms = r.vectorOf(dimension - 1) { i =>
      val k = i + 1
      val shape = eta + (dimension - k - 1) / 2.0
      val weight = (dimension - k).toDouble
      ((eta * 2.0 - 2.0 + (dimension - k).toDouble) * weight) * Laws.Log2 +
        lbeta(shape, shape) * weight
    }
    -r.sum(terms)

  // --- the vectorised overloads ---------------------------------------------------------------

  /** One mean per observation, as Stan's vectorised signatures: the form a group effect takes.
    *
    * These delegate to the primitives of `Real[A]`, which a user is not expected to call: the
    * whole vector is one node of the tape, so ten thousand observations cost what one costs.
    */
  def normal[A: Real](ys: IArray[Double], mus: IArray[A], sigma: A): A =
    if ys.length != mus.length || !scale(sigma) then nan
    else Real[A].normalSum(ys, mus, sigma)

  /** A scale of its own for every observation. */
  @targetName("normalVaryingScale")
  def normal[A: Real](ys: IArray[Double], mus: IArray[A], sigmas: IArray[A]): A =
    if ys.length != mus.length || ys.length != sigmas.length then nan
    else if !sigmas.toList.forall(scale) then nan
    else Real[A].normalSum(ys, mus, sigmas)

  /** Several variates around one mean: the non-centred prior of a varying effect. */
  @targetName("normalCommonMean")
  def normal[A: Real](xs: IArray[A], mu: A, sigma: A): A =
    if !finite(mu) || !scale(sigma) then nan else Real[A].normalSum(xs, mu, sigma)

  // --- the domain rules, written once ---------------------------------------------------------

  private def value[A: Real](a: A): Double = Real[A].value(a)
  private def nan[A: Real]: A = Real[A].const(Double.NaN)
  private def infinite[A: Real]: A = Real[A].const(Double.PositiveInfinity)
  private def negativeInfinite[A: Real]: A = Real[A].const(Double.NegativeInfinity)

  /** A variate the law cannot produce has no density; a variate that is not a number is not a
    * variate, and IEEE arithmetic says so rather than this function.
    */
  private def outside[A: Real](x: A): A =
    if value(x).isNaN then nan else negativeInfinite

  private def finite[A: Real](a: A): Boolean =
    val v = value(a)
    !v.isNaN && !v.isInfinite

  private def positive[A: Real](a: A): Boolean = finite(a) && value(a) > 0.0

  /** A scale: positive and finite, uniformly, which is stricter than Stan is. */
  private def scale[A: Real](a: A): Boolean = positive(a)

  /** No law of this library puts mass at an infinity. */
  private def atInfinity[A: Real](x: A): Boolean = value(x).isInfinite

  private def below[A: Real](x: A, bound: Double): Boolean = value(x) < bound
  private def above[A: Real](x: A, bound: Double): Boolean = value(x) > bound

  private def increasing[A: Real](cuts: IArray[A]): Boolean =
    cuts.length >= 1 && (0 until cuts.length).forall(i => finite(cuts(i))) &&
      (1 until cuts.length).forall(i => value(cuts(i - 1)) <= value(cuts(i)))

  /** [[increasing]], asked of the cut points' values: the same comparisons of the same numbers. */
  private def increasingValues(at: IArray[Double]): Boolean =
    @tailrec def finiteFrom(i: Int): Boolean =
      i >= at.length || (!at(i).isNaN && !at(i).isInfinite && finiteFrom(i + 1))
    @tailrec def ascendingFrom(i: Int): Boolean =
      i >= at.length || (at(i - 1) <= at(i) && ascendingFrom(i + 1))
    at.length >= 1 && finiteFrom(0) && ascendingFrom(1)

  private def isFactor[A: Real](l: IArray[IArray[A]], n: Int): Boolean =
    l.length == n && (0 until n).forall { i =>
      l(i).length == n && (0 until n).forall { j =>
        if j > i then value(l(i)(j)) == 0.0
        else if j == i then positive(l(i)(j))
        else finite(l(i)(j))
      }
    }

/** Log masses written against `Real[A]`, under the same out-of-domain contract as [[LogDensity]].
  *
  * A count is an `Int` and never a parameter: nothing is differentiated with respect to it, and
  * the combinatorial factors it appears in are therefore ordinary constants, computed once in
  * `Double` by the same well-conditioned routines the law layer uses.
  * **Example.**
  * The counts' half of the same idea. Prefer the `…Log` forms when what you have is a linear
  * predictor: they never form a rate or a probability, so nothing is lost to rounding:
  *
  * ```scala
  * //{
  * import bayes4s.syntax.*
  * //}
  * /** A log rate from a linear predictor, read straight by `poissonLog`. */
  * def poissonLikelihood[A: Real](y: IArray[Int], logRate: IArray[A]): A =
  *   Real[A].poissonLogSum(y, logRate)
  *
  * /** The same counts under a gamma-Poisson, which adds a dispersion. */
  * def overDispersed[A: Real](y: IArray[Int], mean: A, dispersion: A): A =
  *   Real[A].sum(
  *     Real[A].vectorOf(y.length)(i => LogMass.negativeBinomial2(y(i), mean, dispersion))
  *   )
  *
  * // A negative count is -Inf, not an error.
  * val impossible: Double = LogMass.poissonLog(-1, 0.0)
  * ```
  */
object LogMass:

  def poisson[A: Real](k: Int, rate: A): A =
    if !Domain.nonNegative(rate) then Domain.nan
    else if k < 0 then Domain.negativeInfinite
    else if Domain.value(rate) == 0.0 then
      // All the mass at zero, which is what a Poisson thinned by a probability of zero means.
      if k == 0 then 0.0.lift[A] else Domain.negativeInfinite
    else if k == 0 then
      // The term `k log(rate)` is not formed rather than multiplied by zero: at a rate of 1e-300
      // it is a large number whose product with zero is zero, and at a rate of zero its
      // derivative would be an infinity times zero. Not forming it gives the exact gradient, -1.
      -rate
    else k.toDouble.timesLifted(log(rate)) - rate - Special.lgammaPlusOne(k)

  def poissonLog[A: Real](k: Int, logRate: A): A =
    if !Domain.finite(logRate) then Domain.nan
    else if k < 0 then Domain.negativeInfinite
    else k.toDouble.timesLifted(logRate) - exp(logRate) - Special.lgammaPlusOne(k)

  /** Poisson with an excess of zeros: the package's `dzipois(x, p, lambda)`.
    *
    * A mixture of two stories. With probability `p` nothing happened at all and the count is zero
    * for that reason; otherwise it is Poisson at `lambda`, which may also give zero. So
    *
    * {{{
    * P(0) = p + (1 - p) exp(-lambda)
    * P(k) = (1 - p) Poisson(k | lambda)        for k > 0
    * }}}
    *
    * Written entirely on the log scale through `logSumExp`, so a tiny `p` and a tiny `lambda` are
    * both exact where forming the probabilities and adding them would have lost the smaller one.
    * `p = 0` collapses onto the Poisson **exactly**, which the suite asserts rather than hopes.
    */
  def zeroInflatedPoisson[A: Real](k: Int, p: A, rate: A): A =
    if !Domain.unitInterval(p) || !Domain.nonNegative(rate) then Domain.nan
    else if k < 0 then Domain.negativeInfinite
    else
      val r = Real[A]
      // `log(1 - p)`, kept accurate for a `p` near zero where `log(1 - p)` would round to zero.
      val notInflated = log1p(r.negate(p))
      if k == 0 then
        // `p` and `(1 - p) exp(-lambda)`, added where neither can round the other away.
        r.logSumExp(r.vector(log(p), notInflated - rate))
      else notInflated + poisson(k, rate)

  /** Mean and dispersion, Stan's `neg_binomial_2`. */
  def negativeBinomial2[A: Real](k: Int, mu: A, phi: A): A =
    if !Domain.positive(mu) || !Domain.positive(phi) then Domain.nan
    else if k < 0 then Domain.negativeInfinite
    else
      // Each ratio becomes a log1p of the *other* side's ratio, which never cancels: at a
      // dispersion of 1e8 the pair (log mu - log(mu + phi)) agrees to six digits and keeps none.
      risingCoefficient(k, phi) - k.toDouble.timesLifted(log1p(phi / mu)) -
        phi * log1p(mu / phi)

  /** Shape and inverse scale, Stan's `neg_binomial`: the Gamma-Poisson predictive. */
  def negativeBinomial[A: Real](k: Int, alpha: A, beta: A): A =
    if !Domain.positive(alpha) || !Domain.positive(beta) then Domain.nan
    else if k < 0 then Domain.negativeInfinite
    else
      risingCoefficient(k, alpha) - alpha * log1p(1.0.lift[A] / beta) -
        k.toDouble.timesLifted(log1p(beta))

  /** log of the rising factorial coefficient C(k + a - 1, k), through `lbeta`.
    *
    * `lgamma(k + a) - lgamma(a) - lgamma(k + 1)` is the same number and loses it: at a = 1e8 the
    * first two terms are near 1.7e9 and their difference is near 18.
    */
  private def risingCoefficient[A: Real](k: Int, a: A): A =
    if k == 0 then 0.0.lift[A]
    else -log(k.toDouble.plusLifted(a)) - lbeta((k + 1).toDouble.lift[A], a)

  def binomial[A: Real](k: Int, n: Int, p: A): A =
    if n < 0 || !Domain.unitInterval(p) then Domain.nan
    else if k < 0 || k > n then Domain.negativeInfinite
    else if Domain.value(p) == 0.0 then if k == 0 then 0.0.lift[A] else Domain.negativeInfinite
    else if Domain.value(p) == 1.0 then if k == n then 0.0.lift[A] else Domain.negativeInfinite
    else
      Laws
        .logBinomialCoefficient(n.toDouble, k.toDouble)
        .plusLifted(
          k.toDouble.timesLifted(log(p))
        ) + (n - k).toDouble.timesLifted(log1p(-p))

  /** Never through the probability: exact at a log odds of 25, where `log(invLogit(25))` has
    * nothing left and SciPy is wrong.
    */
  def bernoulliLogit[A: Real](k: Int, eta: A): A =
    if !Domain.finite(eta) then Domain.nan
    else
      k match
        case 1 => logInvLogit(eta)
        case 0 => log1mInvLogit(eta)
        case _ => Domain.negativeInfinite

  def binomialLogit[A: Real](k: Int, n: Int, eta: A): A =
    if n < 0 || !Domain.finite(eta) then Domain.nan
    else if k < 0 || k > n then Domain.negativeInfinite
    else
      Laws
        .logBinomialCoefficient(n.toDouble, k.toDouble)
        .plusLifted(
          k.toDouble.timesLifted(logInvLogit(eta))
        ) + (n - k).toDouble.timesLifted(log1mInvLogit(eta))

  /** A binomial whose probability is itself Beta: the over-dispersed count. */
  def betaBinomial[A: Real](k: Int, n: Int, alpha: A, beta: A): A =
    if n < 0 || !Domain.positive(alpha) || !Domain.positive(beta) then Domain.nan
    else if k < 0 || k > n then Domain.negativeInfinite
    else
      Laws
        .logBinomialCoefficient(n.toDouble, k.toDouble)
        .plusLifted(
          lbeta(k.toDouble.plusLifted(alpha), (n - k).toDouble.plusLifted(beta))
        ) - lbeta(alpha, beta)

  // --- the discrete families of docs/design.md, D-188 ------------------------------------------

  /** `log C(k + a - 1, k)` and `log C(n, k)`, as [[risingCoefficient]] and the binomial's
    * coefficient are, through `Special.lbetaWide` in place of `Special.lbeta`: a count of 40 at
    * a dispersion of 2.5e6 is where `lbeta` is 1e-10 from its value, and these masses are held
    * to a few units of roundoff there. The masses above are left on `lbeta` (D-188).
    */
  private def logRising(k: Int, a: Double): Double =
    if k == 0 then 0.0 else -math.log(k + a) - Special.lbetaWide(k + 1.0, a)

  private def logChoose(n: Double, k: Double): Double =
    if k == 0.0 || k == n then 0.0
    else -math.log(n + 1.0) - Special.lbetaWide(k + 1.0, n - k + 1.0)

  /** Stan's `bernoulli`: 1 with probability `theta`, 0 otherwise. A probability of 0 or of 1 is
    * allowed, and leaves the other outcome no mass.
    */
  def bernoulli[A: Real](k: Int, theta: A): A =
    if !Domain.unitInterval(theta) then Domain.nan
    else
      k match
        case 1 => log(theta)
        case 0 => log1p(-theta)
        case _ => Domain.negativeInfinite

  /** Stan's `neg_binomial_2_log`: [[negativeBinomial2]] at a mean of `exp(eta)`, for an `eta`
    * whose exponential is beyond the doubles as for any other. One node.
    *
    * The mass is `log C(k + phi - 1, k) - k log(1 + phi / mu) - phi log(1 + mu / phi)`. Each
    * logarithm is `log1p` of a quotient where the mean and the quotient are ordinary doubles,
    * and the softplus of `eta - log(phi)`, or of its opposite, where one is not: at an `eta` of
    * 800 the mean is beyond the doubles and the second logarithm is `800 - log(phi)`. The
    * difference of the logarithms is not used where the quotient is, because its rounding is
    * that of `log(phi)`, 230 units of the quotient at a dispersion of 1e100.
    *
    * The partial in `eta` is `phi (k - mu) / (mu + phi)`, from the two shares `mu / (mu + phi)`
    * and `phi / (mu + phi)`, each formed without the sum where the sum is not a double. The one
    * in `phi` is
    *
    * {{{(psi(k + phi) - psi(phi) - k / (mu + phi)) + (mu / (mu + phi) - log(1 + mu / phi))}}}
    *
    * of which each bracket is the difference of two numbers that agree to as many digits as
    * `phi` has before its point, and the whole falls as `1 / phi²`: the law is a Poisson's in
    * the limit, and does not move with `phi` there.
    *
    * The first bracket has two poles at a small `phi`, `1 / phi` in the digammas and
    * `k / (mu + phi)`, and at a mean far below the dispersion what is left of them is far below
    * either: 0.04 of two numbers of 1e8 at a count of 1, a log mean of -40 and a dispersion of
    * 1e-8. The pole of the digammas is taken out by `psi(phi) = psi(phi + 1) - 1 / phi`, and the
    * two are one quotient of the shares above,
    *
    * {{{(mu / (mu + phi) - (k - 1) phi / (mu + phi)) / phi + psi(phi + k) - psi(phi + 1)}}}
    *
    * of which the difference of digammas is `Special.digammaDifference`, which does not
    * subtract them. Nothing in it is a difference of two infinities, so that no partial is
    * `NaN` at a dispersion below the normal doubles.
    *
    * The name spells out what Stan abbreviates, as [[negativeBinomial2]] does (docs/design.md,
    * D-188).
    */
  def negativeBinomial2Log[A: Real](k: Int, eta: A, phi: A): A =
    if !Domain.finite(eta) || !Domain.positive(phi) then Domain.nan
    else if k < 0 then Domain.negativeInfinite
    else
      val level = Domain.value(eta)
      val dispersion = Domain.value(phi)
      val mean = math.exp(level)
      val ordinary = mean >= java.lang.Double.MIN_NORMAL && mean < Double.PositiveInfinity
      val up = mean / dispersion
      val down = dispersion / mean
      val gap = level - math.log(dispersion)
      val logUp =
        if ordinary && up >= java.lang.Double.MIN_NORMAL && up < Double.PositiveInfinity then
          math.log1p(up)
        else LogExp.log1pExp(gap)
      val logDown =
        if ordinary && down >= java.lang.Double.MIN_NORMAL && down < Double.PositiveInfinity then
          math.log1p(down)
        else LogExp.log1pExp(-gap)
      // The share of the mean in `mu + phi`, and the dispersion's: one of them is all but 1.
      val share = if up <= 1.0 then up / (1.0 + up) else 1.0 / (1.0 + down)
      val rest = if up <= 1.0 then 1.0 / (1.0 + up) else down / (1.0 + down)
      val real = Real[A]
      val inDispersion =
        if !real.wantsPartials then 0.0
        else if k == 0 then share - logUp
        else
          ((share - (k - 1.0) * rest) / dispersion +
            Special.digammaDifference(dispersion + 1.0, k - 1.0)) + (share - logUp)
      real.primitive2(
        eta,
        phi,
        logRising(k, dispersion) - k * logDown - dispersion * logUp,
        k * rest - dispersion * share,
        inDispersion
      )

  /** A simplex: at least one probability, each in `[0, 1]`, summing to one within the 1e-9 the
    * categorical law allows.
    */
  private def simplex[A: Real](theta: IArray[A]): Boolean =
    @tailrec
    def from(i: Int, total: Double): Boolean =
      if i >= theta.length then math.abs(total - 1.0) <= 1e-9
      else
        val v = Domain.value(theta(i))
        !v.isNaN && v >= 0.0 && v <= 1.0 && from(i + 1, total + v)
    theta.length >= 1 && from(0, 0.0)

  /** Stan's `categorical`: category `k`, from 1 to the length of `theta`, with probability
    * `theta(k - 1)`. A vector that is not a simplex gives `NaN`; a probability of 0 is allowed.
    */
  def categorical[A: Real](k: Int, theta: IArray[A]): A =
    if !simplex(theta) then Domain.nan
    else if k < 1 || k > theta.length then Domain.negativeInfinite
    else log(theta(k - 1))

  /** Stan's `categorical_logit`: the categorical law of the probabilities `softmax(beta)`, as
    * one node.
    *
    * With `M` the largest of the `beta`, the mass is
    * `(beta_k - M) - log1p(sum of exp(beta_i - M) over the others than the largest)`: two terms
    * of one sign, of which the first is exact and the second is `log1p` of a sum of numbers
    * below 1. A category that holds all but 1e-11 of the probability keeps its digits, where
    * `beta_k - log_sum_exp(beta)`, which is how Stan Math writes it, is the difference of two
    * numbers that agree to eleven of them.
    *
    * The partial in `beta_i` is minus its probability, plus one for the category itself; where
    * that category is the largest, one less its probability is the sum of the others'. Every
    * `beta` must be finite, where Stan gives an infinite one all or none of the mass.
    */
  def categoricalLogit[A: Real](k: Int, beta: IArray[A]): A =
    val n = beta.length
    val at = Unboxed.doubles(n)(i => Domain.value(beta(i)))
    @tailrec
    def allFinite(i: Int): Boolean =
      i >= n || (!at(i).isNaN && !at(i).isInfinite && allFinite(i + 1))
    @tailrec
    def largestFrom(i: Int, best: Int): Int =
      if i >= n then best else largestFrom(i + 1, if at(i) > at(best) then i else best)
    if n == 0 || !allFinite(0) then Domain.nan
    else if k < 1 || k > n then Domain.negativeInfinite
    else
      val top = largestFrom(1, 0)
      val weights = Unboxed.doubles(n)(i => math.exp(at(i) - at(top)))
      @tailrec
      def othersFrom(i: Int, sum: Double): Double =
        if i >= n then sum else othersFrom(i + 1, if i == top then sum else sum + weights(i))
      val others = othersFrom(0, 0.0)
      val total = 1.0 + others
      val own = k - 1
      Real[A].primitiveN(
        n,
        i => beta(i),
        (at(own) - at(top)) - math.log1p(others),
        i =>
          if i != own then -weights(i) / total
          else if own == top then others / total
          else (total - weights(own)) / total
      )

  /** Stan's `discrete_range`: every integer from `lower` to `upper` with the same probability.
    *
    * It has no real argument, so it is a `Double` and not a node, as Stan's is. Bounds in the
    * wrong order give `NaN`.
    */
  def discreteRange(k: Int, lower: Int, upper: Int): Double =
    if lower > upper then Double.NaN
    else if k < lower || k > upper then Double.NegativeInfinity
    else -math.log((upper.toLong - lower.toLong + 1L).toDouble)

  /** Stan's `hypergeometric`: `k` successes among `n` items drawn without replacement from `a`
    * successes and `b` failures, in Stan's order of arguments.
    *
    * It has no real argument, so it is a `Double` and not a node, as Stan's is. A negative
    * count, or more draws than there are items, gives `NaN`.
    */
  def hypergeometric(k: Int, n: Int, a: Int, b: Int): Double =
    val items = a.toLong + b.toLong
    if n < 0 || a < 0 || b < 0 || n > items then Double.NaN
    else if k < 0 || k > a || k > n || n - k > b then Double.NegativeInfinity
    else
      logChoose(a.toDouble, k.toDouble) + logChoose(b.toDouble, (n - k).toDouble) -
        logChoose(items.toDouble, n.toDouble)

  /** Stan's `poisson_binomial`: `k` successes among independent trials, trial `i` succeeding
    * with probability `theta(i)`. One node, whose value and partials are [[BernoulliSums]]'s.
    *
    * A probability of 0 or of 1 is allowed, and no trial at all leaves all the mass at 0.
    */
  def poissonBinomial[A: Real](k: Int, theta: IArray[A]): A =
    val r = Real[A]
    val n = theta.length
    val at = Unboxed.doubles(n)(i => Domain.value(theta(i)))
    @tailrec
    def probabilities(i: Int): Boolean =
      i >= n || (!at(i).isNaN && at(i) >= 0.0 && at(i) <= 1.0 && probabilities(i + 1))
    if !probabilities(0) then Domain.nan
    else if k < 0 || k > n then Domain.negativeInfinite
    else if !r.wantsPartials then r.const(BernoulliSums.logMass(at, k))
    else
      val (mass, partials) = BernoulliSums.logMassAndPartials(at, k)
      if mass == Double.NegativeInfinity then Domain.negativeInfinite
      else r.primitiveN(n, i => theta(i), mass, i => partials(i))

  /** `psi(x + p) + psi(x + q) - psi(x) - psi(x + p + q + rest)`, at a positive `x` and three
    * increments that are not negative, of which `rest` is positive.
    *
    * It is the difference of two differences of digammas, each of one sign and neither
    * subtracted. The digamma at `x` goes with the nearer of the two above it, `near` being the
    * smaller of `p` and `q` and `far` the larger: `d(x, near) - d(x + far, near + rest)`, with
    * `d(x, n) = psi(x + n) - psi(x)`.
    *
    * Below 1 the four have poles, and what is left of them can be far below any one: at an `x`
    * of 1e-6 and a `near` of 1e-15, 0.001 of two numbers of 1e6. One step of
    * `psi(x) = psi(x + 1) - 1 / x` takes the four poles out, and they are written as a sum of
    * shares, each between -1 and 1, over `x`. With `total = x + far + near + rest`, the sum is
    *
    * {{{far / (x + far) (near - x) / (x + near) + x / (x + near) (far - x) / (x + far) + x / total}}}
    *
    * where `x` is not above `near`: three terms of one sign, the first two being
    * `(near far - x²) / ((x + near) (x + far))`. Elsewhere those two would be of opposite signs,
    * and the sum is the difference of the first pair of poles and of the second,
    *
    * {{{near / (x + near) - x / (x + far) (near + rest) / total}}}
    *
    * Either is a number, and over `x` a number or an infinity of the right sign, never the
    * difference of two infinities: no partial is `NaN` at parameters below the normal doubles.
    *
    * A limit: the second form is a difference, and is nothing where
    * `near far (2 x + far + near + rest)` is `rest x²`, about where `x²` is `near far` with `x`
    * above `near`. The poles cancel there, and what is returned is right to what a rounding of
    * `x` moves it by, `u / x` for `u` the roundoff of a double: 1e-7 at an `x` of 1e-9, on a
    * partial of the order of 1 (docs/design.md, D-188).
    */
  private def digammaContrast(x: Double, p: Double, q: Double, rest: Double): Double =
    val near = math.min(p, q)
    val far = math.max(p, q)
    val beyond = near + rest
    if x >= 1.0 then Special.digammaDifference(x, near) - Special.digammaDifference(x + far, beyond)
    else
      val total = x + far + beyond
      val poles =
        if x <= near then
          far / (x + far) * ((near - x) / (x + near)) +
            x / (x + near) * ((far - x) / (x + far)) + x / total
        else near / (x + near) - x / (x + far) * (beyond / total)
      poles / x + (Special.digammaDifference(x + 1.0, near) -
        Special.digammaDifference(x + 1.0 + far, beyond))

  /** Stan's `beta_neg_binomial`: the failures before the `r`-th success, at a probability of
    * success that is Beta(`alpha`, `beta`). One node.
    *
    * `log C(k + beta - 1, k) + lbeta(k + r, alpha + beta) - lbeta(r, alpha)`: Stan Math's terms,
    * with its three `lgamma` in `k` and `beta` gathered into the rising coefficient, which
    * `lbeta` computes where they cancel.
    *
    * Each partial is four digammas, [[digammaContrast]] of the parameter and of the three
    * other quantities: `(k, alpha, beta)` for `r`, `(r, beta, k)` for `alpha` and
    * `(k, alpha, r)` for `beta`. At a parameter of 1e8 the four digammas are 18 and the partial
    * is 3e-8.
    *
    * The name spells out what Stan abbreviates (docs/design.md, D-188).
    */
  def betaNegativeBinomial[A: Real](k: Int, r: A, alpha: A, beta: A): A =
    if !Domain.positive(r) || !Domain.positive(alpha) || !Domain.positive(beta) then Domain.nan
    else if k < 0 then Domain.negativeInfinite
    else
      val real = Real[A]
      val successes = Domain.value(r)
      val a = Domain.value(alpha)
      val b = Domain.value(beta)
      real.primitiveN(
        3,
        i => if i == 0 then r else if i == 1 then alpha else beta,
        logRising(k, b) + Special.lbetaWide(k + successes, a + b) -
          Special.lbetaWide(successes, a),
        i =>
          if i == 0 then digammaContrast(successes, k.toDouble, a, b)
          else if i == 1 then digammaContrast(a, successes, b, k.toDouble)
          else digammaContrast(b, k.toDouble, a, successes)
      )

  /** Stan's `yule_simon`, on the integers from 1: `alpha B(k, alpha + 1)`. One node.
    *
    * Its derivative is `1 / alpha - sum of 1 / (alpha + j) for j from 1 to k`, of which the
    * first two terms are `1 / (alpha (alpha + 1))` and the others a difference of digammas that
    * is not subtracted: at an `alpha` of 1e8 the terms are 1e-8 and, for `k = 1`, their sum is
    * 1e-16.
    */
  def yuleSimon[A: Real](k: Int, alpha: A): A =
    if !Domain.positive(alpha) then Domain.nan
    else if k < 1 then Domain.negativeInfinite
    else
      val real = Real[A]
      val a = Domain.value(alpha)
      val slope =
        if !real.wantsPartials then 0.0
        else
          1.0 / a / (a + 1.0) - (if k >= 2 then Special.digammaDifference(a + 2.0, k - 1.0)
                                 else 0.0)
      real.primitive1(alpha, math.log(a) + Special.lbetaWide(k.toDouble, a + 1.0), slope)

  // --- the vectorised overloads ---------------------------------------------------------------

  def poisson[A: Real](ks: IArray[Int], rates: IArray[A]): A =
    if ks.length != rates.length then Domain.nan else Real[A].poissonSum(ks, rates)

  def poissonLog[A: Real](ks: IArray[Int], logRates: IArray[A]): A =
    if ks.length != logRates.length then Domain.nan else Real[A].poissonLogSum(ks, logRates)

  def bernoulliLogit[A: Real](ks: IArray[Int], etas: IArray[A]): A =
    if ks.length != etas.length then Domain.nan
    else if ks.toList.exists(k => k != 0 && k != 1) then Domain.negativeInfinite
    else Real[A].bernoulliLogitSum(ks, etas)

  def binomialLogit[A: Real](ks: IArray[Int], ns: IArray[Int], etas: IArray[A]): A =
    if ks.length != etas.length || ks.length != ns.length then Domain.nan
    else if (0 until ks.length).exists(i => ns(i) < 0) then Domain.nan
    else if (0 until ks.length).exists(i => ks(i) < 0 || ks(i) > ns(i)) then Domain.negativeInfinite
    else Real[A].binomialLogitSum(ks, ns, etas)

/** The domain rules of the mass functions, which are the density ones plus the two a count needs.
  *
  * They live in their own object because `LogDensity`'s copies are private to it, and a rule
  * written twice is a rule that can disagree with itself.
  */
private[bayes4s] object Domain:
  def value[A: Real](a: A): Double = Real[A].value(a)
  def nan[A: Real]: A = Real[A].const(Double.NaN)
  def negativeInfinite[A: Real]: A = Real[A].const(Double.NegativeInfinity)

  def finite[A: Real](a: A): Boolean =
    val v = value(a)
    !v.isNaN && !v.isInfinite

  def positive[A: Real](a: A): Boolean = finite(a) && value(a) > 0.0
  def nonNegative[A: Real](a: A): Boolean = finite(a) && value(a) >= 0.0
  def unitInterval[A: Real](a: A): Boolean =
    val v = value(a)
    !v.isNaN && v >= 0.0 && v <= 1.0
