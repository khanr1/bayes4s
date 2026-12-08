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
import bayes4s.testkit.Fixtures
import bayes4s.testkit.MassCase
import weaver.Expectations
import weaver.SimpleIOSuite

/** The ten discrete masses of D-188 against mpmath, on every interpreter.
  *
  * The references are `discrete_families.json`: each mass is the sum of the terms its definition
  * adds, by mpmath at 50 significant digits, and its partial derivatives are mpmath's numerical
  * differentiation of that sum. A count is an integer and nothing is differentiated in it.
  *
  * **The tolerances are those of D-181**, as `ContinuousFamiliesSuite` states them. A value is
  * within `64 u` of its weight — the fixture's `scale`, what the terms weigh before they cancel,
  * plus what one rounding of each real argument does to the value, `sum |x_i df/dx_i|`. A
  * partial is within `256 u` of itself and of that weight over its argument (at least one).
  * `u` is 2^-53, and both carry a floor of eight subnormal spacings.
  *
  * **One mass is a recurrence, and is held as one.** The Poisson binomial of `N` trials is `N`
  * steps, each of which rounds `1 - theta`, a product and a sum of positive terms: `3 u` a step,
  * which no constant bounds for every `N`. Its value is held to `3 N u` more than the others. Its
  * partial in a trial's probability is the difference of two sums of products of two such
  * recurrences, over the mass: `8 N u` of what those two sums weigh, the fixture's
  * `gradientScale`, more than the others. Both are stated before anything was measured, from the
  * count of the roundings.
  *
  * The interpreters must agree beyond that: `Double` and the tape give the same bits, and the
  * dual-number oracle agrees with the tape to 1e-12.
  *
  * **The two negative binomials that existed before** are held here too, on their values and at
  * a dispersion far above the count, where both are the Poisson mass to many digits (D-189).
  */
object DiscreteFamiliesSuite extends SimpleIOSuite with Approx:

  private val u = math.ulp(1.0) / 2.0
  private val floor = 8.0 * Double.MinPositiveValue

  private def each(check: (String, MassCase, DiffFn) => Expectations): Expectations =
    forEach(masses.toList.sortBy(_._1)) { (name, f) =>
      Fixtures.discreteMass(name) match
        case Left(message) => failure(message)
        case Right(cases) => forEach(cases)(c => check(name, c, f(c.ints)))
    }

  private def at(name: String, c: MassCase): String =
    s"${name}_lpmf(${c.ints.mkString(", ")} | ${c.args.mkString(", ")})"

  /** What the terms weigh, and what one rounding of each real argument does to their sum. */
  private def weight(c: MassCase): Double =
    c.scale + c.args.indices.map(i => math.abs(c.args(i) * c.gradient(i))).sum

  /** The steps of a mass that is a recurrence: the trials of a Poisson binomial, none otherwise. */
  private def steps(name: String, c: MassCase): Double =
    if name == "poisson_binomial" then c.args.length.toDouble else 0.0

  pureTest("the suite and the fixture name the same ten masses") {
    Fixtures.discreteMassNames match
      case Left(message) => failure(message)
      case Right(names) =>
        val missing = names.toSet -- masses.keySet
        val extra = masses.keySet -- names.toSet
        check(names.length == 10, s"${names.length} masses in the fixture, expected 10")
          .and(check(missing.isEmpty, s"in the fixture, not the suite: ${missing.mkString(", ")}"))
          .and(check(extra.isEmpty, s"in the suite, not the fixture: ${extra.mkString(", ")}"))
  }

  // A tolerance is a multiple of what the reference says the terms weigh. Were one of those
  // weights infinite, or not a number, the comparison it bounds would hold of anything.
  pureTest("every reference value, partial and weight is a finite number") {
    each { (name, c, _) =>
      val numbers = c.value +: c.scale +: weight(c) +: (c.gradient ++ c.gradientScale).toList
      check(numbers.forall(_.isFinite), s"${at(name, c)}: ${numbers.mkString(", ")}")
        .and(
          check(
            c.gradient.length == c.args.length && c.gradientScale.length == c.args.length,
            s"${at(name, c)}: ${c.gradient.length} partials for ${c.args.length} arguments"
          )
        )
    }
  }

  pureTest("every value, on Double, against mpmath at 50 digits") {
    each { (name, c, f) =>
      val obtained = Reverse.value(f, c.args)
      val tolerance = 64.0 * u * weight(c) + 3.0 * steps(name, c) * u + floor
      val delta = math.abs(obtained - c.value)
      check(
        sameIeee(obtained, c.value) || delta <= tolerance,
        s"${at(name, c)}: obtained $obtained, expected ${c.value}, |difference| $delta > $tolerance"
      )
    }
  }

  // `negativeBinomial2` and `negativeBinomial` take their coefficient through `Special.lbeta`,
  // with the count plus one and the dispersion. From a count of 19 both arguments are above the
  // threshold of Stirling's form, and until D-189 that branch lost as many digits as the
  // dispersion has above the count: 5e-8 at a dispersion of 1e9, the mass itself at 1e17, and
  // `+Inf` at 1e20. The bound is the one of the ten masses, on the value. The partials at such
  // a dispersion are not held: the one in the dispersion is 1e-17 at 1e9, and what is left of
  // terms of 1e-9 (D-189).
  private val before: List[(String, Int => DiffFn)] = List(
    "neg_binomial" -> (k =>
      new DiffFn:
        def apply[A: Real](x: IArray[A]): A = LogMass.negativeBinomial(k, x(0), x(1))
    ),
    "neg_binomial_2" -> (k =>
      new DiffFn:
        def apply[A: Real](x: IArray[A]): A = LogMass.negativeBinomial2(k, x(0), x(1))
    )
  )

  pureTest("the two negative binomials that existed, at a dispersion far above the count") {
    forEach(before) { (name, f) =>
      Fixtures.largeDispersionMass(name) match
        case Left(message) => failure(message)
        case Right(cases) =>
          check(cases.length == 84, s"$name: ${cases.length} points, expected 84").and(
            forEach(cases) { c =>
              val obtained = Reverse.value(f(c.ints(0)), c.args)
              val tolerance = 64.0 * u * weight(c) + floor
              val delta = math.abs(obtained - c.value)
              check(
                c.value.isFinite && c.scale.isFinite && weight(c).isFinite &&
                  (sameIeee(obtained, c.value) || delta <= tolerance),
                s"${at(name, c)}: obtained $obtained, expected ${c.value}, " +
                  s"|difference| $delta > $tolerance"
              )
            }
          )
    }
  }

  private def partialTolerance(name: String, c: MassCase, i: Int): Double =
    256.0 * u * (math.abs(c.gradient(i)) + weight(c) / math.max(1.0, math.abs(c.args(i)))) +
      8.0 * steps(name, c) * u * c.gradientScale(i) + floor

  pureTest("every partial derivative, on the tape, against mpmath's differentiation") {
    each { (name, c, f) =>
      val obtained = Reverse.valueAndGradient(f, c.args).gradient
      check(obtained.length == c.args.length, s"${at(name, c)}: ${obtained.length} partials").and(
        forEach(c.gradient.indices.toList) { i =>
          val tolerance = partialTolerance(name, c, i)
          val delta = math.abs(obtained(i) - c.gradient(i))
          check(
            sameIeee(obtained(i), c.gradient(i)) || delta <= tolerance,
            s"d/dx$i ${at(name, c)}: obtained ${obtained(i)}, expected ${c.gradient(i)}, " +
              s"|difference| $delta > $tolerance"
          )
        }
      )
    }
  }

  pureTest("the tape's value is Double's, to the bit") {
    each { (name, c, f) =>
      val onDouble = Reverse.value(f, c.args)
      val onTape = Reverse.valueAndGradient(f, c.args).value
      check(sameIeee(onDouble, onTape), s"${at(name, c)}: Double $onDouble, tape $onTape")
    }
  }

  pureTest("the dual-number oracle's value is the tape's, to the bit, at every point") {
    each { (name, c, f) =>
      val tape = Reverse.valueAndGradient(f, c.args).value
      val oracle = Dual.value(f, c.args)
      check(sameIeee(oracle, tape), s"${at(name, c)}: Dual $oracle, tape $tape")
    }
  }

  // The oracle and the tape take the same partials of the same primitives and add them in a
  // different order: one forward, one backward. They agree to 1e-12 of the partial, and of 1
  // below it.
  pureTest("the dual-number oracle agrees with the tape: partials to 1e-12") {
    each { (name, c, f) =>
      val tape = Reverse.valueAndGradient(f, c.args).gradient
      val oracle = Dual.gradient(f, c.args)
      forEach(c.args.indices.toList) { i =>
        val tolerance = 1e-12 * math.max(1.0, math.abs(tape(i))) + floor
        val delta = math.abs(oracle(i) - tape(i))
        check(
          sameIeee(oracle(i), tape(i)) || delta <= tolerance,
          s"d/dx$i ${at(name, c)}: Dual ${oracle(i)}, tape ${tape(i)}, " +
            s"|difference| $delta > $tolerance"
        )
      }
    }
  }

  // The law is the second reading of a family: built once by its smart constructor, then asked
  // for the mass of a count. It must say what the mass on `Real[A]` says, and to the bit, or the
  // two layers describe two distributions.
  pureTest("a law's log mass is the mass's, to the bit, at every point") {
    each { (name, c, f) =>
      view(name, c.ints, c.args) match
        case Left(message) => failure(s"${at(name, c)}: $message")
        case Right(law) =>
          val got = law.logMass(c.ints(0))
          val wanted = Reverse.value(f, c.args)
          check(sameIeee(got, wanted), s"${at(name, c)}: the law $got, the mass $wanted")
    }
  }

  /** Whether a central difference of [[GradientCheck]]'s step `h`, 1e-6 of the argument (at least
    * 1e-6), measures the derivative at `x`: whether it agrees to 1e-7 with the one of step `2h`,
    * in every argument (ScalarFunctionsSuite states why that is the test).
    */
  private def differencesMeasure(f: DiffFn, x: IArray[Double]): Boolean =
    x.indices.forall { i =>
      val h = 1e-6 * math.max(1.0, math.abs(x(i)))
      def moved(d: Double) =
        Reverse.value(f, IArray.tabulate(x.length)(j => if j == i then x(j) + d else x(j)))
      val near = (moved(h) - moved(-h)) / (2.0 * h)
      val far = (moved(2.0 * h) - moved(-2.0 * h)) / (4.0 * h)
      near.isFinite && far.isFinite && math.abs(near - far) <= 1e-7 * math.max(1.0, math.abs(near))
    }

  private def moderate(x: IArray[Double]): Boolean =
    x.nonEmpty && x.forall(v => math.abs(v) >= 0.05 && math.abs(v) <= 20.0)

  // A categorical mass is `NaN` off the simplex, and a step in one probability leaves it: no
  // central difference can be taken of it. Its one partial is `1 / theta_n`, which the fixture
  // holds. The two masses of integers alone have no partial at all.
  private val NotDifferenced = withoutRealArguments + "categorical"

  // Central differences know nothing of the tape or of mpmath. Between 0.05 and 20 in magnitude,
  // where the step measures the derivative, a wrong derivative is off by far more than 1e-7.
  pureTest("central differences agree with the tape where the arguments are moderate") {
    each { (name, c, f) =>
      if NotDifferenced(name) || !moderate(c.args) || !differencesMeasure(f, c.args) then success
      else
        val result = GradientCheck(f, c.args)
        check(result.maxError < 1e-7, s"${at(name, c)}: central differences ${result.maxError}")
    }
  }

  pureTest("at least three points of every differentiable mass are measured by differences") {
    forEach((masses.keySet -- NotDifferenced).toList.sorted) { name =>
      Fixtures.discreteMass(name) match
        case Left(message) => failure(message)
        case Right(cases) =>
          val measured = cases.count { c =>
            moderate(c.args) && differencesMeasure(masses(name)(c.ints), c.args)
          }
          check(measured >= 3, s"$name: $measured points measured by central differences")
    }
  }
