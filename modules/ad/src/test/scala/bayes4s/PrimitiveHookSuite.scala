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

import bayes4s.syntax.{*, given}
import bayes4s.testkit.Approx
import weaver.SimpleIOSuite

/** The hook through which a scalar function with a known derivative becomes a primitive of every
  * interpreter (docs/design.md, D-180).
  *
  * The caller computes the value and the partial derivatives; the hook only decides what each
  * interpreter makes of them. So the derivative itself is typed once, by the caller, and the
  * dual-number oracle cannot vouch for it: what the oracle checks here is the **wiring** — which
  * argument receives which partial, and that the chain rule is applied. The functions below are
  * chosen so that a wrong wiring shows: `atan2`'s two partials differ, and the three of the
  * n-ary function differ from each other. Central differences, which know nothing of the hook,
  * check the derivatives themselves at well-conditioned points.
  */
object PrimitiveHookSuite extends SimpleIOSuite with Approx:

  /** `sin`, as a user would add it: the value and its derivative, computed once. */
  private def sine[A: Real](a: A): A =
    val r = Real[A]
    val x = r.value(a)
    r.primitive1(a, math.sin(x), math.cos(x))

  /** `atan2(y, x)`, whose partials, `x / (x² + y²)` and `-y / (x² + y²)`, are never equal at the
    * points below.
    */
  private def angle[A: Real](y: A, x: A): A =
    val r = Real[A]
    val vy = r.value(y)
    val vx = r.value(x)
    val squared = vx * vx + vy * vy
    r.primitive2(y, x, math.atan2(vy, vx), vx / squared, -vy / squared)

  /** `a b² + exp(c)`, one node with three different partials: `b²`, `2ab` and `exp(c)`. */
  private def mixed[A: Real](xs: IArray[A]): A =
    val r = Real[A]
    val a = r.value(xs(0))
    val b = r.value(xs(1))
    val c = r.value(xs(2))
    val partials = IArray(b * b, 2.0 * a * b, math.exp(c))
    r.primitiveN(3, i => xs(i), a * b * b + math.exp(c), i => partials(i))

  /** The cube root at zero: finite, with an infinite derivative. */
  private def cubeRoot[A: Real](a: A): A =
    val r = Real[A]
    val x = r.value(a)
    val root = math.cbrt(x)
    r.primitive1(a, root, 1.0 / (3.0 * root * root))

  private val sineOf: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = sine(x(0))

  private val angleOf: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = angle(x(0), x(1))

  private val mixedOf: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = mixed(x)

  /** The three, composed with each other and with the existing primitives. */
  private val composed: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A =
      val s = sine(x(0) * x(1))
      angle(s, x(2)) * mixed(IArray(x(2), s, x(1))) + exp(sine(x(2)))

  /** An input multiplied by the cube root of a **constant** zero. */
  private val constantRoot: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = x(0) * cubeRoot(0.0.lift[A])

  private val cases: List[(String, DiffFn, IArray[Double])] = List(
    ("sin through primitive1", sineOf, IArray(0.7)),
    ("sin at a negative point", sineOf, IArray(-2.3)),
    ("atan2 through primitive2", angleOf, IArray(0.7, -1.3)),
    ("atan2 in another quadrant", angleOf, IArray(-0.4, 2.2)),
    ("three partials through primitiveN", mixedOf, IArray(0.6, -1.7, 0.4)),
    ("the three composed", composed, IArray(0.3, 1.1, -0.8))
  )

  pureTest("the value through the hook is the function's own, bit for bit, in every interpreter") {
    val points = List(0.7, -2.3, 1e-300, 3.0e5, 0.0, -0.0)
    val sines = forEach(points) { x =>
      val expected = java.lang.Double.doubleToRawLongBits(math.sin(x))
      check(
        java.lang.Double.doubleToRawLongBits(Reverse.value(sineOf, IArray(x))) == expected,
        s"sin($x) read by Double"
      ).and(
        check(
          java.lang.Double.doubleToRawLongBits(
            Reverse.valueAndGradient(sineOf, IArray(x)).value
          ) == expected,
          s"sin($x) read by the tape"
        )
      ).and(
        check(
          java.lang.Double.doubleToRawLongBits(Dual.value(sineOf, IArray(x))) == expected,
          s"sin($x) read by Dual"
        )
      )
    }
    val atan = check(
      Reverse.value(angleOf, IArray(0.7, -1.3)) == math.atan2(0.7, -1.3),
      "atan2 read by Double"
    )
    sines.and(atan)
  }

  pureTest("the tape agrees with the dual-number oracle, to 1e-12") {
    forEach(cases) { (label, f, at) =>
      val analytic = Reverse.valueAndGradient(f, at)
      val oracle = Dual.gradient(f, at)
      closeRel(analytic.value, Dual.value(f, at), 1e-12, s"$label: the value").and(
        forEach((0 until at.length).toList) { i =>
          closeRel(analytic.gradient(i), oracle(i), 1e-12, s"$label: component $i")
        }
      )
    }
  }

  pureTest("the gradient is the derivative written out, exactly, when the inputs are leaves") {
    // The reverse sweep makes `0.0 + 1.0 * partial` of each partial of a node whose parents are
    // the inputs, so these are equalities, not tolerances.
    val (y, x) = (0.7, -1.3)
    val squared = x * x + y * y
    val (a, b, c) = (0.6, -1.7, 0.4)
    val atan = Reverse.valueAndGradient(angleOf, IArray(y, x)).gradient
    val three = Reverse.valueAndGradient(mixedOf, IArray(a, b, c)).gradient
    check(
      Reverse.valueAndGradient(sineOf, IArray(0.7)).gradient(0) == math.cos(0.7),
      "sin: the cosine"
    )
      .and(check(atan(0) == x / squared, s"atan2: d/dy is ${atan(0)}"))
      .and(check(atan(1) == -y / squared, s"atan2: d/dx is ${atan(1)}"))
      .and(check(three(0) == b * b, s"primitiveN: the first partial is ${three(0)}"))
      .and(check(three(1) == 2.0 * a * b, s"primitiveN: the second partial is ${three(1)}"))
      .and(check(three(2) == math.exp(c), s"primitiveN: the third partial is ${three(2)}"))
  }

  pureTest("central differences, which know nothing of the hook, agree to 1e-7") {
    // A step of 1e-6 leaves a truncation error near 1e-13 and a rounding error near 1e-10 on
    // these smooth functions; 1e-7 is far above both and far below any wiring mistake.
    forEach(cases) { (label, f, at) =>
      val result = GradientCheck(f, at)
      check(result.maxError < 1e-7, s"$label: the largest disagreement is ${result.maxError}")
    }
  }

  pureTest("each call through the hook is exactly one node on the tape") {
    // Inputs are nodes too, so one input and one call make two.
    check(Reverse.nodeCount(sineOf, IArray(0.7)) == 2, "sin: one input and one node")
      .and(check(Reverse.nodeCount(angleOf, IArray(0.7, -1.3)) == 3, "atan2: two inputs, one node"))
      .and(
        check(
          Reverse.nodeCount(mixedOf, IArray(0.6, -1.7, 0.4)) == 4,
          "primitiveN: three inputs, one node"
        )
      )
  }

  pureTest("the Double interpreter returns the result alone, even when a partial is NaN") {
    val r = Real.double
    val result = 0.25
    val bits = java.lang.Double.doubleToRawLongBits(result)
    def same(x: Double): Boolean = java.lang.Double.doubleToRawLongBits(x) == bits
    check(same(r.primitive1(0.3, result, Double.NaN)), "primitive1")
      .and(check(same(r.primitive2(0.3, 0.4, result, Double.NaN, 1.0)), "primitive2"))
      .and(
        check(
          same(r.primitiveN(2, i => i.toDouble, result, _ => Double.NaN)),
          "primitiveN"
        )
      )
  }

  pureTest("a constant argument with an infinite partial: Dual and the tape agree on zero") {
    // The tape never carries an adjoint into a constant; the oracle must not turn the constant's
    // zero derivative into `Inf * 0 = NaN` either. The partial derivative of the input is the
    // cube root of zero, which is zero.
    val at = IArray(1.7)
    val tape = Reverse.valueAndGradient(constantRoot, at).gradient(0)
    val oracle = Dual.gradient(constantRoot, at)(0)
    check(tape == 0.0, s"the tape gives $tape")
      .and(check(oracle == 0.0, s"Dual gives $oracle"))
  }

  pureTest("the value interpreter alone asks for no partials") {
    check(!Real.double.wantsPartials, "Double does not want partials")
      .and(check(Dual.real.wantsPartials, "Dual wants them"))
      .and {
        val asked = new DiffFn:
          def apply[A: Real](x: IArray[A]): A =
            if Real[A].wantsPartials then x(0) else x(0) * 0.0
        check(
          Reverse.valueAndGradient(asked, IArray(2.0)).gradient(0) == 1.0,
          "the tape wants them"
        )
      }
  }
