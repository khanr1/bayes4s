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

import scala.math.abs
import scala.math.log

import bayes4s.testkit.Approx
import bayes4s.testkit.Fixtures
import weaver.SimpleIOSuite

/** lgamma, digamma, lbeta and the normal quantile against mpmath at 50 significant digits, plus
  * the two recurrences they must satisfy exactly.
  *
  * Tolerance: 1e-13 relative above magnitude 1, absolute below it. Near lgamma's zeros at x = 1
  * and x = 2 that rule is absolute by construction, which is what the fixture asks for.
  */
object SpecialFunctionsSuite extends SimpleIOSuite with Approx:

  pureTest("lgamma on 72 points from 0.001 to 1e5, negatives included (mpmath, 50 digits)") {
    Fixtures.specialPoints("lgamma") match
      case Left(message) => failure(message)
      case Right(cases) =>
        check(cases.length == 72, s"${cases.length} points, expected 72").and(
          forEach(cases)(c => closeRel(Special.lgamma(c.x), c.value, 1e-13, s"lgamma(${c.x})"))
        )
  }

  pureTest("digamma on 72 points (mpmath, 50 digits)") {
    Fixtures.specialPoints("digamma") match
      case Left(message) => failure(message)
      case Right(cases) =>
        check(cases.length == 72, s"${cases.length} points, expected 72").and(
          forEach(cases)(c => closeRel(Special.digamma(c.x), c.value, 1e-13, s"digamma(${c.x})"))
        )
  }

  pureTest("lbeta on 6 pairs (mpmath, 50 digits)") {
    Fixtures.specialPairs("lbeta") match
      case Left(message) => failure(message)
      case Right(cases) =>
        forEach(cases) { c =>
          closeRel(Special.lbeta(c.a, c.b), c.value, 1e-13, s"lbeta(${c.a}, ${c.b})")
        }
  }

  // Where both arguments are above the threshold of Stirling's form, the terms of `lbeta` weigh
  // the value and the smaller argument — `(small - 1/2) log(small / total)` is the first, and
  // `(large - 1/2) log1p(-small / total)` is the second — and each is a quotient, a logarithm and
  // a product, rounded: it is held to 16 units of roundoff of that weight. Until D-189 the first
  // logarithm was `log1p(-large / total)`, which is 7e-9 away at `(64, 4.4e8)` and `-Inf` at
  // `(25.5, 1e100)`.
  pureTest("lbeta where one argument is many times the other (mpmath, 50 digits)") {
    val u = math.ulp(1.0) / 2.0
    Fixtures.logBetaPairs match
      case Left(message) => failure(message)
      case Right(cases) =>
        check(cases.length == 33, s"${cases.length} pairs, expected 33").and(
          forEach(cases) { c =>
            val obtained = Special.lbeta(c.a, c.b)
            val tolerance = 16.0 * u * (math.abs(c.value) + math.min(c.a, c.b))
            val delta = math.abs(obtained - c.value)
            check(
              delta <= tolerance && Special.lbeta(c.b, c.a) == obtained,
              s"lbeta(${c.a}, ${c.b}): obtained $obtained, expected ${c.value}, " +
                s"|difference| $delta > $tolerance"
            )
          }
        )
  }

  // What is not a pair of positive numbers: no beta function, `NaN`, and at an infinity `-Inf`.
  pureTest("lbeta of what is not two positive numbers is NaN, and -Inf at an infinity") {
    val inf = Double.PositiveInfinity
    val nothing =
      List((Double.NaN, 30.0), (30.0, Double.NaN), (0.0, 30.0), (30.0, 0.0), (-1.0, 30.0)) ++
        List((30.0, -1.0), (-inf, 30.0), (Double.NaN, inf), (0.0, inf))
    val vanishing = List((30.0, inf), (inf, 30.0), (1.0, inf), (inf, inf))
    forEach(nothing) { (a, b) =>
      check(Special.lbeta(a, b).isNaN, s"lbeta($a, $b) = ${Special.lbeta(a, b)}")
    }.and(
      forEach(vanishing) { (a, b) =>
        check(
          Special.lbeta(a, b) == Double.NegativeInfinity,
          s"lbeta($a, $b) = ${Special.lbeta(a, b)}"
        )
      }
    )
  }

  // `digammaDifference(a, d)` is `psi(a + d) - psi(a)` as a sum of terms that all have the sign
  // of `d`: at most twenty-one steps of the recurrence, each a sum, a product, a quotient and an
  // addition to the running total, on an argument that has itself been added to; then the
  // series, differenced term by term. Nothing cancels, so the bound is of the value: 64 units of
  // roundoff, from that count. Where the two arguments' product is below the normal doubles the
  // step used to divide by it — by 0 at `(1e-180, 1e-200)`, where the difference is 1e160
  // (D-189). A difference beyond the doubles is `+Inf`.
  pureTest("digammaDifference down to arguments whose product is no double (mpmath)") {
    val u = math.ulp(1.0) / 2.0
    Fixtures.digammaDifferencePairs match
      case Left(message) => failure(message)
      case Right(cases) =>
        check(cases.length == 40, s"${cases.length} pairs, expected 40").and(
          forEach(cases) { c =>
            val obtained = Special.digammaDifference(c.a, c.b)
            val tolerance = 64.0 * u * math.abs(c.value)
            val delta = math.abs(obtained - c.value)
            check(
              obtained == c.value || delta <= tolerance,
              s"digammaDifference(${c.a}, ${c.b}): obtained $obtained, expected ${c.value}, " +
                s"|difference| $delta > $tolerance"
            )
          }
        )
  }

  pureTest("the normal quantile down to p = 1e-300 (mpmath, 50 digits)") {
    Fixtures.specialProbs("normal_quantile") match
      case Left(message) => failure(message)
      case Right(cases) =>
        check(cases.length == 16, s"${cases.length} points, expected 16").and(
          forEach(cases) { c =>
            closeRel(Special.invPhi(c.p), c.value, 1e-13, s"invPhi(${c.p})")
          }
        )
  }

  // Antisymmetry can only be asserted where `1 - p` recovers `p`. At p = 1e-12 the subtraction
  // keeps eight digits, and comparing the two tails then measures the representation of 1 - p
  // rather than anything about the quantile: the grid stops where the arithmetic does.
  pureTest("the normal quantile is antisymmetric and increasing") {
    val ps = List(0.001, 0.01, 0.1, 0.25, 0.4, 0.5, 0.6, 0.75, 0.9, 0.99, 0.999)
    val antisymmetric = forEach(ps.filter(_ <= 0.5)) { p =>
      closeRel(
        Special.invPhi(p),
        -Special.invPhi(1.0 - p),
        1e-12,
        s"invPhi($p) = -invPhi(${1.0 - p})"
      )
    }
    val increasing = forEach(ps.zip(ps.tail)) { (a, b) =>
      check(
        Special.invPhi(a) < Special.invPhi(b),
        s"invPhi($a) < invPhi($b)"
      )
    }
    val edges = check(Special.invPhi(0.5) == 0.0, "invPhi(0.5) is exactly 0")
      .and(check(Special.invPhi(0.0) == Double.NegativeInfinity, "p = 0 gives -Inf"))
      .and(check(Special.invPhi(1.0) == Double.PositiveInfinity, "p = 1 gives +Inf"))
      .and(check(Special.invPhi(1.5).isNaN, "p outside [0, 1] gives NaN"))
      .and(check(Special.invPhi(Double.NaN).isNaN, "p = NaN gives NaN"))
    antisymmetric.and(increasing).and(edges)
  }

  // The error budget is stated rather than assumed: each lgamma carries about 1e-13 of its own
  // magnitude, and the difference cancels that magnitude down to log(x), so the bound has to be
  // absolute and scaled by what was cancelled. A relative bound on the difference would be
  // unachievable at x = 1e5 and meaningless.
  pureTest("lgamma(x+1) - lgamma(x) = log x, within the cancellation it costs") {
    val xs = List(0.001, 0.1, 0.5, 1.0, 1.5, 2.0, 3.7, 10.0, 100.0, 1000.0, 1e5)
    forEach(xs) { x =>
      val difference = Special.lgamma(x + 1.0) - Special.lgamma(x)
      val cancelled = math.max(1.0, abs(Special.lgamma(x)))
      close(difference, log(x), 4e-13 * cancelled, s"lgamma(${x + 1}) - lgamma($x) = log($x)")
    }
  }

  pureTest("digamma(x+1) - digamma(x) = 1/x, within the cancellation it costs") {
    val xs = List(0.001, 0.1, 0.5, 1.0, 1.5, 2.0, 3.7, 10.0, 100.0, 1000.0, 1e5)
    forEach(xs) { x =>
      val difference = Special.digamma(x + 1.0) - Special.digamma(x)
      val cancelled = math.max(1.0, abs(Special.digamma(x)))
      close(difference, 1.0 / x, 4e-13 * cancelled, s"digamma(${x + 1}) - digamma($x) = 1/$x")
    }
  }

  pureTest("the poles return an infinity and never throw") {
    val lgammaPoles = Fixtures.poles("lgamma_poles") match
      case Left(message) => failure(message)
      case Right(xs) =>
        check(xs.length == 4, s"${xs.length} poles, expected 4").and(
          forEach(xs.toList) { x =>
            check(
              Special.lgamma(x) == Double.PositiveInfinity,
              s"lgamma($x) = ${Special.lgamma(x)}, expected +Inf"
            )
          }
        )
    val digammaPoles = Fixtures.poles("digamma_poles") match
      case Left(message) => failure(message)
      case Right(xs) =>
        forEach(xs.toList) { x =>
          val got = Special.digamma(x)
          check(got.isNaN || got.isInfinite, s"digamma($x) = $got, expected NaN or an infinity")
        }
    lgammaPoles.and(digammaPoles)
  }

  /** The table of log-factorials is a cache of `lgamma` and nothing else: the same doubles, inside
    * the table and on both sides of it (docs/design.md, D-174).
    */
  pureTest("lgammaPlusOne(k) is lgamma(k + 1) to the last bit, in its table and outside it") {
    val wrong = (-3 to 1100).toList.filterNot { k =>
      java.lang.Double.doubleToRawLongBits(Special.lgammaPlusOne(k)) ==
        java.lang.Double.doubleToRawLongBits(Special.lgamma(k + 1.0))
    }
    // A count held in a double: every whole number in the same range, and the doubles that are not
    // one — halves, the neighbours of whole numbers, the infinities, NaN.
    val inDoubles = (-3 to 1100).toList.map(_.toDouble) ++ (-3 to 1100).toList.map(_ + 0.5) ++
      List(1023.0, 1024.0, Math.nextUp(5.0), Math.nextDown(5.0), -0.0, 1e300) ++
      List(Double.NaN, Double.PositiveInfinity, Double.NegativeInfinity)
    val wrongInDoubles = inDoubles.filterNot { k =>
      java.lang.Double.doubleToRawLongBits(Special.lgammaPlusOne(k)) ==
        java.lang.Double.doubleToRawLongBits(Special.lgamma(k + 1.0))
    }
    check(wrong.isEmpty, s"lgammaPlusOne differs from lgamma(k + 1) at $wrong")
      .and(check(wrongInDoubles.isEmpty, s"and on doubles at $wrongInDoubles"))
  }

  // --- the logarithms of erfc and of its scaled form (docs/design.md, D-187) --------------------

  private val u = math.ulp(1.0) / 2.0
  private val twoOverSqrtPi = 2.0 / math.sqrt(math.Pi)

  // `log erfc(x) = -a x - a² x²/2 + (a - a³) x³/3 + O(x^4)` with `a = 2/sqrt(pi)`, from the series
  // of erf and of the logarithm. Below 1e-7 the term left out is 1e-21 of the first. A logarithm
  // taken of `erfc` itself, which is 1 less a number of 1e-9, would keep seven digits here.
  pureTest("logErfc keeps its digits next to 0, where erfc is all but 1") {
    forEach(List(1e-9, -1e-9, 3e-8, -2e-10, 7e-13, 1e-300)) { x =>
      val a = twoOverSqrtPi
      val expected = -a * x - a * a * x * x / 2.0 + (a - a * a * a) * x * x * x / 3.0
      val got = Special.logErfc(x)
      check(
        abs(got - expected) <= 4.0 * u * abs(expected),
        s"logErfc($x): $got, expected $expected"
      )
    }.and(check(Special.logErfc(0.0) == 0.0, s"logErfc(0) = ${Special.logErfc(0.0)}"))
  }

  // `erfc(x) = exp(-x²) / (x sqrt(pi)) (1 - 1/(2x²) + 3/(4x^4) - 15/(8x^6) + ...)`
  // (DLMF 7.12.1). From 100 the fourth term is 2e-12 and the fifth 7e-16; erfc itself is below
  // the smallest double from 27.
  pureTest("logErfc in the tail erfc cannot reach, against the asymptotic series") {
    forEach(List(100.0, 1e3, 1e5, 1e8)) { x =>
      val r = 1.0 / (2.0 * x * x)
      val series = 1.0 - r + 3.0 * r * r - 15.0 * r * r * r + 105.0 * r * r * r * r
      val expected = -x * x - log(x) - 0.5 * log(math.Pi) + log(series)
      val got = Special.logErfc(x)
      check(abs(got - expected) <= 4.0 * u * abs(expected), s"logErfc($x): $got for $expected")
    }
  }

  // The three stretches of logErfc meet: either side of -0.5 and of 0.5 the two forms are within
  // a few roundings of each other, and of the logarithm of erfc where that has its digits.
  pureTest("logErfc is one function across its changes of form, and its slope is the slope") {
    val joins = forEach(List(-0.5, 0.5)) { at =>
      val below = Special.logErfc(Math.nextDown(at))
      val above = Special.logErfc(Math.nextUp(at))
      check(
        abs(above - below) <= 8.0 * u * math.max(1.0, abs(below)),
        s"logErfc either side of $at: $below and $above"
      )
    }
    // A central difference of the function against the derivative written for it.
    val slopes = forEach(List(-6.0, -1.0, -0.2, 0.3, 0.9, 2.0, 5.0, 12.0)) { x =>
      val h = 1e-6
      val measured = (Special.logErfc(x + h) - Special.logErfc(x - h)) / (2.0 * h)
      val got = Special.logErfcDerivative(x)
      check(
        abs(got - measured) <= 1e-8 * math.max(1.0, abs(got)),
        s"the slope of logErfc at $x: $got against $measured"
      )
    }
    joins.and(slopes)
  }

  // `d/dx log erfcx(x) = -1/x + S'/S` with `S = 1 - 1/(2x²) + 3/(4x^4) - ...`, so
  // `-1/x + (1/x³ - 3/x^5) / (1 - 1/(2x²) + 3/(4x^4))` up to `x^-7`. The difference
  // `2x - 2/(sqrt(pi) erfcx(x))` is that same number as two numbers of `2x`: at 1e4 it has eight
  // digits, and from 1e8 none.
  pureTest("the slope of logErfcx keeps its digits at a large argument") {
    forEach(List(1e3, 1e4, 1e6, 1e8, 1e150)) { x =>
      val expected =
        -1.0 / x + (1.0 / (x * x * x) - 3.0 / (x * x * x * x * x)) /
          (1.0 - 1.0 / (2.0 * x * x) + 3.0 / (4.0 * x * x * x * x))
      val got = Special.logErfcxDerivative(x)
      check(
        abs(got - expected) <= 4.0 * u * abs(expected),
        s"the slope of logErfcx at $x: $got, expected $expected"
      )
    }
  }

  // Either side of 2 the slope is the difference below and Laplace's continued fraction above.
  // Where the difference still has its digits the two are one number: at 2 it is -0.42 from two
  // numbers of 4, a digit lost.
  pureTest("the slope of logErfcx is one function across 2, and the slope of logErfcx") {
    val below = Special.logErfcxDerivative(Math.nextDown(2.0))
    val above = Special.logErfcxDerivative(2.0)
    val join = check(abs(above - below) <= 64.0 * u, s"either side of 2: $below and $above")
    val slopes = forEach(List(-3.0, -0.5, 0.0, 0.7, 1.9, 2.0, 2.1, 3.5, 9.0, 40.0)) { x =>
      val h = 1e-6
      val measured = (Special.logErfcx(x + h) - Special.logErfcx(x - h)) / (2.0 * h)
      val got = Special.logErfcxDerivative(x)
      check(
        abs(got - measured) <= 1e-8 * math.max(1.0, abs(got)),
        s"the slope of logErfcx at $x: $got against $measured"
      )
    }
    val ends = check(
      Special.logErfcxDerivative(Double.PositiveInfinity) == 0.0,
      s"at +Inf: ${Special.logErfcxDerivative(Double.PositiveInfinity)}"
    ).and(check(Special.logErfcxDerivative(Double.NaN).isNaN, "at NaN"))
      .and(check(Special.logErfc(Double.NaN).isNaN, "logErfc at NaN"))
      .and(
        check(
          Special.logErfc(Double.PositiveInfinity) == Double.NegativeInfinity,
          s"logErfc at +Inf: ${Special.logErfc(Double.PositiveInfinity)}"
        )
      )
      .and(
        check(
          abs(Special.logErfc(Double.NegativeInfinity) - log(2.0)) <= u,
          s"logErfc at -Inf: ${Special.logErfc(Double.NegativeInfinity)}"
        )
      )
    join.and(slopes).and(ends)
  }
