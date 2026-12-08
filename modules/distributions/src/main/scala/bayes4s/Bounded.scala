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

/** The laws on an interval that this library adds to the beta: the uniform, and the beta by its
  * mean (docs/design.md, D-187).
  *
  * Each takes its log density from [[LogDensity]] at `Double`, so that a law and the density a
  * model is written with are one formula and cannot come apart.
  */

/** Stan's `uniform`: every point of `[alpha, beta]` as likely as any other. */
final case class Uniform private (alpha: Double, beta: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.uniform(x, alpha, beta)
  def mean: Double = 0.5 * alpha + 0.5 * beta
  def variance: Double =
    val width = beta - alpha
    width * width / 12.0
  def sample[F[_]: Monad: Rng]: F[Double] = Rng[F].uniform.map(u => alpha + (beta - alpha) * u)

object Uniform:
  def of(alpha: Double, beta: Double): Either[BayesError.InvalidArgument, Uniform] =
    for
      _ <- Laws.finite("Uniform.of", "alpha", alpha)
      _ <- Laws.finite("Uniform.of", "beta", beta)
      _ <-
        if alpha < beta then Right(())
        else Left(BayesError.InvalidArgument("Uniform.of", "beta", beta, "beta > alpha"))
    yield Uniform(alpha, beta)

/** Stan's `beta_proportion`: the beta law by its mean `mu`, strictly between 0 and 1, and its
  * precision `kappa`, which is the beta of shapes `mu kappa` and `(1 - mu) kappa`.
  */
final case class BetaProportion private (mu: Double, kappa: Double) extends ContinuousLaw:
  def logPdf(x: Double): Double = LogDensity.betaProportion(x, mu, kappa)
  def mean: Double = mu
  def variance: Double = mu * (1.0 - mu) / (1.0 + kappa)
  def sample[F[_]: Monad: Rng]: F[Double] = Sampling.beta[F](mu * kappa, (1.0 - mu) * kappa)

object BetaProportion:
  def of(mu: Double, kappa: Double): Either[BayesError.InvalidArgument, BetaProportion] =
    for
      _ <- Laws.openUnitInterval("BetaProportion.of", "mu", mu)
      _ <- Laws.positiveFinite("BetaProportion.of", "kappa", kappa)
    yield BetaProportion(mu, kappa)
