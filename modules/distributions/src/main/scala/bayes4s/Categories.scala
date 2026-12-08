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

/** The two laws on categories that D-188 adds to [[Categorical]] and [[OrderedLogistic]]. As
  * those, they count their categories from 1 and are not [[DiscreteLaw]]s: the mean of a
  * category is not a quantity.
  */

/** Stan's `categorical_logit`: categories 1 to the length of `beta`, with the probabilities
  * `softmax(beta)`.
  */
final case class CategoricalLogit private (beta: IArray[Double]):
  def logMass(k: Int): Double = LogMass.categoricalLogit(k, beta)
  def sample[F[_]: Monad: Rng]: F[Int] = Sampling.categorical[F](cumulative).map(_ + 1)
  private val cumulative: IArray[Double] =
    Categories.cumulative(IArray.tabulate(beta.length)(i => math.exp(logMass(i + 1))))

object CategoricalLogit:
  /** At least one category, and every `beta` finite. */
  def of(beta: IArray[Double]): Either[BayesError.InvalidArgument, CategoricalLogit] =
    if beta.length == 0 then
      Left(BayesError.InvalidArgument("CategoricalLogit.of", "beta", 0.0, "at least one"))
    else
      beta.toList.zipWithIndex
        .collectFirst {
          case (b, i) if b.isNaN || b.isInfinite =>
            BayesError.InvalidArgument("CategoricalLogit.of", s"beta($i)", b, "finite")
        }
        .toLeft(CategoricalLogit(beta))

/** Stan's `ordered_probit`: categories 1 to `cuts.length + 1`, of which category `k` is where a
  * normal variate of mean `eta` and unit scale falls between cut points `k - 1` and `k`.
  */
final case class OrderedProbit private (eta: Double, cuts: IArray[Double]):
  def logMass(k: Int): Double = LogDensity.orderedProbit(k, eta, cuts)
  def sample[F[_]: Monad: Rng]: F[Int] = Sampling.categorical[F](cumulative).map(_ + 1)
  private val cumulative: IArray[Double] =
    Categories.cumulative(IArray.tabulate(cuts.length + 1)(i => math.exp(logMass(i + 1))))

object OrderedProbit:
  /** Cuts must be finite and strictly increasing, as the ordered logistic law's. */
  def of(eta: Double, cuts: IArray[Double]): Either[BayesError.InvalidArgument, OrderedProbit] =
    if cuts.length == 0 then
      Left(BayesError.InvalidArgument("OrderedProbit.of", "cuts", 0.0, "at least one cut"))
    else if eta.isNaN || eta.isInfinite then
      Left(BayesError.InvalidArgument("OrderedProbit.of", "eta", eta, "eta must be finite"))
    else
      cuts.toList.zipWithIndex
        .collectFirst {
          case (c, i) if c.isNaN || c.isInfinite =>
            BayesError.InvalidArgument("OrderedProbit.of", s"cuts($i)", c, "finite")
          case (c, i) if i > 0 && c <= cuts(i - 1) =>
            BayesError.InvalidArgument("OrderedProbit.of", s"cuts($i)", c, "strictly increasing")
        }
        .toLeft(OrderedProbit(eta, cuts))

/** What the laws on categories share. */
private[bayes4s] object Categories:

  /** The cumulative probabilities of masses that sum to one within a rounding, as
    * `Sampling.categorical` reads them: each sum over the total, so that the last is exactly 1
    * and no uniform falls beyond it onto a category of no mass.
    */
  def cumulative(masses: IArray[Double]): IArray[Double] =
    val sums = masses.toList.scanLeft(0.0)(_ + _).tail
    val total = sums.lastOption.getOrElse(1.0)
    IArray.unsafeFromArray(sums.map(_ / total).toArray)
