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

import bayes4s.syntax.{*, given}
import bayes4s.testkit.Approx
import bayes4s.testkit.Fixtures
import cats.Id
import org.scalacheck.Gen
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

/** Prior and likelihood sensitivity, against ArviZ's `psense`.
  *
  * Two cases, built to land on opposite sides of the diagnosis: a tight prior placed away from the
  * data, where both sensitivities are large and the posterior is a compromise neither the prior nor
  * the data would recognise, and a wide one where neither is. A diagnostic that reported the same
  * thing for both would be useless, so the suite asserts the **numbers** against ArviZ at 1e-6 and
  * the **reading** against the rule the fixture states.
  */
object PowerScalingSuite extends SimpleIOSuite with Checkers with Approx:

  pureTest("the two sensitivities of both cases, against az.psense at 1e-6") {
    Fixtures.powerScalingCases match
      case Left(message) => failure(message)
      case Right((cases, lower, upper, _)) =>
        val assertions = forEach(cases) { c =>
          val prior = PowerScaling.sensitivity(c.draws, c.logPrior, lower, upper)
          val likelihood = PowerScaling.sensitivity(c.draws, c.logLikelihood, lower, upper)
          check(c.draws.length == 4000, s"${c.label}: ${c.draws.length} draws")
            .and(closeRel(prior, c.priorSensitivity, 1e-6, s"${c.label}: the prior sensitivity"))
            .and(
              closeRel(
                likelihood,
                c.likelihoodSensitivity,
                1e-6,
                s"${c.label}: the likelihood sensitivity"
              )
            )
        }
        check(cases.length == 2, s"${cases.length} cases, expected 2")
          .and(check(lower == 0.99 && upper == 1.01, s"the exponents are $lower and $upper"))
          .and(assertions)
  }

  pureTest("the diagnosis is the one the fixture's rule gives, and the two cases differ") {
    Fixtures.powerScalingCases match
      case Left(message) => failure(message)
      case Right((cases, lower, upper, threshold)) =>
        val readings = cases.map { c =>
          val prior = PowerScaling.sensitivity(c.draws, c.logPrior, lower, upper)
          val likelihood = PowerScaling.sensitivity(c.draws, c.logLikelihood, lower, upper)
          (c.label, PowerScaling.diagnose(prior, likelihood, threshold), prior, likelihood)
        }
        val conflict = readings.find(_._1 == "conflict")
        val fine = readings.find(_._1 == "no_conflict")
        (conflict, fine) match
          case (Some((_, hard, hardPrior, hardLikelihood)), Some((_, easy, easyPrior, _))) =>
            check(
              hard == "prior-data conflict",
              s"the conflicting case was read as '$hard' (prior $hardPrior, " +
                s"likelihood $hardLikelihood)"
            )
              .and(
                check(
                  easy != "prior-data conflict",
                  s"the harmless case was also read as a conflict (prior $easyPrior)"
                )
              )
              .and(
                check(
                  hardPrior > 5.0 * easyPrior,
                  s"the two prior sensitivities are $hardPrior and $easyPrior, too close to tell " +
                    "the cases apart"
                )
              )
              .and(check(threshold == 0.05, s"the threshold is $threshold"))
          case _ => failure(s"the fixture's labels are ${readings.map(_._1)}")
  }

  /** The distance itself, on inputs whose answer is known. */
  pureTest("the cumulative Jensen-Shannon distance is zero against the sample's own weights") {
    val draws = IArray.tabulate(200)(i => math.sin(i * 0.7) * 2.0)
    val uniform = IArray.fill(200)(1.0 / 200.0)
    val tilted = IArray.tabulate(200)(i => if draws(i) > 0.0 then 2.0 / 200.0 else 0.5 / 200.0)
    val none = PowerScaling.jensenShannon(draws, uniform)
    val some = PowerScaling.jensenShannon(draws, tilted)
    check(
      none < 1e-3,
      s"equal weights gave a distance of $none, which should be near zero"
    )
      .and(check(some > 10.0 * math.max(none, 1e-9), s"a tilt gave $some against $none"))
      .and(check(some < 1.0, s"the distance is bounded by one and came out $some"))
      .and(check(PowerScaling.jensenShannon(IArray(1.0), IArray(1.0)).isNaN, "a single draw"))
  }

  pureTest("a sensitivity of a sample it cannot read is NaN, not a number") {
    val draws = IArray(1.0, 2.0, 3.0)
    check(PowerScaling.sensitivity(draws, draws).isNaN, "three draws is not enough")
      .and(
        check(
          PowerScaling
            .sensitivity(IArray.tabulate(100)(i => i.toDouble), IArray.fill(50)(0.0))
            .isNaN,
          "a component of the wrong length"
        )
      )
  }

  /** The rule, stated as the fixture states it, over all four combinations. */
  pureTest("the four readings of the two numbers") {
    check(PowerScaling.diagnose(0.2, 0.2, 0.05) == "prior-data conflict", "both large")
      .and(
        check(
          PowerScaling.diagnose(0.01, 0.2, 0.05) == "the data is doing the work",
          "only the likelihood"
        )
      )
      .and(
        check(
          PowerScaling.diagnose(0.2, 0.01, 0.05) == "the prior is doing the work",
          "only the prior"
        )
      )
      .and(check(PowerScaling.diagnose(0.01, 0.01, 0.05) == "neither is sensitive", "neither"))
  }

  // --- the sensitivity as it was written, to the last bit (docs/design.md, D-174) --------------

  private def bits(x: Double): Long = java.lang.Double.doubleToRawLongBits(x)

  /** The distance as it was written before its sample was sorted once for four distances: it
    * sorts its own sample, by `sortBy`, and sums as it goes.
    */
  private def writtenOutDistance(draws: IArray[Double], weights: IArray[Double]): Double =
    val n = draws.length
    if n < 2 then Double.NaN
    else
      val order = IArray.from((0 until n).sortBy(draws.apply))
      val sorted = IArray.tabulate(n)(i => draws(order(i)))
      val ordered = IArray.tabulate(n)(i => weights(order(i)))
      val mass = (0 until n).foldLeft(0.0)((sum, i) => sum + ordered(i))
      val widths = IArray.tabulate(n - 1)(i => sorted(i + 1) - sorted(i))
      val cdfP = IArray.tabulate(n - 1) { i =>
        val first = 1.0 / n
        val last = 1.0 - 1.0 / n
        if n == 2 then first else first + (last - first) * i / (n - 2.0)
      }
      val cdfQ = IArray.from(
        (0 until n - 1).scanLeft(0.0)((total, i) => total + ordered(i) / mass).tail
      )
      val integralP = (0 until n - 1).foldLeft(0.0)((sum, i) => sum + cdfP(i) * widths(i))
      val integralQ = (0 until n - 1).foldLeft(0.0)((sum, i) => sum + cdfQ(i) * widths(i))
      def log2(x: Double): Double = if x == 0.0 then 0.0 else math.log(x) / math.log(2.0)
      val halfOverLog2 = 0.5 / math.log(2.0)
      val pq = (0 until n - 1).foldLeft(0.0) { (sum, i) =>
        val denominator = log2(0.5 * (cdfP(i) + cdfQ(i)))
        sum + widths(i) * cdfP(i) * (log2(cdfP(i)) - denominator)
      } + halfOverLog2 * (integralQ - integralP)
      val qp = (0 until n - 1).foldLeft(0.0) { (sum, i) =>
        val denominator = log2(0.5 * (cdfP(i) + cdfQ(i)))
        sum + widths(i) * cdfQ(i) * (log2(cdfQ(i)) - denominator)
      } + halfOverLog2 * (integralP - integralQ)
      val bound = integralP + integralQ
      math.sqrt((math.max(0.0, pq) + math.max(0.0, qp)) / bound)

  /** The sensitivity as it was written: its own reweighting, four distances of its own. */
  private def writtenOutSensitivity(
      draws: IArray[Double],
      component: IArray[Double],
      lowerAlpha: Double,
      upperAlpha: Double
  ): Double =
    val n = draws.length
    if n < 4 || component.length != n then Double.NaN
    else
      val tail = Convergence.essTail(IArray(component))
      val reff = if tail.isNaN || !(tail > 0.0) then 1.0 else tail / n
      val tailDraws = Pareto.tailLength(n, reff, bothTails = true)
      def weights(alpha: Double): IArray[Double] =
        val logWeights = IArray.tabulate(n)(i => (alpha - 1.0) * component(i))
        val (smoothed, _) = Pareto.smoothRightTail(logWeights, tailDraws)
        val raw = IArray.tabulate(n)(i => math.exp(smoothed(i)))
        val total = (0 until n).foldLeft(0.0)((sum, i) => sum + raw(i))
        IArray.tabulate(n)(i => raw(i) / total)
      val negated = IArray.tabulate(n)(i => -draws(i))
      val lower = weights(lowerAlpha)
      val upper = weights(upperAlpha)
      val lowerDistance =
        math.max(writtenOutDistance(draws, lower), writtenOutDistance(negated, lower))
      val upperDistance =
        math.max(writtenOutDistance(draws, upper), writtenOutDistance(negated, upper))
      val below = -lowerDistance / (math.log(lowerAlpha) / math.log(2.0))
      val above = upperDistance / (math.log(upperAlpha) / math.log(2.0))
      (below + above) / 2.0

  pureTest("the sensitivity is the written-out one to the last bit, on both fixture cases") {
    Fixtures.powerScalingCases match
      case Left(message) => failure(message)
      case Right((cases, lower, upper, _)) =>
        forEach(cases) { c =>
          forEach(List(("prior", c.logPrior), ("likelihood", c.logLikelihood))) { (which, comp) =>
            expect
              .same(
                bits(writtenOutSensitivity(c.draws, comp, lower, upper)),
                bits(PowerScaling.sensitivity(c.draws, comp, lower, upper))
              )
              .and(
                expect.same(
                  bits(writtenOutDistance(c.draws, comp.map(math.exp))),
                  bits(PowerScaling.jensenShannon(c.draws, comp.map(math.exp)))
                )
              )
          }
        }
  }

  test("the sensitivity is the written-out one on samples full of ties and both zeros") {
    val draw = Gen.frequency(
      6 -> Gen.choose(-3, 3).map(_.toDouble),
      3 -> Gen.choose(-10.0, 10.0),
      1 -> Gen.oneOf(-0.0, 0.0)
    )
    val sample = for
      n <- Gen.choose(0, 80)
      draws <- Gen.listOfN(n, draw)
      component <- Gen.listOfN(
        n,
        Gen.oneOf(Gen.choose(-8.0, 2.0), Gen.choose(-2, 2).map(_.toDouble))
      )
    yield (draws, component)
    forall(sample) { (drawList, componentList) =>
      val draws = IArray.from(drawList)
      val component = IArray.from(componentList)
      expect.same(
        bits(writtenOutSensitivity(draws, component, 0.99, 1.01)),
        bits(PowerScaling.sensitivity(draws, component, 0.99, 1.01))
      )
    }
  }

  // --- every parameter at once is every parameter alone (docs/design.md, D-174) ---------------

  final case class Three[A](mu: A, sigma: A, theta: IArray[A])

  private val observed = IArray(1.2, 0.4, 2.2, 1.9, 0.7, 1.4, 3.1, 1.0)

  private val three: Model[Three] = new Model[Three]:
    def params: ParamSpec[Three] =
      (
        ParamSpec.real("mu"),
        ParamSpec.positive("sigma"),
        ParamSpec.vector("theta", 2, Constraint.Positive)
      )
        .mapN[Three]([A] => (mu: Id[A], sigma: Id[A], theta: IArray[A]) => Three(mu, sigma, theta))
    def logPrior[A: Real](p: Three[A]): A =
      LogDensity.normal(p.mu, Real[A].const(0.0), Real[A].const(2.0)) +
        LogDensity.normal(p.sigma, Real[A].const(0.0), Real[A].const(1.0)) +
        LogDensity.normal(p.theta(0), Real[A].const(1.0), Real[A].const(0.5)) +
        LogDensity.normal(p.theta(1), Real[A].const(1.0), Real[A].const(0.5))
    def logLikelihood[A: Real](p: Three[A]): A =
      Real[A].normalSum(observed, Real[A].filled(observed.length)(p.mu * p.theta(0)), p.sigma)

  /** Unconstrained draws, as chains of a sampler hold them: often tied, the two zeros among them. */
  private def chainsOf(draws: Int, chains: Int): List[Chain] =
    val tuning = Tuning(1.0, Metric.unit(4))
    (0 until chains).toList.map { c =>
      Chain(
        Vector.tabulate(draws) { i =>
          val k = i * 7 + c * 3
          IArray(
            (k % 11 - 5) / 3.0,
            if k % 9 == 0 then -0.0 else (k % 5 - 2) / 4.0,
            (k % 13 - 6) / 5.0,
            if k % 4 == 0 then 0.0 else (k % 7 - 3) / 6.0
          )
        },
        Vector.empty,
        tuning
      )
    }

  pureTest("analyse is sensitivity called on every parameter, to the last bit, at every length") {
    def bits(x: Double): Long = java.lang.Double.doubleToRawLongBits(x)
    forEach(List((1, 1), (3, 1), (2, 2), (40, 1), (150, 3))) { (draws, chains) =>
      val fit = chainsOf(draws, chains)
      val points = fit.flatMap(_.draws)
      val parameters = points.map(q => Model.constrain(three, q))
      val logPrior = IArray.from(parameters.map(p => three.logPrior(p)))
      val logLikelihood = IArray.from(parameters.map(p => three.logLikelihood(p)))
      val named = points.map(q => Model.values(three, q))
      val expected = List(("mu", 0), ("sigma", 0), ("theta", 0), ("theta", 1)).map { (name, i) =>
        val column = IArray.from(named.map(values => values(name)(i)))
        (
          PowerScaling.sensitivity(column, logPrior, 0.99, 1.01),
          PowerScaling.sensitivity(column, logLikelihood, 0.99, 1.01)
        )
      }
      val got = PowerScaling.analyse(three, fit)
      expect
        .same(List("mu", "sigma", "theta.1", "theta.2"), got.map(_.name))
        .and(
          expect.same(
            expected.map((p, l) => (bits(p), bits(l))),
            got.map(s => (bits(s.prior), bits(s.likelihood)))
          )
        )
    }
  }
