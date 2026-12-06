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
import weaver.SimpleIOSuite

/** What the functions of D-181 do where mpmath cannot say: at a kink, on a tie, at an infinity, on
  * `NaN`, on an empty vector, outside the domain. Each convention is Stan Math's, read from the
  * file named beside it (`stan/math/prim/fun/` or `rev/fun/`, develop branch, December 2026), or a
  * limit stated where Stan throws and this library, whose functions are total, returns a value.
  */
object ScalarConventionsSuite extends SimpleIOSuite with Approx:

  private val NaN = Double.NaN
  private val Inf = Double.PositiveInfinity

  private def one(f: [A] => (Real[A], A) => A): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], x(0))

  private def two(f: [A] => (Real[A], A, A) => A): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], x(0), x(1))

  private def vec(f: [A] => (Real[A], IArray[A]) => A): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], x)

  /** The value and gradient on the tape, which must also be Double's value, to the bit. */
  private def tape(f: DiffFn, x: Double*): (Double, IArray[Double]) =
    val result = Reverse.valueAndGradient(f, IArray.from(x))
    (result.value, result.gradient)

  private def same(obtained: Double, expected: Double, clue: String) =
    check(sameIeee(obtained, expected), s"$clue: obtained $obtained, expected $expected")

  private def sameAll(obtained: IArray[Double], expected: Seq[Double], clue: String) =
    check(
      obtained.length == expected.length &&
        obtained.indices.forall(i => sameIeee(obtained(i), expected(i))),
      s"$clue: obtained ${obtained.mkString("(", ", ", ")")}, expected ${expected.mkString("(", ", ", ")")}"
    )

  // ---- step-like functions (prim/fun/step.hpp, int_step.hpp; rev/fun/floor.hpp, round.hpp) ------

  pureTest("step is 0 below zero and 1 otherwise, NaN included; int_step is 1 above zero only") {
    val r = Real[Double]
    same(r.step(-1.0), 0.0, "step(-1)")
      .and(same(r.step(0.0), 1.0, "step(0)"))
      .and(same(r.step(-0.0), 1.0, "step(-0)"))
      .and(same(r.step(NaN), 1.0, "step(NaN): NaN < 0 is false"))
      .and(check(r.intStep(0.0) == 0, "int_step(0) is 0"))
      .and(check(r.intStep(NaN) == 0, "int_step(NaN) is 0"))
      .and(check(r.intStep(1e-300) == 1, "int_step(1e-300) is 1"))
      .and(check(r.intStep(-2.0) == 0, "int_step(-2) is 0"))
  }

  pureTest("step, floor, ceil, round and trunc have no derivative and cost no edge") {
    val fs = List(
      "step" -> one([A] => (r: Real[A], a: A) => r.step(a)),
      "floor" -> one([A] => (r: Real[A], a: A) => r.floor(a)),
      "ceil" -> one([A] => (r: Real[A], a: A) => r.ceil(a)),
      "round" -> one([A] => (r: Real[A], a: A) => r.round(a)),
      "trunc" -> one([A] => (r: Real[A], a: A) => r.trunc(a))
    )
    forEach(fs) { (name, f) =>
      sameAll(tape(f, 2.3)._2, Seq(0.0), s"$name'(2.3)")
        .and(check(Reverse.nodeCount(f, IArray(2.3)) == 2, s"$name: the input and one constant"))
    }
  }

  pureTest("round halves away from zero, as C's round, and keeps the sign of zero") {
    val r = Real[Double]
    same(r.round(2.5), 3.0, "round(2.5)")
      .and(same(r.round(-2.5), -3.0, "round(-2.5)"))
      .and(same(r.round(0.49999999999999994), 0.0, "round(0.49999999999999994)"))
      .and(same(r.round(-0.4), -0.0, "round(-0.4)"))
      .and(same(r.round(4503599627370497.0), 4503599627370497.0, "round(2^52 + 1)"))
      .and(same(r.round(Inf), Inf, "round(Inf)"))
      .and(same(r.round(NaN), NaN, "round(NaN)"))
      .and(same(r.trunc(-2.7), -2.0, "trunc(-2.7)"))
  }

  // ---- branching on the value (rev/fun/fabs.hpp, fmin.hpp, fmax.hpp, fdim.hpp, fmod.hpp) -------

  pureTest("abs passes the gradient's sign, gives 0 at zero, and NaN at NaN") {
    val f = one([A] => (r: Real[A], a: A) => r.abs(a))
    sameAll(tape(f, -3.0)._2, Seq(-1.0), "abs'(-3)")
      .and(sameAll(tape(f, 0.0)._2, Seq(0.0), "abs'(0)"))
      .and(same(tape(f, -0.0)._1, 0.0, "abs(-0) is +0"))
      .and(sameAll(tape(f, NaN)._2, Seq(NaN), "abs'(NaN)"))
  }

  pureTest(
    "fmin and fmax return the other argument on NaN, the second on a tie, and its gradient"
  ) {
    val fmin = two([A] => (r: Real[A], a: A, b: A) => r.fmin(a, b))
    val fmax = two([A] => (r: Real[A], a: A, b: A) => r.fmax(a, b))
    sameAll(tape(fmin, NaN, 1.0)._2, Seq(0.0, 1.0), "fmin(NaN, 1) is 1")
      .and(sameAll(tape(fmin, 1.0, NaN)._2, Seq(1.0, 0.0), "fmin(1, NaN) is 1"))
      .and(same(tape(fmin, NaN, NaN)._1, NaN, "fmin(NaN, NaN)"))
      .and(sameAll(tape(fmin, NaN, NaN)._2, Seq(NaN, NaN), "fmin'(NaN, NaN)"))
      .and(sameAll(tape(fmin, 2.0, 2.0)._2, Seq(0.0, 1.0), "fmin(2, 2) is the second"))
      .and(sameAll(tape(fmax, 2.0, 2.0)._2, Seq(0.0, 1.0), "fmax(2, 2) is the second"))
      .and(sameAll(tape(fmax, NaN, -1.0)._2, Seq(0.0, 1.0), "fmax(NaN, -1) is -1"))
  }

  pureTest(
    "fdim is a constant 0 where a <= b, and a - b with its gradient elsewhere, NaN included"
  ) {
    val f = two([A] => (r: Real[A], a: A, b: A) => r.fdim(a, b))
    sameAll(tape(f, 2.0, 2.0)._2, Seq(0.0, 0.0), "fdim'(2, 2)")
      .and(same(tape(f, 2.0, 2.0)._1, 0.0, "fdim(2, 2)"))
      .and(same(tape(f, NaN, 1.0)._1, NaN, "fdim(NaN, 1)"))
      .and(sameAll(tape(f, NaN, 1.0)._2, Seq(1.0, -1.0), "fdim'(NaN, 1)"))
  }

  pureTest("fmod truncates, as C's fmod, and its derivative in b is -trunc(a/b)") {
    val f = two([A] => (r: Real[A], a: A, b: A) => r.fmod(a, b))
    same(tape(f, -7.5, 2.0)._1, -1.5, "fmod(-7.5, 2)")
      .and(sameAll(tape(f, -7.5, 2.0)._2, Seq(1.0, 3.0), "fmod'(-7.5, 2)"))
      .and(sameAll(tape(f, 7.5, 2.0)._2, Seq(1.0, -3.0), "fmod'(7.5, 2)"))
      .and(same(tape(f, 1.0, 0.0)._1, NaN, "fmod(1, 0)"))
  }

  // ---- the elementary functions at their edges ---------------------------------------------------

  pureTest("lmultiply(0, 0) is 0, with Stan's partials log(0) and 0/0 (rev/fun/lmultiply.hpp)") {
    val f = two([A] => (r: Real[A], a: A, b: A) => r.lmultiply(a, b))
    same(tape(f, 0.0, 0.0)._1, 0.0, "lmultiply(0, 0)")
      .and(sameAll(tape(f, 0.0, 0.0)._2, Seq(Double.NegativeInfinity, NaN), "lmultiply'(0, 0)"))
      .and(same(tape(f, 0.0, 2.0)._1, 0.0, "lmultiply(0, 2)"))
  }

  pureTest("hypot's partials at the origin are 0/0, as Stan's (rev/fun/hypot.hpp)") {
    val f = two([A] => (r: Real[A], a: A, b: A) => r.hypot(a, b))
    same(tape(f, 0.0, 0.0)._1, 0.0, "hypot(0, 0)")
      .and(sameAll(tape(f, 0.0, 0.0)._2, Seq(NaN, NaN), "hypot'(0, 0)"))
  }

  pureTest("fma rounds once") {
    // 0.1 * 10 - 1 is 5.551115123125783e-17 exactly; rounding the product first gives 0.
    same(Real[Double].fma(0.1, 10.0, -1.0), 5.551115123125783e-17, "fma(0.1, 10, -1)")
  }

  pureTest("the inverse hyperbolic functions and the inverse trigonometric ones at their edges") {
    val r = Real[Double]
    same(r.atanh(1.0), Inf, "atanh(1)")
      .and(same(r.atanh(-1.0), Double.NegativeInfinity, "atanh(-1)"))
      .and(same(r.atanh(1.5), NaN, "atanh(1.5)"))
      .and(same(r.acosh(1.0), 0.0, "acosh(1)"))
      .and(same(r.acosh(0.5), NaN, "acosh(0.5)"))
      .and(same(r.acosh(Inf), Inf, "acosh(Inf)"))
      .and(same(r.asinh(Double.NegativeInfinity), Double.NegativeInfinity, "asinh(-Inf)"))
      .and(same(r.asinh(-0.0), -0.0, "asinh(-0)"))
      .and(same(r.asin(1.5), NaN, "asin(1.5)"))
  }

  // ---- the normal distribution and its relatives -------------------------------------------------

  pureTest("Phi_approx is 0 below -21.6 and 1 above 7.1, as Stan's documentation states") {
    val r = Real[Double]
    same(r.phiApprox(-22.0), 0.0, "Phi_approx(-22)")
      .and(same(r.phiApprox(7.2), 1.0, "Phi_approx(7.2)"))
  }

  pureTest("the quantiles at the ends of their domain, and outside it") {
    val r = Real[Double]
    same(r.invErfc(0.0), Inf, "inv_erfc(0)")
      .and(same(r.invErfc(2.0), Double.NegativeInfinity, "inv_erfc(2)"))
      .and(same(r.invErfc(1.0), 0.0, "inv_erfc(1)"))
      .and(same(r.invErfc(2.5), NaN, "inv_erfc(2.5)"))
      .and(same(r.invErfc(-0.5), NaN, "inv_erfc(-0.5)"))
      .and(same(r.stdNormalLogQf(0.0), Inf, "std_normal_log_qf(0)"))
      .and(same(r.stdNormalLogQf(Double.NegativeInfinity), Double.NegativeInfinity, "at -Inf"))
      .and(same(r.stdNormalLogQf(0.5), NaN, "std_normal_log_qf(0.5)"))
      .and(same(r.invPhi(0.5), 0.0, "inv_Phi(0.5)"))
  }

  pureTest("std_normal_log_qf is inv_Phi of exp(lp) wherever exp(lp) keeps its digits") {
    val r = Real[Double]
    forEach(List(-700.0, -30.0, -3.0, math.log(0.3), math.log(0.5), -0.1, -1e-3)) { lp =>
      closeRel(
        r.stdNormalLogQf(lp),
        r.invPhi(math.exp(lp)),
        1e-14 * math.max(1.0, math.abs(r.invPhi(math.exp(lp)))),
        s"std_normal_log_qf($lp)"
      )
    }
  }

  pureTest("log_inv_logit_diff at x = +Inf is -log1p_exp(y) (prim/fun/log_inv_logit_diff.hpp)") {
    same(
      Real[Double].logInvLogitDiff(Inf, 0.5),
      -LogExp.log1pExp(0.5),
      "log_inv_logit_diff(Inf, 0.5)"
    )
  }

  pureTest(
    "log_diff_exp: -Inf where a = b, a where b = -Inf with gradient (1, 0); NaN where a < b"
  ) {
    val f = two([A] => (r: Real[A], a: A, b: A) => r.logDiffExp(a, b))
    same(tape(f, 1.0, 1.0)._1, Double.NegativeInfinity, "log_diff_exp(1, 1)")
      .and(same(tape(f, 1.5, Double.NegativeInfinity)._1, 1.5, "log_diff_exp(1.5, -Inf)"))
      .and(sameAll(tape(f, 1.5, Double.NegativeInfinity)._2, Seq(1.0, -0.0), "its gradient"))
      .and(same(tape(f, 0.0, 1.0)._1, NaN, "log_diff_exp(0, 1)"))
  }

  pureTest("log_mix with theta at 0 or 1 is the other density alone; outside [0, 1] it is NaN") {
    val r = Real[Double]
    same(r.logMix(1.0, -1.0, -2.0), -1.0, "log_mix(1, -1, -2)")
      .and(same(r.logMix(0.0, -1.0, -2.0), -2.0, "log_mix(0, -1, -2)"))
      .and(same(r.logMix(1.5, -1.0, -2.0), NaN, "log_mix(1.5, -1, -2)"))
  }

  // ---- gamma and its relatives -------------------------------------------------------------------

  pureTest("tgamma is NaN at its poles; trigamma is +Inf there, where both limits are +Inf") {
    val r = Real[Double]
    forEach(List(0.0, -1.0, -2.0, -50.0)) { x =>
      same(r.tgamma(x), NaN, s"tgamma($x)").and(same(r.trigamma(x), Inf, s"trigamma($x)"))
    }.and(same(r.tgamma(171.7), Inf, "tgamma(171.7) overflows"))
      .and(same(r.trigamma(Inf), 0.0, "trigamma(Inf)"))
  }

  pureTest("lchoose: 0 at k = 0, Stan's domain n >= -1, k >= -1, n - k >= -1, NaN outside") {
    val f = two([A] => (r: Real[A], n: A, k: A) => r.lchoose(n, k))
    same(tape(f, 7.5, 0.0)._1, 0.0, "lchoose(7.5, 0)")
      .and(same(tape(f, -1.5, 0.5)._1, NaN, "lchoose(-1.5, 0.5)"))
      .and(same(tape(f, 3.0, 5.0)._1, NaN, "lchoose(3, 5)"))
      .and(same(tape(f, 3.0, -1.5)._1, NaN, "lchoose(3, -1.5)"))
  }

  pureTest("the factorials: n < 0 or x NaN is NaN; the log ones need x > 0") {
    val r = Real[Double]
    same(r.fallingFactorial(3.0, -1), NaN, "falling_factorial(3, -1)")
      .and(same(r.risingFactorial(NaN, 2), NaN, "rising_factorial(NaN, 2)"))
      .and(same(r.fallingFactorial(4.0, 0), 1.0, "falling_factorial(4, 0)"))
      .and(same(r.logFallingFactorial(0.0, 1.0), NaN, "log_falling_factorial(0, 1)"))
      .and(same(r.logRisingFactorial(-2.0, 1.0), NaN, "log_rising_factorial(-2, 1)"))
  }

  pureTest("choose is Stan's: 0 when k > n, an error value when negative or beyond an Int") {
    check(Special.choose(5, 2) == Right(10), "choose(5, 2)")
      .and(check(Special.choose(2, 5) == Right(0), "choose(2, 5)"))
      .and(check(Special.choose(33, 16) == Right(1166803110), "choose(33, 16)"))
      .and(check(Special.choose(0, 0) == Right(1), "choose(0, 0)"))
      .and(check(Special.choose(-1, 2).isLeft, "choose(-1, 2)"))
      .and(check(Special.choose(3, -2).isLeft, "choose(3, -2)"))
      .and(check(Special.choose(34, 17).isLeft, "choose(34, 17) = 2333606220 > Int.MaxValue"))
  }

  // ---- Lambert W and Owen's T --------------------------------------------------------------------

  pureTest("Lambert W at its branch point, at its ends, and outside its domain") {
    val r = Real[Double]
    val branch = -math.exp(-1.0)
    same(r.lambertW0(branch), -1.0, "W0(-1/e) is the branch point")
      .and(same(r.lambertWm1(branch), -1.0, "W-1(-1/e)"))
      .and(same(r.lambertW0(math.nextDown(branch)), NaN, "W0 below -1/e"))
      .and(same(r.lambertW0(0.0), 0.0, "W0(0)"))
      .and(same(r.lambertW0(Inf), Inf, "W0(Inf)"))
      .and(same(r.lambertWm1(0.0), Double.NegativeInfinity, "W-1(0)"))
      .and(same(r.lambertWm1(1e-10), NaN, "W-1 above 0"))
  }

  pureTest("W0 has derivative 1 at 0 and an infinite one at the branch point") {
    val f = one([A] => (r: Real[A], a: A) => r.lambertW0(a))
    sameAll(tape(f, 0.0)._2, Seq(1.0), "W0'(0)")
      .and(sameAll(tape(f, -math.exp(-1.0))._2, Seq(Inf), "W0'(-1/e)"))
  }

  pureTest(
    "Owen's T in closed form: T(h, 0) = 0, T(0, a) = atan(a)/(2 pi), T(h, Inf) = Phi(-|h|)/2"
  ) {
    val r = Real[Double]
    forEach(List(0.3, 1.0, 4.0)) { h =>
      same(r.owensT(h, 0.0), 0.0, s"T($h, 0)")
        .and(closeRel(r.owensT(h, Inf), 0.5 * Special.phi(-h), 1e-15, s"T($h, Inf)"))
    }.and(forEach(List(0.2, 1.0, 7.0, -3.0)) { a =>
      closeRel(r.owensT(0.0, a), math.atan(a) / (2.0 * math.Pi), 1e-15, s"T(0, $a)")
    })
  }

  // ---- functions of a vector ---------------------------------------------------------------------

  pureTest("on an empty vector: max -Inf, min +Inf, prod 1, mean NaN; on one element, variance 0") {
    val r = Real[Double]
    val empty = IArray.empty[Double]
    same(r.max(empty), Double.NegativeInfinity, "max()")
      .and(same(r.min(empty), Inf, "min()"))
      .and(same(r.prod(empty), 1.0, "prod()"))
      .and(same(r.mean(empty), NaN, "mean()"))
      .and(same(r.variance(IArray(2.0)), 0.0, "variance(2)"))
      .and(same(r.sd(IArray(2.0)), 0.0, "sd(2)"))
      .and(same(r.variance(empty), NaN, "variance()"))
  }

  pureTest("max and min pass the gradient to the first extreme element, and NaN propagates") {
    val f = vec([A] => (r: Real[A], x: IArray[A]) => r.max(x))
    val g = vec([A] => (r: Real[A], x: IArray[A]) => r.min(x))
    sameAll(tape(f, 1.0, 3.0, 3.0)._2, Seq(0.0, 1.0, 0.0), "max'(1, 3, 3)")
      .and(sameAll(tape(g, 1.0, -3.0, -3.0)._2, Seq(0.0, 1.0, 0.0), "min'(1, -3, -3)"))
      .and(same(tape(f, 1.0, NaN, 3.0)._1, NaN, "max(1, NaN, 3)"))
      .and(same(tape(g, 1.0, NaN, -3.0)._1, NaN, "min(1, NaN, -3)"))
  }

  pureTest("the functions of two vectors are NaN when the lengths differ") {
    val r = Real[Double]
    same(r.distance(IArray(1.0, 2.0), IArray(1.0)), NaN, "distance")
      .and(same(r.squaredDistance(IArray(1.0), IArray(1.0, 2.0)), NaN, "squared_distance"))
      .and(same(r.logMix(IArray(0.5, 0.5), IArray(-1.0)), NaN, "log_mix"))
  }

  pureTest("softmax and log_softmax of a shifted vector are the same, and softmax sums to one") {
    val r = Real[Double]
    val x = IArray(1.0, 2.5, -0.5)
    val shifted = IArray.from(x.map(_ + 700.0))
    val s = r.softmax(x)
    forEach(x.indices.toList) { i =>
      closeRel(r.logSoftmax(shifted)(i), r.logSoftmax(x)(i), 1e-13, s"log_softmax, component $i")
        .and(closeRel(r.softmax(shifted)(i), s(i), 1e-13, s"softmax, component $i"))
    }.and(closeRel(s.sum, 1.0, 1e-15, "softmax sums to one"))
  }

  // ---- what a Double user calls ------------------------------------------------------------------

  pureTest("Special's functions are the Double interpreter's, to the bit") {
    val r = Real[Double]
    val xs = List(-2.5, -0.3, 0.2, 0.7, 1.3, 4.0, 30.0)
    forEach(xs) { x =>
      same(r.erf(x), Special.erf(x), s"erf($x)")
        .and(same(r.erfc(x), Special.erfc(x), s"erfc($x)"))
        .and(same(r.tgamma(x), Special.tgamma(x), s"tgamma($x)"))
        .and(same(r.trigamma(x), Special.trigamma(x), s"trigamma($x)"))
        .and(same(r.lambertW0(x), Special.lambertW0(x), s"lambert_w0($x)"))
        .and(same(r.owensT(x, 0.4), Special.owensT(x, 0.4), s"owens_t($x, 0.4)"))
        .and(same(r.phi(x), Special.phi(x), s"Phi($x)"))
        .and(same(r.digamma(x), Special.digamma(x), s"digamma($x)"))
    }.and(forEach(List(1e-200, 0.01, 0.5, 0.9)) { p =>
      same(r.invPhi(p), Special.invPhi(p), s"inv_Phi($p)")
        .and(same(r.invErfc(p), Special.invErfc(p), s"inv_erfc($p)"))
        .and(same(r.logit(p), LogExp.logit(p), s"logit($p)"))
        .and(same(r.stdNormalLogQf(-p), Special.stdNormalLogQf(-p), s"std_normal_log_qf(-$p)"))
        .and(same(r.log1mExp(-p), LogExp.log1mExp(-p), s"log1m_exp(-$p)"))
        .and(same(r.lambertWm1(-p / 3.0), Special.lambertWm1(-p / 3.0), s"lambert_wm1(-$p/3)"))
    })
  }
