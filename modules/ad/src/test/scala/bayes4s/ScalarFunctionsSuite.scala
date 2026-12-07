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
import bayes4s.testkit.Fixtures
import bayes4s.testkit.ScalarCase
import bayes4s.testkit.ScalarFunction
import weaver.Expectations
import weaver.SimpleIOSuite

/** Every scalar function of D-181, D-182, D-184 and D-185 against mpmath, on every interpreter.
  *
  * The references are `scalar_functions.json`: values by mpmath at 50 significant digits, partial
  * derivatives by mpmath's numerical differentiation of the same definition — so a derivative typed
  * by hand here is checked against one nobody typed (D-180).
  *
  * **The tolerance on a value** is stated once: the error may be `C` units of roundoff
  * (u = 2^-53) of the value, plus `C u` times what one rounding of each argument does to it,
  * `sum |x_i df/dx_i|`. The second term is the function's own conditioning: no algorithm that
  * rounds even once on the way can beat it, and near a branch point — Lambert W at -1/e — it is
  * most of the error. `C` is 16 for the functions computed in a few operations, and 64 for those
  * computed by a series, an iteration or a difference of log-gammas, listed in [[Series]].
  *
  * **The tolerance on a partial derivative** is `C_g u` of the partial plus `C_g u` of the
  * function's own scale divided by the argument's (at least one), so that a partial that should
  * cancel to zero is held to an absolute bound. `C_g` is 64, and 256 for [[Series]].
  *
  * That bound does not count what rounding the arguments does to the partial, and it should not:
  * near 1, `atanh`'s derivative `1/((1 - x)(1 + x))` keeps every digit because `1 - x` is exact,
  * where `1/(1 - x²)` would lose six, and the conditioning of the partial (the fixture's
  * `gradientConditioning`, from mpmath's second derivatives) would excuse that loss fourteen
  * thousand times over. One function cannot meet it: [[RoundsItsDefinition]], whose tolerance adds
  * `C_g u` of that conditioning.
  *
  * Both bounds carry a floor of eight subnormal spacings (8 × 4.9e-324): below 2.2e-308 a double
  * has fewer than 53 significant bits, and `Phi(-38)`, 2.9e-316, has about 26 of them.
  *
  * The interpreters must agree beyond that: `Double` and the tape give the same bits for every
  * value — the hook passes the value through, and a composition runs the same primitives on both —
  * and the dual-number oracle agrees with the tape to 1e-12.
  */
object ScalarFunctionsSuite extends SimpleIOSuite with Approx:

  private val u = math.ulp(1.0) / 2.0
  private val floor = 8.0 * Double.MinPositiveValue

  /** Computed by a series, an iteration, a quadrature, or a difference of log-gammas. */
  private val Series = Set(
    "inv_erfc",
    "std_normal_log_qf",
    "tgamma",
    "digamma",
    "trigamma",
    "lmgamma",
    "beta",
    "lchoose",
    "log_falling_factorial",
    "log_rising_factorial",
    "lambert_w0",
    "lambert_wm1",
    "owens_t",
    "erf",
    "erfc",
    "Phi",
    "inv_Phi",
    "log_inv_logit_diff",
    "log_mix",
    "log_mix_vector",
    "log_softmax",
    "softmax",
    "variance",
    "sd",
    "gamma_p",
    "gamma_q",
    "inc_beta",
    "inv_inc_beta",
    "bessel_first_kind",
    "bessel_second_kind",
    "modified_bessel_first_kind",
    "modified_bessel_second_kind",
    "log_modified_bessel_first_kind",
    "hypergeometric_1F0",
    "hypergeometric_2F1",
    "hypergeometric_2F1_at_one",
    "hypergeometric_2F1_polynomial",
    "hypergeometric_3F2",
    "hypergeometric_3F2_polynomial",
    "hypergeometric_pFq",
    "hypergeometric_2F0_polynomial",
    "hypergeometric_3F1_polynomial",
    "hypergeometric_4F3_polynomial"
  )

  /** Stan's definition rounds on the way, in any evaluation in doubles: `Phi_approx` is
    * `inv_logit(0.07056 x³ + 1.5976 x)`, and at -20 the polynomial is -596, whose last bit is
    * 1.1e-13, and whose constants as doubles move it by up to 5.5e-14 from the decimal ones: up to
    * a thousand units of roundoff in `exp` of it, and in its derivative, before any algorithm
    * starts (Stan's C++ writes the same double literals). One rounding of `x` would do as much to
    * the partial, which is what the fixture's second derivatives measure.
    */
  private val RoundsItsDefinition = Set("Phi_approx")

  /** Constant between jumps: central differences across a half-integer measure the jump. */
  private val StepLike = Set("floor", "ceil", "round", "trunc")

  private type Poly = [A] => (Real[A], IArray[A]) => A

  private def fn(f: Poly): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], x)

  private def first(f: Poly): IArray[Double] => DiffFn = _ => fn(f)

  private def weighted(out: [A] => (Real[A], IArray[A]) => IArray[A]): IArray[Double] => DiffFn =
    _ =>
      fn([A] =>
        (r: Real[A], x: IArray[A]) =>
          val ys = out[A](r, x)
          r.sum(r.vectorOf(ys.length)(i => r.times(r.const(i + 1.0), ys(i))))
      )

  /** The shapes of the cases of `hypergeometric_pFq`, by their number of arguments: the upper
    * parameters, the lower ones, then `z` (the generator has the same table).
    */
  private val PFqShapes: Map[Int, (Int, Int)] =
    Map(2 -> (0, 1), 3 -> (1, 1), 4 -> (1, 2), 5 -> (2, 2), 7 -> (3, 3), 8 -> (4, 3))

  /** `pFq(-n, a_2, ..., a_p; b; z)`, a series that ends: the degree `n` is read from the case, and
    * the other parameters and `z` are the real arguments.
    */
  private def polynomial(p: Int, q: Int): IArray[Double] => DiffFn = args =>
    fn([A] =>
      (r: Real[A], x: IArray[A]) =>
        val upper = r.vectorOf(p)(i => if i == 0 then r.const(-args(0)) else x(i - 1))
        r.hypergeometricPFq(upper, x.slice(p - 1, p - 1 + q), x(p - 1 + q))
    )

  /** Each Stan name of the fixture, as the library computes it from the case's arguments. The
    * integer arguments are read from the case; the `DiffFn` takes the real ones.
    */
  private val functions: Map[String, IArray[Double] => DiffFn] = Map(
    "abs" -> first([A] => (r: Real[A], x: IArray[A]) => r.abs(x(0))),
    "fmin" -> first([A] => (r: Real[A], x: IArray[A]) => r.fmin(x(0), x(1))),
    "fmax" -> first([A] => (r: Real[A], x: IArray[A]) => r.fmax(x(0), x(1))),
    "fdim" -> first([A] => (r: Real[A], x: IArray[A]) => r.fdim(x(0), x(1))),
    "fmod" -> first([A] => (r: Real[A], x: IArray[A]) => r.fmod(x(0), x(1))),
    "floor" -> first([A] => (r: Real[A], x: IArray[A]) => r.floor(x(0))),
    "ceil" -> first([A] => (r: Real[A], x: IArray[A]) => r.ceil(x(0))),
    "round" -> first([A] => (r: Real[A], x: IArray[A]) => r.round(x(0))),
    "trunc" -> first([A] => (r: Real[A], x: IArray[A]) => r.trunc(x(0))),
    "square" -> first([A] => (r: Real[A], x: IArray[A]) => r.square(x(0))),
    "inv" -> first([A] => (r: Real[A], x: IArray[A]) => r.inv(x(0))),
    "inv_sqrt" -> first([A] => (r: Real[A], x: IArray[A]) => r.invSqrt(x(0))),
    "inv_square" -> first([A] => (r: Real[A], x: IArray[A]) => r.invSquare(x(0))),
    "cbrt" -> first([A] => (r: Real[A], x: IArray[A]) => r.cbrt(x(0))),
    "hypot" -> first([A] => (r: Real[A], x: IArray[A]) => r.hypot(x(0), x(1))),
    "exp2" -> first([A] => (r: Real[A], x: IArray[A]) => r.exp2(x(0))),
    "log2" -> first([A] => (r: Real[A], x: IArray[A]) => r.log2(x(0))),
    "log10" -> first([A] => (r: Real[A], x: IArray[A]) => r.log10(x(0))),
    "log1m" -> first([A] => (r: Real[A], x: IArray[A]) => r.log1m(x(0))),
    "lmultiply" -> first([A] => (r: Real[A], x: IArray[A]) => r.lmultiply(x(0), x(1))),
    "fma" -> first([A] => (r: Real[A], x: IArray[A]) => r.fma(x(0), x(1), x(2))),
    "ldexp" -> (args => fn([A] => (r: Real[A], x: IArray[A]) => r.ldexp(x(0), args(1).toInt))),
    "sin" -> first([A] => (r: Real[A], x: IArray[A]) => r.sin(x(0))),
    "cos" -> first([A] => (r: Real[A], x: IArray[A]) => r.cos(x(0))),
    "tan" -> first([A] => (r: Real[A], x: IArray[A]) => r.tan(x(0))),
    "asin" -> first([A] => (r: Real[A], x: IArray[A]) => r.asin(x(0))),
    "acos" -> first([A] => (r: Real[A], x: IArray[A]) => r.acos(x(0))),
    "atan" -> first([A] => (r: Real[A], x: IArray[A]) => r.atan(x(0))),
    "atan2" -> first([A] => (r: Real[A], x: IArray[A]) => r.atan2(x(0), x(1))),
    "sinh" -> first([A] => (r: Real[A], x: IArray[A]) => r.sinh(x(0))),
    "cosh" -> first([A] => (r: Real[A], x: IArray[A]) => r.cosh(x(0))),
    "tanh" -> first([A] => (r: Real[A], x: IArray[A]) => r.tanh(x(0))),
    "asinh" -> first([A] => (r: Real[A], x: IArray[A]) => r.asinh(x(0))),
    "acosh" -> first([A] => (r: Real[A], x: IArray[A]) => r.acosh(x(0))),
    "atanh" -> first([A] => (r: Real[A], x: IArray[A]) => r.atanh(x(0))),
    "erf" -> first([A] => (r: Real[A], x: IArray[A]) => r.erf(x(0))),
    "erfc" -> first([A] => (r: Real[A], x: IArray[A]) => r.erfc(x(0))),
    "inv_erfc" -> first([A] => (r: Real[A], x: IArray[A]) => r.invErfc(x(0))),
    "Phi" -> first([A] => (r: Real[A], x: IArray[A]) => r.phi(x(0))),
    "Phi_approx" -> first([A] => (r: Real[A], x: IArray[A]) => r.phiApprox(x(0))),
    "inv_Phi" -> first([A] => (r: Real[A], x: IArray[A]) => r.invPhi(x(0))),
    "std_normal_log_qf" -> first([A] => (r: Real[A], x: IArray[A]) => r.stdNormalLogQf(x(0))),
    "inv_cloglog" -> first([A] => (r: Real[A], x: IArray[A]) => r.invCloglog(x(0))),
    "log_inv_logit_diff" -> first([A] =>
      (r: Real[A], x: IArray[A]) => r.logInvLogitDiff(x(0), x(1))
    ),
    "log_mix" -> first([A] => (r: Real[A], x: IArray[A]) => r.logMix(x(0), x(1), x(2))),
    "log_mix_vector" -> first([A] =>
      (r: Real[A], x: IArray[A]) =>
        val k = x.length / 2
        r.logMix(r.vectorOf(k)(i => x(i)), r.vectorOf(k)(i => x(k + i)))
    ),
    "binary_log_loss" -> (args =>
      fn([A] => (r: Real[A], x: IArray[A]) => r.binaryLogLoss(args(0).toInt, x(0)))
    ),
    "logit" -> first([A] => (r: Real[A], x: IArray[A]) => r.logit(x(0))),
    "log1m_exp" -> first([A] => (r: Real[A], x: IArray[A]) => r.log1mExp(x(0))),
    "log_diff_exp" -> first([A] => (r: Real[A], x: IArray[A]) => r.logDiffExp(x(0), x(1))),
    "tgamma" -> first([A] => (r: Real[A], x: IArray[A]) => r.tgamma(x(0))),
    "digamma" -> first([A] => (r: Real[A], x: IArray[A]) => r.digamma(x(0))),
    "trigamma" -> first([A] => (r: Real[A], x: IArray[A]) => r.trigamma(x(0))),
    "lmgamma" -> (args => fn([A] => (r: Real[A], x: IArray[A]) => r.lmgamma(args(0).toInt, x(0)))),
    "beta" -> first([A] => (r: Real[A], x: IArray[A]) => r.beta(x(0), x(1))),
    "lchoose" -> first([A] => (r: Real[A], x: IArray[A]) => r.lchoose(x(0), x(1))),
    "falling_factorial" -> (args =>
      fn([A] => (r: Real[A], x: IArray[A]) => r.fallingFactorial(x(0), args(1).toInt))
    ),
    "rising_factorial" -> (args =>
      fn([A] => (r: Real[A], x: IArray[A]) => r.risingFactorial(x(0), args(1).toInt))
    ),
    "log_falling_factorial" -> first([A] =>
      (r: Real[A], x: IArray[A]) => r.logFallingFactorial(x(0), x(1))
    ),
    "log_rising_factorial" -> first([A] =>
      (r: Real[A], x: IArray[A]) => r.logRisingFactorial(x(0), x(1))
    ),
    "lambert_w0" -> first([A] => (r: Real[A], x: IArray[A]) => r.lambertW0(x(0))),
    "lambert_wm1" -> first([A] => (r: Real[A], x: IArray[A]) => r.lambertWm1(x(0))),
    "owens_t" -> first([A] => (r: Real[A], x: IArray[A]) => r.owensT(x(0), x(1))),
    "gamma_p" -> first([A] => (r: Real[A], x: IArray[A]) => r.gammaP(x(0), x(1))),
    "gamma_q" -> first([A] => (r: Real[A], x: IArray[A]) => r.gammaQ(x(0), x(1))),
    "inc_beta" -> first([A] => (r: Real[A], x: IArray[A]) => r.incBeta(x(0), x(1), x(2))),
    "inv_inc_beta" -> first([A] => (r: Real[A], x: IArray[A]) => r.invIncBeta(x(0), x(1), x(2))),
    "bessel_first_kind" -> (args =>
      fn([A] => (r: Real[A], x: IArray[A]) => r.besselFirstKind(args(0).toInt, x(0)))
    ),
    "bessel_second_kind" -> (args =>
      fn([A] => (r: Real[A], x: IArray[A]) => r.besselSecondKind(args(0).toInt, x(0)))
    ),
    "modified_bessel_first_kind" -> (args =>
      fn([A] => (r: Real[A], x: IArray[A]) => r.modifiedBesselFirstKind(args(0).toInt, x(0)))
    ),
    "modified_bessel_second_kind" -> (args =>
      fn([A] => (r: Real[A], x: IArray[A]) => r.modifiedBesselSecondKind(args(0).toInt, x(0)))
    ),
    "log_modified_bessel_first_kind" -> first([A] =>
      (r: Real[A], x: IArray[A]) => r.logModifiedBesselFirstKind(x(0), x(1))
    ),
    "hypergeometric_1F0" -> first([A] =>
      (r: Real[A], x: IArray[A]) => r.hypergeometric1F0(x(0), x(1))
    ),
    "hypergeometric_2F1" -> first([A] =>
      (r: Real[A], x: IArray[A]) => r.hypergeometric2F1(x(0), x(1), x(2), x(3))
    ),
    "hypergeometric_2F1_at_one" -> first([A] =>
      (r: Real[A], x: IArray[A]) => r.hypergeometric2F1(x(0), x(1), x(2), r.const(1.0))
    ),
    "hypergeometric_2F1_polynomial" -> (args =>
      fn([A] =>
        (r: Real[A], x: IArray[A]) => r.hypergeometric2F1(r.const(-args(0)), x(0), x(1), x(2))
      )
    ),
    "hypergeometric_3F2" -> first([A] =>
      (r: Real[A], x: IArray[A]) => r.hypergeometric3F2(x.take(3), x.slice(3, 5), x(5))
    ),
    "hypergeometric_3F2_polynomial" -> (args =>
      fn([A] =>
        (r: Real[A], x: IArray[A]) =>
          val upper = r.vectorOf(3)(i => if i == 0 then r.const(-args(0)) else x(i - 1))
          r.hypergeometric3F2(upper, x.slice(2, 4), x(4))
      )
    ),
    "hypergeometric_pFq" -> first([A] =>
      (r: Real[A], x: IArray[A]) =>
        val (p, q) = PFqShapes(x.length)
        r.hypergeometricPFq(x.take(p), x.slice(p, p + q), x(p + q))
    ),
    "hypergeometric_2F0_polynomial" -> polynomial(2, 0),
    "hypergeometric_3F1_polynomial" -> polynomial(3, 1),
    "hypergeometric_4F3_polynomial" -> polynomial(4, 3),
    "mean" -> first([A] => (r: Real[A], x: IArray[A]) => r.mean(x)),
    "variance" -> first([A] => (r: Real[A], x: IArray[A]) => r.variance(x)),
    "sd" -> first([A] => (r: Real[A], x: IArray[A]) => r.sd(x)),
    "prod" -> first([A] => (r: Real[A], x: IArray[A]) => r.prod(x)),
    "norm1" -> first([A] => (r: Real[A], x: IArray[A]) => r.norm1(x)),
    "norm2" -> first([A] => (r: Real[A], x: IArray[A]) => r.norm2(x)),
    "dot_self" -> first([A] => (r: Real[A], x: IArray[A]) => r.dotSelf(x)),
    "min" -> first([A] => (r: Real[A], x: IArray[A]) => r.min(x)),
    "max" -> first([A] => (r: Real[A], x: IArray[A]) => r.max(x)),
    "squared_distance" -> first([A] =>
      (r: Real[A], x: IArray[A]) =>
        val k = x.length / 2
        r.squaredDistance(r.vectorOf(k)(i => x(i)), r.vectorOf(k)(i => x(k + i)))
    ),
    "distance" -> first([A] =>
      (r: Real[A], x: IArray[A]) =>
        val k = x.length / 2
        r.distance(r.vectorOf(k)(i => x(i)), r.vectorOf(k)(i => x(k + i)))
    ),
    "log_softmax" -> weighted([A] => (r: Real[A], x: IArray[A]) => r.logSoftmax(x)),
    "softmax" -> weighted([A] => (r: Real[A], x: IArray[A]) => r.softmax(x))
  )

  private def each(
      check: (String, ScalarFunction, ScalarCase, DiffFn, IArray[Double]) => Expectations
  ): Expectations =
    forEach(functions.toList.sortBy(_._1)) { (name, build) =>
      Fixtures.scalarFunction(name) match
        case Left(message) => failure(message)
        case Right(function) =>
          forEach(function.cases)(c =>
            check(name, function, c, build(c.args), function.realArgs(c))
          )
    }

  private def at(name: String, c: ScalarCase): String =
    s"$name(${c.args.mkString(", ")})"

  /** What one rounding of each argument does to the value: `sum |x_i df/dx_i|`. */
  private def conditioning(x: IArray[Double], gradient: Option[IArray[Double]]): Double =
    gradient.fold(0.0)(g => x.indices.map(i => math.abs(x(i) * g(i))).sum)

  pureTest("the suite and the fixture name the same functions") {
    Fixtures.scalarFunctionNames match
      case Left(message) => failure(message)
      case Right(names) =>
        val missing = names.toSet -- functions.keySet
        val extra = functions.keySet -- names.toSet
        check(missing.isEmpty, s"in the fixture, not the suite: ${missing.mkString(", ")}")
          .and(check(extra.isEmpty, s"in the suite, not the fixture: ${extra.mkString(", ")}"))
  }

  pureTest("every value, on Double, against mpmath at 50 digits") {
    each { (name, _, c, f, x) =>
      val obtained = Reverse.value(f, x)
      val c0 = if Series(name) then 64.0 else 16.0
      val tolerance = c0 * u * (math.abs(c.value) + conditioning(x, c.gradient)) + floor
      val delta = math.abs(obtained - c.value)
      check(
        sameIeee(obtained, c.value) || delta <= tolerance,
        s"${at(name, c)}: obtained $obtained, expected ${c.value}, |difference| $delta > $tolerance"
      )
    }
  }

  pureTest("every partial derivative, on the tape, against mpmath's differentiation") {
    each { (name, _, c, f, x) =>
      c.gradient match
        case None => success
        case Some(expected) =>
          val obtained = Reverse.valueAndGradient(f, x).gradient
          val cg = if Series(name) then 256.0 else 64.0
          val scale = math.abs(c.value) + conditioning(x, c.gradient)
          forEach(expected.indices.toList) { i =>
            val second =
              if !RoundsItsDefinition(name) then 0.0
              else c.gradientConditioning.map(_(i)).filter(_.isFinite).getOrElse(0.0)
            val relative = math.abs(expected(i)) + scale / math.max(1.0, math.abs(x(i))) + second
            val tolerance = cg * u * relative + floor
            val delta = math.abs(obtained(i) - expected(i))
            check(
              sameIeee(obtained(i), expected(i)) || delta <= tolerance,
              s"d/dx$i ${at(name, c)}: obtained ${obtained(i)}, expected ${expected(i)}, " +
                s"|difference| $delta > $tolerance"
            )
          }
    }
  }

  pureTest("the tape's value is Double's, to the bit") {
    each { (name, _, c, f, x) =>
      val onDouble = Reverse.value(f, x)
      val onTape = Reverse.valueAndGradient(f, x).value
      check(sameIeee(onDouble, onTape), s"${at(name, c)}: Double $onDouble, tape $onTape")
    }
  }

  pureTest("the dual-number oracle agrees with the tape: the value to the bit, partials to 1e-12") {
    each { (name, _, c, f, x) =>
      val tape = Reverse.valueAndGradient(f, x)
      val value = check(
        sameIeee(Dual.value(f, x), tape.value),
        s"${at(name, c)}: Dual ${Dual.value(f, x)}, tape ${tape.value}"
      )
      val oracle = Dual.gradient(f, x)
      value.and(forEach(x.indices.toList) { i =>
        closeRel(oracle(i), tape.gradient(i), 1e-12, s"d/dx$i ${at(name, c)}: Dual against tape")
      })
    }
  }

  /** Whether a central difference of [[GradientCheck]]'s step `h`, 1e-6 of the argument (at least
    * 1e-6), measures the derivative at `x`: whether it agrees to 1e-7 with the one of step `2h`,
    * in every argument. A central difference's error grows as the square of its step, so the one
    * of step `2h` is off by four times as much, and their gap is three times the error of the
    * first. Where they disagree, the step has crossed an edge of the domain (`acosh` at
    * 1 + 1e-10), a jump (`fmod(0.3, 0.1)`, whose quotient is 3 within 3e-16), or a stretch where
    * the function bends on the step's own scale (`logit` at 0.999), and neither measures the
    * derivative.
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

  /** The moderate points where [[differencesMeasure]] fails, every one near an edge, a jump or a
    * branch point on purpose: stated, so that no other point leaves the check unnoticed.
    */
  private val BeyondDifferences = Set(
    "acos(0.999999)", // 1e-6 from the edge of the domain: the step reaches it
    "asin(0.999999)",
    "log1m(0.999999)",
    "acosh(1.0000000001)", // 1e-10 from the edge
    "atanh(0.999999999)",
    "binary_log_loss(0.0, 0.9999999999)",
    "inv_Phi(0.9999999999)",
    "inv_erfc(1.9999999999)",
    "inv_erfc(1.999)", // 1e-3 from the edge, where the derivative grows e-fold every 1e-3
    "logit(0.999)",
    "fmod(0.3, 0.1)", // a jump in b 9e-18 from the point
    "lambert_w0(-0.36787944117144)", // 2.3e-15 from the branch point
    "lambert_wm1(-0.36787944117144)",
    "inc_beta(0.5, 0.5, 0.999)", // the density grows as (1 - x)^-1/2, and bends on the step's scale
    "inv_inc_beta(2.0, 3.0, 0.999999)", // 1e-6 from the edge: the step of 2e-6 crosses p = 1
    "bessel_second_kind(300.0, 1.0)", // has overflowed: -Inf, and a difference of infinities
    "log_modified_bessel_first_kind(-0.999999, 0.5)", // the step of 2e-6 crosses the order -1
    "log_modified_bessel_first_kind(-1.0, 0.5)", // at the edge of the domain in the order
    "log_modified_bessel_first_kind(-1.0, 3.0)",
    "hypergeometric_1F0(2.0, 0.999999999999)", // 1e-12 from the edge at 1: the step crosses it
    "hypergeometric_2F1(2.5, 1.5, 4.0, 0.999)", // grows as log(1 - z), and bends on the step's scale
    "hypergeometric_2F1_at_one(2.0, 3.0, 5.000001)", // c - a - b is 1e-6: the step crosses 0
    // c - a is 1.1e-3 from -2, a pole of the derivatives, which bend on the step's scale
    "hypergeometric_2F1_at_one(1.2757376764813353, -2.005630123542339, -0.7253226287016907)"
  )

  private def moderate(name: String, x: IArray[Double]): Boolean =
    !StepLike(name) && x.forall(v => math.abs(v) >= 0.05 && math.abs(v) <= 20.0)

  pureTest("central differences cannot measure exactly the points listed, each near an edge") {
    val beyond = functions.toList.flatMap { (name, build) =>
      Fixtures.scalarFunction(name).toOption.toList.flatMap { function =>
        function.cases.flatMap { c =>
          val x = function.realArgs(c)
          if moderate(name, x) && !differencesMeasure(build(c.args), x) then List(at(name, c))
          else Nil
        }
      }
    }.toSet
    check(beyond == BeyondDifferences, s"found ${beyond.toList.sorted.mkString("; ")}")
  }

  // Central differences know nothing of the hook or of mpmath. Between 0.05 and 20 in magnitude,
  // where the step measures the derivative, a wrong derivative is off by far more than 1e-7.
  pureTest("central differences agree with the tape where the arguments are moderate") {
    each { (name, _, c, f, x) =>
      if !moderate(name, x) || !differencesMeasure(f, x) then success
      else
        val result = GradientCheck(f, x)
        check(result.maxError < 1e-7, s"${at(name, c)}: central differences ${result.maxError}")
    }
  }
