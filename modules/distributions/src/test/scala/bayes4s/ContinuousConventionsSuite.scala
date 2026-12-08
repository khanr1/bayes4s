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
import org.scalacheck.Gen
import weaver.Expectations
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

/** The eighteen continuous densities of D-187 where no reference file goes: off their supports, at
  * the edges, at their kinks, and at arguments nobody would choose.
  *
  * The contract is the library's (D-33), restated here by hand so that the test does not ask the
  * code what its rule is:
  *
  *   - an invalid parameter gives `NaN`, wherever the variate is;
  *   - a variate that is not a number gives `NaN`;
  *   - a variate outside the support gives `-Inf`, and so does an infinite one: no law here puts
  *     mass at infinity. Stan throws for some of these and returns `-Inf` for others;
  *   - at an edge of the support that belongs to it, the density is its limit there, which may be
  *     `+Inf`.
  *
  * A parameter is valid when it is finite and satisfies its own constraint, uniformly: a scale, a
  * shape, a rate or a number of degrees of freedom is strictly positive.
  */
object ContinuousConventionsSuite extends SimpleIOSuite with Checkers with Approx:

  private val u = math.ulp(1.0) / 2.0
  private val Inf = Double.PositiveInfinity
  private val NaN = Double.NaN

  /** One density at `Double`, with its parameters valid for every variate. */
  final private case class Family(
      name: String,
      at: Double => Double,
      lower: Double,
      upper: Double
  )

  private val families: List[Family] = List(
    Family("uniform", LogDensity.uniform(_, -1.0, 4.0), -1.0, 4.0),
    Family("doubleExponential", LogDensity.doubleExponential(_, 0.5, 2.0), -Inf, Inf),
    Family("skewDoubleExponential", LogDensity.skewDoubleExponential(_, 0.5, 2.0, 0.3), -Inf, Inf),
    Family("gumbel", LogDensity.gumbel(_, 1.0, 2.0), -Inf, Inf),
    Family("expModNormal", LogDensity.expModNormal(_, 0.0, 1.0, 2.0), -Inf, Inf),
    Family("skewNormal", LogDensity.skewNormal(_, 0.5, 2.0, -3.0), -Inf, Inf),
    Family("skewNormal, symmetric", LogDensity.skewNormal(_, 0.5, 2.0, 0.0), -Inf, Inf),
    Family("invGamma", LogDensity.invGamma(_, 2.0, 3.0), 0.0, Inf),
    Family("chiSquare", LogDensity.chiSquare(_, 3.0), 0.0, Inf),
    Family("invChiSquare", LogDensity.invChiSquare(_, 3.0), 0.0, Inf),
    Family("scaledInvChiSquare", LogDensity.scaledInvChiSquare(_, 3.0, 0.7), 0.0, Inf),
    Family("weibull", LogDensity.weibull(_, 2.0, 1.5), 0.0, Inf),
    Family("frechet", LogDensity.frechet(_, 2.0, 1.5), 0.0, Inf),
    Family("rayleigh", LogDensity.rayleigh(_, 2.0), 0.0, Inf),
    Family("logLogistic", LogDensity.logLogistic(_, 2.0, 3.0), 0.0, Inf),
    Family("pareto", LogDensity.pareto(_, 1.5, 2.0), 1.5, Inf),
    Family("paretoType2", LogDensity.paretoType2(_, -0.5, 2.0, 3.0), -0.5, Inf),
    Family("betaProportion", LogDensity.betaProportion(_, 0.3, 10.0), 0.0, 1.0),
    Family("vonMises", LogDensity.vonMises(_, 1.0, 2.0), -Inf, Inf)
  )

  pureTest("a variate outside the support has no density: -Inf") {
    forEach(families) { f =>
      val below =
        if f.lower.isInfinite then success
        else
          forEach(List(f.lower - 0.25, f.lower - 1e10, -Double.MaxValue)) { y =>
            check(f.at(y) == -Inf, s"${f.name} at $y, below ${f.lower}: ${f.at(y)}")
          }
      val above =
        if f.upper.isInfinite then success
        else
          forEach(List(f.upper + 0.25, f.upper + 1e10, Double.MaxValue)) { y =>
            check(f.at(y) == -Inf, s"${f.name} at $y, above ${f.upper}: ${f.at(y)}")
          }
      below.and(above)
    }
  }

  pureTest("an infinite variate has no density either, and a NaN is a NaN") {
    forEach(families) { f =>
      check(f.at(Inf) == -Inf, s"${f.name} at +Inf: ${f.at(Inf)}")
        .and(check(f.at(-Inf) == -Inf, s"${f.name} at -Inf: ${f.at(-Inf)}"))
        .and(check(f.at(NaN).isNaN, s"${f.name} at NaN: ${f.at(NaN)}"))
    }
  }

  pureTest("inside the support the density is a number") {
    forEach(families) { f =>
      val inside =
        if f.lower.isInfinite then List(-30.0, -1.0, 0.0, 0.7, 30.0)
        else if f.upper.isInfinite then List(f.lower + 1e-6, f.lower + 0.7, f.lower + 30.0)
        else List(0.01, 0.5, 0.99).map(t => f.lower + t * (f.upper - f.lower))
      forEach(inside)(y => check(f.at(y).isFinite, s"${f.name} at $y: ${f.at(y)}"))
    }
  }

  private def exactly(got: Double, wanted: Double, clue: String): Expectations =
    check(sameIeee(got, wanted), s"$clue: obtained $got, expected $wanted")

  /** Within `units` of roundoff of the larger of the two and of 1. A number that is not finite
    * is near nothing but itself: against an infinity the tolerance would be one too.
    */
  private def near(got: Double, wanted: Double, units: Double, clue: String): Expectations =
    val tolerance = units * u * math.max(1.0, math.max(math.abs(got), math.abs(wanted)))
    check(
      sameIeee(got, wanted) ||
        (got.isFinite && wanted.isFinite && math.abs(got - wanted) <= tolerance),
      s"$clue: obtained $got, expected $wanted, beyond $units units of roundoff"
    )

  pureTest("at an edge of its support a density is its limit there") {
    // An interval is closed: the density at either bound is the density inside, as in Stan.
    exactly(LogDensity.uniform(-1.0, -1.0, 4.0), -math.log(5.0), "uniform at its lower bound")
      .and(
        exactly(LogDensity.uniform(4.0, -1.0, 4.0), -math.log(5.0), "uniform at its upper bound")
      )
      // A Pareto starts at its scale, where its density is alpha / yMin.
      .and(near(LogDensity.pareto(1.5, 1.5, 2.0), math.log(2.0 / 1.5), 4.0, "pareto at its scale"))
      .and(
        near(
          LogDensity.paretoType2(-0.5, -0.5, 2.0, 3.0),
          math.log(3.0 / 2.0),
          4.0,
          "paretoType2 at its location"
        )
      )
      // The density vanishes at zero, whatever the shape.
      .and(exactly(LogDensity.invGamma(0.0, 0.5, 3.0), -Inf, "invGamma at 0"))
      .and(exactly(LogDensity.invChiSquare(0.0, 0.5), -Inf, "invChiSquare at 0"))
      .and(exactly(LogDensity.scaledInvChiSquare(0.0, 0.5, 2.0), -Inf, "scaledInvChiSquare at 0"))
      .and(exactly(LogDensity.frechet(0.0, 0.5, 2.0), -Inf, "frechet at 0"))
      .and(exactly(LogDensity.rayleigh(0.0, 2.0), -Inf, "rayleigh at 0"))
      // The density at zero depends on the shape: infinite below the shape of an exponential,
      // finite at it, zero above — the gamma's rule (LogDensity.gamma), for the same reason.
      .and(exactly(LogDensity.chiSquare(0.0, 1.5), Inf, "chiSquare at 0, below 2 degrees"))
      .and(exactly(LogDensity.chiSquare(0.0, 2.0), -math.log(2.0), "chiSquare at 0, 2 degrees"))
      .and(exactly(LogDensity.chiSquare(0.0, 2.5), -Inf, "chiSquare at 0, above 2 degrees"))
      .and(exactly(LogDensity.weibull(0.0, 0.5, 3.0), Inf, "weibull at 0, shape below 1"))
      .and(exactly(LogDensity.weibull(0.0, 1.0, 3.0), -math.log(3.0), "weibull at 0, shape 1"))
      .and(exactly(LogDensity.weibull(0.0, 1.5, 3.0), -Inf, "weibull at 0, shape above 1"))
      .and(exactly(LogDensity.logLogistic(0.0, 3.0, 0.5), Inf, "logLogistic at 0, shape below 1"))
      .and(
        exactly(LogDensity.logLogistic(0.0, 3.0, 1.0), -math.log(3.0), "logLogistic at 0, shape 1")
      )
      .and(exactly(LogDensity.logLogistic(0.0, 3.0, 1.5), -Inf, "logLogistic at 0, shape above 1"))
      // A proportion's ends are the beta's: mu kappa is the first shape, (1 - mu) kappa the second.
      .and(
        exactly(LogDensity.betaProportion(0.0, 0.25, 2.0), Inf, "betaProportion at 0, shape 0.5")
      )
      .and(
        exactly(LogDensity.betaProportion(1.0, 0.25, 2.0), -Inf, "betaProportion at 1, shape 1.5")
      )
      .and(
        near(
          LogDensity.betaProportion(0.0, 0.25, 4.0),
          -Special.lbeta(1.0, 3.0),
          4.0,
          "betaProportion at 0, shape 1"
        )
      )
      .and(
        exactly(LogDensity.betaProportion(1.0, 0.75, 2.0), Inf, "betaProportion at 1, shape 0.5")
      )
      .and(
        exactly(LogDensity.betaProportion(0.0, 0.75, 2.0), -Inf, "betaProportion at 0, shape 1.5")
      )
  }

  // A quotient of two doubles can be beyond the doubles where both are far inside them. The
  // density there is beyond them too, and it is -Inf: not the NaN that `Inf - Inf`, or `0 Inf`,
  // would make of it.
  pureTest("where a standardised variate is beyond the doubles the density is -Inf, not NaN") {
    // z = -1e600: the double exponential of the Gumbel is exp(1e600).
    exactly(LogDensity.gumbel(-1e300, 0.0, 1e-300), -Inf, "gumbel, z = -Inf")
      // z = 1e600, and -z - exp(-z) is -Inf of itself.
      .and(exactly(LogDensity.gumbel(1e300, 0.0, 1e-300), -Inf, "gumbel, z = +Inf"))
      // z = +-1e600 with no skewness: `alpha z` is 0 times an infinity.
      .and(exactly(LogDensity.skewNormal(1e300, 0.0, 1e-300, 0.0), -Inf, "skewNormal, alpha 0"))
      .and(exactly(LogDensity.skewNormal(-1e300, 0.0, 1e-300, 0.0), -Inf, "skewNormal, below"))
      .and(exactly(LogDensity.skewNormal(1e300, 0.0, 1e-300, 2.0), -Inf, "skewNormal, alpha 2"))
      .and(exactly(LogDensity.skewNormal(1e300, 0.0, 1e-300, -2.0), -Inf, "skewNormal, alpha -2"))
      // lambda sigma = 1e200 and z = 2e200: `lambda (mu - x)` is -2e400 and
      // `lambda² sigma² / 2` is 5e399. Their sum is -1.5e400.
      .and(
        exactly(
          LogDensity.expModNormal(2e300, 0.0, 1e100, 1e100),
          -Inf,
          "expModNormal, the exponential's side, lambda sigma = 1e200"
        )
      )
      .and(
        exactly(
          LogDensity.expModNormal(-2e300, 0.0, 1e100, 1e100),
          -Inf,
          "expModNormal, the Gaussian's side, lambda sigma = 1e200"
        )
      )
  }

  private val expModNormal: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = LogDensity.expModNormal(x(0), x(1), x(2), x(3))

  // A thousand scales above its location the Gaussian part is gone: erfc of the definition is
  // 2 to the last bit and its slope 0, and what is left is the exponential's tail,
  // `log lambda - lambda (x - mu) + lambda² sigma² / 2`, whose partials are written below. The
  // one in sigma is `lambda² sigma`, 2.5e-4 here; formed as the difference of two numbers of
  // `lambda z`, 500, it would keep ten digits.
  pureTest("far above its location an exponentially modified normal is the exponential's tail") {
    val (x, mu, sigma, lambda) = (2.0, 1.0, 0.001, 0.5)
    val at = IArray(x, mu, sigma, lambda)
    val g = gradientOf(expModNormal, at)
    val value = math.log(lambda) - lambda * (x - mu) + lambda * lambda * sigma * sigma / 2.0
    near(Reverse.value(expModNormal, at), value, 4.0, "the value")
      .and(near(g(0) / -lambda, 1.0, 4.0, "d/dx over -lambda"))
      .and(near(g(1) / lambda, 1.0, 4.0, "d/dmu over lambda"))
      .and(near(g(2) / (lambda * lambda * sigma), 1.0, 8.0, "d/dsigma over lambda² sigma"))
      .and(
        near(
          g(3),
          1.0 / lambda - (x - mu) + lambda * sigma * sigma,
          4.0,
          "d/dlambda"
        )
      )
  }

  /** Every density with every one of its parameters invalid in turn: `(name, density of a variate
    * and a parameter vector, a valid parameter vector, and for each position the values that are
    * not valid there)`.
    */
  private type Density = (Double, IArray[Double]) => Double
  private val scaleLike = List(0.0, -1.0, Inf, -Inf, NaN)
  private val locationLike = List(Inf, -Inf, NaN)
  private val parameters: List[(String, Density, IArray[Double], List[List[Double]])] = List(
    (
      "uniform",
      (y, p) => LogDensity.uniform(y, p(0), p(1)),
      IArray(-1.0, 4.0),
      // A lower bound at the upper one, or above it, leaves no interval.
      List(4.0 :: 5.0 :: locationLike, -1.0 :: -2.0 :: locationLike)
    ),
    (
      "doubleExponential",
      (y, p) => LogDensity.doubleExponential(y, p(0), p(1)),
      IArray(0.5, 2.0),
      List(locationLike, scaleLike)
    ),
    (
      "skewDoubleExponential",
      (y, p) => LogDensity.skewDoubleExponential(y, p(0), p(1), p(2)),
      IArray(0.5, 2.0, 0.3),
      // A skewness of 0 or 1 puts every draw on one side at an infinite distance: no law.
      List(locationLike, scaleLike, List(0.0, 1.0, -0.001, 1.001, Inf, -Inf, NaN))
    ),
    (
      "gumbel",
      (y, p) => LogDensity.gumbel(y, p(0), p(1)),
      IArray(1.0, 2.0),
      List(locationLike, scaleLike)
    ),
    (
      "expModNormal",
      (y, p) => LogDensity.expModNormal(y, p(0), p(1), p(2)),
      IArray(0.0, 1.0, 2.0),
      List(locationLike, scaleLike, scaleLike)
    ),
    (
      "skewNormal",
      (y, p) => LogDensity.skewNormal(y, p(0), p(1), p(2)),
      IArray(0.5, 2.0, -3.0),
      List(locationLike, scaleLike, locationLike)
    ),
    (
      "invGamma",
      (y, p) => LogDensity.invGamma(y, p(0), p(1)),
      IArray(2.0, 3.0),
      List(scaleLike, scaleLike)
    ),
    ("chiSquare", (y, p) => LogDensity.chiSquare(y, p(0)), IArray(3.0), List(scaleLike)),
    ("invChiSquare", (y, p) => LogDensity.invChiSquare(y, p(0)), IArray(3.0), List(scaleLike)),
    (
      "scaledInvChiSquare",
      (y, p) => LogDensity.scaledInvChiSquare(y, p(0), p(1)),
      IArray(3.0, 0.7),
      List(scaleLike, scaleLike)
    ),
    (
      "weibull",
      (y, p) => LogDensity.weibull(y, p(0), p(1)),
      IArray(2.0, 1.5),
      List(scaleLike, scaleLike)
    ),
    (
      "frechet",
      (y, p) => LogDensity.frechet(y, p(0), p(1)),
      IArray(2.0, 1.5),
      List(scaleLike, scaleLike)
    ),
    ("rayleigh", (y, p) => LogDensity.rayleigh(y, p(0)), IArray(2.0), List(scaleLike)),
    (
      "logLogistic",
      (y, p) => LogDensity.logLogistic(y, p(0), p(1)),
      IArray(2.0, 3.0),
      List(scaleLike, scaleLike)
    ),
    (
      "pareto",
      (y, p) => LogDensity.pareto(y, p(0), p(1)),
      IArray(1.5, 2.0),
      List(scaleLike, scaleLike)
    ),
    (
      "paretoType2",
      (y, p) => LogDensity.paretoType2(y, p(0), p(1), p(2)),
      IArray(-0.5, 2.0, 3.0),
      List(locationLike, scaleLike, scaleLike)
    ),
    (
      "betaProportion",
      (y, p) => LogDensity.betaProportion(y, p(0), p(1)),
      IArray(0.3, 10.0),
      // A mean of 0 or 1 is a law with no spread, and the beta it names has a shape of 0.
      List(List(0.0, 1.0, -0.5, 1.5, Inf, -Inf, NaN), scaleLike)
    ),
    (
      "vonMises",
      (y, p) => LogDensity.vonMises(y, p(0), p(1)),
      IArray(1.0, 2.0),
      // A concentration of 0 is valid: the uniform law on the circle.
      List(locationLike, List(-1.0, -1e-300, Inf, -Inf, NaN))
    )
  )

  pureTest("an invalid parameter gives NaN, wherever the variate is") {
    val variates = List(0.4, 2.0, -7.0, 1e300, Inf, -Inf, NaN)
    forEach(parameters) { (name, density, valid, invalid) =>
      val holds = check(
        invalid.length == valid.length,
        s"$name: ${invalid.length} lists of invalid values for ${valid.length} parameters"
      )
      holds.and(forEach(invalid.zipWithIndex) { (values, i) =>
        forEach(values) { bad =>
          val p = IArray.tabulate(valid.length)(j => if j == i then bad else valid(j))
          forEach(variates) { y =>
            val got = density(y, p)
            check(got.isNaN, s"$name($y | ${p.mkString(", ")}) = $got, expected NaN")
          }
        }
      })
    }
  }

  // --- kinks: Stan's conventions ----------------------------------------------------------------

  private def gradientOf(f: DiffFn, x: IArray[Double]): IArray[Double] =
    Reverse.valueAndGradient(f, x).gradient

  private val doubleExponential: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = LogDensity.doubleExponential(x(0), x(1), x(2))

  private val skewDoubleExponential: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = LogDensity.skewDoubleExponential(x(0), x(1), x(2), x(3))

  private val vonMises: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = LogDensity.vonMises(x(0), x(1), x(2))

  // At its location a double exponential has a corner, and no derivative in the variate or the
  // location. Stan gives both the derivative 0 there (its `sign` of 0), and so does the tape; the
  // derivative in the scale, and in the skewness, exists and is the limit from either side.
  pureTest("at the corner of a double exponential the derivative is Stan's: 0 in y and mu") {
    val g = gradientOf(doubleExponential, IArray(1.5, 1.5, 2.0))
    val s = gradientOf(skewDoubleExponential, IArray(1.5, 1.5, 2.0, 0.3))
    exactly(Reverse.value(doubleExponential, IArray(1.5, 1.5, 2.0)), -math.log(4.0), "the value")
      .and(exactly(g(0), 0.0, "d/dy at the corner"))
      .and(exactly(g(1), 0.0, "d/dmu at the corner"))
      .and(exactly(g(2), -0.5, "d/dsigma at the corner"))
      .and(
        near(
          Reverse.value(skewDoubleExponential, IArray(1.5, 1.5, 2.0, 0.3)),
          math.log(2.0 * 0.3 * 0.7 / 2.0),
          4.0,
          "the skewed value at the corner"
        )
      )
      .and(exactly(s(0), 0.0, "d/dy at the skewed corner"))
      .and(exactly(s(1), 0.0, "d/dmu at the skewed corner"))
      .and(exactly(s(2), -0.5, "d/dsigma at the skewed corner"))
      .and(near(s(3), 1.0 / 0.3 - 1.0 / 0.7, 4.0, "d/dtau at the skewed corner"))
  }

  pureTest(
    "either side of the corner the skewed slopes are 2 (1 - tau) / sigma and -2 tau / sigma"
  ) {
    val left = gradientOf(skewDoubleExponential, IArray(1.0, 1.5, 2.0, 0.3))
    val right = gradientOf(skewDoubleExponential, IArray(2.5, 1.5, 2.0, 0.3))
    near(left(0), 0.7, 4.0, "d/dy below the location")
      .and(near(left(1), -0.7, 4.0, "d/dmu below the location"))
      .and(near(right(0), -0.3, 4.0, "d/dy above the location"))
      .and(near(right(1), 0.3, 4.0, "d/dmu above the location"))
  }

  // --- the circle -------------------------------------------------------------------------------

  pureTest("a von Mises density has the period 2 pi, and at no concentration it is uniform") {
    val turns = List(-3, -1, 1, 2, 5)
    val periodic = forEach(List((0.3, 1.0, 2.0), (-2.0, 0.5, 30.0), (1.0, -4.0, 0.2))) {
      (y, mu, kappa) =>
        val here = LogDensity.vonMises(y, mu, kappa)
        forEach(turns) { k =>
          // cos is the cosine of an argument rounded once: 2 pi k as a double is 2.4e-16 k off.
          val there = LogDensity.vonMises(y + 2.0 * math.Pi * k, mu, kappa)
          val tolerance = 16.0 * u * (math.abs(here) + kappa * (math.abs(y) + 7.0 * math.abs(k)))
          check(
            math.abs(there - here) <= tolerance,
            s"vonMises($y + 2 pi $k | $mu, $kappa) = $there, and $here without the turns"
          )
        }
    }
    val uniform = forEach(List((0.3, 1.0), (-200.0, 7.5), (3.1, -3.1))) { (y, mu) =>
      exactly(LogDensity.vonMises(y, mu, 0.0), -math.log(2.0 * math.Pi), s"vonMises($y | $mu, 0)")
    }
    // At no concentration the slope in it is the cosine: I_1 / I_0 is 0 there.
    val slope = gradientOf(vonMises, IArray(0.3, 1.0, 0.0))
    periodic
      .and(uniform)
      .and(exactly(slope(0), 0.0, "d/dy at kappa = 0"))
      .and(exactly(slope(1), 0.0, "d/dmu at kappa = 0"))
      .and(near(slope(2), math.cos(0.7), 4.0, "d/dkappa at kappa = 0"))
  }

  // --- two ways of writing one law --------------------------------------------------------------

  // Each identity holds between a density of this phase and one that Stan Math's cases and mpmath
  // already hold (LogDensity.gamma, beta, normal, exponential), or between two of this phase that
  // the fixture holds separately. They are stated in units of roundoff of the larger value.
  pureTest("a family that is another under a change of parameters has the other's density") {
    val ys = List(0.05, 0.4, 1.0, 2.5, 9.0)
    val identities = forEach(ys) { y =>
      near(
        LogDensity.chiSquare(y, 3.5),
        LogDensity.gamma(y, 1.75, 0.5),
        16.0,
        s"chiSquare($y | 3.5) is gamma(1.75, 1/2)"
      ).and(
        near(
          LogDensity.invChiSquare(y, 3.5),
          LogDensity.invGamma(y, 1.75, 0.5),
          16.0,
          s"invChiSquare($y | 3.5) is invGamma(1.75, 1/2)"
        )
      ).and(
        near(
          LogDensity.scaledInvChiSquare(y, 3.5, 0.8),
          LogDensity.invGamma(y, 1.75, 1.75 * 0.64),
          16.0,
          s"scaledInvChiSquare($y | 3.5, 0.8) is invGamma(1.75, 1.12)"
        )
      ).and(
        near(
          LogDensity.weibull(y, 1.0, 2.5),
          LogDensity.exponential(y, 0.4),
          16.0,
          s"weibull($y | 1, 2.5) is exponential(1/2.5)"
        )
      ).and(
        near(
          LogDensity.skewNormal(y, 0.3, 1.2, 0.0),
          LogDensity.normal(y, 0.3, 1.2),
          16.0,
          s"skewNormal($y | 0.3, 1.2, 0) is normal(0.3, 1.2)"
        )
      ).and(
        near(
          LogDensity.skewDoubleExponential(y, 0.3, 1.2, 0.5),
          LogDensity.doubleExponential(y, 0.3, 1.2),
          16.0,
          s"skewDoubleExponential($y | 0.3, 1.2, 1/2) is doubleExponential(0.3, 1.2)"
        )
      ).and(
        near(
          LogDensity.rayleigh(y, 1.5),
          LogDensity.weibull(y, 2.0, 1.5 * math.sqrt(2.0)),
          16.0,
          s"rayleigh($y | 1.5) is weibull(2, 1.5 sqrt 2)"
        )
      ).and(
        // The reciprocal of a Weibull variate is a Frechet one: the density, with its Jacobian.
        near(
          LogDensity.frechet(y, 2.5, 1.5),
          LogDensity.weibull(1.0 / y, 2.5, 1.0 / 1.5) - 2.0 * math.log(y),
          16.0,
          s"frechet($y | 2.5, 1.5) is weibull's of 1/y"
        )
      )
    }
    val proportions = forEach(List(0.05, 0.3, 0.5, 0.92)) { y =>
      near(
        LogDensity.betaProportion(y, 0.25, 6.0),
        LogDensity.beta(y, 1.5, 4.5),
        16.0,
        s"betaProportion($y | 0.25, 6) is beta(1.5, 4.5)"
      )
    }
    val shifted = forEach(List(2.0, 3.5, 40.0)) { y =>
      // A Pareto of scale lambda is a Pareto of the second kind that starts at lambda.
      near(
        LogDensity.pareto(y, 2.0, 3.0),
        LogDensity.paretoType2(y, 2.0, 2.0, 3.0),
        16.0,
        s"pareto($y | 2, 3) is paretoType2(2, 2, 3)"
      )
    }
    identities.and(proportions).and(shifted)
  }

  // --- totality ---------------------------------------------------------------------------------

  private val awkward: Gen[Double] = Gen.oneOf(
    Double.NaN,
    Double.PositiveInfinity,
    Double.NegativeInfinity,
    0.0,
    -0.0,
    Double.MinPositiveValue,
    -Double.MinPositiveValue,
    Double.MaxValue,
    Double.MinValue,
    1.0,
    -1.0,
    1e-320,
    800.0,
    -800.0,
    0.5
  )

  private val anyDouble: Gen[Double] =
    Gen.frequency(3 -> awkward, 3 -> Gen.choose(-10.0, 10.0), 1 -> Gen.choose(-1e300, 1e300))

  private def isFinite(x: Double): Boolean = !x.isNaN && !x.isInfinite
  private def isScale(x: Double): Boolean = isFinite(x) && x > 0.0

  /** Returned something, rather than threw: true of every double, `NaN` included. */
  private def returned(got: Double, clue: String): Expectations =
    check(got == got || got.isNaN, clue)

  /** `NaN` exactly where a parameter is invalid or the variate is not a number, and `-Inf`
    * wherever the variate is outside `[lower, upper]` or infinite.
    */
  private def total(
      name: String,
      got: Double,
      valid: Boolean,
      y: Double,
      lower: Double,
      upper: Double
  ): Expectations =
    val outside = y < lower || y > upper || y.isInfinite
    returned(got, s"$name threw")
      .and(check(valid || got.isNaN, s"$name = $got with an invalid parameter, expected NaN"))
      .and(check(!valid || !y.isNaN || got.isNaN, s"$name = $got at a NaN variate"))
      .and(check(!valid || !outside || got == -Inf, s"$name = $got outside its support"))

  test("the densities of two parameters and fewer are total, and NaN or -Inf exactly by the rule") {
    forall(Gen.zip(anyDouble, anyDouble, anyDouble)) { (y, a, b) =>
      val at = s"($y | $a, $b)"
      total(
        s"uniform$at",
        LogDensity.uniform(y, a, b),
        isFinite(a) && isFinite(b) && a < b,
        y,
        a,
        b
      )
        .and(
          total(
            s"doubleExponential$at",
            LogDensity.doubleExponential(y, a, b),
            isFinite(a) && isScale(b),
            y,
            -Inf,
            Inf
          )
        )
        .and(
          total(s"gumbel$at", LogDensity.gumbel(y, a, b), isFinite(a) && isScale(b), y, -Inf, Inf)
        )
        .and(
          total(s"invGamma$at", LogDensity.invGamma(y, a, b), isScale(a) && isScale(b), y, 0.0, Inf)
        )
        .and(total(s"chiSquare($y | $a)", LogDensity.chiSquare(y, a), isScale(a), y, 0.0, Inf))
        .and(
          total(s"invChiSquare($y | $a)", LogDensity.invChiSquare(y, a), isScale(a), y, 0.0, Inf)
        )
        .and(
          total(
            s"scaledInvChiSquare$at",
            LogDensity.scaledInvChiSquare(y, a, b),
            isScale(a) && isScale(b),
            y,
            0.0,
            Inf
          )
        )
        .and(
          total(s"weibull$at", LogDensity.weibull(y, a, b), isScale(a) && isScale(b), y, 0.0, Inf)
        )
        .and(
          total(s"frechet$at", LogDensity.frechet(y, a, b), isScale(a) && isScale(b), y, 0.0, Inf)
        )
        .and(total(s"rayleigh($y | $a)", LogDensity.rayleigh(y, a), isScale(a), y, 0.0, Inf))
        .and(
          total(
            s"logLogistic$at",
            LogDensity.logLogistic(y, a, b),
            isScale(a) && isScale(b),
            y,
            0.0,
            Inf
          )
        )
        .and(total(s"pareto$at", LogDensity.pareto(y, a, b), isScale(a) && isScale(b), y, a, Inf))
        .and(
          total(
            s"betaProportion$at",
            LogDensity.betaProportion(y, a, b),
            isFinite(a) && a > 0.0 && a < 1.0 && isScale(b),
            y,
            0.0,
            1.0
          )
        )
        .and(
          total(
            s"vonMises$at",
            LogDensity.vonMises(y, a, b),
            isFinite(a) && isFinite(b) && b >= 0.0,
            y,
            -Inf,
            Inf
          )
        )
    }
  }

  test("the densities of three parameters are total, and NaN or -Inf exactly by the rule") {
    forall(Gen.zip(anyDouble, anyDouble, anyDouble, anyDouble)) { (y, a, b, c) =>
      val at = s"($y | $a, $b, $c)"
      total(
        s"skewDoubleExponential$at",
        LogDensity.skewDoubleExponential(y, a, b, c),
        isFinite(a) && isScale(b) && isFinite(c) && c > 0.0 && c < 1.0,
        y,
        -Inf,
        Inf
      ).and(
        total(
          s"expModNormal$at",
          LogDensity.expModNormal(y, a, b, c),
          isFinite(a) && isScale(b) && isScale(c),
          y,
          -Inf,
          Inf
        )
      ).and(
        total(
          s"skewNormal$at",
          LogDensity.skewNormal(y, a, b, c),
          isFinite(a) && isScale(b) && isFinite(c),
          y,
          -Inf,
          Inf
        )
      ).and(
        total(
          s"paretoType2$at",
          LogDensity.paretoType2(y, a, b, c),
          isFinite(a) && isScale(b) && isScale(c),
          y,
          a,
          Inf
        )
      )
    }
  }

  /** The tape is handed the same arbitrary points, and must come back with a value that is
    * `Double`'s to the bit and a gradient of the right length, every time.
    */
  test("the tape is total on every density, and its value is Double's") {
    forall(Gen.zip(anyDouble, anyDouble, anyDouble, anyDouble)) { (y, a, b, c) =>
      forEach(ContinuousFamilySupport.densities.toList.sortBy(_._1)) { (name, f) =>
        val x = IArray(y, a, b, c)
        val taped = Reverse.valueAndGradient(f, x)
        val plain = Reverse.value(f, x)
        returned(plain, s"$name: the Double interpreter threw at ($y, $a, $b, $c)")
          .and(check(taped.gradient.length == 4, s"$name: the gradient has the wrong length"))
          .and(forEach(taped.gradient.toList)(g => returned(g, s"$name: a partial derivative")))
          .and(
            check(
              sameIeee(taped.value, plain),
              s"$name at ($y, $a, $b, $c): the tape ${taped.value}, Double $plain"
            )
          )
      }
    }
  }
