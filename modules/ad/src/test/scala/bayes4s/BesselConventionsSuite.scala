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
import weaver.Expectations
import weaver.SimpleIOSuite

/** The Bessel functions of D-184 where mpmath's points do not reach: their domains, their edges,
  * their symmetries in the order and the argument, the half-integer orders where the modified
  * function is a hyperbolic one, and the identities that tie the five together.
  *
  * Stan's `bessel_second_kind` and `modified_bessel_second_kind` throw at and below 0, and its
  * `log_modified_bessel_first_kind` below 0 and for an order below -1 (prim/fun, the files of
  * those names); these return `NaN` outside the domain and the limit at its edge, as every
  * function of `Real` does.
  *
  * The identities hold across every change of method: the Wronskians `J_{n+1} Y_n - J_n Y_{n+1} =
  * 2/(pi x)` and `I_n K_{n+1} + I_{n+1} K_n = 1/z` (DLMF 10.5.2 and 10.28.2) tie each function of
  * the first kind to the one of the second, computed apart, and a function wrong by a factor or
  * a sign in one method breaks them there. Each is held to `8 (n + 4) u` of its right-hand side:
  * a recurrence of `n` steps rounds `n` times, and the four factors once each or so.
  *
  * Two more hold what those bounds are too wide to see. Far up the forward recurrence of `J` and
  * `Y`, which is carried in two doubles, the Wronskian is held with no step counted. And where
  * the uniform expansion of `I` and `K` begins, each is held to the three-term recurrence
  * (DLMF 10.29.1) with the orders below, which another method computes.
  */
object BesselConventionsSuite extends SimpleIOSuite with Approx:

  private val NaN = Double.NaN
  private val Inf = Double.PositiveInfinity
  private val u = math.ulp(1.0) / 2.0

  private def order(n: Int, f: [A] => (Real[A], Int, A) => A): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], n, x(0))

  private def j(n: Int) = order(n, [A] => (r: Real[A], k: Int, x: A) => r.besselFirstKind(k, x))
  private def y(n: Int) = order(n, [A] => (r: Real[A], k: Int, x: A) => r.besselSecondKind(k, x))

  private def i(n: Int) =
    order(n, [A] => (r: Real[A], k: Int, x: A) => r.modifiedBesselFirstKind(k, x))

  private def k(n: Int) =
    order(n, [A] => (r: Real[A], m: Int, x: A) => r.modifiedBesselSecondKind(m, x))

  private val logI: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = Real[A].logModifiedBesselFirstKind(x(0), x(1))

  /** The value and gradient on the tape. */
  private def tape(f: DiffFn, x: Double*): (Double, IArray[Double]) =
    val result = Reverse.valueAndGradient(f, IArray.from(x))
    (result.value, result.gradient)

  private def same(obtained: Double, expected: Double, clue: String) =
    check(sameIeee(obtained, expected), s"$clue: obtained $obtained, expected $expected")

  private def both(f: DiffFn, x: Double, value: Double, derivative: Double, clue: String) =
    val (v, g) = tape(f, x)
    same(v, value, s"$clue at $x").and(same(g(0), derivative, s"d/dx $clue at $x"))

  private def nanEverywhere(f: DiffFn, x: Double*): Expectations =
    val (value, gradient) = tape(f, x*)
    same(value, NaN, s"value at ${x.mkString(", ")}")
      .and(check(gradient.forall(_.isNaN), s"gradient at ${x.mkString(", ")}: ${gradient.toList}"))

  private def within(obtained: Double, expected: Double, units: Double, clue: String) =
    val bound = units * u * math.abs(expected)
    check(
      math.abs(obtained - expected) <= bound,
      s"$clue: obtained $obtained, expected $expected, |difference| " +
        s"${math.abs(obtained - expected)} > $bound"
    )

  // ---- domains ----------------------------------------------------------------------------------

  pureTest("Y and K are NaN, with a NaN derivative, below 0 and at NaN; J and I at NaN") {
    forEach(List(0, 1, 7, -2)) { n =>
      nanEverywhere(y(n), -1e-300)
        .and(nanEverywhere(y(n), -3.0))
        .and(nanEverywhere(y(n), Double.NegativeInfinity))
        .and(nanEverywhere(y(n), NaN))
        .and(nanEverywhere(k(n), -1e-300))
        .and(nanEverywhere(k(n), -3.0))
        .and(nanEverywhere(k(n), NaN))
        .and(nanEverywhere(j(n), NaN))
        .and(nanEverywhere(i(n), NaN))
    }
  }

  pureTest("log I is NaN below order -1, below z = 0, at an infinite order and at NaN") {
    nanEverywhere(logI, math.nextDown(-1.0), 2.0)
      .and(nanEverywhere(logI, -3.0, 2.0))
      .and(nanEverywhere(logI, 1.5, -1e-300))
      .and(nanEverywhere(logI, Inf, 2.0))
      .and(nanEverywhere(logI, NaN, 2.0))
      .and(nanEverywhere(logI, 1.5, NaN))
  }

  // ---- edges ------------------------------------------------------------------------------------

  pureTest("at 0, J_0 = I_0 = 1 and the other orders are 0; J_1' = I_1' = 1/2, the others 0") {
    both(j(0), 0.0, 1.0, 0.0, "J_0")
      .and(both(i(0), 0.0, 1.0, 0.0, "I_0"))
      .and(both(j(1), 0.0, 0.0, 0.5, "J_1"))
      .and(both(i(1), 0.0, 0.0, 0.5, "I_1"))
      .and(both(j(-1), 0.0, 0.0, -0.5, "J_-1"))
      .and(both(i(-1), 0.0, 0.0, 0.5, "I_-1"))
      .and(both(j(2), 0.0, 0.0, 0.0, "J_2"))
      .and(both(i(2), 0.0, 0.0, 0.0, "I_2"))
      .and(both(j(40), 0.0, 0.0, 0.0, "J_40"))
      .and(both(i(40), 0.0, 0.0, 0.0, "I_40"))
  }

  pureTest("at 0, Y_n is -Inf rising and K_n is +Inf falling; an odd negative order turns Y") {
    forEach(List(0, 1, 2, 9, 60)) { n =>
      both(y(n), 0.0, -Inf, Inf, s"Y_$n").and(both(k(n), 0.0, Inf, -Inf, s"K_$n"))
    }.and(both(y(-1), 0.0, Inf, -Inf, "Y_-1"))
      .and(both(y(-2), 0.0, -Inf, Inf, "Y_-2"))
      .and(both(k(-1), 0.0, Inf, -Inf, "K_-1"))
  }

  pureTest("at +Inf, J, Y and K are 0 with a derivative of 0, and I is +Inf with one of +Inf") {
    forEach(List(0, 1, 6)) { n =>
      val (vj, gj) = tape(j(n), Inf)
      val (vy, gy) = tape(y(n), Inf)
      val (vk, gk) = tape(k(n), Inf)
      check(vj == 0.0 && gj(0) == 0.0, s"J_$n at +Inf: $vj, ${gj(0)}")
        .and(check(vy == 0.0 && gy(0) == 0.0, s"Y_$n at +Inf: $vy, ${gy(0)}"))
        .and(check(vk == 0.0 && gk(0) == 0.0, s"K_$n at +Inf: $vk, ${gk(0)}"))
        .and(both(i(n), Inf, Inf, Inf, s"I_$n"))
    }.and(both(i(3), Double.NegativeInfinity, -Inf, Inf, "I_3 at -Inf"))
      .and(both(i(2), Double.NegativeInfinity, Inf, -Inf, "I_2 at -Inf"))
  }

  pureTest("an order far above the argument: J and I are 0, Y is -Inf and K is +Inf") {
    both(j(400), 2.0, 0.0, 0.0, "J_400")
      .and(both(i(400), 2.0, 0.0, 0.0, "I_400"))
      .and(both(y(400), 2.0, -Inf, Inf, "Y_400"))
      .and(both(k(400), 2.0, Inf, -Inf, "K_400"))
      .and(both(j(Int.MaxValue), 1e5, 0.0, 0.0, "J of the largest order"))
      .and(both(i(Int.MinValue), 1e5, 0.0, 0.0, "I of the least order"))
      .and(both(k(Int.MaxValue), 1e5, Inf, -Inf, "K of the largest order"))
  }

  pureTest("log I at z = 0: 0 at order 0, -Inf above it, +Inf between -1 and 0") {
    val (zero, dZero) = tape(logI, 0.0, 0.0)
    val (above, dAbove) = tape(logI, 2.5, 0.0)
    val (below, dBelow) = tape(logI, -0.5, 0.0)
    val (least, dLeast) = tape(logI, -1.0, 0.0)
    same(zero, 0.0, "log I_0(0)")
      .and(same(dZero(0), -Inf, "d/dv log I_0(0): -K_0/I_0"))
      .and(same(dZero(1), 0.0, "d/dz log I_0(0)"))
      .and(same(above, -Inf, "log I_2.5(0)"))
      .and(same(dAbove(0), -Inf, "d/dv log I_2.5(0)"))
      .and(same(dAbove(1), Inf, "d/dz log I_2.5(0)"))
      .and(same(below, Inf, "log I_-0.5(0)"))
      .and(same(dBelow(0), -Inf, "d/dv log I_-0.5(0)"))
      .and(same(dBelow(1), -Inf, "d/dz log I_-0.5(0)"))
      .and(same(least, -Inf, "log I_-1(0), which is log I_1(0)"))
      .and(same(dLeast(1), Inf, "d/dz log I_-1(0)"))
  }

  pureTest("log I at z = +Inf is +Inf, growing as z: d/dz is 1 and d/dv is 0") {
    val (value, gradient) = tape(logI, 2.5, Inf)
    same(value, Inf, "log I_2.5(+Inf)")
      .and(check(gradient(0) == 0.0, s"d/dv: ${gradient(0)}"))
      .and(same(gradient(1), 1.0, "d/dz"))
  }

  // ---- symmetries -------------------------------------------------------------------------------

  pureTest("a negative order: J_-n = (-1)^n J_n, Y_-n = (-1)^n Y_n, I_-n = I_n, K_-n = K_n") {
    forEach(for n <- List(1, 2, 5, 12, 31); x <- List(1e-7, 0.4, 3.0, 26.0, 400.0) yield (n, x)) {
      (n, x) =>
        val sign = if n % 2 == 0 then 1.0 else -1.0
        def mirrors(f: Int => DiffFn, s: Double, name: String) =
          val (v, g) = tape(f(n), x)
          val (w, h) = tape(f(-n), x)
          same(w, s * v, s"${name}_-$n($x)").and(same(h(0), s * g(0), s"${name}_-$n'($x)"))
        mirrors(j, sign, "J")
          .and(mirrors(y, sign, "Y"))
          .and(mirrors(i, 1.0, "I"))
          .and(mirrors(k, 1.0, "K"))
    }
  }

  pureTest("a negative argument: J_n(-x) = (-1)^n J_n(x) and I_n(-z) = (-1)^n I_n(z)") {
    forEach(for n <- List(0, 1, 2, 5, 12); x <- List(1e-7, 0.4, 3.0, 26.0, 400.0) yield (n, x)) {
      (n, x) =>
        val sign = if n % 2 == 0 then 1.0 else -1.0
        def mirrors(f: Int => DiffFn, name: String) =
          val (v, g) = tape(f(n), x)
          val (w, h) = tape(f(n), -x)
          same(w, sign * v, s"${name}_$n(-$x)").and(same(h(0), -sign * g(0), s"${name}_$n'(-$x)"))
        mirrors(j, "J").and(mirrors(i, "I"))
    }
  }

  // ---- closed forms -----------------------------------------------------------------------------

  pureTest("I_1/2(z) = sqrt(2/(pi z)) sinh z and I_-1/2(z) = sqrt(2/(pi z)) cosh z, in logs") {
    forEach(List(1e-6, 0.3, 2.0, 11.0, 29.0, 31.0, 250.0)) { z =>
      val (plus, dPlus) = tape(logI, 0.5, z)
      val (minus, dMinus) = tape(logI, -0.5, z)
      // log sinh z and log cosh z without overflow, from exp(-2z).
      val logSinh =
        if z < 1.0 then math.log(math.sinh(z)) else z + math.log(-math.expm1(-2.0 * z) / 2.0)
      val logCosh = z + math.log1p(math.exp(-2.0 * z)) - math.log(2.0)
      val prefix = 0.5 * math.log(2.0 / (math.Pi * z))
      val bound = 1e-14 * (1.0 + math.abs(prefix) + z)
      check(math.abs(plus - (prefix + logSinh)) <= bound, s"log I_1/2($z): $plus")
        .and(check(math.abs(minus - (prefix + logCosh)) <= bound, s"log I_-1/2($z): $minus"))
        .and(closeRel(dPlus(1), 1.0 / math.tanh(z) - 0.5 / z, 1e-13, s"d/dz log I_1/2($z)"))
        .and(closeRel(dMinus(1), math.tanh(z) - 0.5 / z, 1e-13, s"d/dz log I_-1/2($z)"))
    }
  }

  // ---- identities -------------------------------------------------------------------------------

  private val orders = List(0, 1, 2, 7, 15, 19, 20, 21, 40, 120)

  pureTest("the Wronskian J_{n+1} Y_n - J_n Y_{n+1} = 2/(pi x), across every change of method") {
    val points =
      List(1e-6, 9e-6, 1.1e-5, 0.5, 3.0, 24.9, 25.1, 60.0, 99.0, 101.0, 300.0, 5000.0, 3e5)
    forEach(for n <- orders; x <- points yield (n, x)) { (n, x) =>
      val (j0, j1) = (tape(j(n), x)._1, tape(j(n + 1), x)._1)
      val (y0, y1) = (tape(y(n), x)._1, tape(y(n + 1), x)._1)
      // Where J has underflowed or Y overflowed, the product says nothing.
      if j0 == 0.0 || j1 == 0.0 || y0.isInfinite || y1.isInfinite then success
      else
        within(
          j1 * y0 - j0 * y1,
          2.0 / (math.Pi * x),
          8.0 * (n + 4),
          s"Wronskian of J, Y at ($n, $x)"
        )
    }
  }

  pureTest("the Wronskian I_n K_{n+1} + I_{n+1} K_n = 1/z, across every change of method") {
    val points = List(1e-6, 0.5, 0.99, 1.01, 4.9, 5.1, 19.0, 21.0, 29.9, 30.1, 180.0, 400.0, 690.0)
    forEach(for n <- orders; z <- points yield (n, z)) { (n, z) =>
      val (i0, i1) = (tape(i(n), z)._1, tape(i(n + 1), z)._1)
      val (k0, k1) = (tape(k(n), z)._1, tape(k(n + 1), z)._1)
      if i0 == 0.0 || i1 == 0.0 || k0.isInfinite || k1.isInfinite then success
      else within(i0 * k1 + i1 * k0, 1.0 / z, 8.0 * (n + 4), s"Wronskian of I, K at ($n, $z)")
    }
  }

  pureTest("far up the forward recurrence the Wronskian of J and Y still holds, to 32 u") {
    // An order of nine tenths of the argument is that many steps of the recurrence from Hankel's
    // orders 0 and 1. Carried in two doubles, their rounding does not add up with the steps, so
    // the bound is the other Wronskian's with no step counted: 8 (0 + 4) u.
    forEach(List(100.0, 1500.0, 30000.0, 2e5)) { x =>
      val n = (0.9 * x).toInt
      val (j0, j1) = (tape(j(n), x)._1, tape(j(n + 1), x)._1)
      val (y0, y1) = (tape(y(n), x)._1, tape(y(n + 1), x)._1)
      within(j1 * y0 - j0 * y1, 2.0 / (math.Pi * x), 32.0, s"Wronskian of J, Y at ($n, $x)")
    }
  }

  pureTest("where the uniform expansion begins it meets the recurrence from the orders below") {
    // K_20 = K_18 + (38/z) K_19 and I_m = I_{m+2} + (2(m + 1)/z) I_{m+1} (DLMF 10.29.1), every
    // term positive. K_20 is the uniform expansion's from z = 5, and K_18 and K_19 the recurrence
    // from K_0 and K_1. I_20 and I_21 are the uniform expansion's, and I_19 the series below 30
    // and Hankel's expansion from 180.5; between the two it is the uniform expansion's as well,
    // where the series, hundreds of terms long, was 42 units off at 150. I_8 and I_9 are the
    // uniform expansion's between 30 and 32, where I_7 is Hankel's. Three values within a few
    // units of roundoff each: 16 u.
    val everywhere =
      List(5.1, 5.9, 8.5, 10.8, 15.6, 21.5, 25.3, 29.9, 31.0, 60.0, 150.0, 181.0, 400.0, 650.0)
    val second = forEach(everywhere) { z =>
      val below = tape(k(18), z)._1 + (38.0 / z) * tape(k(19), z)._1
      within(tape(k(20), z)._1, below, 16.0, s"K_20($z)")
    }
    val first = forEach(everywhere) { z =>
      val above = tape(i(21), z)._1 + (40.0 / z) * tape(i(20), z)._1
      within(tape(i(19), z)._1, above, 16.0, s"I_19($z)")
    }
    val corner = forEach(List(30.0, 30.7, 31.4, 31.9)) { z =>
      val above = tape(i(9), z)._1 + (16.0 / z) * tape(i(8), z)._1
      within(tape(i(7), z)._1, above, 16.0, s"I_7($z)")
    }
    second.and(first).and(corner)
  }

  pureTest(
    "the derivatives are the neighbours': J_0' = -J_1, Y_0' = -Y_1, I_0' = I_1, K_0' = -K_1"
  ) {
    forEach(List(1e-6, 0.3, 2.0, 11.0, 24.0, 26.0, 31.0, 250.0)) { x =>
      same(tape(j(0), x)._2(0), -tape(j(1), x)._1, s"J_0'($x)")
        .and(same(tape(y(0), x)._2(0), -tape(y(1), x)._1, s"Y_0'($x)"))
        .and(same(tape(i(0), x)._2(0), tape(i(1), x)._1, s"I_0'($x)"))
        .and(same(tape(k(0), x)._2(0), -tape(k(1), x)._1, s"K_0'($x)"))
    }
  }

  pureTest("log I of an integer order is the logarithm of I_n, and its d/dz is I_n'/I_n") {
    forEach(for n <- List(0, 1, 3, 12, 19, 20, 45); z <- List(1e-3, 0.7, 4.0, 29.0, 33.0, 300.0)
    yield (n, z)) { (n, z) =>
      val (value, gradient) = tape(i(n), z)
      val (log, dLog) = tape(logI, n.toDouble, z)
      val scale = 1.0 + math.abs(log) + n + z
      check(
        math.abs(math.log(value) - log) <= 64.0 * u * scale,
        s"log I_$n($z): ${math.log(value)} against $log"
      ).and(within(gradient(0) / value, dLog(1), 256.0, s"I_$n'/I_$n at $z"))
    }
  }

  pureTest("d/dv log I_v agrees with a central difference in the order, to 1e-7") {
    val points = List(
      (0.3, 0.2),
      (0.0, 2.0),
      (2.5, 7.0),
      (6.0, 40.0),
      (19.5, 3.0),
      (20.5, 3.0),
      (33.0, 80.0),
      (-0.4, 1.5),
      (-1.0, 1.5),
      (-0.95, 35.0)
    )
    forEach(points) { (v, z) =>
      val h = 1e-6
      val up = if v - h < -1.0 then (tape(logI, v + 2 * h, z)._1 - tape(logI, v, z)._1) / (2 * h)
      else (tape(logI, v + h, z)._1 - tape(logI, v - h, z)._1) / (2 * h)
      val g = tape(logI, v, z)._2(0)
      // A one-sided difference at the edge of the domain is off by h times the second derivative.
      val tolerance = if v - h < -1.0 then 1e-4 else 1e-7
      check(
        math.abs(up - g) <= tolerance * math.max(1.0, math.abs(g)),
        s"d/dv log I_$v($z): $g against $up"
      )
    }
  }

  // --- log I_0(z) - z, for a density on the circle (docs/design.md, D-187) ----------------------

  // `log I0(z) - z` and `I1(z)/I0(z) - 1` are each the difference of two numbers of `z`, or of
  // two numbers of 1, in the functions above. From 30 they are formed from Hankel's expansion
  // with nothing subtracted: `-log(2 pi z)/2 + log(1 + 1/(8z) + 9/(128z²) + 225/(3072z³) + ...)`
  // and `-1/(2z) - 1/(8z²) - 1/(8z³) - 25/(128z^4) - ...` (DLMF 10.40.1, and the quotient of its
  // series for the orders 1 and 0).
  pureTest("the scaled logarithm of I_0: its edges, and its digits at a large argument") {
    val (atZero, slopeAtZero) = Bessel.logModifiedFirstKindZeroScaled(0.0)
    val (atInfinity, slopeAtInfinity) =
      Bessel.logModifiedFirstKindZeroScaled(Double.PositiveInfinity)
    val (below, slopeBelow) = Bessel.logModifiedFirstKindZeroScaled(-1e-300)
    val edges = check(atZero == 0.0 && slopeAtZero == -1.0, s"at 0: $atZero, slope $slopeAtZero")
      .and(
        check(
          atInfinity == Double.NegativeInfinity && slopeAtInfinity == 0.0,
          s"at +Inf: $atInfinity, slope $slopeAtInfinity"
        )
      )
      .and(check(below.isNaN && slopeBelow.isNaN, s"below 0: $below, slope $slopeBelow"))
      .and(check(Bessel.logModifiedFirstKindZeroScaled(NaN)._1.isNaN, "at NaN"))
    // Hankel's expansion (DLMF 10.40.1): `sqrt(2 pi z) exp(-z) I_0(z)` is the sum of `a_k / z^k`
    // with `a_k = a_(k-1) (2k - 1)² / (8k)`. Twenty terms leave 2e-20 at 31 and less above. The
    // points below 300 are where the function less its argument would lose two digits.
    val large = forEach(List(31.0, 40.0, 100.0, 200.0, 299.0, 1e4, 1e6, 1e8, 1e12, 1e300)) { z =>
      val r = 1.0 / z
      val terms = (1 to 20).toList.scanLeft(1.0)((a, k) =>
        a * (2.0 * k - 1.0) * (2.0 * k - 1.0) / (8.0 * k) * r
      )
      val sum = terms.sum
      val weighted = terms.zipWithIndex.map((a, k) => k * a).sum
      val value = -0.5 * math.log(2.0 * math.Pi * z) + math.log(sum)
      val slope = -0.5 * r - weighted * r / sum
      val (got, gotSlope) = Bessel.logModifiedFirstKindZeroScaled(z)
      check(
        math.abs(got - value) <= 4.0 * u * math.abs(value),
        s"log I0($z) - $z: $got, expected $value"
      ).and(
        check(
          math.abs(gotSlope - slope) <= 4.0 * u * math.abs(slope),
          s"I1/I0 - 1 at $z: $gotSlope, expected $slope"
        )
      )
    }
    // Across 30, against the function above less its argument, which is right to a rounding of
    // the argument there and no better.
    val join = forEach(List(1e-3, 0.5, 7.0, 29.0, Math.nextDown(30.0), 30.0, 31.0, 200.0)) { z =>
      val (value, _, ratio) = Bessel.logModifiedFirstKind(0.0, z)
      val (got, gotSlope) = Bessel.logModifiedFirstKindZeroScaled(z)
      check(
        math.abs(got - (value - z)) <= 4.0 * u * math.max(1.0, z),
        s"log I0($z) - $z: $got against ${value - z}"
      ).and(
        check(
          math.abs(gotSlope - (ratio - 1.0)) <= 8.0 * u,
          s"I1/I0 - 1 at $z: $gotSlope against ${ratio - 1.0}"
        )
      )
    }
    edges.and(large).and(join)
  }
