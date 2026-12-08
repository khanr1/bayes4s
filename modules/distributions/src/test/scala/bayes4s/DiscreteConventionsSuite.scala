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

import bayes4s.testkit.Approx
import cats.Monad
import weaver.Expectations
import weaver.SimpleIOSuite

/** The ten masses of D-188 outside their domain, at its edges, and against each other.
  *
  * `DiscreteFamiliesSuite` holds every mass to mpmath inside its domain. This suite holds what a
  * reference file cannot: the rules of D-24 — `NaN` for a parameter no law has, `-Inf` for a
  * count no law gives, and the first before the second — the outcomes at the ends of a
  * parameter's range, and the identities that tie one family to another, which no single
  * formula typed wrong can satisfy. The few values Stan Math's own unit tests assert are here
  * too, to the digits they print.
  */
object DiscreteConventionsSuite extends SimpleIOSuite with Approx:

  private val inf = Double.PositiveInfinity
  private val nan = Double.NaN
  private val u = math.ulp(1.0) / 2.0

  private def isNaN(got: Double, clue: String): Expectations =
    check(got.isNaN, s"$clue: $got, expected NaN")

  private def noMass(got: Double, clue: String): Expectations =
    check(got == Double.NegativeInfinity, s"$clue: $got, expected -Inf")

  private def exactly(got: Double, wanted: Double, clue: String): Expectations =
    check(got == wanted, s"$clue: $got, expected exactly $wanted")

  /** Within `units` roundings of `weight`. */
  private def near(got: Double, wanted: Double, weight: Double, units: Double, clue: String) =
    val delta = math.abs(got - wanted)
    check(
      sameIeee(got, wanted) || delta <= units * u * weight,
      s"$clue: $got, expected $wanted, |difference| $delta > $units u of $weight"
    )

  private def gradient(f: [A] => (Real[A], IArray[A]) => A, x: IArray[Double]): IArray[Double] =
    Reverse
      .valueAndGradient(
        new DiffFn:
          def apply[A: Real](a: IArray[A]): A = f[A](Real[A], a)
        ,
        x
      )
      .gradient

  pureTest("a parameter no law has gives NaN") {
    val cases = List(
      "bernoulli, a probability of -0.001" -> LogMass.bernoulli(1, -0.001),
      "bernoulli, a probability of 1.001" -> LogMass.bernoulli(0, 1.001),
      "bernoulli, a probability of NaN" -> LogMass.bernoulli(1, nan),
      "neg_binomial_2_log, eta = +Inf" -> LogMass.negativeBinomial2Log(1, inf, 1.0),
      "neg_binomial_2_log, eta = -Inf" -> LogMass.negativeBinomial2Log(1, -inf, 1.0),
      "neg_binomial_2_log, eta = NaN" -> LogMass.negativeBinomial2Log(1, nan, 1.0),
      "neg_binomial_2_log, phi = 0" -> LogMass.negativeBinomial2Log(1, 0.0, 0.0),
      "neg_binomial_2_log, phi = -1" -> LogMass.negativeBinomial2Log(1, 0.0, -1.0),
      "neg_binomial_2_log, phi = +Inf" -> LogMass.negativeBinomial2Log(1, 0.0, inf),
      "categorical, no category" -> LogMass.categorical(1, IArray.empty[Double]),
      "categorical, a sum of 0.7" -> LogMass.categorical(1, IArray(0.5, 0.2)),
      "categorical, a sum of 1 + 1e-8" -> LogMass.categorical(1, IArray(0.5, 0.50000001)),
      "categorical, a negative probability" -> LogMass.categorical(1, IArray(1.5, -0.5)),
      // The sum is 1 and no entry is above 1: only the sign refuses it.
      "categorical, a probability of -0.1 in a sum of 1" ->
        LogMass.categorical(1, IArray(0.6, -0.1, 0.5)),
      "categorical, a NaN" -> LogMass.categorical(1, IArray(0.5, nan)),
      "categorical_logit, no category" -> LogMass.categoricalLogit(1, IArray.empty[Double]),
      "categorical_logit, +Inf" -> LogMass.categoricalLogit(1, IArray(0.0, inf)),
      "categorical_logit, -Inf" -> LogMass.categoricalLogit(1, IArray(0.0, -inf)),
      "categorical_logit, NaN" -> LogMass.categoricalLogit(2, IArray(nan, 0.0)),
      "discrete_range, bounds exchanged" -> LogMass.discreteRange(2, 3, 1),
      "hypergeometric, -1 draws" -> LogMass.hypergeometric(0, -1, 5, 5),
      "hypergeometric, -1 successes" -> LogMass.hypergeometric(0, 2, -1, 5),
      "hypergeometric, -1 failures" -> LogMass.hypergeometric(0, 2, 5, -1),
      "hypergeometric, more draws than there is" -> LogMass.hypergeometric(3, 11, 5, 5),
      "ordered_probit, eta = NaN" -> LogDensity.orderedProbit(1, nan, IArray(0.0)),
      "ordered_probit, eta = +Inf" -> LogDensity.orderedProbit(1, inf, IArray(0.0)),
      "ordered_probit, no cut point" -> LogDensity.orderedProbit(1, 0.0, IArray.empty[Double]),
      "ordered_probit, cut points falling" -> LogDensity.orderedProbit(2, 0.0, IArray(1.0, 0.0)),
      "ordered_probit, a cut point at +Inf" -> LogDensity.orderedProbit(1, 0.0, IArray(0.0, inf)),
      "ordered_probit, a cut point NaN" -> LogDensity.orderedProbit(1, 0.0, IArray(nan, 1.0)),
      "poisson_binomial, a probability of 1.5" -> LogMass.poissonBinomial(1, IArray(0.5, 1.5)),
      "poisson_binomial, a probability of -0.1" -> LogMass.poissonBinomial(0, IArray(-0.1)),
      "poisson_binomial, a NaN" -> LogMass.poissonBinomial(0, IArray(0.5, nan)),
      "beta_neg_binomial, r = 0" -> LogMass.betaNegativeBinomial(1, 0.0, 1.0, 1.0),
      "beta_neg_binomial, r = +Inf" -> LogMass.betaNegativeBinomial(1, inf, 1.0, 1.0),
      "beta_neg_binomial, alpha = -1" -> LogMass.betaNegativeBinomial(1, 1.0, -1.0, 1.0),
      "beta_neg_binomial, alpha = +Inf" -> LogMass.betaNegativeBinomial(1, 1.0, inf, 1.0),
      "beta_neg_binomial, beta = 0" -> LogMass.betaNegativeBinomial(1, 1.0, 1.0, 0.0),
      "beta_neg_binomial, beta = NaN" -> LogMass.betaNegativeBinomial(1, 1.0, 1.0, nan),
      // At a count of 0 the coefficient in `beta` is 1 and nothing else would say so.
      "beta_neg_binomial(0), beta = 0" -> LogMass.betaNegativeBinomial(0, 1.0, 1.0, 0.0),
      "beta_neg_binomial(0), beta = +Inf" -> LogMass.betaNegativeBinomial(0, 1.0, 1.0, inf),
      "yule_simon, alpha = 0" -> LogMass.yuleSimon(1, 0.0),
      "yule_simon, alpha = -1" -> LogMass.yuleSimon(1, -1.0),
      "yule_simon, alpha = +Inf" -> LogMass.yuleSimon(1, inf),
      "yule_simon, alpha = NaN" -> LogMass.yuleSimon(1, nan)
    )
    forEach(cases)((clue, got) => isNaN(got, clue))
  }

  pureTest("a count no law gives has no mass: -Inf") {
    val cases = List(
      "bernoulli(2)" -> LogMass.bernoulli(2, 0.3),
      "bernoulli(-1)" -> LogMass.bernoulli(-1, 0.3),
      "bernoulli(1) at a probability of 0" -> LogMass.bernoulli(1, 0.0),
      "bernoulli(0) at a probability of 1" -> LogMass.bernoulli(0, 1.0),
      "neg_binomial_2_log(-1)" -> LogMass.negativeBinomial2Log(-1, 0.5, 2.0),
      "categorical(0)" -> LogMass.categorical(0, IArray(0.5, 0.5)),
      "categorical(3) of two" -> LogMass.categorical(3, IArray(0.5, 0.5)),
      "categorical, a category of no probability" -> LogMass.categorical(2, IArray(1.0, 0.0)),
      "categorical_logit(0)" -> LogMass.categoricalLogit(0, IArray(0.5, 0.5)),
      "categorical_logit(3) of two" -> LogMass.categoricalLogit(3, IArray(0.5, 0.5)),
      "discrete_range below" -> LogMass.discreteRange(0, 1, 6),
      "discrete_range above" -> LogMass.discreteRange(7, 1, 6),
      "hypergeometric(-1)" -> LogMass.hypergeometric(-1, 15, 10, 10),
      "hypergeometric, more successes than there are" -> LogMass.hypergeometric(4, 10, 3, 20),
      "hypergeometric, more successes than draws" -> LogMass.hypergeometric(6, 5, 10, 10),
      "hypergeometric, more failures than there are" -> LogMass.hypergeometric(4, 15, 10, 10),
      "ordered_probit(0)" -> LogDensity.orderedProbit(0, 0.0, IArray(-1.0, 1.0)),
      "ordered_probit(4) of three" -> LogDensity.orderedProbit(4, 0.0, IArray(-1.0, 1.0)),
      "ordered_probit, between equal cut points" ->
        LogDensity.orderedProbit(2, 0.0, IArray(0.5, 0.5)),
      "poisson_binomial(-1)" -> LogMass.poissonBinomial(-1, IArray(0.5)),
      "poisson_binomial(2) of one trial" -> LogMass.poissonBinomial(2, IArray(0.5)),
      "poisson_binomial(1) of no trial" -> LogMass.poissonBinomial(1, IArray.empty[Double]),
      "poisson_binomial(0), a trial that cannot fail" -> LogMass
        .poissonBinomial(0, IArray(1.0, 0.5)),
      "poisson_binomial(2), a trial that cannot succeed" ->
        LogMass.poissonBinomial(2, IArray(0.0, 0.5)),
      "beta_neg_binomial(-1)" -> LogMass.betaNegativeBinomial(-1, 1.0, 2.0, 3.0),
      "yule_simon(0)" -> LogMass.yuleSimon(0, 1.5),
      "yule_simon(-1)" -> LogMass.yuleSimon(-1, 1.5)
    )
    forEach(cases)((clue, got) => noMass(got, clue))
  }

  // Both at once: the parameter is judged first, as in every mass of the library, so that a
  // model whose parameter has left its domain is not read as a model whose data are unlikely.
  pureTest("a parameter no law has is NaN even at a count no law gives") {
    isNaN(LogMass.bernoulli(2, 1.5), "bernoulli(2 | 1.5)")
      .and(isNaN(LogMass.negativeBinomial2Log(-1, 0.0, -1.0), "neg_binomial_2_log(-1 | 0, -1)"))
      .and(isNaN(LogMass.categorical(5, IArray(0.5, 0.2)), "categorical(5 | 0.5, 0.2)"))
      .and(isNaN(LogMass.categoricalLogit(5, IArray(0.0, inf)), "categorical_logit(5 | 0, Inf)"))
      .and(isNaN(LogMass.discreteRange(9, 3, 1), "discrete_range(9 | 3, 1)"))
      .and(isNaN(LogMass.hypergeometric(-1, 11, 5, 5), "hypergeometric(-1 | 11, 5, 5)"))
      .and(isNaN(LogDensity.orderedProbit(7, 0.0, IArray(1.0, 0.0)), "ordered_probit(7 | falling)"))
      .and(isNaN(LogMass.poissonBinomial(9, IArray(1.5)), "poisson_binomial(9 | 1.5)"))
      .and(
        isNaN(LogMass.betaNegativeBinomial(-1, 0.0, 1.0, 1.0), "beta_neg_binomial(-1 | 0, 1, 1)")
      )
      .and(isNaN(LogMass.yuleSimon(0, 0.0), "yule_simon(0 | 0)"))
  }

  pureTest("the outcome that is certain has a log mass of exactly 0") {
    exactly(LogMass.bernoulli(1, 1.0), 0.0, "bernoulli(1 | 1)")
      .and(exactly(LogMass.bernoulli(0, 0.0), 0.0, "bernoulli(0 | 0)"))
      .and(exactly(LogMass.categorical(1, IArray(1.0)), 0.0, "categorical(1 | 1)"))
      .and(exactly(LogMass.categorical(2, IArray(0.0, 1.0, 0.0)), 0.0, "categorical(2 | 0, 1, 0)"))
      .and(exactly(LogMass.categoricalLogit(1, IArray(3.5)), 0.0, "categorical_logit(1 | 3.5)"))
      .and(exactly(LogMass.discreteRange(4, 4, 4), 0.0, "discrete_range(4 | 4, 4)"))
      .and(exactly(LogMass.hypergeometric(0, 0, 5, 5), 0.0, "hypergeometric(0 | 0, 5, 5)"))
      .and(exactly(LogMass.hypergeometric(10, 10, 10, 0), 0.0, "hypergeometric(10 | 10, 10, 0)"))
      .and(exactly(LogMass.hypergeometric(0, 4, 0, 9), 0.0, "hypergeometric(0 | 4, 0, 9)"))
      .and(exactly(LogMass.hypergeometric(0, 0, 0, 0), 0.0, "hypergeometric(0 | 0, 0, 0)"))
      .and(exactly(LogMass.poissonBinomial(0, IArray.empty[Double]), 0.0, "poisson_binomial(0 | )"))
      .and(
        exactly(
          LogMass.poissonBinomial(2, IArray(1.0, 0.0, 1.0)),
          0.0,
          "poisson_binomial(2 | 1, 0, 1)"
        )
      )
  }

  // Equal cut points leave their category no mass and its neighbours theirs, as in the ordered
  // logistic: the limit, where Stan refuses them.
  pureTest("equal cut points leave a category empty and the others whole") {
    val cuts = IArray(-0.5, 0.25, 0.25, 1.0)
    val masses = (1 to 5).map(k => LogDensity.orderedProbit(k, 0.3, cuts))
    val total = masses.map(math.exp).sum
    noMass(masses(2), "the category between the equal cut points")
      .and(
        check(masses.zipWithIndex.forall((m, i) => i == 2 || m.isFinite), s"the others: $masses")
      )
      .and(near(total, 1.0, 1.0, 8.0, "the total mass"))
  }

  // ---- one family against another ---------------------------------------------------------------

  pureTest("a Bernoulli is a binomial of one trial") {
    forEach(List(0.25, 0.01, 0.5, 0.999, 1e-300)) { theta =>
      forEach(List(0, 1)) { k =>
        val got = LogMass.bernoulli(k, theta)
        val wanted = LogMass.binomial(k, 1, theta)
        near(got, wanted, math.abs(wanted), 2.0, s"bernoulli($k | $theta)")
      }
    }
  }

  pureTest(
    "the negative binomial of a log mean is the one of the mean, where the mean is a double"
  ) {
    val points = for
      k <- List(0, 1, 7, 40)
      eta <- List(-3.0, 0.0, 1.5, 4.0)
      phi <- List(0.5, 2.0, 30.0)
    yield (k, eta, phi)
    forEach(points) { (k, eta, phi) =>
      val got = LogMass.negativeBinomial2Log(k, eta, phi)
      val wanted = LogMass.negativeBinomial2(k, math.exp(eta), phi)
      // exp(eta) is rounded, and moves the mass by k and by phi times that rounding at the most.
      near(
        got,
        wanted,
        math.abs(wanted) + k + phi + 1.0,
        16.0,
        s"neg_binomial_2_log($k | $eta, $phi)"
      )
    }
  }

  // Two categories with log odds `eta` and 0 are a Bernoulli of log odds `eta`, which the library
  // already holds to mpmath where the probability is all but one (BernoulliLogitSuite).
  pureTest("two categories of log odds eta and 0 are the Bernoulli of log odds eta") {
    forEach(List(-40.0, -3.0, 0.0, 0.7, 25.0, 40.0, 700.0)) { eta =>
      val first = LogMass.categoricalLogit(1, IArray(eta, 0.0))
      val second = LogMass.categoricalLogit(2, IArray(eta, 0.0))
      near(
        first,
        LogMass.bernoulliLogit(1, eta),
        math.abs(LogMass.bernoulliLogit(1, eta)),
        4.0,
        s"category 1 at $eta"
      )
        .and(
          near(
            second,
            LogMass.bernoulliLogit(0, eta),
            math.abs(LogMass.bernoulliLogit(0, eta)),
            4.0,
            s"category 2 at $eta"
          )
        )
    }
  }

  pureTest("a categorical of the logarithms of its probabilities is the categorical") {
    val theta = IArray(0.1, 0.2, 0.05, 0.4, 0.25)
    val beta = theta.map(math.log)
    forEach((1 to 5).toList) { k =>
      val wanted = LogMass.categorical(k, theta)
      near(LogMass.categoricalLogit(k, beta), wanted, math.abs(wanted) + 1.0, 8.0, s"category $k")
    }
  }

  // A shift of every log odds by the same number changes no probability.
  pureTest("the categorical of log odds does not see a common shift") {
    val beta = IArray(0.2, -1.3, 2.4, 0.0)
    forEach(List(-700.0, -1.0, 16.0, 1e6)) { shift =>
      forEach((1 to 4).toList) { k =>
        val wanted = LogMass.categoricalLogit(k, beta)
        val got = LogMass.categoricalLogit(k, beta.map(_ + shift))
        // The shifted log odds are rounded: `shift` moves each by half a spacing of itself.
        near(got, wanted, math.abs(wanted) + math.abs(shift), 4.0, s"category $k shifted by $shift")
      }
    }
  }

  pureTest("a hypergeometric count reads the same from either colour, and from the draws") {
    val points = List((5, 15, 10, 10), (2, 7, 4, 12), (0, 3, 9, 5), (30, 100, 60, 90))
    forEach(points) { (k, draws, a, b) =>
      val own = LogMass.hypergeometric(k, draws, a, b)
      // The failures drawn, of the other colour.
      val other = LogMass.hypergeometric(draws - k, draws, b, a)
      // The marked items among the successes: draws and successes exchange their parts.
      val dual = LogMass.hypergeometric(k, a, draws, a + b - draws)
      near(
        other,
        own,
        6.0 * math.abs(own) + 64.0,
        64.0,
        s"hypergeometric($k | $draws, $a, $b), by failures"
      )
        .and(
          near(
            dual,
            own,
            6.0 * math.abs(own) + 64.0,
            64.0,
            s"hypergeometric($k | $draws, $a, $b), by draws"
          )
        )
    }
  }

  // Three thousand trials are more steps than a mantissa that is never brought back between 1 and
  // 2 can take: the middle of them at a probability of 0.9 has a mass of 1e-667.
  pureTest("trials of one probability are a binomial") {
    val points = for
      n <- List(1, 4, 30, 200, 3000)
      theta <- List(0.02, 0.5, 0.9)
      k <- List(0, n / 2, n)
    yield (k, n, theta)
    forEach(points) { (k, n, theta) =>
      val got = LogMass.poissonBinomial(k, IArray.fill(n)(theta))
      val wanted = LogMass.binomial(k, n, theta)
      near(
        got,
        wanted,
        math.abs(wanted) + 3.0 * n,
        64.0,
        s"poisson_binomial($k | $n trials of $theta)"
      )
    }
  }

  // The law of a sum does not depend on the order of its terms; a recurrence does.
  pureTest("a Poisson binomial does not see the order of its trials") {
    val theta = IArray(0.02, 0.9, 0.5, 0.31, 0.77, 0.08, 0.64, 0.999, 0.45, 0.2)
    forEach((0 to 10).toList) { k =>
      val own = LogMass.poissonBinomial(k, theta)
      val reversed = LogMass.poissonBinomial(k, theta.reverse)
      val sorted = LogMass.poissonBinomial(k, theta.sorted)
      near(reversed, own, math.abs(own) + 30.0, 64.0, s"$k successes, the trials reversed")
        .and(near(sorted, own, math.abs(own) + 30.0, 64.0, s"$k successes, the trials sorted"))
    }
  }

  // `B(k + 1, alpha + 1) / B(1, alpha)` is `alpha B(k + 1, alpha + 1)`: one more than a beta
  // negative binomial count of one success and one prior failure is a Yule-Simon variate.
  pureTest("a beta negative binomial of r = 1 and beta = 1 is a Yule-Simon law, less one") {
    val points = for
      alpha <- List(0.3, 1.0, 2.5, 40.0)
      k <- List(0, 1, 6, 500)
    yield (k, alpha)
    forEach(points) { (k, alpha) =>
      val got = LogMass.betaNegativeBinomial(k, 1.0, alpha, 1.0)
      val wanted = LogMass.yuleSimon(k + 1, alpha)
      near(got, wanted, 4.0 * math.abs(wanted) + 8.0, 64.0, s"beta_neg_binomial($k | 1, $alpha, 1)")
    }
  }

  pureTest("the masses of a finite law sum to one") {
    def total(masses: Seq[Double]): Double = masses.map(math.exp).sum
    val cuts = IArray(-1.7, -0.3, 1.2, 2.6)
    val theta = IArray(0.02, 0.9, 0.5, 0.31, 0.77, 0.08)
    val beta = IArray(3.0, -2.0, 0.5, 7.25)
    near(total((0 to 1).map(LogMass.bernoulli(_, 0.3))), 1.0, 1.0, 4.0, "bernoulli")
      .and(
        near(
          total((1 to 4).map(LogMass.categoricalLogit(_, beta))),
          1.0,
          1.0,
          8.0,
          "categorical_logit"
        )
      )
      .and(
        near(
          total((-3 to 8).map(LogMass.discreteRange(_, -3, 8))),
          1.0,
          1.0,
          16.0,
          "discrete_range"
        )
      )
      .and(
        near(
          total((0 to 15).map(LogMass.hypergeometric(_, 15, 10, 10))),
          1.0,
          1.0,
          256.0,
          "hypergeometric"
        )
      )
      .and(
        near(
          total((1 to 5).map(LogDensity.orderedProbit(_, 1.1, cuts))),
          1.0,
          1.0,
          8.0,
          "ordered_probit"
        )
      )
      .and(
        near(
          total((1 to 5).map(LogDensity.orderedProbit(_, -12.0, cuts))),
          1.0,
          1.0,
          8.0,
          "ordered_probit, far below"
        )
      )
      .and(
        near(
          total((1 to 5).map(LogDensity.orderedProbit(_, 30.0, cuts))),
          1.0,
          1.0,
          8.0,
          "ordered_probit, far above"
        )
      )
      .and(
        near(
          total((0 to 6).map(LogMass.poissonBinomial(_, theta))),
          1.0,
          1.0,
          64.0,
          "poisson_binomial"
        )
      )
  }

  // The mass moves with `eta` as it moves against every cut point together: the three or two
  // partials sum to nothing. Where the cut points are close each is 1e10, and the sum is what the
  // partial in `eta` is held to.
  pureTest("the ordered probit's partials sum to zero: a shift of everything changes nothing") {
    val points = List(
      (1, IArray(0.4, -1.0, 0.0, 1.5)),
      (2, IArray(0.4, -1.0, 0.0, 1.5)),
      (4, IArray(0.4, -1.0, 0.0, 1.5)),
      (2, IArray(3.0, 0.0, 1e-10)),
      (2, IArray(0.0, 1.0, 1.0 + 1e-10)),
      (2, IArray(30.0, 0.0, 1e-4)),
      (2, IArray(-10.0, -1.0, 0.0, 1.0)),
      (2, IArray(0.3, -9.0, 9.0))
    )
    forEach(points) { (k, x) =>
      val g = gradient(
        [A] => (r: Real[A], a: IArray[A]) => LogDensity.orderedProbit(k, a(0), a.drop(1))(using r),
        x
      )
      val sum = g.sum
      val largest = g.map(math.abs).max
      // The partial in `eta` is formed apart from the others, so the sum is not zero by
      // construction: it is zero to the rounding of the largest of them.
      check(
        math.abs(sum) <= 16.0 * u * largest + 1e-300,
        s"ordered_probit($k | ${x.mkString(", ")}): the partials ${g.mkString(", ")} sum to $sum"
      )
    }
  }

  // The mass is linear in each probability, so its partial exists at 0 and at 1, where a
  // logarithm of the probability has none.
  pureTest("a Poisson binomial has its partials at a probability of 0 and of 1") {
    val g = gradient(
      [A] => (r: Real[A], a: IArray[A]) => LogMass.poissonBinomial(1, a)(using r),
      IArray(0.0, 0.5, 1.0, 0.25)
    )
    // The third trial always succeeds, so one success is the three others failing: 0.375. In a
    // trial's probability the mass has the slope Q(0) - Q(1), `Q` the law of the other three.
    // Without the first, Q(0) = 0 and Q(1) = 0.375; without the third, Q(0) = 0.375 and
    // Q(1) = 0.5. In the second and the fourth it is that of a failure, -1 / (1 - theta).
    check(g.forall(_.isFinite), s"the partials ${g.mkString(", ")}")
      .and(near(g(0), -1.0, 1.0, 16.0, "in the trial that cannot succeed"))
      .and(near(g(1), -2.0, 2.0, 16.0, "in the second trial"))
      .and(near(g(2), -1.0 / 3.0, 1.0, 16.0, "in the trial that cannot fail"))
      .and(near(g(3), -4.0 / 3.0, 2.0, 16.0, "in the fourth trial"))
  }

  // A partial of the beta negative binomial is `psi(x + p) + psi(x + q) - psi(x) - psi(x + p + q
  // + rest)`. Where `q` and `rest` are 1e-10 it is 1e-10 of any one of them, and the bound of the
  // suite of the reference, stated of the mass's weight, would let through a partial that had
  // kept six digits. The digammas are paired so that each difference is as small as the answer.
  // mpmath at 80 digits: the four digammas, and `diff` of the mass's definition, agree to 1e-30.
  pureTest("a partial that is 1e-10 of its four digammas keeps its digits") {
    val cases = List(
      ("in r", 5, IArray(2.0, 1e-10, 1e-10), 0, 3.378437109140518e-11),
      ("in alpha", 0, IArray(5.0, 2.0, 1e-10), 1, 4.9138888886985973e-11),
      ("in beta", 5, IArray(1e-10, 1e-10, 2.0), 2, 3.378437109140518e-11),
      ("in r, at a count of 40", 40, IArray(3.5, 1e-12, 2e-9), 0, -4.620242906096996e-11)
    )
    forEach(cases) { (clue, k, x, i, wanted) =>
      val g = gradient(
        [A] =>
          (r: Real[A], a: IArray[A]) => LogMass.betaNegativeBinomial(k, a(0), a(1), a(2))(using r),
        x
      )
      near(
        g(i),
        wanted,
        math.abs(wanted),
        16.0,
        s"beta_neg_binomial($k | ${x.mkString(", ")}) $clue"
      )
    }
  }

  // A category is drawn by a uniform number below 1 and the first cumulative probability above
  // it. Ten tenths add up to a rounding less than 1, and so do probabilities that are a simplex
  // to 1e-10: the draws above the sum would go to the last category, whether or not it has any
  // mass. The sums are divided by their total.
  pureTest("the cumulative probabilities a category is drawn from end at exactly 1") {
    val tenths = Categories.cumulative(IArray.fill(10)(0.1))
    val short = Categories.cumulative(IArray(0.5, 0.5 - 1e-10, 0.0))
    check(tenths(9) == 1.0, s"ten tenths: ${tenths.mkString(", ")}")
      .and(check((1 until 10).forall(i => tenths(i - 1) < tenths(i)), "ten tenths, rising"))
      .and(
        check(
          short(1) == 1.0 && short(2) == 1.0,
          s"a last category of no mass: ${short.mkString(", ")}"
        )
      )
  }

  // ---- what Stan Math's unit tests assert -------------------------------------------------------

  // test/unit/math/prim/prob/categorical_test.cpp, poisson_binomial_test.cpp and
  // ordered_probit_test.cpp, each to the digits it prints.
  pureTest("the values of Stan Math's unit tests, to the digits they print") {
    val theta = IArray(0.3, 0.5, 0.2)
    val p = IArray(0.5, 0.2, 0.7)
    def printed(got: Double, wanted: Double, digit: Double, clue: String) =
      check(math.abs(got - wanted) <= digit, s"$clue: $got, Stan Math asserts $wanted")
    printed(LogMass.categorical(1, theta), -1.203973, 5e-7, "categorical(1 | 0.3, 0.5, 0.2)")
      .and(
        printed(LogMass.categorical(2, theta), -0.6931472, 5e-8, "categorical(2 | 0.3, 0.5, 0.2)")
      )
      .and(
        printed(
          LogMass.poissonBinomial(0, p),
          -2.12026,
          1e-5,
          "poisson_binomial(0 | 0.5, 0.2, 0.7)"
        )
      )
      .and(
        printed(
          LogMass.poissonBinomial(1, p),
          -0.84397,
          1e-5,
          "poisson_binomial(1 | 0.5, 0.2, 0.7)"
        )
      )
      .and(
        printed(
          LogMass.poissonBinomial(2, p),
          -0.967584,
          1e-6,
          "poisson_binomial(2 | 0.5, 0.2, 0.7)"
        )
      )
      .and(
        printed(
          LogMass.poissonBinomial(3, p),
          -2.65926,
          1e-5,
          "poisson_binomial(3 | 0.5, 0.2, 0.7)"
        )
      )
  }

  // ordered_probit_test.cpp asserts each category against `log` of a difference of two `Phi`,
  // in single precision, and that the tails are neither 0 nor -Inf. Both are held here in
  // double precision; the tails to mpmath by DiscreteFamiliesSuite.
  pureTest("the ordered probit of Stan Math's unit test: every category, and both tails") {
    val cuts = IArray(-1.7, -0.3, 1.2, 2.6)
    val lambda = 1.1
    val masses = IArray(
      1.0 - Special.phi(lambda - cuts(0)),
      Special.phi(lambda - cuts(0)) - Special.phi(lambda - cuts(1)),
      Special.phi(lambda - cuts(1)) - Special.phi(lambda - cuts(2)),
      Special.phi(lambda - cuts(2)) - Special.phi(lambda - cuts(3)),
      Special.phi(lambda - cuts(3))
    )
    val tails = IArray(-0.3, 0.1, 1.2)
    forEach((1 to 5).toList) { k =>
      val got = LogDensity.orderedProbit(k, lambda, cuts)
      // A difference of two probabilities near a half loses a digit or two; 1e-13 holds them.
      check(math.abs(got - math.log(masses(k - 1))) <= 1e-13, s"category $k: $got")
    }.and(
      forEach(List((1, 10.0), (2, 10.0), (4, 10.0), (1, -38.0), (2, -38.0), (4, -38.0))) {
        (k, at) =>
          val got = LogDensity.orderedProbit(k, at, tails)
          check(got.isFinite && got < 0.0, s"ordered_probit($k | $at): $got")
      }
    )
  }

  // ---- the categorical law counts from 1 --------------------------------------------------------

  pureTest("the categorical law's categories run from 1 to K, as Stan's do") {
    Categorical.of(IArray(0.1, 0.2, 0.05, 0.4, 0.25)) match
      case Left(error) => failure(error.message)
      case Right(law) =>
        val xs = Monad[Rand].replicateA(20_000, law.sample[Rand]).runA(Seed(77L)).value
        exactly(law.logMass(1), math.log(0.1), "the first category")
          .and(exactly(law.logMass(5), math.log(0.25), "the last category"))
          .and(noMass(law.logMass(0), "category 0"))
          .and(noMass(law.logMass(6), "category 6"))
          .and(check(xs.min == 1 && xs.max == 5, s"draws from ${xs.min} to ${xs.max}"))
  }
