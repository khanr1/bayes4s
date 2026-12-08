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

import cats.Monad
import cats.syntax.all.*

/** The laws on the positive half line that this library adds to the gamma, the log-normal and the
  * exponential: the chi-squared and its inverses, the laws of extremes, and the power laws
  * (docs/design.md, D-187).
  *
  * Each takes its log density from [[LogDensity]] at `Double`.
  *
  * Several have a tail heavy enough to be missing a moment, and say so as the Student-t does: a
  * mean or a variance that is infinite is `+Inf`, and a variance is `NaN` where the mean itself
  * is infinite, since it is then a spread about nothing.
  */

/** Stan's `inv_gamma`: the law of the reciprocal of a gamma of shape `alpha` and rate `beta`. */
final case class InvGamma private (alpha: Double, beta: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.invGamma(x, alpha, beta)
  def mean: Double = if alpha > 1.0 then beta / (alpha - 1.0) else Double.PositiveInfinity
  def variance: Double =
    if alpha > 2.0 then
      val below = alpha - 1.0
      beta * beta / (below * below * (alpha - 2.0))
    else if alpha > 1.0 then Double.PositiveInfinity
    else Double.NaN
  def sample[F[_]: Monad: Rng]: F[Double] = Sampling.gamma[F](alpha).map(beta / _)

object InvGamma:
  def of(alpha: Double, beta: Double): Either[BayesError.InvalidArgument, InvGamma] =
    for
      _ <- Laws.positiveFinite("InvGamma.of", "alpha", alpha)
      _ <- Laws.positiveFinite("InvGamma.of", "beta", beta)
    yield InvGamma(alpha, beta)

/** Stan's `chi_square`: the sum of the squares of `nu` standard normals, for any positive `nu`. */
final case class ChiSquare private (nu: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.chiSquare(x, nu)
  def mean: Double = nu
  def variance: Double = 2.0 * nu
  def sample[F[_]: Monad: Rng]: F[Double] = Sampling.gamma[F](0.5 * nu).map(_ * 2.0)

object ChiSquare:
  def of(nu: Double): Either[BayesError.InvalidArgument, ChiSquare] =
    Laws.positiveFinite("ChiSquare.of", "nu", nu).map(_ => ChiSquare(nu))

/** Stan's `inv_chi_square`: the law of the reciprocal of a chi-squared of `nu` degrees. */
final case class InvChiSquare private (nu: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.invChiSquare(x, nu)
  def mean: Double = if nu > 2.0 then 1.0 / (nu - 2.0) else Double.PositiveInfinity
  def variance: Double =
    if nu > 4.0 then
      val below = nu - 2.0
      2.0 / (below * below * (nu - 4.0))
    else if nu > 2.0 then Double.PositiveInfinity
    else Double.NaN
  def sample[F[_]: Monad: Rng]: F[Double] = Sampling.gamma[F](0.5 * nu).map(0.5 / _)

object InvChiSquare:
  def of(nu: Double): Either[BayesError.InvalidArgument, InvChiSquare] =
    Laws.positiveFinite("InvChiSquare.of", "nu", nu).map(_ => InvChiSquare(nu))

/** Stan's `scaled_inv_chi_square`: `nu sigma²` over a chi-squared of `nu` degrees of freedom,
  * the conjugate prior of a normal variance whose prior guess is `sigma²`.
  */
final case class ScaledInvChiSquare private (nu: Double, sigma: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.scaledInvChiSquare(x, nu, sigma)
  def mean: Double =
    if nu > 2.0 then nu * sigma * sigma / (nu - 2.0) else Double.PositiveInfinity
  def variance: Double =
    if nu > 4.0 then
      val centre = nu * sigma * sigma / (nu - 2.0)
      2.0 * centre * centre / (nu - 4.0)
    else if nu > 2.0 then Double.PositiveInfinity
    else Double.NaN
  def sample[F[_]: Monad: Rng]: F[Double] =
    Sampling.gamma[F](0.5 * nu).map(g => 0.5 * nu * sigma * sigma / g)

object ScaledInvChiSquare:
  def of(nu: Double, sigma: Double): Either[BayesError.InvalidArgument, ScaledInvChiSquare] =
    for
      _ <- Laws.positiveFinite("ScaledInvChiSquare.of", "nu", nu)
      _ <- Laws.positiveFinite("ScaledInvChiSquare.of", "sigma", sigma)
    yield ScaledInvChiSquare(nu, sigma)

/** Stan's `weibull`: shape `alpha` and scale `sigma`, the law of the smallest of many. */
final case class Weibull private (alpha: Double, sigma: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.weibull(x, alpha, sigma)
  def mean: Double = sigma * Special.tgamma(1.0 + 1.0 / alpha)
  def variance: Double =
    val first = Special.tgamma(1.0 + 1.0 / alpha)
    sigma * sigma * (Special.tgamma(1.0 + 2.0 / alpha) - first * first)

  /** By inversion of `1 - exp(-(x / sigma)^alpha)`. */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map(u => sigma * math.pow(-math.log(u), 1.0 / alpha))

object Weibull:
  def of(alpha: Double, sigma: Double): Either[BayesError.InvalidArgument, Weibull] =
    for
      _ <- Laws.positiveFinite("Weibull.of", "alpha", alpha)
      _ <- Laws.positiveFinite("Weibull.of", "sigma", sigma)
    yield Weibull(alpha, sigma)

/** Stan's `frechet`: the law of the reciprocal of a Weibull variate, shape `alpha` and scale
  * `sigma`. It has a mean above a shape of 1 and a variance above 2.
  */
final case class Frechet private (alpha: Double, sigma: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.frechet(x, alpha, sigma)
  def mean: Double =
    if alpha > 1.0 then sigma * Special.tgamma(1.0 - 1.0 / alpha) else Double.PositiveInfinity
  def variance: Double =
    if alpha > 2.0 then
      val first = Special.tgamma(1.0 - 1.0 / alpha)
      sigma * sigma * (Special.tgamma(1.0 - 2.0 / alpha) - first * first)
    else if alpha > 1.0 then Double.PositiveInfinity
    else Double.NaN

  /** By inversion of `exp(-(x / sigma)^-alpha)`. */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map(u => sigma * math.pow(-math.log(u), -1.0 / alpha))

object Frechet:
  def of(alpha: Double, sigma: Double): Either[BayesError.InvalidArgument, Frechet] =
    for
      _ <- Laws.positiveFinite("Frechet.of", "alpha", alpha)
      _ <- Laws.positiveFinite("Frechet.of", "sigma", sigma)
    yield Frechet(alpha, sigma)

/** Stan's `rayleigh`: the length of a vector of two independent normals of scale `sigma`. */
final case class Rayleigh private (sigma: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.rayleigh(x, sigma)
  def mean: Double = sigma * math.sqrt(0.5 * math.Pi)
  def variance: Double = 0.5 * (4.0 - math.Pi) * sigma * sigma

  /** By inversion of `1 - exp(-x² / (2 sigma²))`. */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map(u => sigma * math.sqrt(-2.0 * math.log(u)))

object Rayleigh:
  def of(sigma: Double): Either[BayesError.InvalidArgument, Rayleigh] =
    Laws.positiveFinite("Rayleigh.of", "sigma", sigma).map(_ => Rayleigh(sigma))

/** Stan's `loglogistic`: the law of the exponential of a logistic variate, with scale `alpha`,
  * which is its median, and shape `beta`. It has a mean above a shape of 1 and a variance above 2.
  */
final case class LogLogistic private (alpha: Double, beta: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.logLogistic(x, alpha, beta)
  def mean: Double =
    if beta > 1.0 then
      val b = math.Pi / beta
      alpha * b / math.sin(b)
    else Double.PositiveInfinity
  def variance: Double =
    if beta > 2.0 then
      val b = math.Pi / beta
      val first = b / math.sin(b)
      alpha * alpha * (2.0 * b / math.sin(2.0 * b) - first * first)
    else if beta > 1.0 then Double.PositiveInfinity
    else Double.NaN

  /** By inversion: the odds of a uniform, to the power `1 / beta`. */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map(u => alpha * math.exp(LogExp.logit(u) / beta))

object LogLogistic:
  def of(alpha: Double, beta: Double): Either[BayesError.InvalidArgument, LogLogistic] =
    for
      _ <- Laws.positiveFinite("LogLogistic.of", "alpha", alpha)
      _ <- Laws.positiveFinite("LogLogistic.of", "beta", beta)
    yield LogLogistic(alpha, beta)

/** Stan's `pareto`, the Pareto law of the first kind: the power law above `yMin`, with tail
  * index `alpha`. It has a mean above an index of 1 and a variance above 2.
  *
  * It is not named `Pareto`: that is the fit of a generalised Pareto to a tail, in the
  * diagnostics, and two definitions of one name in one package cannot share a classpath
  * (`docs/design.md`, D-187). The density keeps Stan's name, `LogDensity.pareto`.
  */
final case class ParetoType1 private (yMin: Double, alpha: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.pareto(x, yMin, alpha)
  def mean: Double =
    if alpha > 1.0 then alpha * yMin / (alpha - 1.0) else Double.PositiveInfinity
  def variance: Double =
    if alpha > 2.0 then
      val below = alpha - 1.0
      yMin * yMin * alpha / (below * below * (alpha - 2.0))
    else if alpha > 1.0 then Double.PositiveInfinity
    else Double.NaN

  /** By inversion of `1 - (yMin / x)^alpha`. */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map(u => yMin * math.exp(-math.log(u) / alpha))

object ParetoType1:
  def of(yMin: Double, alpha: Double): Either[BayesError.InvalidArgument, ParetoType1] =
    for
      _ <- Laws.positiveFinite("ParetoType1.of", "yMin", yMin)
      _ <- Laws.positiveFinite("ParetoType1.of", "alpha", alpha)
    yield ParetoType1(yMin, alpha)

/** Stan's `pareto_type_2`, the Lomax law moved to `mu`: scale `lambda` and tail index `alpha`,
  * on `x >= mu`. It has a mean above an index of 1 and a variance above 2.
  */
final case class ParetoType2 private (mu: Double, lambda: Double, alpha: Double)
    extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.paretoType2(x, mu, lambda, alpha)
  def mean: Double =
    if alpha > 1.0 then mu + lambda / (alpha - 1.0) else Double.PositiveInfinity
  def variance: Double =
    if alpha > 2.0 then
      val below = alpha - 1.0
      lambda * lambda * alpha / (below * below * (alpha - 2.0))
    else if alpha > 1.0 then Double.PositiveInfinity
    else Double.NaN

  /** By inversion of `1 - (1 + (x - mu) / lambda)^-alpha`, through `expm1`: at a high index the
    * power is close to one, and what is wanted is its distance from it.
    */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map(u => mu + lambda * math.expm1(-math.log(u) / alpha))

object ParetoType2:
  def of(
      mu: Double,
      lambda: Double,
      alpha: Double
  ): Either[BayesError.InvalidArgument, ParetoType2] =
    for
      _ <- Laws.finite("ParetoType2.of", "mu", mu)
      _ <- Laws.positiveFinite("ParetoType2.of", "lambda", lambda)
      _ <- Laws.positiveFinite("ParetoType2.of", "alpha", alpha)
    yield ParetoType2(mu, lambda, alpha)
