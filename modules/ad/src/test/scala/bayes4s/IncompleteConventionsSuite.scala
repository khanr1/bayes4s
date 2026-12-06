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

/** The incomplete gamma and beta functions of D-182 where mpmath's points do not reach: their
  * domains, their edges, the shapes where they have a closed form, and the identities that tie
  * them together.
  *
  * Stan's `gamma_p`, `inc_beta` and `inv_inc_beta` throw outside their domain
  * (prim/fun/gamma_p.hpp, inc_beta.hpp, inv_inc_beta.hpp); these return `NaN`, as every function
  * of `Real` does. At an edge of the domain the value is the limit, and so is each partial
  * derivative.
  *
  * The closed forms check the derivatives in the shapes against formulas nobody had to
  * differentiate numerically: `I_x(a, 1) = x^a` gives `x^a log x`, and `inv_inc_beta(a, 1, p) =
  * p^(1/a)` gives `-p^(1/a) log p / a²`. Values are held to 1e-14 and derivatives to 1e-13, far
  * below what a wrong term would do and above the rounding of a series of a few dozen terms. The
  * inverse's bounds grow as `1/a` below `a = 1`: `x^a` with `a = 0.01` hardly moves with `x`, and
  * one rounding of `p` moves the root a hundred times as far.
  */
object IncompleteConventionsSuite extends SimpleIOSuite with Approx:

  private val NaN = Double.NaN
  private val Inf = Double.PositiveInfinity
  private val u = math.ulp(1.0) / 2.0

  private def two(f: [A] => (Real[A], A, A) => A): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], x(0), x(1))

  private def three(f: [A] => (Real[A], A, A, A) => A): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], x(0), x(1), x(2))

  private val p = two([A] => (r: Real[A], a: A, z: A) => r.gammaP(a, z))
  private val q = two([A] => (r: Real[A], a: A, z: A) => r.gammaQ(a, z))
  private val ib = three([A] => (r: Real[A], a: A, b: A, x: A) => r.incBeta(a, b, x))
  private val iib = three([A] => (r: Real[A], a: A, b: A, p: A) => r.invIncBeta(a, b, p))

  /** The value and gradient on the tape. */
  private def tape(f: DiffFn, x: Double*): (Double, IArray[Double]) =
    val result = Reverse.valueAndGradient(f, IArray.from(x))
    (result.value, result.gradient)

  private def same(obtained: Double, expected: Double, clue: String) =
    check(sameIeee(obtained, expected), s"$clue: obtained $obtained, expected $expected")

  private def sameAll(obtained: IArray[Double], expected: Seq[Double], clue: String) =
    check(
      obtained.length == expected.length &&
        obtained.indices.forall(i => sameIeee(obtained(i), expected(i))),
      s"$clue: obtained ${obtained.mkString("(", ", ", ")")}, " +
        s"expected ${expected.mkString("(", ", ", ")")}"
    )

  private def nanEverywhere(f: DiffFn, x: Double*): Expectations =
    val (value, gradient) = tape(f, x*)
    same(value, NaN, s"value at ${x.mkString(", ")}")
      .and(check(gradient.forall(_.isNaN), s"gradient at ${x.mkString(", ")}: ${gradient.toList}"))

  // ---- domains ----------------------------------------------------------------------------------

  pureTest(
    "gamma_p and gamma_q are NaN, with NaN partials, unless a is positive and finite, z >= 0"
  ) {
    forEach(List(p, q)) { f =>
      nanEverywhere(f, 0.0, 1.0)
        .and(nanEverywhere(f, -1.0, 1.0))
        .and(nanEverywhere(f, Inf, 1.0))
        .and(nanEverywhere(f, NaN, 1.0))
        .and(nanEverywhere(f, 2.0, -1e-300))
        .and(nanEverywhere(f, 2.0, NaN))
    }
  }

  pureTest(
    "inc_beta and inv_inc_beta are NaN outside a, b positive and finite, x and p in [0, 1]"
  ) {
    forEach(List(ib, iib)) { f =>
      nanEverywhere(f, 0.0, 1.0, 0.5)
        .and(nanEverywhere(f, 1.0, -2.0, 0.5))
        .and(nanEverywhere(f, Inf, 1.0, 0.5))
        .and(nanEverywhere(f, 1.0, Inf, 0.5))
        .and(nanEverywhere(f, NaN, 1.0, 0.5))
        .and(nanEverywhere(f, 2.0, 3.0, -1e-300))
        .and(nanEverywhere(f, 2.0, 3.0, math.nextUp(1.0)))
        .and(nanEverywhere(f, 2.0, 3.0, NaN))
    }
  }

  // ---- edges ------------------------------------------------------------------------------------

  pureTest("at z = 0, P is 0 and Q is 1; dP/dz is +Inf, 1 or 0 as a < 1, = 1, > 1; d/da is 0") {
    sameAll(tape(p, 0.5, 0.0)._2, Seq(0.0, Inf), "P'(0.5, 0)")
      .and(sameAll(tape(p, 1.0, 0.0)._2, Seq(0.0, 1.0), "P'(1, 0)"))
      .and(sameAll(tape(p, 2.5, 0.0)._2, Seq(0.0, 0.0), "P'(2.5, 0)"))
      .and(same(tape(p, 2.5, 0.0)._1, 0.0, "P(2.5, 0)"))
      .and(same(tape(q, 2.5, 0.0)._1, 1.0, "Q(2.5, 0)"))
      .and(sameAll(tape(q, 0.5, 0.0)._2, Seq(0.0, Double.NegativeInfinity), "Q'(0.5, 0)"))
      .and(sameAll(tape(q, 2.5, 0.0)._2, Seq(0.0, 0.0), "Q'(2.5, 0)"))
  }

  pureTest("at z = +Inf, P is 1 and Q is 0, and every partial is 0") {
    same(tape(p, 3.0, Inf)._1, 1.0, "P(3, Inf)")
      .and(same(tape(q, 3.0, Inf)._1, 0.0, "Q(3, Inf)"))
      .and(sameAll(tape(p, 3.0, Inf)._2, Seq(0.0, 0.0), "P'(3, Inf)"))
      .and(sameAll(tape(q, 3.0, Inf)._2, Seq(0.0, 0.0), "Q'(3, Inf)"))
  }

  pureTest(
    "inc_beta is 0 at x = 0 and 1 at x = 1; d/dx is the density's limit; d/da and d/db are 0"
  ) {
    same(tape(ib, 2.0, 3.0, 0.0)._1, 0.0, "I_0")
      .and(same(tape(ib, 2.0, 3.0, 1.0)._1, 1.0, "I_1"))
      .and(sameAll(tape(ib, 0.5, 3.0, 0.0)._2, Seq(0.0, 0.0, Inf), "I'_0(0.5, 3)"))
      .and(sameAll(tape(ib, 1.0, 3.0, 0.0)._2, Seq(0.0, 0.0, 3.0), "I'_0(1, 3): 1/B(1, 3)"))
      .and(sameAll(tape(ib, 2.0, 3.0, 0.0)._2, Seq(0.0, 0.0, 0.0), "I'_0(2, 3)"))
      .and(sameAll(tape(ib, 2.0, 0.5, 1.0)._2, Seq(0.0, 0.0, Inf), "I'_1(2, 0.5)"))
      .and(sameAll(tape(ib, 2.0, 1.0, 1.0)._2, Seq(0.0, 0.0, 2.0), "I'_1(2, 1): 1/B(2, 1)"))
      .and(sameAll(tape(ib, 2.0, 3.0, 1.0)._2, Seq(0.0, 0.0, 0.0), "I'_1(2, 3)"))
  }

  pureTest("inv_inc_beta is 0 at p = 0 and 1 at p = 1; d/dp is 1 over the density's limit") {
    same(tape(iib, 2.0, 3.0, 0.0)._1, 0.0, "inv(2, 3, 0)")
      .and(same(tape(iib, 2.0, 3.0, 1.0)._1, 1.0, "inv(2, 3, 1)"))
      .and(sameAll(tape(iib, 0.5, 3.0, 0.0)._2, Seq(0.0, 0.0, 0.0), "inv'(0.5, 3, 0)"))
      .and(sameAll(tape(iib, 1.0, 4.0, 0.0)._2, Seq(0.0, 0.0, 0.25), "inv'(1, 4, 0): B(1, 4)"))
      .and(sameAll(tape(iib, 2.0, 3.0, 0.0)._2, Seq(0.0, 0.0, Inf), "inv'(2, 3, 0)"))
      .and(sameAll(tape(iib, 2.0, 0.5, 1.0)._2, Seq(0.0, 0.0, 0.0), "inv'(2, 0.5, 1)"))
      .and(sameAll(tape(iib, 2.0, 3.0, 1.0)._2, Seq(0.0, 0.0, Inf), "inv'(2, 3, 1)"))
  }

  // ---- closed forms -----------------------------------------------------------------------------

  pureTest("P(1, z) = 1 - exp(-z) and P(1/2, z) = erf(sqrt z), with their derivatives in z") {
    forEach(List(1e-8, 0.3, 1.0, 4.0, 30.0)) { z =>
      val (one, dOne) = tape(p, 1.0, z)
      val (half, dHalf) = tape(p, 0.5, z)
      closeRel(one, -math.expm1(-z), 1e-14, s"P(1, $z)")
        .and(closeRel(dOne(1), math.exp(-z), 1e-13, s"dP(1, $z)/dz"))
        .and(closeRel(half, Special.erf(math.sqrt(z)), 1e-14, s"P(1/2, $z)"))
        .and(closeRel(dHalf(1), math.exp(-z) / math.sqrt(math.Pi * z), 1e-13, s"dP(1/2, $z)/dz"))
    }
  }

  pureTest("I_x(a, 1) = x^a and I_x(1, b) = 1 - (1 - x)^b, with their derivatives in the shape") {
    forEach(List((0.3, 0.2), (2.5, 0.7), (40.0, 0.99), (0.01, 1e-5))) { (s, x) =>
      val (left, dLeft) = tape(ib, s, 1.0, x)
      val power = math.pow(x, s)
      // The mirror image at y = 1 - x, rounded; 1 - y is then exact, and is what I_y sees.
      val y = 1.0 - x
      val (right, dRight) = tape(ib, 1.0, s, y)
      val mirrored = math.pow(1.0 - y, s)
      closeRel(left, power, 1e-14, s"I_$x($s, 1)")
        .and(closeRel(dLeft(0), power * math.log(x), 1e-13, s"d/da I_$x($s, 1)"))
        .and(closeRel(dLeft(2), s * math.pow(x, s - 1.0), 1e-13, s"d/dx I_$x($s, 1)"))
        .and(closeRel(right, 1.0 - mirrored, 1e-14, s"I_$y(1, $s)"))
        .and(closeRel(dRight(1), -mirrored * math.log(1.0 - y), 1e-13, s"d/db I_$y(1, $s)"))
    }
  }

  pureTest("inv_inc_beta(a, 1, p) = p^(1/a), with its derivatives in a and p") {
    forEach(List((0.3, 0.2), (2.5, 0.7), (40.0, 1e-30), (0.01, 0.999))) { (a, pr) =>
      val (x, g) = tape(iib, a, 1.0, pr)
      val root = math.pow(pr, 1.0 / a)
      val growth = math.max(1.0, 1.0 / a)
      closeRel(x, root, 1e-14 * growth, s"inv($a, 1, $pr)")
        .and(
          closeRel(g(0), -root * math.log(pr) / (a * a), 1e-13 * growth, s"d/da inv($a, 1, $pr)")
        )
        .and(closeRel(g(2), root / (a * pr), 1e-13 * growth, s"d/dp inv($a, 1, $pr)"))
    }
  }

  // ---- identities -------------------------------------------------------------------------------

  pureTest("P + Q = 1 to four units of roundoff, and their partials are exact opposites") {
    val points = List((0.5, 0.2), (3.0, 2.0), (3.0, 4.5), (100.0, 95.0), (1e4, 1.01e4), (0.01, 9.0))
    forEach(points) { (a, z) =>
      val (vp, gp) = tape(p, a, z)
      val (vq, gq) = tape(q, a, z)
      check(math.abs(vp + vq - 1.0) <= 4.0 * u, s"P + Q - 1 at ($a, $z): ${vp + vq - 1.0}")
        .and(sameAll(gq, gp.toSeq.map(0.0 - _), s"Q' = -P' at ($a, $z)"))
    }
  }

  pureTest("I_x(a, b) + I_(1-x)(b, a) = 1 to four units of roundoff, where 1 - x is exact") {
    val points = List((2.0, 3.0, 0.5), (0.5, 7.0, 0.75), (300.0, 200.0, 0.625), (4.0, 0.2, 0.96875))
    forEach(points) { (a, b, x) =>
      val sum = Special.incBeta(a, b, x) + Special.incBeta(b, a, 1.0 - x)
      check(math.abs(sum - 1.0) <= 4.0 * u, s"I + J - 1 at ($a, $b, $x): ${sum - 1.0}")
    }
  }

  pureTest("inv_inc_beta finds the double next to the root: I at its neighbours brackets p") {
    val points = List(
      (0.5, 0.5, 0.25),
      (2.0, 3.0, 1e-10),
      (2.0, 3.0, 0.999999),
      (10.0, 10.0, 0.5),
      (0.1, 5.0, 0.3),
      (5.0, 0.1, 0.7),
      (1e4, 10.0, 0.5),
      (300.0, 3.0, 1e-200)
    )
    forEach(points) { (a, b, pr) =>
      val x = Special.invIncBeta(a, b, pr)
      val below = Special.incBeta(a, b, math.nextDown(x))
      val above = Special.incBeta(a, b, math.nextUp(x))
      val slack = 4.0 * u * pr
      check(
        below <= pr + slack && pr - slack <= above,
        s"inv($a, $b, $pr) = $x: I at its neighbours $below, $above"
      )
    }
  }

  pureTest("among the subnormals inv_inc_beta finds the double nearest the root, not nearest p") {
    // I_x(a, 1) = x^a. At (0.5, 1, 1e-160) the root is p², whose one rounding is the nearest
    // double; at (0.01, 1, 5e-4) it is about 8e-331, nearer 0 than the least double, though
    // I = x^0.01 is nearer p at the least double (5.8e-4) than at 0.
    val square = 1e-160 * 1e-160
    val (x, g) = tape(iib, 0.5, 1.0, 1e-160)
    check(x == square, s"inv(0.5, 1, 1e-160) = $x, not $square")
      .and(closeRel(g(2), 2.0e-160, 1e-14, "d/dp inv(0.5, 1, 1e-160) = 2p, at the root"))
      .and(check(Special.invIncBeta(0.01, 1.0, 5e-4) == 0.0, "inv(0.01, 1, 5e-4) is 0"))
      .and(
        check(Special.incBeta(0.01, 1.0, Double.MinPositiveValue) - 5e-4 < 5e-4, "x^a at 5e-324")
      )
  }

  // ---- the tape and Special ---------------------------------------------------------------------

  pureTest("each is one node on the tape, besides its inputs") {
    check(Reverse.nodeCount(p, IArray(2.0, 1.5)) == 3, "gamma_p")
      .and(check(Reverse.nodeCount(q, IArray(2.0, 1.5)) == 3, "gamma_q"))
      .and(check(Reverse.nodeCount(ib, IArray(2.0, 3.0, 0.4)) == 4, "inc_beta"))
      .and(check(Reverse.nodeCount(iib, IArray(2.0, 3.0, 0.4)) == 4, "inv_inc_beta"))
  }

  pureTest("Special's functions are the Double interpreter's, to the bit") {
    val r = Real[Double]
    val points = List((0.5, 0.2, 0.1), (3.0, 2.0, 0.6), (40.0, 35.0, 0.9), (1e-3, 4.0, 0.5))
    forEach(points) { (a, b, x) =>
      same(r.gammaP(a, b), Special.gammaP(a, b), s"gamma_p($a, $b)")
        .and(same(r.gammaQ(a, b), Special.gammaQ(a, b), s"gamma_q($a, $b)"))
        .and(same(r.incBeta(a, b, x), Special.incBeta(a, b, x), s"inc_beta($a, $b, $x)"))
        .and(same(r.invIncBeta(a, b, x), Special.invIncBeta(a, b, x), s"inv_inc_beta($a, $b, $x)"))
    }
  }
