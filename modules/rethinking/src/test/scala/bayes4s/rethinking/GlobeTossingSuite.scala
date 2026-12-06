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

package bayes4s.rethinking

import bayes4s.*
import bayes4s.syntax.{*, given}
import bayes4s.testkit.Approx
import bayes4s.testkit.MonteCarlo
import cats.Monad
import cats.syntax.all.*
import weaver.SimpleIOSuite

/** Appendix D's worked example, held to the posterior it has in closed form.
  *
  * Fourteen waters in twenty tosses under a uniform prior give a Beta(15, 7) posterior. Its
  * whole-number parameters make its distribution function a binomial tail and its predictive a
  * ratio of factorials, both written out below, the predictive in exact integers. Every number the
  * appendix prints is compared with an exact value: the grid's mean, `quap`'s mode and spread,
  * `ulam`'s mean, interval and tail probability, and `sim`'s predictive. The Monte Carlo ones are
  * held within four standard errors computed from the effective number of samples, and the model,
  * the tosses, the seeds and the settings are the appendix's own, so the numbers it shows are the
  * ones asserted (docs/design.md, D-178).
  */
object GlobeTossingSuite extends SimpleIOSuite with Approx with MonteCarlo:

  final case class Share[A](p: A)

  /** The appendix's twenty tosses, invented for it: W for water, L for land. */
  private val tossed = "WLWWWWLWWLWWWLWWWLWL"
  private val tosses = tossed.length
  private val water = tossed.count(_ == 'W')

  private def globe(observed: Int): Model[Share] = new Model[Share]:
    def params: ParamSpec[Share] =
      ParamSpec.unitInterval("p").map[Share]([A] => (p: A) => Share(p))
    def logPrior[A: Real](s: Share[A]): A = LogDensity.beta(s.p, 1.0.lift[A], 1.0.lift[A])
    def logLikelihood[A: Real](s: Share[A]): A = LogMass.binomial(observed, tosses, s.p)

  private val tossing: Generative[Share, Int] = new Generative[Share, Int]:
    def samplePrior[F[_]: Monad: Rng]: F[Share[Double]] = Rng[F].uniform.map(Share(_))
    def simulateData[F[_]: Monad: Rng](s: Share[Double]): F[Int] =
      Monad[F].replicateA(tosses, Rng[F].uniform).map(_.count(_ < s.p))
    def named(s: Share[Double]): Map[String, IArray[Double]] = Map("p" -> IArray(s.p))

  private val model = globe(water)
  private val fit = Fits.ulam(model, seed = Seed(9L))

  // --- the exact posterior, Beta(a, b) with a = 15 and b = 7 -----------------------------------

  private val a = 15
  private val b = 7

  private def factorial(n: Int): BigInt = (1 to n).foldLeft(BigInt(1))(_ * _)
  private def choose(n: Int, k: Int): BigInt = factorial(n) / (factorial(k) * factorial(n - k))

  /** P(p <= x) under Beta(a, b): the chance of at least a successes in a + b - 1 trials at x. */
  private def cdf(x: Double): Double =
    val trials = a + b - 1
    (a to trials).foldLeft(0.0) { (sum, k) =>
      sum + choose(trials, k).toDouble * math.pow(x, k) * math.pow(1.0 - x, trials - k)
    }

  /** The exact quantile, by bisection on the distribution function. */
  private def quantile(u: Double): Double =
    (0 until 80)
      .foldLeft((0.0, 1.0)) { case ((low, high), _) =>
        val middle = (low + high) / 2.0
        if cdf(middle) < u then (middle, high) else (low, middle)
      }
      ._1

  /** The predictive of k waters in twenty new tosses, the beta-binomial (n, a, b), as an exact
    * numerator over the common denominator below: C(n, k) B(k + a, n - k + b) / B(a, b), with
    * B(a, b) = (a - 1)! (b - 1)! / (a + b - 1)!.
    */
  private def predictiveNumerator(k: Int): BigInt =
    choose(tosses, k) * factorial(k + a - 1) * factorial(tosses - k + b - 1) * factorial(a + b - 1)

  private val predictiveDenominator: BigInt =
    factorial(tosses + a + b - 1) * factorial(a - 1) * factorial(b - 1)

  private def predictive(k: Int): Double =
    (BigDecimal(predictiveNumerator(k)) / BigDecimal(predictiveDenominator)).toDouble

  /** Each chain's values of the share, in draw order. */
  private def shares(chains: List[Chain]): IArray[IArray[Double]] =
    IArray.from(chains.map(c => IArray.from(c.draws.map(q => Model.constrain(model, q).p))))

  private def indicator(chains: IArray[IArray[Double]], event: Double => Boolean) =
    chains.map(_.map(x => if event(x) then 1.0 else 0.0))

  private def pooledMean(chains: IArray[IArray[Double]]): Double =
    val all = chains.flatMap(identity)
    all.foldLeft(0.0)(_ + _) / all.length

  // --- the tests -------------------------------------------------------------------------------

  pureTest("the tosses are fourteen waters in twenty") {
    check(water == 14 && tosses == 20, s"$water waters in $tosses tosses")
  }

  pureTest("a grid of 101 points gives the exact posterior mean, 15/22, to six places") {
    val grid = IArray.tabulate(101)(i => i / 100.0)
    val logWeights =
      grid.map(p => LogDensity.beta(p, 1.0, 1.0) + LogMass.binomial(water, tosses, p))
    val total = LogExp.logSumExp(logWeights)
    val posterior = logWeights.map(w => math.exp(w - total))
    val mean = grid.indices.foldLeft(0.0)((sum, i) => sum + grid(i) * posterior(i))
    // The grid's sum is the trapezoidal rule on a polynomial that vanishes with its first six
    // derivatives at both ends, so the first terms of its error vanish too: far below 1e-6.
    check(math.abs(mean - 15.0 / 22.0) < 1e-6, s"the grid's mean is $mean, not ${15.0 / 22.0}")
  }

  pureTest("quap: the mode is 14/20 and the spread is the curvature's, sqrt(p(1 - p)/n) there") {
    val logPosterior = (x: IArray[Double]) =>
      if x(0) <= 0.0 || x(0) >= 1.0 then Double.NegativeInfinity
      else LogMass.binomial(water, tosses, x(0))
    Rethinking.quap(logPosterior, IArray(0.5), List("p")) match
      case Left(error) => failure(error.message)
      case Right(fitted) =>
        val mode = 0.7
        val sd = math.sqrt(mode * (1.0 - mode) / tosses)
        // The mode is found to L-BFGS's tolerance on a central-difference gradient; the spread is
        // a central difference of that gradient, good to about four places.
        check(math.abs(fitted.mode(0) - mode) < 1e-6, s"the mode is ${fitted.mode(0)}")
          .and(
            check(
              math.abs(fitted.standardDeviation(0) - sd) < 1e-4,
              s"the spread is ${fitted.standardDeviation(0)}, not $sd"
            )
          )
  }

  pureTest("ulam's draws are Beta(15, 7): the mean, the 89% interval's ends, a tail probability") {
    fit match
      case Left(error) => failure(error.message)
      case Right(chains) =>
        val p = shares(chains)
        val pooled = IArray.from(p.flatMap(identity))
        val (lower, upper) = Rethinking.PI(pooled)
        val (exactLower, exactUpper) = (quantile(0.055), quantile(0.945))
        val belowHalf = indicator(p, _ < 0.5)
        // At least fifteen successes in twenty-one trials at one half, in exact integers.
        val exactBelowHalf =
          (BigDecimal((a to 21).map(choose(21, _)).sum) / BigDecimal(BigInt(2).pow(21))).toDouble
        val rhat = Summary.of(model, chains).map(_.rhat)
        withinStandardErrors(pooledMean(p), 15.0 / 22.0, Convergence.mcseMean(p), 4.0, "the mean")
          // An interval's end is right when the exact distribution function puts the book's mass
          // below it; its error is the empirical distribution function's there.
          .and(
            withinStandardErrors(
              cdf(lower),
              0.055,
              Convergence.mcseMean(indicator(p, _ < exactLower)),
              4.0,
              s"the exact mass below PI's lower end, $lower (exactly $exactLower)"
            )
          )
          .and(
            withinStandardErrors(
              cdf(upper),
              0.945,
              Convergence.mcseMean(indicator(p, _ < exactUpper)),
              4.0,
              s"the exact mass below PI's upper end, $upper (exactly $exactUpper)"
            )
          )
          .and(
            withinStandardErrors(
              pooledMean(belowHalf),
              exactBelowHalf,
              Convergence.mcseMean(belowHalf),
              4.0,
              s"the probability that less than half the globe is water, exactly $exactBelowHalf"
            )
          )
          .and(check(rhat.forall(_ < 1.01), s"R-hat is $rhat"))
  }

  pureTest("sim: twenty new tosses per draw follow the beta-binomial predictive") {
    fit match
      case Left(error) => failure(error.message)
      case Right(chains) =>
        val generative = GenerativeModel(water, globe, tossing)
        val simulated = Fits.sim[Rand, Share, Int](generative, chains).runA(Seed(10L)).value
        // The draws come chain by chain, so the simulations do too, and keep their chains.
        val perChain = IArray.from(
          simulated
            .grouped(simulated.length / chains.length)
            .map(c => IArray.from(c.map(_.toDouble)))
        )
        val fourteens = indicator(perChain, _ == 14.0)
        val numerators = (0 to tosses).map(predictiveNumerator)
        val first = (0 to tosses).map(k => BigInt(k) * numerators(k)).sum
        val second = (0 to tosses).map(k => BigInt(k * k) * numerators(k)).sum
        val n = BigInt(tosses)
        withinStandardErrors(
          pooledMean(perChain),
          tosses * 15.0 / 22.0,
          Convergence.mcseMean(perChain),
          4.0,
          "the mean number of waters in twenty new tosses"
        ).and(
          withinStandardErrors(
            pooledMean(fourteens),
            predictive(14),
            Convergence.mcseMean(fourteens),
            4.0,
            s"the probability of fourteen waters again, exactly ${predictive(14)}"
          )
        ).and(
          check(numerators.sum == predictiveDenominator, "the predictive does not sum to one")
        ).and(
          // The appendix's variance, n a b (a + b + n) / ((a + b)^2 (a + b + 1)), in integers:
          // (second / D - (first / D)^2) times the denominator of the formula, cross-multiplied.
          check(
            (second * predictiveDenominator - first * first) * BigInt(
              (a + b) * (a + b) * (a + b + 1)
            ) ==
              n * a * b * (n + a + b) * predictiveDenominator * predictiveDenominator,
            "the predictive's variance is not n a b (a + b + n) / ((a + b)^2 (a + b + 1))"
          )
        )
  }
