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

import bayes4s.DiscreteFamilySupport.*
import bayes4s.testkit.Approx
import bayes4s.testkit.Cell
import bayes4s.testkit.DiscreteLawCase
import bayes4s.testkit.Fixtures
import bayes4s.testkit.MonteCarlo
import cats.Monad
import weaver.Expectations
import weaver.SimpleIOSuite

/** The ten laws of D-188 as values: their moments, their generators, their constructors.
  *
  * A law says three things about one distribution — a mass, two moments and a way to draw — and
  * each is typed separately, so each can be wrong alone. The mass is held to mpmath by
  * `DiscreteFamiliesSuite`. Here:
  *
  *   - `mean` and `variance`, for the seven laws that have them, are held to
  *     `discrete_families.json`, where each was computed twice at 50 digits and the two asserted
  *     to agree: from the closed form, and by summing the mass. The tolerance is 1e-12 of the
  *     moment; a moment that is infinite, or does not exist, must be exactly that;
  *   - `sample` is held to the mean and the variance of the variate, at 4 standard errors of
  *     100 000 independent draws, for every law whose fourth moment is finite; and to the whole
  *     distribution, for every law: the draws are counted in the fixture's cells, each of which
  *     holds a hundredth of the probability or more, and the chi-squared statistic of those
  *     counts must be below the 0.1 % point of its law, which the fixture carries for the number
  *     of cells. No draw may fall outside the cells, which hold every value that has a mass.
  */
object DiscreteLawsSuite extends SimpleIOSuite with Approx with MonteCarlo:

  private val n = 100_000
  private val seed = Seed(2026120802L)

  private def draws(program: Rand[Int], from: Seed): Array[Int] =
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

  /** The chi-squared statistic of the draws counted in the cells, and how many fell in none. */
  private def chiSquared(xs: Array[Int], cells: List[Cell]): (Double, Int) =
    val counts = cells.map(cell => xs.count(cell.holds))
    val statistic = cells
      .zip(counts)
      .map { (cell, count) =>
        val expected = xs.length * cell.probability
        (count - expected) * (count - expected) / expected
      }
      .sum
    (statistic, xs.length - counts.sum)

  private def relative(obtained: Double, expected: Double, clue: String): Expectations =
    val delta = math.abs(obtained - expected)
    check(
      sameIeee(obtained, expected) || delta <= 1e-12 * math.abs(expected),
      s"$clue: obtained $obtained, expected $expected, |difference| $delta > 1e-12 relative"
    )

  private def label(name: String, c: DiscreteLawCase): String =
    s"$name(${(c.ints.toList ++ c.params.toList).mkString(", ")})"

  /** Every parameter vector of every family of the fixture, with a seed of its own. */
  private def eachLaw(
      check: (String, DiscreteLawCase, View, Seed) => Expectations
  ): Expectations =
    forEach(laws.toList.sortBy(_._1).zipWithIndex) { case ((name, build), family) =>
      Fixtures.discreteLaw(name) match
        case Left(message) => failure(message)
        case Right(cases) =>
          forEach(cases.zipWithIndex) { (c, i) =>
            build(c.ints, c.params) match
              case Left(error) => failure(s"${label(name, c)}: ${error.message}")
              case Right(law) => check(name, c, law, seed.fold(100L * family + i))
          }
    }

  pureTest("the suite and the fixture name the same ten laws") {
    Fixtures.discreteLawNames match
      case Left(message) => failure(message)
      case Right(names) =>
        val missing = names.toSet -- laws.keySet
        val extra = laws.keySet -- names.toSet
        check(names.length == 10, s"${names.length} laws in the fixture, expected 10")
          .and(check(missing.isEmpty, s"in the fixture, not the suite: ${missing.mkString(", ")}"))
          .and(check(extra.isEmpty, s"in the suite, not the fixture: ${extra.mkString(", ")}"))
  }

  pureTest("seven laws have a mean and a variance, and three, on categories, have none") {
    eachLaw { (name, c, law, _) =>
      check(
        law.moments.isDefined == withMoments(name),
        s"${label(name, c)}: moments ${law.moments}, and the suite lists $name as " +
          (if withMoments(name) then "having them" else "having none")
      )
    }.and(check(withMoments.size == 7, s"${withMoments.size} laws with moments, expected 7"))
  }

  pureTest("every mean and variance against mpmath: the closed form, and the sum of the mass") {
    eachLaw { (name, c, law, _) =>
      law.moments match
        case None => success
        case Some((mean, variance)) =>
          relative(mean, c.mean, s"the mean of ${label(name, c)}")
            .and(relative(variance, c.variance, s"the variance of ${label(name, c)}"))
    }
  }

  // The three laws listed are judged by their cells alone: a sample's variance has no standard
  // error where the fourth moment is infinite, and no mean where the mean is.
  pureTest("every generator has its law's mean and variance, at 4 standard errors") {
    val heavy = eachLaw { (name, c, _, _) =>
      val listed = Set("beta_neg_binomial(3.0, 1.5, 2.0)", "yule_simon(1.5)", "yule_simon(0.5)")
      check(
        c.sampleMoments != listed(label(name, c)),
        s"${label(name, c)}: sample moments ${c.sampleMoments}"
      )
    }
    heavy.and(
      eachLaw { (name, c, law, from) =>
        if !c.sampleMoments then success
        else
          val xs = draws(law.sample, from).map(_.toDouble)
          withinStandardErrors(
            average(xs),
            c.mean,
            math.sqrt(c.variance / n),
            4.0,
            s"the mean of ${label(name, c)}"
          ).and(
            withinStandardErrors(
              spread(xs),
              c.variance,
              varianceStandardError(xs),
              4.0,
              s"the variance of ${label(name, c)}"
            )
          )
      }
    )
  }

  pureTest("every generator fills the cells of its law: chi-squared below the 0.1 % point") {
    eachLaw { (name, c, law, from) =>
      val xs = draws(law.sample, from)
      val (statistic, outside) = chiSquared(xs, c.cells)
      check(
        statistic <= c.chiSquared,
        s"${label(name, c)}: chi-squared $statistic on ${c.cells.length - 1} degrees of " +
          s"freedom, above ${c.chiSquared} (n = $n)"
      ).and(check(outside == 0, s"${label(name, c)}: $outside draws in no cell"))
    }
  }

  pureTest("the cells of every law hold all the probability, a hundredth each or more") {
    eachLaw { (name, c, _, _) =>
      val total = c.cells.map(_.probability).sum
      check(math.abs(total - 1.0) <= 1e-12, s"${label(name, c)}: the cells hold $total")
        .and(
          check(
            c.cells.forall(_.probability >= 0.01),
            s"${label(name, c)}: a cell below a hundredth"
          )
        )
        .and(check(c.cells.length >= 2, s"${label(name, c)}: ${c.cells.length} cells"))
    }
  }

  pureTest("no generator leaves its law's support: every draw has a mass") {
    eachLaw { (name, c, law, from) =>
      val xs = draws(law.sample, from)
      val outside = xs.count { k =>
        val mass = law.logMass(k)
        mass.isNaN || mass == Double.NegativeInfinity
      }
      check(outside == 0, s"${label(name, c)}: $outside draws outside the support")
    }
  }

  // A moment that does not exist is not invented (D-187's convention): a mean or a variance that
  // is infinite is +Inf, and the variance of a law that has no mean is NaN.
  pureTest("a heavy tail has the moments it has: infinite where infinite, NaN where undefined") {
    def moments(
        built: Either[BayesError.InvalidArgument, DiscreteLaw],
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
    moments(BetaNegBinomial.of(2.0, 1.0, 3.0), "BetaNegBinomial(2, 1, 3)")(infinite, undefined)
      .and(
        moments(BetaNegBinomial.of(2.0, 0.5, 3.0), "BetaNegBinomial(2, 0.5, 3)")(
          infinite,
          undefined
        )
      )
      .and(
        moments(BetaNegBinomial.of(2.0, 0.75, 3.0), "BetaNegBinomial(2, 0.75, 3)")(
          infinite,
          undefined
        )
      )
      .and(moments(YuleSimon.of(0.75), "YuleSimon(0.75)")(infinite, undefined))
      .and(moments(BetaNegBinomial.of(2.0, 2.0, 3.0), "BetaNegBinomial(2, 2, 3)")(finite, infinite))
      .and(
        moments(BetaNegBinomial.of(2.0, 1.5, 3.0), "BetaNegBinomial(2, 1.5, 3)")(finite, infinite)
      )
      .and(moments(BetaNegBinomial.of(2.0, 2.5, 3.0), "BetaNegBinomial(2, 2.5, 3)")(finite, finite))
      .and(moments(YuleSimon.of(1.0), "YuleSimon(1)")(infinite, undefined))
      .and(moments(YuleSimon.of(0.5), "YuleSimon(0.5)")(infinite, undefined))
      .and(moments(YuleSimon.of(2.0), "YuleSimon(2)")(finite, infinite))
      .and(moments(YuleSimon.of(1.5), "YuleSimon(1.5)")(finite, infinite))
      .and(moments(YuleSimon.of(2.5), "YuleSimon(2.5)")(finite, finite))
  }

  // A count is an `Int`. A law whose draw is beyond the largest one gives the largest one, and
  // never a negative number, a wrapped one, or a program that does not end.
  pureTest("a draw beyond the largest integer is the largest integer") {
    def all(built: Either[BayesError, Rand[Int]], name: String, index: Long)(
        holds: Array[Int] => Boolean
    ): Expectations =
      built match
        case Left(error) => failure(s"$name: ${error.message}")
        case Right(program) =>
          val xs = Monad[Rand].replicateA(2000, program).runA(seed.fold(9000L + index)).value
          check(holds(xs.toArray), s"$name: draws ${xs.take(8).mkString(", ")}, ...")
    val most = (xs: Array[Int]) => xs.count(_ == Int.MaxValue)
    all(YuleSimon.of(1e-12).map(_.sample[Rand]), "YuleSimon(1e-12)", 1L) { xs =>
      xs.forall(_ >= 1) && most(xs) > 1900
    }.and(
      all(
        BetaNegBinomial.of(1.0, 1e-3, 1.0).map(_.sample[Rand]),
        "BetaNegBinomial(1, 1e-3, 1)",
        2L
      ) { xs =>
        xs.forall(_ >= 0) && most(xs) > 1000
      }
    ).and(
      all(NegBinomial2Log.of(800.0, 1.0).map(_.sample[Rand]), "NegBinomial2Log(800, 1)", 3L) { xs =>
        xs.forall(_ >= 0) && most(xs) > 1900
      }
    ).and(
      all(NegBinomial2Log.of(-800.0, 1.0).map(_.sample[Rand]), "NegBinomial2Log(-800, 1)", 4L)(
        _.forall(_ == 0)
      )
    ).and(
      all(
        DiscreteRange.of(Int.MinValue, Int.MaxValue).map(_.sample[Rand]),
        "DiscreteRange over every integer",
        5L
      )(xs => xs.exists(_ < -1_000_000_000) && xs.exists(_ > 1_000_000_000))
    )
  }

  // The two bounds of a range are `Int`s, and their sum is not always one.
  pureTest("a discrete range next to the largest integer has its mean and its variance") {
    val roundoff = math.ulp(1.0) / 2.0
    (
      DiscreteRange.of(2_000_000_000, Int.MaxValue),
      DiscreteRange.of(Int.MinValue, Int.MaxValue)
    ) match
      case (Right(high), Right(every)) =>
        // 147 483 648 integers from two billion, and 2^32 of them: the mean is the middle of the
        // two ends and the variance (n² - 1) / 12.
        val count = 147_483_648.0
        val wanted = (count * count - 1.0) / 12.0
        val wide = math.pow(2.0, 64) / 12.0
        check(high.mean == 2_073_741_823.5, s"the mean from two billion: ${high.mean}")
          .and(
            check(
              math.abs(high.variance - wanted) <= 4.0 * roundoff * wanted,
              s"the variance from two billion: ${high.variance}, expected $wanted"
            )
          )
          .and(check(every.mean == -0.5, s"the mean over every integer: ${every.mean}"))
          .and(
            check(
              math.abs(every.variance - wide) <= 4.0 * roundoff * wide,
              s"the variance over every integer: ${every.variance}, expected $wide"
            )
          )
      case _ => failure("a range that the constructor refused")
  }

  pureTest("a law with one outcome draws it") {
    def always(built: Either[BayesError, Rand[Int]], name: String, value: Int): Expectations =
      built match
        case Left(error) => failure(s"$name: ${error.message}")
        case Right(program) =>
          val xs = Monad[Rand].replicateA(500, program).runA(seed.fold(9500L)).value
          check(xs.forall(_ == value), s"$name: drew ${xs.distinct.mkString(", ")}")
    always(Bernoulli.of(0.0).map(_.sample[Rand]), "Bernoulli(0)", 0)
      .and(always(Bernoulli.of(1.0).map(_.sample[Rand]), "Bernoulli(1)", 1))
      .and(always(DiscreteRange.of(7, 7).map(_.sample[Rand]), "DiscreteRange(7, 7)", 7))
      .and(always(Hypergeometric.of(0, 5, 5).map(_.sample[Rand]), "Hypergeometric(0, 5, 5)", 0))
      .and(
        always(Hypergeometric.of(10, 10, 0).map(_.sample[Rand]), "Hypergeometric(10, 10, 0)", 10)
      )
      .and(always(Hypergeometric.of(6, 2, 4).map(_.sample[Rand]), "Hypergeometric(6, 2, 4)", 2))
      .and(
        always(Categorical.of(IArray(0.0, 1.0, 0.0)).map(_.sample[Rand]), "Categorical(0, 1, 0)", 2)
      )
      .and(
        always(
          PoissonBinomial.of(IArray(1.0, 0.0, 1.0)).map(_.sample[Rand]),
          "PoissonBinomial(1, 0, 1)",
          2
        )
      )
      .and(
        always(PoissonBinomial.of(IArray.empty[Double]).map(_.sample[Rand]), "PoissonBinomial()", 0)
      )
  }

  pureTest("the smart constructors refuse what the laws cannot represent, and name it") {
    def refused[L](built: Either[BayesError, L], name: String, clue: String) =
      built match
        case Right(_) => failure(s"$clue was accepted")
        case Left(error: BayesError.InvalidArgument) =>
          check(error.name == name, s"$clue: the error names '${error.name}', expected '$name'")
            .and(check(error.where.nonEmpty, s"$clue: the error names no place"))
        case Left(other) => failure(s"$clue: refused with $other")
    val inf = Double.PositiveInfinity
    refused(Bernoulli.of(-0.001), "probability", "Bernoulli of -0.001")
      .and(refused(Bernoulli.of(1.001), "probability", "Bernoulli of 1.001"))
      .and(refused(Bernoulli.of(Double.NaN), "probability", "Bernoulli of NaN"))
      .and(refused(NegBinomial2Log.of(inf, 1.0), "eta", "NegBinomial2Log of an infinite log mean"))
      .and(refused(NegBinomial2Log.of(Double.NaN, 1.0), "eta", "NegBinomial2Log of NaN"))
      .and(refused(NegBinomial2Log.of(0.0, 0.0), "phi", "NegBinomial2Log of dispersion 0"))
      .and(refused(NegBinomial2Log.of(0.0, inf), "phi", "NegBinomial2Log of infinite dispersion"))
      .and(refused(Categorical.of(IArray.empty[Double]), "probabilities", "Categorical of nothing"))
      .and(refused(Categorical.of(IArray(0.5, 0.2)), "probabilities", "Categorical summing to 0.7"))
      .and(refused(Categorical.of(IArray(1.5, -0.5)), "probabilities(0)", "Categorical of 1.5"))
      .and(
        refused(CategoricalLogit.of(IArray.empty[Double]), "beta", "CategoricalLogit of nothing")
      )
      .and(refused(CategoricalLogit.of(IArray(0.0, inf)), "beta(1)", "CategoricalLogit of +Inf"))
      .and(refused(CategoricalLogit.of(IArray(Double.NaN)), "beta(0)", "CategoricalLogit of NaN"))
      .and(refused(DiscreteRange.of(3, 2), "upper", "DiscreteRange from 3 to 2"))
      .and(refused(Hypergeometric.of(-1, 5, 5), "draws", "Hypergeometric of -1 draws"))
      .and(refused(Hypergeometric.of(11, 5, 5), "draws", "Hypergeometric of 11 draws from 10"))
      .and(refused(Hypergeometric.of(3, -1, 5), "successes", "Hypergeometric of -1 successes"))
      .and(refused(Hypergeometric.of(3, 5, -1), "failures", "Hypergeometric of -1 failures"))
      .and(refused(OrderedProbit.of(Double.NaN, IArray(0.0)), "eta", "OrderedProbit at NaN"))
      .and(
        refused(OrderedProbit.of(0.0, IArray.empty[Double]), "cuts", "OrderedProbit without cuts")
      )
      .and(
        refused(OrderedProbit.of(0.0, IArray(1.0, 0.0)), "cuts(1)", "OrderedProbit, cuts falling")
      )
      .and(refused(OrderedProbit.of(0.0, IArray(1.0, 1.0)), "cuts(1)", "OrderedProbit, cuts equal"))
      .and(
        refused(OrderedProbit.of(0.0, IArray(0.0, inf)), "cuts(1)", "OrderedProbit, a cut at +Inf")
      )
      .and(refused(PoissonBinomial.of(IArray(0.5, 1.5)), "theta(1)", "PoissonBinomial of 1.5"))
      .and(refused(PoissonBinomial.of(IArray(Double.NaN)), "theta(0)", "PoissonBinomial of NaN"))
      .and(refused(BetaNegBinomial.of(0.0, 1.0, 1.0), "r", "BetaNegBinomial of r = 0"))
      .and(refused(BetaNegBinomial.of(1.0, -1.0, 1.0), "alpha", "BetaNegBinomial of alpha = -1"))
      .and(refused(BetaNegBinomial.of(1.0, 1.0, inf), "beta", "BetaNegBinomial of infinite beta"))
      .and(refused(YuleSimon.of(0.0), "alpha", "YuleSimon of shape 0"))
      .and(refused(YuleSimon.of(inf), "alpha", "YuleSimon of infinite shape"))
      .and(check(Bernoulli.of(0.0).isRight, "Bernoulli refused a probability of 0"))
      .and(check(Hypergeometric.of(0, 0, 0).isRight, "Hypergeometric refused an empty population"))
      .and(
        check(PoissonBinomial.of(IArray.empty[Double]).isRight, "PoissonBinomial refused no trial")
      )
  }
