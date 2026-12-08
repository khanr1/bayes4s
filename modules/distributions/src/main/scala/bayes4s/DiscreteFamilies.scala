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

import cats.Monad
import cats.syntax.all.*

/** The laws on the integers that this library adds to the Poisson, the binomial and the negative
  * binomial: Stan's other discrete families (docs/design.md, D-188).
  *
  * Each takes its log mass from [[LogMass]] at `Double`, so that a law and the mass a model is
  * written with are one function.
  *
  * A count is an `Int`. Two of these laws have a tail heavy enough to draw beyond the largest
  * one, and such a draw is the largest one. They are missing a moment where the tail is heavy,
  * and say so as the continuous laws do: a mean or a variance that is infinite is `+Inf`, and a
  * variance is `NaN` where the mean itself is infinite.
  */

/** Stan's `bernoulli`: 1 with the given probability, 0 otherwise. */
final case class Bernoulli private (probability: Double) extends DiscreteLaw:
  def logMass(k: Int): Double = LogMass.bernoulli(k, probability)
  def mean: Double = probability
  def variance: Double = probability * (1.0 - probability)
  def sample[F[_]: Monad: Rng]: F[Int] =
    Rng[F].uniform.map(u => if u < probability then 1 else 0)

object Bernoulli:
  /** A probability of 0 or of 1 is allowed: the law then has one outcome. */
  def of(probability: Double): Either[BayesError.InvalidArgument, Bernoulli] =
    Laws.unitInterval("Bernoulli.of", "probability", probability).map(_ => Bernoulli(probability))

/** Stan's `neg_binomial_2_log`: [[NegBinomial2]] at a mean of `exp(eta)`.
  *
  * A log mean of 800 is an ordinary parameter, and its mean is not a double: `mean` and
  * `variance` are then `+Inf`, and every draw is the largest `Int`.
  */
final case class NegBinomial2Log private (eta: Double, phi: Double) extends DiscreteLaw:
  def logMass(k: Int): Double = LogMass.negativeBinomial2Log(k, eta, phi)
  def mean: Double = math.exp(eta)
  def variance: Double =
    val mu = math.exp(eta)
    mu + mu * mu / phi

  /** A Poisson count whose rate is `exp(eta)` times a gamma variate of shape `phi` and mean 1,
    * formed on the log scale, where neither factor leaves the doubles.
    */
  def sample[F[_]: Monad: Rng]: F[Int] =
    Sampling
      .logGamma[F](phi)
      .flatMap(logDraw => Sampling.poisson[F](math.exp(eta + logDraw - math.log(phi))))

object NegBinomial2Log:
  def of(eta: Double, phi: Double): Either[BayesError.InvalidArgument, NegBinomial2Log] =
    for
      _ <- Laws.finite("NegBinomial2Log.of", "eta", eta)
      _ <- Laws.positiveFinite("NegBinomial2Log.of", "phi", phi)
    yield NegBinomial2Log(eta, phi)

/** Stan's `discrete_range`: every integer from `lower` to `upper`, each as likely as another. */
final case class DiscreteRange private (lower: Int, upper: Int) extends DiscreteLaw:
  private def width: Long = upper.toLong - lower.toLong + 1L
  def logMass(k: Int): Double = LogMass.discreteRange(k, lower, upper)
  def mean: Double = 0.5 * (lower.toDouble + upper.toDouble)
  def variance: Double =
    val n = width.toDouble
    (n * n - 1.0) / 12.0
  def sample[F[_]: Monad: Rng]: F[Int] =
    Rng[F].uniform.map { u =>
      val offset = math.min((u * width.toDouble).toLong, width - 1L)
      (lower.toLong + offset).toInt
    }

object DiscreteRange:
  def of(lower: Int, upper: Int): Either[BayesError.InvalidArgument, DiscreteRange] =
    if upper < lower then
      Left(
        BayesError.InvalidArgument("DiscreteRange.of", "upper", upper.toDouble, "upper >= lower")
      )
    else Right(DiscreteRange(lower, upper))

/** Stan's `hypergeometric`: the successes among `draws` items taken without replacement from
  * `successes` successes and `failures` failures, in Stan's order of parameters.
  */
final case class Hypergeometric private (draws: Int, successes: Int, failures: Int)
    extends DiscreteLaw:
  private def items: Double = successes.toDouble + failures.toDouble
  def logMass(k: Int): Double = LogMass.hypergeometric(k, draws, successes, failures)
  def mean: Double = if draws == 0 then 0.0 else draws * (successes / items)

  /** Nothing varies where there is at most one item, or where every item is drawn. */
  def variance: Double =
    if items <= 1.0 then 0.0
    else draws * (successes / items) * (failures / items) * ((items - draws) / (items - 1.0))

  /** By inversion from the mode outwards, one uniform a draw: the mass at the mode is the law's
    * own, and each neighbour's is the one before it times a ratio of four integers. The walk is
    * a few standard deviations long, where one from the smallest count would start at a mass
    * that is below the doubles for a large population.
    */
  def sample[F[_]: Monad: Rng]: F[Int] =
    val lowest = math.max(0L, draws.toLong - failures.toLong).toInt
    val highest = math.min(draws, successes)
    val mode =
      val centre = math.floor((draws + 1.0) * (successes + 1.0) / (items + 2.0)).toInt
      math.max(lowest, math.min(highest, centre))
    val atMode = math.exp(logMass(mode))
    // P(k + 1) / P(k) and P(k - 1) / P(k).
    def up(k: Int): Double =
      (successes - k).toDouble * (draws - k).toDouble /
        ((k + 1.0) * (failures.toDouble - draws + k + 1.0))
    def down(k: Int): Double =
      k.toDouble * (failures.toDouble - draws + k) /
        ((successes - k + 1.0) * (draws - k + 1.0))
    Rng[F].uniform.map { u =>
      @tailrec
      def walk(below: Int, belowMass: Double, above: Int, aboveMass: Double, left: Double): Int =
        val canFall = below > lowest && belowMass > 0.0
        val canRise = above < highest && aboveMass > 0.0
        if !canFall && !canRise then mode
        else
          val fallen = if canFall then belowMass * down(below) else 0.0
          val afterFall = left - fallen
          if canFall && afterFall <= 0.0 then below - 1
          else
            val risen = if canRise then aboveMass * up(above) else 0.0
            val afterRise = afterFall - risen
            if canRise && afterRise <= 0.0 then above + 1
            else
              walk(
                if canFall then below - 1 else below,
                fallen,
                if canRise then above + 1 else above,
                risen,
                afterRise
              )
      if u <= atMode then mode else walk(mode, atMode, mode, atMode, u - atMode)
    }

object Hypergeometric:
  def of(
      draws: Int,
      successes: Int,
      failures: Int
  ): Either[BayesError.InvalidArgument, Hypergeometric] =
    def refused(name: String, value: Int, constraint: String) =
      Left(BayesError.InvalidArgument("Hypergeometric.of", name, value.toDouble, constraint))
    if successes < 0 then refused("successes", successes, "successes >= 0")
    else if failures < 0 then refused("failures", failures, "failures >= 0")
    else if draws < 0 || draws.toLong > successes.toLong + failures.toLong then
      refused("draws", draws, "0 <= draws <= successes + failures")
    else Right(Hypergeometric(draws, successes, failures))

/** Stan's `poisson_binomial`: the successes among independent trials of unequal probabilities.
  *
  * `logMass` runs the recurrence of [[BernoulliSums]] at every call, in a time that grows as the
  * number of trials times the count asked for.
  */
final case class PoissonBinomial private (theta: IArray[Double]) extends DiscreteLaw:
  def logMass(k: Int): Double = LogMass.poissonBinomial(k, theta)
  def mean: Double = theta.toList.sum
  def variance: Double = theta.toList.map(p => p * (1.0 - p)).sum

  /** One uniform a trial. */
  def sample[F[_]: Monad: Rng]: F[Int] =
    theta.toList.foldM(0) { (count, p) =>
      Rng[F].uniform.map(u => if u < p then count + 1 else count)
    }

object PoissonBinomial:
  /** No trial at all is allowed, and leaves all the mass at 0. */
  def of(theta: IArray[Double]): Either[BayesError.InvalidArgument, PoissonBinomial] =
    theta.toList.zipWithIndex
      .collectFirst {
        case (p, i) if p.isNaN || p < 0.0 || p > 1.0 =>
          BayesError.InvalidArgument("PoissonBinomial.of", s"theta($i)", p, "in [0, 1]")
      }
      .toLeft(PoissonBinomial(theta))

/** Stan's `beta_neg_binomial`: the failures before the `r`-th success, at a probability of
  * success that is Beta(`alpha`, `beta`).
  *
  * Its mean is infinite at `alpha <= 1` and its variance at `alpha <= 2`.
  */
final case class BetaNegBinomial private (r: Double, alpha: Double, beta: Double)
    extends DiscreteLaw:
  def logMass(k: Int): Double = LogMass.betaNegativeBinomial(k, r, alpha, beta)
  def mean: Double = if alpha > 1.0 then r * beta / (alpha - 1.0) else Double.PositiveInfinity
  def variance: Double =
    if alpha > 2.0 then
      val below = alpha - 1.0
      r * beta * (r + below) * (beta + below) / ((alpha - 2.0) * below * below)
    else if alpha > 1.0 then Double.PositiveInfinity
    else Double.NaN

  /** A Poisson count of rate `G_r G_beta / G_alpha`, three gamma variates of those shapes: the
    * odds of failure of a Beta(`alpha`, `beta`) probability are `G_beta / G_alpha`, and the rate
    * of the negative binomial's Poisson is `G_r` times them. The rate is formed from the
    * logarithms of the three, so that a shape of 0.001, whose variate is below the doubles more
    * often than not, gives a rate and not `0 / 0`.
    */
  def sample[F[_]: Monad: Rng]: F[Int] =
    for
      successes <- Sampling.logGamma[F](r)
      failures <- Sampling.logGamma[F](beta)
      odds <- Sampling.logGamma[F](alpha)
      count <- Sampling.poisson[F](math.exp(successes + failures - odds))
    yield count

object BetaNegBinomial:
  def of(
      r: Double,
      alpha: Double,
      beta: Double
  ): Either[BayesError.InvalidArgument, BetaNegBinomial] =
    for
      _ <- Laws.positiveFinite("BetaNegBinomial.of", "r", r)
      _ <- Laws.positiveFinite("BetaNegBinomial.of", "alpha", alpha)
      _ <- Laws.positiveFinite("BetaNegBinomial.of", "beta", beta)
    yield BetaNegBinomial(r, alpha, beta)

/** Stan's `yule_simon`, on the integers from 1: `P(k) = alpha B(k, alpha + 1)`.
  *
  * Its mean is infinite at `alpha <= 1` and its variance at `alpha <= 2`.
  */
final case class YuleSimon private (alpha: Double) extends DiscreteLaw:
  def logMass(k: Int): Double = LogMass.yuleSimon(k, alpha)
  def mean: Double = if alpha > 1.0 then alpha / (alpha - 1.0) else Double.PositiveInfinity
  def variance: Double =
    if alpha > 2.0 then
      val below = alpha - 1.0
      alpha * alpha / (below * below * (alpha - 2.0))
    else if alpha > 1.0 then Double.PositiveInfinity
    else Double.NaN

  /** The trial of the first success, at a probability of success `exp(-w)` in which `w` is
    * exponential of rate `alpha`: a geometric variate by inversion, `1 + floor(log(u) /
    * log(1 - exp(-w)))`, formed as a double and brought down to the largest `Int` where it is
    * beyond it.
    */
  def sample[F[_]: Monad: Rng]: F[Int] =
    for
      first <- Rng[F].uniform
      second <- Rng[F].uniform
    yield
      val w = -math.log(first) / alpha
      val logFailure = LogExp.log1mExp(-w)
      val trial =
        if logFailure < 0.0 then 1.0 + math.floor(math.log(second) / logFailure)
        else Double.PositiveInfinity
      if trial >= Int.MaxValue.toDouble then Int.MaxValue else trial.toInt

object YuleSimon:
  def of(alpha: Double): Either[BayesError.InvalidArgument, YuleSimon] =
    Laws.positiveFinite("YuleSimon.of", "alpha", alpha).map(_ => YuleSimon(alpha))
