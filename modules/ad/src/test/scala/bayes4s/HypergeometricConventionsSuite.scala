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

/** The hypergeometric functions of D-185 where mpmath's points do not reach: their domains and
  * edges, the closed forms they reduce to, and the identities that tie one way of computing them
  * to another.
  *
  * Stan's `hypergeometric_1F0` throws from `|z| = 1`, its `hypergeometric_2F1` where Gauss's
  * series neither ends nor converges, and its `hypergeometric_pFq` wherever `p > q + 1` away from
  * 0 or `p = q + 1` beyond the unit circle, a series that ends included (prim/fun, the files of
  * those names). These return `NaN` outside the domain and the limit at its edge, as every
  * function of `Real` does, and sum a series that ends wherever it is.
  *
  * The closed forms are elementary functions of `java.lang.Math`, good to a unit in the last place
  * or so; each is held to a few units of roundoff, stated with it. The identities compare two
  * evaluations that share no series: Euler's transformation, the exchange of the two upper
  * parameters below 0, where each is the power of a different transformation, and the derivative
  * in `z` against the function of the parameters raised by one (DLMF 16.3.1).
  *
  * Two tests hold a limit rather than a value: a series, or the slope of one in a parameter, whose
  * terms cancel beyond what two doubles hold gives `NaN`, never the digits that are left. And one
  * holds the stop rule's bound on the ratios of the later terms against the ratios themselves.
  */
object HypergeometricConventionsSuite extends SimpleIOSuite with Approx:

  private val NaN = Double.NaN
  private val Inf = Double.PositiveInfinity
  private val u = math.ulp(1.0) / 2.0

  private val f10: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = Real[A].hypergeometric1F0(x(0), x(1))

  private val f21: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = Real[A].hypergeometric2F1(x(0), x(1), x(2), x(3))

  private val f32: DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A =
      Real[A].hypergeometric3F2(x.take(3), x.slice(3, 5), x(5))

  /** `pFq`, of the arguments `a_1, ..., a_p, b_1, ..., b_q, z`. */
  private def pfq(p: Int, q: Int): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A =
      Real[A].hypergeometricPFq(x.take(p), x.slice(p, p + q), x(p + q))

  /** The value and gradient on the tape. */
  private def tape(f: DiffFn, x: Double*): (Double, IArray[Double]) =
    val result = Reverse.valueAndGradient(f, IArray.from(x))
    (result.value, result.gradient)

  private def value(f: DiffFn, x: Double*): Double = Reverse.value(f, IArray.from(x))

  private def same(obtained: Double, expected: Double, clue: String) =
    check(sameIeee(obtained, expected), s"$clue: obtained $obtained, expected $expected")

  private def sameEverywhere(f: DiffFn, g: DiffFn, x: Double*): Expectations =
    val (v, dv) = tape(f, x*)
    val (w, dw) = tape(g, x*)
    val at = x.mkString(", ")
    same(v, w, s"value at $at").and(forEach(dv.indices.toList) { i =>
      same(dv(i), dw(i), s"d/dx$i at $at")
    })

  private def nanEverywhere(f: DiffFn, x: Double*): Expectations =
    val (v, gradient) = tape(f, x*)
    same(v, NaN, s"value at ${x.mkString(", ")}")
      .and(check(gradient.forall(_.isNaN), s"gradient at ${x.mkString(", ")}: ${gradient.toList}"))

  private def all(f: DiffFn, x: Seq[Double], expected: Double, gradient: Seq[Double]) =
    val (v, g) = tape(f, x*)
    val at = x.mkString(", ")
    same(v, expected, s"value at $at").and(forEach(gradient.indices.toList) { i =>
      same(g(i), gradient(i), s"d/dx$i at $at")
    })

  /** Within `units` units of roundoff of `expected`, or of `scale` where one is given. */
  private def within(obtained: Double, expected: Double, units: Double, clue: String) =
    near(obtained, expected, units, math.abs(expected), clue)

  private def near(obtained: Double, expected: Double, units: Double, scale: Double, clue: String) =
    val bound = units * u * scale
    check(
      math.abs(obtained - expected) <= bound,
      s"$clue: obtained $obtained, expected $expected, |difference| " +
        s"${math.abs(obtained - expected)} > $bound"
    )

  /** `(x)_n`, a product of `n` factors. */
  private def rising(x: Double, n: Int): Double = (0 until n).foldLeft(1.0)((p, k) => p * (x + k))

  // ---- one function under four names ------------------------------------------------------------

  pureTest("pFq is exp, 1F0, 2F1 and 3F2 for their shapes, value and gradient to the bit") {
    val exponential = forEach(List(-3.0, 0.0, 0.5, 700.0)) { z =>
      all(pfq(0, 0), List(z), math.exp(z), List(math.exp(z)))
    }
    val binomial = forEach(List((2.5, 0.3), (-0.5, -7.0), (3.0, -1e5), (-2.0, 3.0), (1.5, 1.0))) {
      (a, z) => sameEverywhere(pfq(1, 0), f10, a, z)
    }
    val gauss = forEach(
      List(
        (1.0, 2.0, 3.0, 0.9),
        (2.5, 1.5, 4.0, -50.0),
        (-2.5, 3.0, 1.5, 0.6),
        (0.1, 0.2, 5.0, 1.0),
        (-3.0, 2.5, 1.5, 2.0),
        (1.0, 1.0, 2.0, 1.0),
        (1.5, 2.0, 3.0, 1.5)
      )
    )((a, b, c, z) => sameEverywhere(pfq(2, 1), f21, a, b, c, z))
    val clausen = forEach(
      List(
        List(1.0, 2.0, 3.0, 4.0, 5.0, 0.9),
        List(-3.0, 2.0, 1.5, 2.5, 3.5, 2.0),
        List(1.0, 2.0, 3.0, 4.0, 5.0, 1.0)
      )
    )(x => sameEverywhere(pfq(3, 2), f32, x*))
    exponential.and(binomial).and(gauss).and(clausen)
  }

  pureTest("Special's functions are the values of Real's, to the bit") {
    same(Special.hypergeometric1F0(2.5, 0.3), value(f10, 2.5, 0.3), "1F0")
      .and(
        same(
          Special.hypergeometric2F1(2.5, 1.5, 4.0, -50.0),
          value(f21, 2.5, 1.5, 4.0, -50.0),
          "2F1"
        )
      )
      .and(
        same(
          Special.hypergeometric3F2(IArray(1.0, 2.0, 3.0), IArray(4.0, 5.0), 0.9),
          value(f32, 1.0, 2.0, 3.0, 4.0, 5.0, 0.9),
          "3F2"
        )
      )
      .and(
        same(
          Special.hypergeometricPFq(IArray(0.5), IArray(1.5), -4.0),
          value(pfq(1, 1), 0.5, 1.5, -4.0),
          "1F1"
        )
      )
  }

  // ---- domains ----------------------------------------------------------------------------------

  pureTest("a non-finite argument gives NaN, with a NaN gradient") {
    forEach(List(NaN, Inf, -Inf)) { bad =>
      nanEverywhere(f10, bad, 0.5)
        .and(nanEverywhere(f10, 1.5, bad))
        .and(nanEverywhere(f21, bad, 2.0, 3.0, 0.5))
        .and(nanEverywhere(f21, 1.0, 2.0, bad, 0.5))
        .and(nanEverywhere(f21, 1.0, 2.0, 3.0, bad))
        .and(nanEverywhere(f32, 1.0, bad, 3.0, 4.0, 5.0, 0.5))
        .and(nanEverywhere(f32, 1.0, 2.0, 3.0, 4.0, 5.0, bad))
        .and(nanEverywhere(pfq(1, 1), 1.0, bad, 0.5))
        .and(nanEverywhere(pfq(0, 1), 1.5, bad))
    }
  }

  pureTest("1F0 at 1 is its limit; beyond 1 it is real only as a polynomial") {
    all(f10, List(2.0, 1.0), Inf, List(Inf, Inf))
      .and(all(f10, List(0.0, 1.0), 1.0, List(Inf, 0.0)))
      .and(all(f10, List(-0.5, 1.0), 0.0, List(0.0, -Inf)))
      .and(all(f10, List(-1.0, 1.0), 0.0, List(0.0, -1.0)))
      .and(all(f10, List(-2.0, 1.0), 0.0, List(0.0, 0.0)))
      // (1 - z)² and (1 - z)³ at 3: 4 and -8, with the slopes -2(1 - z) and -3(1 - z)².
      .and(all(f10, List(-2.0, 3.0), 4.0, List(NaN, 4.0)))
      .and(all(f10, List(-3.0, 3.0), -8.0, List(NaN, -12.0)))
      .and(all(f10, List(0.0, 5.0), 1.0, List(NaN, 0.0)))
      .and(nanEverywhere(f10, 1.5, 2.0))
      .and(nanEverywhere(f10, -0.5, 1.0000001))
  }

  pureTest("2F1 beyond 1 is NaN unless its series ends; at 1 it diverges to its limit") {
    nanEverywhere(f21, 1.5, 2.0, 3.0, 1.5)
      .and(nanEverywhere(f21, 1.5, 2.0, 3.0, math.nextUp(1.0)))
      // c = a + b: -log(1 - z)/z; and c < a + b.
      .and(all(f21, List(1.0, 1.0, 2.0, 1.0), Inf, List(Inf, Inf, -Inf, Inf)))
      .and(all(f21, List(2.0, 3.0, 4.0, 1.0), Inf, List(Inf, Inf, -Inf, Inf)))
      // Gamma(-1/2) is negative, and so is the coefficient of (1 - z)^(-1/2).
      .and(all(f21, List(-0.5, 1.5, 0.5, 1.0), -Inf, List(-Inf, -Inf, Inf, -Inf)))
  }

  pureTest("a lower parameter at 0 or a negative integer is NaN unless the series ends before it") {
    nanEverywhere(f21, 1.0, 2.0, -3.0, 0.5)
      .and(nanEverywhere(f21, 1.0, 2.0, 0.0, 0.5))
      .and(nanEverywhere(f21, 1.0, 2.0, -3.0, 0.0))
      .and(nanEverywhere(f21, 1.0, 2.0, -3.0, 1.0))
      .and(nanEverywhere(f21, 1.0, 2.0, -3.0, -4.0))
      .and(nanEverywhere(f32, 1.0, 2.0, 3.0, 4.0, -2.0, 0.5))
      .and(nanEverywhere(pfq(1, 1), 1.0, -2.0, 0.5))
      .and(nanEverywhere(pfq(0, 1), 0.0, 0.5))
      // The series of degree 2 ends before the lower parameter -5 is reached, and at -2 it does not.
      .and(within(value(f21, -2.0, 3.0, -5.0, 0.5), 1.75, 4.0, "2F1(-2, 3; -5; 1/2)"))
      .and(check(value(f21, -2.0, 3.0, -2.0, 0.5).isNaN, "2F1(-2, 3; -2; 1/2)"))
  }

  pureTest("3F2 takes three upper parameters and two lower ones, and nothing else") {
    val r = Real.double
    check(r.hypergeometric3F2(IArray(1.0, 2.0), IArray(4.0, 5.0), 0.5).isNaN, "two upper")
      .and(check(r.hypergeometric3F2(IArray(1.0, 2.0, 3.0), IArray(4.0), 0.5).isNaN, "one lower"))
      .and(
        check(
          r.hypergeometric3F2(IArray(1.0, 2.0, 3.0, 4.0), IArray(4.0, 5.0), 0.5).isNaN,
          "four upper"
        )
      )
  }

  pureTest("a series that neither ends nor converges is NaN: on the unit circle and beyond it") {
    nanEverywhere(f32, 1.0, 2.0, 3.0, 4.0, 5.0, 1.0)
      .and(nanEverywhere(f32, 1.0, 2.0, 3.0, 4.0, 5.0, -1.0))
      .and(nanEverywhere(f32, 1.0, 2.0, 3.0, 4.0, 5.0, 1.5))
      .and(nanEverywhere(pfq(4, 3), 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, -3.0))
      .and(nanEverywhere(pfq(2, 0), 1.0, 2.0, 0.1))
      .and(nanEverywhere(pfq(3, 1), 1.0, 2.0, 3.0, 4.0, -0.01))
  }

  pureTest("at 0 every function is 1, with the slope prod a / prod b in z and 0 elsewhere") {
    all(f21, List(2.0, 3.0, 4.0, 0.0), 1.0, List(0.0, 0.0, 0.0, 1.5))
      .and(all(f32, List(1.0, 2.0, 3.0, 4.0, 5.0, 0.0), 1.0, List(0.0, 0.0, 0.0, 0.0, 0.0, 0.3)))
      .and(all(pfq(1, 1), List(3.0, 4.0, 0.0), 1.0, List(0.0, 0.0, 0.75)))
      .and(all(pfq(0, 1), List(4.0, 0.0), 1.0, List(0.0, 0.25)))
      // 2F0 converges nowhere else.
      .and(all(pfq(2, 0), List(1.5, 2.0, 0.0), 1.0, List(0.0, 0.0, 3.0)))
      .and(all(f10, List(2.5, 0.0), 1.0, List(0.0, 2.5)))
  }

  // ---- closed forms -----------------------------------------------------------------------------

  pureTest("2F1(1, 1; 2; z) = -log(1 - z)/z, from -5000 to 0.99, to 8 u") {
    forEach(List(-5000.0, -50.0, -1.0, -0.3, -1e-5, 1e-5, 0.5, 0.99)) { z =>
      within(value(f21, 1.0, 1.0, 2.0, z), -math.log1p(-z) / z, 8.0, s"2F1(1, 1; 2; $z)")
    }
  }

  pureTest("2F1 is asin and atan: (1/2, 1/2; 3/2; x²) and (1/2, 1; 3/2; -x²), to 8 u") {
    forEach(List(0.1, 0.5, 0.9)) { x =>
      within(value(f21, 0.5, 0.5, 1.5, x * x), math.asin(x) / x, 8.0, s"asin($x)/$x")
    }.and(forEach(List(0.1, 1.0, 7.0, 100.0)) { x =>
      within(value(f21, 0.5, 1.0, 1.5, -x * x), math.atan(x) / x, 8.0, s"atan($x)/$x")
    })
  }

  pureTest("2F1(a, b; b; z) = (1 - z)^-a = 1F0(a; z), a polynomial for a negative integer a") {
    // The last two have exponents of -666 and 639: the power is held to 4 u where an exponent
    // in one double would leave it up to 500.
    val points = List(
      (2.5, 1.5, 0.3),
      (-0.5, 3.0, -7.0),
      (7.5, 0.25, -300.0),
      (0.3, 2.0, 0.95),
      (120.5, 3.0, -250.0),
      (-55.5, 0.75, -1e5)
    )
    forEach(points) { (a, b, z) =>
      within(value(f21, a, b, b, z), math.pow(1.0 - z, -a), 8.0, s"2F1($a, $b; $b; $z)")
        .and(within(value(f10, a, z), math.pow(1.0 - z, -a), 4.0, s"1F0($a; $z)"))
    }.and(forEach(List(2.5, -4.0, 0.5, 30.0)) { z =>
      val cube = (1.0 - z) * (1.0 - z) * (1.0 - z)
      within(value(f21, -3.0, 1.5, 1.5, z), cube, 8.0, s"2F1(-3, 3/2; 3/2; $z)")
        .and(within(value(f10, -3.0, z), cube, 4.0, s"1F0(-3; $z)"))
    })
  }

  pureTest("Gauss's sum at 1: 2, pi/2 and 4/pi, and Chu and Vandermonde's for a polynomial") {
    within(value(f21, 1.0, 1.0, 3.0, 1.0), 2.0, 4.0, "2F1(1, 1; 3; 1)")
      .and(within(value(f21, 0.5, 0.5, 1.5, 1.0), math.Pi / 2.0, 4.0, "2F1(1/2, 1/2; 3/2; 1)"))
      .and(within(value(f21, -0.5, -0.5, 1.0, 1.0), 4.0 / math.Pi, 4.0, "2F1(-1/2, -1/2; 1; 1)"))
      // (c - b)_n / (c)_n = (3)(4)(5) / ((5)(6)(7)).
      .and(within(value(f21, -3.0, 2.0, 5.0, 1.0), 2.0 / 7.0, 4.0, "2F1(-3, 2; 5; 1)"))
      // c - a - b = -1/2 < 0, where Gauss's sum does not hold and the polynomial still does:
      // (c - b)_2 / (c)_2 = (-2.5)(-1.5) / ((1.5)(2.5)) = 1.
      .and(within(value(f21, -2.0, 4.0, 1.5, 1.0), 1.0, 8.0, "2F1(-2, 4; 3/2; 1)"))
  }

  pureTest("Gauss's sum is exactly 0 where c - a or c - b is 0 or a negative integer") {
    val (v, g) = tape(f21, -2.5, 1.5, 0.5, 1.0)
    // c - b = -1: 1/Gamma(c - b) is 0, and so is its product with the derivative in a.
    same(v, 0.0, "2F1(-5/2, 3/2; 1/2; 1)")
      .and(same(g(0), 0.0, "d/da"))
      .and(check(g(1) != 0.0 && g(1) == -g(2), s"d/db = -d/dc, and not 0: ${g(1)}, ${g(2)}"))
      // c - a - b = 3/2 > 1: the function leaves 0 as (1 - z)^(3/2).
      .and(same(g(3), 0.0, "d/dz"))
  }

  pureTest("at 1 the slope in a keeps its digits where b is small: psi(c - a) - psi(c - a - b)") {
    // With c - a = 3 and b = d = 1e-9 the slope over the function is psi(3) - psi(3 - d), which
    // is d psi'(3) - d² psi''(3)/2 to 1e-18 of itself; the two digammas subtracted as they stand
    // would keep seven digits of it.
    val d = 1e-9
    val trigamma = math.Pi * math.Pi / 6.0 - 1.25
    val tetragamma = -2.0 * 1.2020569031595942 + 2.25
    val (v, g) = tape(f21, 1.5, d, 4.5, 1.0)
    within(g(0) / v, d * trigamma - 0.5 * d * d * tetragamma, 32.0, "d/da log 2F1 at 1")
  }

  pureTest("the slope in z at 1 is finite only where c - a - b > 1, or the series ends") {
    val (_, rising) = tape(f21, 1.0, 1.0, 2.5, 1.0)
    val (_, falling) = tape(f21, -0.5, 1.0, 1.2, 1.0)
    // 1 - 4 z + 3.2 z², whose slope at 1 is 2.4 and whose value is 0.2.
    val (v, g) = tape(f21, -2.0, 3.0, 1.5, 1.0)
    same(rising(3), Inf, "d/dz 2F1(1, 1; 5/2; 1)")
      .and(same(falling(3), -Inf, "d/dz 2F1(-1/2, 1; 6/5; 1)"))
      .and(within(v, 0.2, 8.0, "2F1(-2, 3; 3/2; 1)"))
      .and(within(g(3), 2.4, 8.0, "d/dz 2F1(-2, 3; 3/2; 1)"))
  }

  pureTest("1F1(1; 2; z) = (e^z - 1)/z from -600 to 600, and 1F1(a; a; z) = e^z, to 8 u") {
    forEach(List(-600.0, -60.0, -5.0, -1e-3, 0.5, 30.0, 600.0)) { z =>
      within(value(pfq(1, 1), 1.0, 2.0, z), math.expm1(z) / z, 8.0, s"1F1(1; 2; $z)")
    }.and(forEach(List(-20.0, -0.5, 20.0)) { z =>
      within(value(pfq(1, 1), 2.5, 2.5, z), math.exp(z), 8.0, s"1F1(5/2; 5/2; $z)")
    })
  }

  pureTest("0F1 is cos and sinh: (; 1/2; -x²/4) and (; 3/2; x²/4)") {
    // cos x is held to what one rounding of x does to it, |x sin x| at most, as well as to itself.
    forEach(List(0.5, 3.0, 10.0)) { x =>
      near(value(pfq(0, 1), 0.5, -x * x / 4.0), math.cos(x), 16.0, 1.0 + x, s"cos($x)")
    }.and(forEach(List(0.5, 20.0, 300.0)) { x =>
      within(value(pfq(0, 1), 1.5, x * x / 4.0), math.sinh(x) / x, 8.0, s"sinh($x)/$x")
    })
  }

  pureTest("2F0(-2, b; ; z) = 1 - 2 b z + b (b + 1) z², with its slopes in b and z") {
    forEach(List(-3.0, 0.5, 10.0)) { z =>
      val (v, g) = tape(pfq(2, 0), -2.0, 1.0, z)
      within(v, 1.0 - 2.0 * z + 2.0 * z * z, 4.0, s"2F0(-2, 1; ; $z)")
        .and(within(g(1), -2.0 * z + 3.0 * z * z, 8.0, s"d/db at $z"))
        .and(near(g(2), -2.0 + 4.0 * z, 8.0, 2.0 + math.abs(4.0 * z), s"d/dz at $z"))
    }
  }

  pureTest("Saalschütz's sum: a balanced 3F2 that ends, at 1 (DLMF 16.4.3)") {
    // 3F2(-n, a, b; c, 1 + a + b - c - n; 1) = (c - a)_n (c - b)_n / ((c)_n (c - a - b)_n)
    forEach(List((4, 1.5, 2.5, 0.75), (7, 0.5, 3.0, 5.25), (2, 1.0, 1.0, 3.5))) { (n, a, b, c) =>
      val expected =
        rising(c - a, n) * rising(c - b, n) / (rising(c, n) * rising(c - a - b, n))
      val obtained = value(f32, -n.toDouble, a, b, c, 1.0 + a + b - c - n, 1.0)
      within(obtained, expected, 32.0, s"3F2(-$n, $a, $b; $c, ...; 1)")
    }
  }

  pureTest("a 3F2 whose upper and lower parameters share one is the 2F1 without it, to 8 u") {
    forEach(
      List((1.0, 2.0, 3.0, 4.5, 0.7), (0.5, 1.5, 2.5, 3.0, -0.9), (-2.5, 3.0, 1.5, 2.0, 0.4))
    ) { (a, b, c, d, z) =>
      within(value(f32, a, b, c, c, d, z), value(f21, a, b, d, z), 8.0, s"($a, $b, $c; $c, $d; $z)")
    }
  }

  // ---- identities between two evaluations --------------------------------------------------------

  pureTest(
    "Euler's transformation: 2F1(a, b; c; z) = (1 - z)^(c - a - b) 2F1(c - a, c - b; c; z)"
  ) {
    forEach(
      List(
        (1.0, 2.0, 3.5, 0.6),
        (0.5, 1.25, 4.0, -3.0),
        (2.0, 0.75, 1.5, -40.0),
        (-0.5, 1.5, 2.25, 0.3),
        (3.0, 2.0, 7.5, 0.9)
      )
    ) { (a, b, c, z) =>
      val other = math.pow(1.0 - z, c - a - b) * value(f21, c - a, c - b, c, z)
      within(value(f21, a, b, c, z), other, 32.0, s"2F1($a, $b; $c; $z)")
    }
  }

  pureTest("2F1 is the same with its upper parameters exchanged, to 8 u, below 0 as above") {
    forEach(
      List(
        (2.0, 0.5, 5.0, -3.0),
        (7.5, 1.32, 1.397, -204.0),
        (-2.5, 3.0, 1.5, -0.7),
        (1.5, 0.25, 0.75, 0.8),
        (-0.5, -1.5, 2.5, -8.0)
      )
    ) { (a, b, c, z) =>
      val (v, g) = tape(f21, a, b, c, z)
      val (w, h) = tape(f21, b, a, c, z)
      within(v, w, 8.0, s"2F1($a, $b; $c; $z)")
        .and(near(g(0), h(1), 64.0, math.abs(h(1)) + math.abs(w), s"d/da at ($a, $b, $c, $z)"))
        .and(near(g(1), h(0), 64.0, math.abs(h(0)) + math.abs(w), s"d/db at ($a, $b, $c, $z)"))
    }
  }

  pureTest("the slope in z is prod a / prod b times the function of the parameters raised by 1") {
    def raised(p: Int, q: Int, x: List[Double]): Expectations =
      val f = pfq(p, q)
      val (_, g) = tape(f, x*)
      val z = x(p + q)
      val factor = x.take(p).product / x.slice(p, p + q).product
      val expected = factor * value(f, (x.take(p + q).map(_ + 1.0) :+ z)*)
      within(g(p + q), expected, 32.0, s"d/dz ${p}F$q at ${x.mkString(", ")}")
    raised(2, 1, List(1.0, 2.0, 3.5, 0.6))
      .and(raised(2, 1, List(2.5, 1.5, 4.0, -50.0)))
      .and(raised(2, 1, List(0.5, 1.25, 4.0, 1.0)))
      .and(raised(2, 1, List(-3.0, 2.5, 1.5, 2.0)))
      .and(raised(3, 2, List(1.0, 2.0, 3.0, 4.0, 5.0, 0.9)))
      .and(raised(3, 2, List(-4.0, 2.5, 3.5, 1.5, 2.5, -30.0)))
      .and(raised(1, 1, List(2.5, 1.5, 30.0)))
      .and(raised(1, 1, List(1.0, 2.0, -60.0)))
      .and(raised(0, 1, List(2.5, 400.0)))
      .and(raised(2, 2, List(0.5, 1.5, 2.5, 3.5, 10.0)))
      .and(raised(4, 3, List(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 0.5)))
  }

  // ---- the parameter that ends a series ---------------------------------------------------------

  pureTest("the slope in the parameter that ends a series: given below 1 for 2F1, NaN beyond") {
    // The function of a real `a` near -3 is real below 1, and Pfaff's transformation sums its
    // derivative there; beyond 1 it is not real, and the polynomial has no derivative in `a`.
    def central(z: Double): Double =
      val h = 1e-6
      (value(f21, -3.0 + h, 2.5, 1.5, z) - value(f21, -3.0 - h, 2.5, 1.5, z)) / (2.0 * h)
    forEach(List(-40.0, -1.0, -0.5, 0.5, 0.9)) { z =>
      val (_, g) = tape(f21, -3.0, 2.5, 1.5, z)
      closeRel(g(0), central(z), 1e-7, s"d/da 2F1(-3, 5/2; 3/2; $z)")
    }.and {
      val (v, g) = tape(f21, -3.0, 2.5, 1.5, 2.0)
      check(g(0).isNaN, s"d/da beyond 1: ${g(0)}")
        .and(check(v.isFinite && g.drop(1).forall(_.isFinite), s"the others: $v, ${g.toList}"))
    }
  }

  pureTest("for 3F2 that slope is given inside the unit circle, and NaN on and beyond it") {
    def central(z: Double): Double =
      val h = 1e-6
      val up = value(f32, -3.0 + h, 2.0, 1.5, 2.5, 3.5, z)
      val down = value(f32, -3.0 - h, 2.0, 1.5, 2.5, 3.5, z)
      (up - down) / (2.0 * h)
    forEach(List(-0.9, 0.3, 0.8)) { z =>
      val (_, g) = tape(f32, -3.0, 2.0, 1.5, 2.5, 3.5, z)
      closeRel(g(0), central(z), 1e-7, s"d/da 3F2(-3, 2, 3/2; 5/2, 7/2; $z)")
    }.and(forEach(List(-30.0, -1.0, 1.0, 2.0)) { z =>
      val (v, g) = tape(f32, -3.0, 2.0, 1.5, 2.5, 3.5, z)
      check(g(0).isNaN, s"d/da at $z: ${g(0)}")
        .and(check(v.isFinite && g.drop(1).forall(_.isFinite), s"the others at $z: ${g.toList}"))
    })
  }

  // ---- what two doubles cannot hold --------------------------------------------------------------

  pureTest("the stop rule's bound is above the ratio of every later term to the one before it") {
    // The ratio of the term k + 1 to the term k is z prod (a_i + k) / ((k + 1) prod (b_j + k)).
    // The bound at k is held against it at k and at 600 terms after it, near and far, for
    // parameters of both signs and upper ones above and below the lower ones.
    def ratio(a: IArray[Double], b: IArray[Double], z: Double, k: Double): Double =
      math.abs(z) * a.foldLeft(1.0)((r, x) => r * math.abs(x + k)) /
        ((k + 1.0) * b.foldLeft(1.0)((r, x) => r * math.abs(x + k)))
    val shapes = List(
      (IArray(5.0), IArray.empty[Double], 0.5),
      (IArray(40.5, 0.25), IArray(1.5), 0.99),
      (IArray(2.0, 3.0), IArray(60.5), -0.9),
      (IArray(-7.5, 30.0), IArray(-2.5), 0.7),
      (IArray(12.0, 0.5, 3.0), IArray(2.5, -9.5), -0.95),
      (IArray(80.0), IArray(3.0), -400.0),
      (IArray.empty[Double], IArray(0.5), 2500.0),
      (IArray(9.0, 70.0), IArray(1.5, 2.5), 30.0),
      (IArray(1.0, 2.0, 55.0), IArray(4.0, 5.0, 6.0), -12.0)
    )
    forEach(shapes) { (a, b, z) =>
      val (from, later) = HypergeometricFunctions.laterRatios(a, b, z)
      val starts = List(0.0, 1.0, 7.0, 100.0, 5000.0).map(from + _)
      forEach(starts) { k =>
        val bound = later(k)
        val worst = (0 to 600).map(j => ratio(a, b, z, k + j) / bound).max
        check(
          worst <= 1.0 + 16.0 * u,
          s"(${a.mkString(", ")}; ${b.mkString(", ")}; $z) from $k: a ratio is $worst of its bound"
        )
      }
    }
  }

  pureTest("a partial the arithmetic cannot vouch for is NaN, beside a value and partials it can") {
    // The slope in a parameter that ends the series is itself a series, which does not end.
    // - 3F2(0, 1, 8; 5, -29.5; z) is 1. At -0.8 that slope is 0.045, of terms that reach 2e21.
    // - 3F2(-21, 1, 5.5; 1.75, -37.5; -0.98) is 0.298, of terms that cancel by a factor of 49.
    //   The slope is 0.023, of terms that reach 2e26.
    // - 2F1(-25, 9.5; 4; 0.75) is 3.5e-9 by Pfaff's transformation, whose own series for the
    //   slope does not converge at w = -3; the series as it stands cancels beyond two doubles.
    // Each slope is declined. The values and the other slopes are given, and the fixture holds
    // those of the two polynomials to mpmath's.
    val (one, atZero) = tape(f32, 0.0, 1.0, 8.0, 5.0, -29.5, -0.8)
    val (v, g) = tape(f32, -21.0, 1.0, 5.5, 1.75, -37.5, -0.98)
    val (w, h) = tape(f21, -25.0, 9.5, 4.0, 0.75)
    same(one, 1.0, "3F2 with an upper parameter at 0")
      .and(same(atZero(0), NaN, "its slope in that parameter"))
      .and(check(atZero.drop(1).forall(_ == 0.0), s"its other slopes: ${atZero.toList}"))
      .and(check(!v.isNaN && !w.isNaN, s"the values $v and $w"))
      .and(same(g(0), NaN, "d/da 3F2 of degree 21"))
      .and(same(h(0), NaN, "d/da 2F1 of degree 25"))
      .and(check(g.drop(1).forall(x => !x.isNaN), s"the other slopes of 3F2: ${g.toList}"))
      .and(check(h.drop(1).forall(x => !x.isNaN), s"the other slopes of 2F1: ${h.toList}"))
  }

  pureTest("a series that cancels beyond what two doubles hold is NaN, not what is left of it") {
    // 0F1(; 1/2; -2500) is cos(100), 0.86, the sum of terms that reach 1e42.
    nanEverywhere(pfq(0, 1), 0.5, -2500.0)
      // A polynomial of degree 40 at 0.9: its sum is 2e-5, of terms that reach 1e22.
      .and(check(value(pfq(3, 2), -40.0, 30.0, 1.5, 2.0, 2.5, 0.9).isNaN, "3F2 of degree 40"))
  }
