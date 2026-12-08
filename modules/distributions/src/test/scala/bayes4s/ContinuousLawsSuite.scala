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

import bayes4s.ContinuousFamilySupport.*
import bayes4s.testkit.Approx
import bayes4s.testkit.Fixtures
import bayes4s.testkit.MonteCarlo
import cats.Monad
import weaver.Expectations
import weaver.SimpleIOSuite

/** The eighteen laws of D-187 as values: their moments, their generators, their constructors.
  *
  * A law says three things about one distribution — a density, two moments and a way to draw —
  * and each is typed separately, so each can be wrong alone. The density is held to mpmath by
  * `ContinuousFamiliesSuite`. Here:
  *
  *   - `mean` and `variance` are held to `continuous_families.json`, where each was computed twice
  *     at 50 digits and the two asserted to agree: from the closed form, and by quadrature of the
  *     density. The tolerance is 1e-12 **of the moment**, not of one: the variance of a uniform on
  *     a thousandth is 8e-8, and a tolerance of 1e-12 absolute would hold five digits of it;
  *   - `sample` is held to the law's own moments, at 4 standard errors of 100 000 independent
  *     draws, and to the whole distribution: the draws are counted in the twenty cells of equal
  *     probability that the fixture's nineteen quantiles cut, and the chi-squared statistic of
  *     those counts, which has 19 degrees of freedom, must be below 43.82, its 0.1 % point. A
  *     generator of the right mean and variance and the wrong shape — a logistic for a Gumbel —
  *     passes the first and fails the second.
  *
  * The von Mises law is on a circle, where a mean and a variance of the angle say little (D-187).
  * Its generator is held to the mean of `cos(y - mu)`, which is `I_1(kappa) / I_0(kappa)`, to the
  * mean of `sin(y - mu)`, which is 0, and to the same chi-squared on the interval of length 2 pi
  * its draws fall in.
  */
object ContinuousLawsSuite extends SimpleIOSuite with Approx with MonteCarlo:

  private val n = 100_000
  private val seed = Seed(20261208L)

  /** The 0.1 % point of a chi-squared of 19 degrees of freedom. */
  private val ChiSquared19 = 43.82

  private def draws(program: Rand[Double], from: Seed): Array[Double] =
    Monad[Rand].replicateA(n, program).runA(from).value.toArray

  private def average(xs: Array[Double]): Double = xs.sum / xs.length

  private def spread(xs: Array[Double]): Double =
    val m = average(xs)
    xs.map(x => (x - m) * (x - m)).sum / (xs.length - 1)

  /** The standard error of a sample variance, from the sample's own fourth moment (D-22). */
  private def varianceStandardError(xs: Array[Double]): Double =
    val m = average(xs)
    val squares = xs.map(x => (x - m) * (x - m))
    val second = squares.sum / xs.length
    val fourth = squares.map(s => s * s).sum / xs.length
    math.sqrt(math.max(0.0, fourth - second * second) / xs.length)

  /** The chi-squared statistic of the draws counted in the cells the quantiles cut, each cell
    * holding `1 / (quantiles.length + 1)` of the probability.
    */
  private def chiSquared(xs: Array[Double], quantiles: IArray[Double]): Double =
    val cells = quantiles.length + 1
    val counts = xs.groupMapReduce(x => quantiles.count(_ < x))(_ => 1)(_ + _)
    val expected = xs.length.toDouble / cells
    (0 until cells).map { k =>
      val d = counts.getOrElse(k, 0) - expected
      d * d / expected
    }.sum

  private def relative(obtained: Double, expected: Double, clue: String): Expectations =
    val delta = math.abs(obtained - expected)
    check(
      sameIeee(obtained, expected) || delta <= 1e-12 * math.abs(expected),
      s"$clue: obtained $obtained, expected $expected, |difference| $delta > 1e-12 relative"
    )

  private def label(name: String, params: IArray[Double]): String =
    s"$name(${params.mkString(", ")})"

  /** Every parameter vector of every family of the fixture, with a seed of its own. */
  private def eachLaw(
      check: (String, bayes4s.testkit.LawCase, ContinuousLaw, Seed) => Expectations
  ): Expectations =
    forEach(laws.toList.sortBy(_._1).zipWithIndex) { case ((name, build), family) =>
      Fixtures.continuousLaw(name) match
        case Left(message) => failure(message)
        case Right(cases) =>
          forEach(cases.zipWithIndex) { (c, i) =>
            build(c.params) match
              case Left(error) => failure(s"${label(name, c.params)}: ${error.message}")
              case Right(law) => check(name, c, law, seed.fold(100L * family + i))
          }
    }

  pureTest("the suite and the fixture name the same seventeen laws, and the von Mises apart") {
    Fixtures.continuousLawNames match
      case Left(message) => failure(message)
      case Right(names) =>
        val missing = names.toSet -- laws.keySet
        val extra = laws.keySet -- names.toSet
        check(names.length == 17, s"${names.length} laws in the fixture, expected 17")
          .and(check(missing.isEmpty, s"in the fixture, not the suite: ${missing.mkString(", ")}"))
          .and(check(extra.isEmpty, s"in the suite, not the fixture: ${extra.mkString(", ")}"))
          .and(
            check(
              Fixtures.vonMisesCases.exists(_.length == 7),
              "the fixture's seven von Mises parameter vectors"
            )
          )
  }

  pureTest(
    "every mean and variance against mpmath: the closed form, and the density's quadrature"
  ) {
    eachLaw { (name, c, law, _) =>
      relative(law.mean, c.mean, s"the mean of ${label(name, c.params)}")
        .and(relative(law.variance, c.variance, s"the variance of ${label(name, c.params)}"))
    }
  }

  pureTest("every generator has its law's mean and variance, at 4 standard errors") {
    eachLaw { (name, c, law, from) =>
      val xs = draws(law.sample[Rand], from)
      withinStandardErrors(
        average(xs),
        c.mean,
        math.sqrt(c.variance / n),
        4.0,
        s"the mean of ${label(name, c.params)}"
      ).and(
        withinStandardErrors(
          spread(xs),
          c.variance,
          varianceStandardError(xs),
          4.0,
          s"the variance of ${label(name, c.params)}"
        )
      )
    }
  }

  pureTest("every generator fills the twenty cells of its law: chi-squared below the 0.1 % point") {
    eachLaw { (name, c, law, from) =>
      val xs = draws(law.sample[Rand], from)
      val statistic = chiSquared(xs, c.quantiles)
      check(
        statistic <= ChiSquared19,
        s"${label(name, c.params)}: chi-squared $statistic on 19 degrees of freedom, " +
          s"above $ChiSquared19 (n = $n)"
      )
    }
  }

  // A draw may land on an edge that belongs to the support, where a density can be infinite: a
  // beta of shape one half has a draw in every hundred million round to 1. What a draw may not
  // have is no density at all.
  pureTest("no generator leaves its law's support: every draw has a density") {
    eachLaw { (name, c, law, from) =>
      val xs = draws(law.sample[Rand], from)
      val outside = xs.count { x =>
        val density = law.logPdf(x)
        density.isNaN || density == Double.NegativeInfinity
      }
      check(outside == 0, s"${label(name, c.params)}: $outside draws outside the support")
    }
  }

  pureTest("the von Mises generator, on its circle: cosine, sine, cells and interval") {
    Fixtures.vonMisesCases match
      case Left(message) => failure(message)
      case Right(cases) =>
        forEach(cases.zipWithIndex) { (c, i) =>
          vonMises(c.params) match
            case Left(error) => failure(error.message)
            case Right(law) =>
              val name = label("von_mises", c.params)
              val xs = draws(law.sample[Rand], seed.fold(5000L + i))
              val cosines = xs.map(x => math.cos(x - c.params(0)))
              val sines = xs.map(x => math.sin(x - c.params(0)))
              val inside = xs.forall(x => math.abs(x - c.centre) <= math.Pi)
              val statistic = chiSquared(xs, c.quantiles)
              check(inside, s"$name: a draw further than pi from the centre ${c.centre}")
                .and(relative(law.centre, c.centre, s"the centre of $name"))
                .and(relative(law.meanCosine, c.meanCosine, s"the mean cosine of $name"))
                .and(
                  // Both are of order 1 or below: the difference is held to four roundings of 1.
                  check(
                    math.abs(law.circularVariance - (1.0 - c.meanCosine)) <= 4.0 * math.ulp(1.0),
                    s"the circular variance of $name: ${law.circularVariance}, " +
                      s"and 1 - the mean cosine is ${1.0 - c.meanCosine}"
                  )
                )
                .and(
                  withinStandardErrors(
                    average(cosines),
                    c.meanCosine,
                    math.sqrt(spread(cosines) / n),
                    4.0,
                    s"the mean of cos(y - mu) for $name"
                  )
                )
                .and(
                  withinStandardErrors(
                    average(sines),
                    0.0,
                    math.sqrt(spread(sines) / n),
                    4.0,
                    s"the mean of sin(y - mu) for $name"
                  )
                )
                .and(
                  check(
                    statistic <= ChiSquared19,
                    s"$name: chi-squared $statistic on 19 degrees of freedom, above $ChiSquared19"
                  )
                )
        }
  }

  // `1 - I1/I0` is `1/(2 kappa) + 1/(8 kappa²) + 1/(8 kappa³) + 25/(128 kappa^4) + ...`
  // (DLMF 10.40.1, the quotient of the expansions of the orders 1 and 0). At a concentration of
  // 1e6 the term left out is 8e-25 of the first, and `1 - meanCosine` formed in doubles would
  // have ten digits of it.
  pureTest("the circular variance keeps its digits where the mean cosine is all but 1") {
    forEach(List(1e6, 1e8, 1e12)) { kappa =>
      VonMises.of(0.0, kappa) match
        case Left(error) => failure(error.message)
        case Right(law) =>
          val r = 1.0 / kappa
          val expected = r / 2.0 + r * r / 8.0 + r * r * r / 8.0 + 25.0 * r * r * r * r / 128.0
          val delta = math.abs(law.circularVariance - expected)
          check(
            delta <= 4.0 * math.ulp(expected),
            s"the circular variance at $kappa: ${law.circularVariance}, expected $expected"
          )
    }.and(
      VonMises.of(1.0, 0.0) match
        case Left(error) => failure(error.message)
        case Right(law) =>
          check(law.circularVariance == 1.0, s"at no concentration: ${law.circularVariance}")
            .and(check(law.meanCosine == 0.0, s"and the mean cosine: ${law.meanCosine}"))
    )
  }

  // A moment that does not exist is not invented. The convention is Student-t's (D-23's laws):
  // a mean or a variance that is infinite is +Inf, and one that is undefined — the variance of a
  // law that has no mean — is NaN.
  pureTest("a heavy tail has the moments it has: infinite where infinite, NaN where undefined") {
    def moments(
        built: Either[BayesError.InvalidArgument, ContinuousLaw],
        name: String
    )(mean: Double => Boolean, variance: Double => Boolean): Expectations =
      built match
        case Left(error) => failure(error.message)
        case Right(law) =>
          check(mean(law.mean), s"the mean of $name is ${law.mean}")
            .and(check(variance(law.variance), s"the variance of $name is ${law.variance}"))
    val infinite = (x: Double) => x == Double.PositiveInfinity
    val undefined = (x: Double) => x.isNaN
    val finite = (x: Double) => x.isFinite
    moments(InvGamma.of(1.0, 2.0), "InvGamma(1, 2)")(infinite, undefined)
      .and(moments(InvGamma.of(0.5, 2.0), "InvGamma(0.5, 2)")(infinite, undefined))
      .and(moments(InvGamma.of(2.0, 2.0), "InvGamma(2, 2)")(finite, infinite))
      .and(moments(InvGamma.of(1.5, 2.0), "InvGamma(1.5, 2)")(finite, infinite))
      .and(moments(InvChiSquare.of(2.0), "InvChiSquare(2)")(infinite, undefined))
      .and(moments(InvChiSquare.of(4.0), "InvChiSquare(4)")(finite, infinite))
      .and(
        moments(ScaledInvChiSquare.of(2.0, 1.5), "ScaledInvChiSquare(2, 1.5)")(infinite, undefined)
      )
      .and(moments(ScaledInvChiSquare.of(3.0, 1.5), "ScaledInvChiSquare(3, 1.5)")(finite, infinite))
      .and(moments(Frechet.of(1.0, 2.0), "Frechet(1, 2)")(infinite, undefined))
      .and(moments(Frechet.of(2.0, 2.0), "Frechet(2, 2)")(finite, infinite))
      .and(moments(LogLogistic.of(2.0, 1.0), "LogLogistic(2, 1)")(infinite, undefined))
      .and(moments(LogLogistic.of(2.0, 2.0), "LogLogistic(2, 2)")(finite, infinite))
      .and(moments(ParetoType1.of(1.0, 1.0), "ParetoType1(1, 1)")(infinite, undefined))
      .and(moments(ParetoType1.of(1.0, 2.0), "ParetoType1(1, 2)")(finite, infinite))
      .and(moments(ParetoType2.of(0.0, 1.0, 0.5), "ParetoType2(0, 1, 0.5)")(infinite, undefined))
      .and(moments(ParetoType2.of(0.0, 1.0, 2.0), "ParetoType2(0, 1, 2)")(finite, infinite))
  }

  pureTest("the smart constructors refuse what the laws cannot represent, and name it") {
    def refused[L](built: Either[BayesError.InvalidArgument, L], name: String, clue: String) =
      built match
        case Right(_) => failure(s"$clue was accepted")
        case Left(error) =>
          check(error.name == name, s"$clue: the error names '${error.name}', expected '$name'")
            .and(check(error.where.nonEmpty, s"$clue: the error names no place"))
    refused(Uniform.of(1.0, 1.0), "beta", "Uniform with equal bounds")
      .and(refused(Uniform.of(2.0, 1.0), "beta", "Uniform with its bounds exchanged"))
      .and(refused(Uniform.of(Double.NegativeInfinity, 1.0), "alpha", "Uniform from -Inf"))
      .and(refused(Uniform.of(0.0, Double.PositiveInfinity), "beta", "Uniform to +Inf"))
      .and(refused(Uniform.of(Double.NaN, 1.0), "alpha", "Uniform from NaN"))
      .and(refused(DoubleExponential.of(0.0, 0.0), "sigma", "DoubleExponential of scale 0"))
      .and(refused(SkewDoubleExponential.of(0.0, 1.0, 0.0), "tau", "a skewness of 0"))
      .and(refused(SkewDoubleExponential.of(0.0, 1.0, 1.0), "tau", "a skewness of 1"))
      .and(refused(SkewDoubleExponential.of(0.0, 1.0, Double.NaN), "tau", "a skewness of NaN"))
      .and(refused(Gumbel.of(0.0, Double.PositiveInfinity), "beta", "Gumbel of infinite scale"))
      .and(refused(ExpModNormal.of(0.0, 1.0, 0.0), "lambda", "ExpModNormal of rate 0"))
      .and(refused(ExpModNormal.of(0.0, -1.0, 1.0), "sigma", "ExpModNormal of scale -1"))
      .and(refused(SkewNormal.of(0.0, 1.0, Double.NaN), "alpha", "SkewNormal of shape NaN"))
      .and(refused(SkewNormal.of(0.0, 0.0, 1.0), "omega", "SkewNormal of scale 0"))
      .and(refused(InvGamma.of(0.0, 1.0), "alpha", "InvGamma of shape 0"))
      .and(refused(ChiSquare.of(-1.0), "nu", "ChiSquare of -1 degrees of freedom"))
      .and(refused(InvChiSquare.of(0.0), "nu", "InvChiSquare of 0 degrees of freedom"))
      .and(refused(ScaledInvChiSquare.of(3.0, 0.0), "sigma", "ScaledInvChiSquare of scale 0"))
      .and(refused(Weibull.of(0.0, 1.0), "alpha", "Weibull of shape 0"))
      .and(refused(Frechet.of(1.0, Double.PositiveInfinity), "sigma", "Frechet of infinite scale"))
      .and(refused(Rayleigh.of(0.0), "sigma", "Rayleigh of scale 0"))
      .and(refused(LogLogistic.of(0.0, 1.0), "alpha", "LogLogistic of scale 0"))
      .and(refused(LogLogistic.of(1.0, Double.NaN), "beta", "LogLogistic of shape NaN"))
      .and(refused(ParetoType1.of(0.0, 1.0), "yMin", "ParetoType1 from 0"))
      .and(refused(ParetoType1.of(1.0, 0.0), "alpha", "ParetoType1 of shape 0"))
      .and(refused(ParetoType2.of(Double.NaN, 1.0, 1.0), "mu", "ParetoType2 from NaN"))
      .and(refused(ParetoType2.of(0.0, 0.0, 1.0), "lambda", "ParetoType2 of scale 0"))
      .and(refused(BetaProportion.of(0.0, 1.0), "mu", "BetaProportion of mean 0"))
      .and(refused(BetaProportion.of(1.0, 1.0), "mu", "BetaProportion of mean 1"))
      .and(refused(BetaProportion.of(0.5, 0.0), "kappa", "BetaProportion of precision 0"))
      .and(refused(VonMises.of(0.0, -1.0), "kappa", "VonMises of concentration -1"))
      .and(
        refused(VonMises.of(0.0, Double.PositiveInfinity), "kappa", "VonMises of infinite kappa")
      )
      .and(refused(VonMises.of(Double.NaN, 1.0), "mu", "VonMises at NaN"))
      .and(check(VonMises.of(0.0, 0.0).isRight, "VonMises refused a concentration of 0"))
  }
