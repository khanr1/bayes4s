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

/** The laws on the whole line that this library adds to the normal, the logistic, the Student-t
  * and the Cauchy: two with a corner, one for extremes, two with a skew (docs/design.md, D-187).
  *
  * Each takes its log density from [[LogDensity]] at `Double`. Each generator is the law's own
  * construction: the inverse of its distribution function where that is in closed form, the sum
  * or the reflection that defines it where it is not.
  */

/** Stan's `double_exponential`, the Laplace law: location `mu` and scale `sigma`. */
final case class DoubleExponential private (mu: Double, sigma: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.doubleExponential(x, mu, sigma)
  def mean: Double = mu
  def variance: Double = 2.0 * sigma * sigma

  /** By inversion: an exponential of scale `sigma`, to the left below one half and to the right
    * above it.
    */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map { u =>
      if u < 0.5 then mu + sigma * math.log(2.0 * u) else mu - sigma * math.log(2.0 * (1.0 - u))
    }

object DoubleExponential:
  def of(mu: Double, sigma: Double): Either[BayesError.InvalidArgument, DoubleExponential] =
    for
      _ <- Laws.finite("DoubleExponential.of", "mu", mu)
      _ <- Laws.positiveFinite("DoubleExponential.of", "sigma", sigma)
    yield DoubleExponential(mu, sigma)

/** Stan's `skew_double_exponential`: a double exponential whose two sides decay at different
  * rates. `tau`, strictly between 0 and 1, is the probability of being below `mu`: the left side
  * decays at `2 (1 - tau) / sigma` and the right at `2 tau / sigma`.
  */
final case class SkewDoubleExponential private (mu: Double, sigma: Double, tau: Double)
    extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.skewDoubleExponential(x, mu, sigma, tau)
  def mean: Double = mu + sigma * (1.0 - 2.0 * tau) / (2.0 * tau * (1.0 - tau))
  def variance: Double =
    val both = 2.0 * tau * (1.0 - tau)
    sigma * sigma * (1.0 - both) / (both * both)

  /** By inversion: below `tau` the left exponential, above it the right one. */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map { u =>
      if u < tau then mu + sigma * math.log(u / tau) / (2.0 * (1.0 - tau))
      else mu - sigma * math.log((1.0 - u) / (1.0 - tau)) / (2.0 * tau)
    }

object SkewDoubleExponential:
  def of(
      mu: Double,
      sigma: Double,
      tau: Double
  ): Either[BayesError.InvalidArgument, SkewDoubleExponential] =
    for
      _ <- Laws.finite("SkewDoubleExponential.of", "mu", mu)
      _ <- Laws.positiveFinite("SkewDoubleExponential.of", "sigma", sigma)
      _ <- Laws.openUnitInterval("SkewDoubleExponential.of", "tau", tau)
    yield SkewDoubleExponential(mu, sigma, tau)

/** Stan's `gumbel`, the law of the largest of many: location `mu`, its mode, and scale `beta`. */
final case class Gumbel private (mu: Double, beta: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.gumbel(x, mu, beta)
  def mean: Double = mu + Laws.EulerGamma * beta
  def variance: Double = math.Pi * math.Pi * beta * beta / 6.0

  /** By inversion of `exp(-exp(-z))`. */
  def sample[F[_]: Monad: Rng]: F[Double] =
    Rng[F].uniform.map(u => mu - beta * math.log(-math.log(u)))

object Gumbel:
  def of(mu: Double, beta: Double): Either[BayesError.InvalidArgument, Gumbel] =
    for
      _ <- Laws.finite("Gumbel.of", "mu", mu)
      _ <- Laws.positiveFinite("Gumbel.of", "beta", beta)
    yield Gumbel(mu, beta)

/** Stan's `exp_mod_normal`: a normal of location `mu` and scale `sigma` plus an independent
  * exponential of rate `lambda`, the law of a delay that is a measurement error and a wait.
  */
final case class ExpModNormal private (mu: Double, sigma: Double, lambda: Double)
    extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.expModNormal(x, mu, sigma, lambda)
  def mean: Double = mu + 1.0 / lambda
  def variance: Double = sigma * sigma + 1.0 / (lambda * lambda)

  /** The sum it is: a normal and an exponential. */
  def sample[F[_]: Monad: Rng]: F[Double] =
    for
      z <- Rng[F].normal
      u <- Rng[F].uniform
    yield mu + sigma * z - math.log(u) / lambda

object ExpModNormal:
  def of(
      mu: Double,
      sigma: Double,
      lambda: Double
  ): Either[BayesError.InvalidArgument, ExpModNormal] =
    for
      _ <- Laws.finite("ExpModNormal.of", "mu", mu)
      _ <- Laws.positiveFinite("ExpModNormal.of", "sigma", sigma)
      _ <- Laws.positiveFinite("ExpModNormal.of", "lambda", lambda)
    yield ExpModNormal(mu, sigma, lambda)

/** Stan's `skew_normal`: location `xi`, scale `omega` and shape `alpha`, the normal at
  * `alpha = 0` and skewed to the right above it.
  */
final case class SkewNormal private (xi: Double, omega: Double, alpha: Double)
    extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.skewNormal(x, xi, omega, alpha)

  /** `alpha / sqrt(1 + alpha²)`, the correlation of the two normals the law is made of. */
  private def delta: Double = alpha / math.hypot(1.0, alpha)
  def mean: Double = xi + omega * delta * math.sqrt(2.0 / math.Pi)
  def variance: Double = omega * omega * (1.0 - 2.0 * delta * delta / math.Pi)

  /** Azzalini's construction: of two independent standard normals, the magnitude of the first
    * weighted by `delta` and the second by `sqrt(1 - delta²)`.
    */
  def sample[F[_]: Monad: Rng]: F[Double] =
    for
      first <- Rng[F].normal
      second <- Rng[F].normal
    yield
      val d = delta
      xi + omega * (d * math.abs(first) + math.sqrt((1.0 - d) * (1.0 + d)) * second)

object SkewNormal:
  def of(xi: Double, omega: Double, alpha: Double): Either[BayesError.InvalidArgument, SkewNormal] =
    for
      _ <- Laws.finite("SkewNormal.of", "xi", xi)
      _ <- Laws.positiveFinite("SkewNormal.of", "omega", omega)
      _ <- Laws.finite("SkewNormal.of", "alpha", alpha)
    yield SkewNormal(xi, omega, alpha)
