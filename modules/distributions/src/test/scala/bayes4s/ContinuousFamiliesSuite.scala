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
import bayes4s.testkit.DensityCase
import bayes4s.testkit.Fixtures
import weaver.Expectations
import weaver.SimpleIOSuite

/** The eighteen continuous densities of D-187 against mpmath, on every interpreter.
  *
  * The references are `continuous_families.json`: each density is the sum of the terms its
  * definition adds, by mpmath at 50 significant digits, and its partial derivatives are mpmath's
  * numerical differentiation of that sum — so no derivative is typed on either side: the tape
  * differentiates the density, and mpmath differentiates the definition.
  *
  * **The tolerance on a value** is stated once. A density is a sum of terms, and the error may be
  * `C` units of roundoff (u = 2^-53) of what those terms weigh — the fixture's `scale`, the sum of
  * their magnitudes — plus `C u` times what one rounding of each argument does to the value,
  * `sum |x_i df/dx_i|`. `C` is 64, the constant D-181 gives a function computed through a
  * log-gamma, a series or an error function, which every one of these is or sits beside.
  *
  * The bound is of the terms and not of their sum, on purpose. Where the terms cancel — an inverse
  * gamma of shape 50 at its mode adds terms of 230 into a value of 1.6 — a sum of rounded terms
  * keeps the digits the cancellation leaves, as Stan's does, and the bound says so instead of
  * hiding it. What it does not excuse is a digit lost inside a term: `log(1 + z)` where `log1p`
  * was needed, a tail that has underflowed, a power that has overflowed.
  *
  * **The tolerance on a partial derivative** is `C_g u` of the partial plus `C_g u` of that same
  * scale divided by the argument's (at least one), with `C_g` = 256, as in D-181.
  *
  * One partial is held otherwise, and is named: [[Cancelling]]. It is the remainder of two
  * terms that agree to sixteen digits at the arguments as doubles, so a rounding of either
  * argument moves it by more than itself. It is held to `C_g u` of what those terms weigh, the
  * fixture's `gradientScale`, and a test asserts that it is beyond the bound of the others, so
  * that the list cannot shelter a partial that needs no shelter.
  *
  * Both carry a floor of eight subnormal spacings. The interpreters must agree beyond that:
  * `Double` and the tape give the same bits, and the dual-number oracle agrees with the tape to
  * 1e-12.
  *
  * **Where the partials are held.** The values are held at every point, to the edges of the
  * doubles. The partials are held where the square of every argument is itself a double, between
  * 1e-150 and 1e150 in magnitude: the adjoint of a quotient `a / b` is `-a / b²` on the tape and
  * in the oracle alike, and beyond that range `b²` is 0 or infinite whatever the density is.
  * That is a limit of the arithmetic of differentiation, older than these densities and common
  * to all of them; the points it leaves out are listed, and counted.
  */
object ContinuousFamiliesSuite extends SimpleIOSuite with Approx:

  private val u = math.ulp(1.0) / 2.0
  private val floor = 8.0 * Double.MinPositiveValue

  private def each(check: (String, DensityCase, DiffFn) => Expectations): Expectations =
    forEach(densities.toList.sortBy(_._1)) { (name, f) =>
      Fixtures.continuousDensity(name) match
        case Left(message) => failure(message)
        case Right(cases) => forEach(cases)(c => check(name, c, f))
    }

  private def at(name: String, c: DensityCase): String =
    s"${name}_lpdf(${c.args.mkString(", ")})"

  /** What the terms weigh, and what one rounding of each argument does to their sum. */
  private def weight(c: DensityCase): Double =
    c.scale + c.args.indices.map(i => math.abs(c.args(i) * c.gradient(i))).sum

  pureTest("the suite and the fixture name the same eighteen densities") {
    Fixtures.continuousDensityNames match
      case Left(message) => failure(message)
      case Right(names) =>
        val missing = names.toSet -- densities.keySet
        val extra = densities.keySet -- names.toSet
        check(names.length == 18, s"${names.length} densities in the fixture, expected 18")
          .and(check(missing.isEmpty, s"in the fixture, not the suite: ${missing.mkString(", ")}"))
          .and(check(extra.isEmpty, s"in the suite, not the fixture: ${extra.mkString(", ")}"))
  }

  pureTest("every value, on Double, against mpmath at 50 digits") {
    each { (name, c, f) =>
      val obtained = Reverse.value(f, c.args)
      val tolerance = 64.0 * u * weight(c) + floor
      val delta = math.abs(obtained - c.value)
      check(
        sameIeee(obtained, c.value) || delta <= tolerance,
        s"${at(name, c)}: obtained $obtained, expected ${c.value}, |difference| $delta > $tolerance"
      )
    }
  }

  /** Whether the square of every argument is a double: where a quotient has an adjoint. */
  private def squaresAreDoubles(c: DensityCase): Boolean =
    c.args.forall(a => a == 0.0 || (math.abs(a) >= 1e-150 && math.abs(a) <= 1e150))

  /** [[each]], at the points where the partial derivatives are held. */
  private def eachDifferentiated(
      check: (String, DensityCase, DiffFn) => Expectations
  ): Expectations =
    each((name, c, f) => if squaresAreDoubles(c) then check(name, c, f) else success)

  /** The points whose partial derivatives are not held, an argument of each being beyond the
    * range where its square is a double. Their values are held like every other.
    */
  private val BeyondSquares = Set(
    "beta_proportion_lpdf(1.0E-300, 0.5, 0.5)",
    "chi_square_lpdf(1.0E-300, 2.0)",
    "double_exponential_lpdf(1.0E300, 0.0, 1.0E300)",
    "double_exponential_lpdf(3.0E-300, 1.0E-300, 1.0E-300)",
    "exp_mod_normal_lpdf(1.0E200, 0.0, 1.0E200, 1.0E200)",
    "frechet_lpdf(1.0E-200, 0.001, 1.0E200)",
    "frechet_lpdf(1.0E-300, 1.0, 1.0E-300)",
    "frechet_lpdf(1.0E250, 2.0, 1.0E250)",
    "gumbel_lpdf(1.0E300, 0.0, 1.0E298)",
    "inv_chi_square_lpdf(1.0E300, 2.0)",
    "inv_gamma_lpdf(1.0E-300, 2.0, 1.0E-300)",
    "inv_gamma_lpdf(1.0E300, 2.0, 3.0)",
    "loglogistic_lpdf(1.0E-200, 1.0E200, 0.001)",
    "loglogistic_lpdf(1.0E-300, 2.0E-300, 3.0)",
    "loglogistic_lpdf(1.0E200, 1.0E-200, 0.002)",
    "loglogistic_lpdf(1.0E300, 1.0E300, 5.0)",
    "pareto_lpdf(1.0E200, 1.0E-200, 0.001)",
    "pareto_lpdf(1.0E300, 1.0, 0.5)",
    "pareto_lpdf(2.0E-300, 1.0E-300, 3.0)",
    "pareto_type_2_lpdf(1.0E300, 0.0, 1.0E-300, 0.25)",
    "rayleigh_lpdf(1.0E-200, 1.0E200)",
    "rayleigh_lpdf(1.0E-300, 1.0E-300)",
    "scaled_inv_chi_square_lpdf(1.0E-200, 2.0, 1.0E-100)",
    "scaled_inv_chi_square_lpdf(1.0E300, 4.0, 1.0E155)",
    "skew_double_exponential_lpdf(3.0E-300, 1.0E-300, 1.0E-300, 0.75)",
    "uniform_lpdf(0.0, -1.0E300, 1.0E300)",
    "uniform_lpdf(0.0, -1.5E308, 1.5E308)",
    "uniform_lpdf(5.0E-301, 2.0E-301, 1.0E-300)",
    "weibull_lpdf(1.0E-160, 0.5, 1.0E155)",
    "weibull_lpdf(1.0E-250, 2.0, 1.0E-250)",
    "weibull_lpdf(1.0E-300, 1.0, 1.0E-300)",
    "weibull_lpdf(1.0E200, 0.001, 1.0E-200)",
    "weibull_lpdf(1.0E300, 0.01, 1.0E290)"
  )

  // A tolerance is a multiple of what the reference says the terms weigh. Were one of those
  // weights infinite, or not a number, the comparison it bounds would hold of anything.
  pureTest("every reference value, partial and weight is a finite number") {
    each { (name, c, _) =>
      val numbers = c.value +: c.scale +: weight(c) +: (c.gradient ++ c.gradientScale).toList
      check(numbers.forall(_.isFinite), s"${at(name, c)}: ${numbers.mkString(", ")}")
    }
  }

  pureTest("the partials are held at every point but the 33 listed, beyond the squares' range") {
    val beyond = densities.toList.flatMap { (name, _) =>
      Fixtures.continuousDensity(name).toOption.toList.flatMap { cases =>
        cases.filterNot(squaresAreDoubles).map(at(name, _))
      }
    }.toSet
    val missing = BeyondSquares -- beyond
    val extra = beyond -- BeyondSquares
    check(missing.isEmpty, s"listed and in range: ${missing.toList.sorted.mkString("; ")}")
      .and(check(extra.isEmpty, s"beyond and not listed: ${extra.toList.sorted.mkString("; ")}"))
      .and(check(BeyondSquares.size == 33, s"${BeyondSquares.size} points listed, expected 33"))
  }

  /** The partials that are what is left of terms far larger than themselves, by the point and
    * the argument.
    *
    * `scaled_inv_chi_square(1e-80 | 2, 1e-40)`, in `sigma`: the partial is `nu / sigma - nu sigma
    * / y`, two numbers of 2e40. They would cancel if `sigma²` were `y`; as doubles the two differ
    * in their last place, and the partial is 2.06e24. A rounding of `sigma` moves it by 4e24.
    */
  private val Cancelling: Set[(String, Int)] = Set(
    ("scaled_inv_chi_square_lpdf(1.0E-80, 2.0, 1.0E-40)", 2)
  )

  /** What a partial is held to: itself and the density's weight over its argument, or for a
    * partial of [[Cancelling]] what its own terms weigh.
    */
  private def partialTolerance(name: String, c: DensityCase, i: Int): Double =
    val own =
      if Cancelling((at(name, c), i)) then c.gradientScale(i) else math.abs(c.gradient(i))
    256.0 * u * (own + weight(c) / math.max(1.0, math.abs(c.args(i)))) + floor

  pureTest("the one partial held to its terms is beyond the bound of the others") {
    eachDifferentiated { (name, c, f) =>
      val obtained = Reverse.valueAndGradient(f, c.args).gradient
      forEach(c.gradient.indices.toList.filter(i => Cancelling((at(name, c), i)))) { i =>
        val plain = 256.0 * u *
          (math.abs(c.gradient(i)) + weight(c) / math.max(1.0, math.abs(c.args(i)))) + floor
        val delta = math.abs(obtained(i) - c.gradient(i))
        check(delta > plain, s"d/dx$i ${at(name, c)}: $delta is within $plain, and is listed")
      }
    }.and(check(Cancelling.size == 1, s"${Cancelling.size} partials listed, expected 1"))
  }

  pureTest("every partial derivative, on the tape, against mpmath's differentiation") {
    eachDifferentiated { (name, c, f) =>
      val obtained = Reverse.valueAndGradient(f, c.args).gradient
      forEach(c.gradient.indices.toList) { i =>
        val tolerance = partialTolerance(name, c, i)
        val delta = math.abs(obtained(i) - c.gradient(i))
        check(
          sameIeee(obtained(i), c.gradient(i)) || delta <= tolerance,
          s"d/dx$i ${at(name, c)}: obtained ${obtained(i)}, expected ${c.gradient(i)}, " +
            s"|difference| $delta > $tolerance"
        )
      }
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
  // below it; for the partial of `Cancelling`, of what its terms weigh.
  pureTest("the dual-number oracle agrees with the tape: partials to 1e-12") {
    eachDifferentiated { (name, c, f) =>
      val tape = Reverse.valueAndGradient(f, c.args).gradient
      val oracle = Dual.gradient(f, c.args)
      forEach(c.args.indices.toList) { i =>
        val own = if Cancelling((at(name, c), i)) then c.gradientScale(i) else math.abs(tape(i))
        val tolerance = 1e-12 * math.max(1.0, own) + floor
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
  // for the density of a variate. It must say what the density on `Real[A]` says, and to the bit,
  // or the two layers describe two distributions.
  pureTest("a law's log density is the density's, to the bit, at every point") {
    each { (name, c, f) =>
      val params = IArray.from(c.args.toList.drop(1))
      logPdf(name, c.args(0), params) match
        case Left(message) => failure(s"${at(name, c)}: $message")
        case Right(got) =>
          val wanted = Reverse.value(f, c.args)
          check(sameIeee(got, wanted), s"${at(name, c)}: the law $got, the density $wanted")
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

  /** The moderate points where [[differencesMeasure]] fails, each near an edge of the support:
    * stated, so that no other point leaves the check unnoticed.
    */
  private val BeyondDifferences = Set(
    // 1e-3 below the upper end, where the density grows as (1 - y)^-0.5: a step of 1e-6 is a
    // thousandth of the distance to the singularity, and the difference is off by 3e-7 of itself.
    "beta_proportion_lpdf(0.999, 0.9, 5.0)",
    // 1e-9 below the upper end: the step of 1e-6 leaves the support.
    "beta_proportion_lpdf(0.999999999, 0.7, 4.0)"
  )

  private def moderate(x: IArray[Double]): Boolean =
    x.forall(v => math.abs(v) >= 0.05 && math.abs(v) <= 20.0)

  pureTest("central differences cannot measure exactly the points listed, each near an edge") {
    val beyond = densities.toList.flatMap { (name, f) =>
      Fixtures.continuousDensity(name).toOption.toList.flatMap { cases =>
        cases.filter(c => moderate(c.args) && !differencesMeasure(f, c.args)).map(at(name, _))
      }
    }.toSet
    check(beyond == BeyondDifferences, s"found ${beyond.toList.sorted.mkString("; ")}")
  }

  // Central differences know nothing of the tape or of mpmath. Between 0.05 and 20 in magnitude,
  // where the step measures the derivative, a wrong derivative is off by far more than 1e-7.
  pureTest("central differences agree with the tape where the arguments are moderate") {
    each { (name, c, f) =>
      if !moderate(c.args) || !differencesMeasure(f, c.args) then success
      else
        val result = GradientCheck(f, c.args)
        check(result.maxError < 1e-7, s"${at(name, c)}: central differences ${result.maxError}")
    }
  }

  pureTest("at least four points of every density are moderate enough for central differences") {
    forEach(densities.toList.sortBy(_._1)) { (name, f) =>
      Fixtures.continuousDensity(name) match
        case Left(message) => failure(message)
        case Right(cases) =>
          val measured = cases.count(c => moderate(c.args) && differencesMeasure(f, c.args))
          check(measured >= 4, s"$name: $measured points measured by central differences")
    }
  }
