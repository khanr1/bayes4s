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

/** Stan's `von_mises`: the law of an angle about `mu` with concentration `kappa`, the circle's
  * counterpart of the normal. `kappa = 0` is the uniform law on the circle.
  *
  * It stands apart from [[ContinuousLaw]], as the laws of D-23 do (docs/design.md, D-187). An
  * angle has no mean and no variance in the sense that trait promises: the average of 1 degree
  * and 359 degrees is not 180. What it has instead is a direction, `mu`, and a concentration
  * about it, [[meanCosine]].
  *
  * [[logPdf]] is the density on the circle read as a function of period `2 pi` on the whole
  * line, as Stan's `von_mises_lpdf` is: it integrates to one over any interval of length `2 pi`
  * and to nothing finite over the line.
  */
final case class VonMises private (mu: Double, kappa: Double):
  def logPdf(x: Double): Double = LogDensity.vonMises(x, mu, kappa)

  /** The middle of the interval of length `2 pi` the draws of [[sample]] fall in: `mu` brought
    * into `[0, 2 pi)`, as Stan's `von_mises_rng` brings it.
    */
  def centre: Double = ((mu % Laws.TwoPi) + Laws.TwoPi) % Laws.TwoPi

  /** The mean of `cos(x - mu)`, `I_1(kappa) / I_0(kappa)`: the length of the mean of the law on
    * the unit circle, 0 for the uniform law and 1 at an infinite concentration.
    */
  def meanCosine: Double = Bessel.logModifiedFirstKind(0.0, kappa)._3

  /** `1 - meanCosine`, between 0 and 1: what directional statistics calls the variance. */
  def circularVariance: Double = -Bessel.logModifiedFirstKindZeroScaled(kappa)._2

  /** An angle in `[centre - pi, centre + pi]`.
    *
    * The algorithm is Best and Fisher's rejection from a wrapped Cauchy (Applied Statistics 28,
    * 1979), as Stan Math's `von_mises_rng.hpp` has it, with its uniform draw below a
    * concentration of 1.4e-8, where the two laws differ by less than that. One number is written
    * otherwise: the envelope's parameter, Stan's `(r - sqrt(2 r)) / (2 kappa)`, is the difference
    * of two numbers that agree to `kappa²` of themselves, and it is `2 kappa / (r + sqrt(2 r))`
    * here, which is the same number with nothing subtracted.
    */
  def sample[F[_]: Monad: Rng]: F[Double] =
    val middle = centre
    if kappa < VonMises.UniformBelow then Rng[F].uniform.map(u => middle + (u - 0.5) * Laws.TwoPi)
    else
      val r = 1.0 + math.hypot(1.0, 2.0 * kappa)
      val rho = 2.0 * kappa / (r + math.sqrt(2.0 * r))
      val s = 0.5 * (1.0 + rho * rho) / rho
      val cosine = Monad[F].tailRecM(()) { _ =>
        for
          first <- Rng[F].uniform
          second <- Rng[F].uniform
        yield
          val z = math.cos(math.Pi * first)
          val w = (1.0 + s * z) / (s + z)
          val y = kappa * (s - w)
          val accepted = y * (2.0 - y) - second > 0.0 || math.log(y / second) + 1.0 - y >= 0.0
          if accepted then Right(w) else Left(())
      }
      for
        w <- cosine
        side <- Rng[F].uniform
      yield
        val angle = math.acos(math.max(-1.0, math.min(1.0, w)))
        if side < 0.5 then middle - angle else middle + angle

object VonMises:
  def of(mu: Double, kappa: Double): Either[BayesError.InvalidArgument, VonMises] =
    for
      _ <- Laws.finite("VonMises.of", "mu", mu)
      _ <- Laws.nonNegativeFinite("VonMises.of", "kappa", kappa)
    yield VonMises(mu, kappa)

  /** Below this concentration a draw is uniform on the circle, as in Stan. */
  private val UniformBelow: Double = 1.4e-8
