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

import org.scalacheck.Gen
import weaver.Expectations
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

/** Every vectorised primitive of the tape, against its formula written out here, to the last bit.
  *
  * `ReverseSuite` checks the primitives against the dual-number oracle, which says that each
  * computes the right derivative. This says something narrower and stricter: that each computes
  * **the same doubles** — the value summed left to right as written below, each partial derivative
  * the expression written below — so that a primitive rewritten for speed is the same primitive
  * and not merely a correct one (docs/design.md, D-174). The arguments are the tape's inputs, so the
  * gradient is exactly what the reverse sweep makes of each partial: `0.0 + 1.0 * partial`.
  *
  * The arguments are drawn from ordinary numbers and, now and then, from the ones an order of
  * operations gets wrong: the two zeros, the infinities, `NaN`, a huge and a tiny number. The
  * counts include zero and numbers above any table's end.
  */
object ReversePrimitivesSuite extends SimpleIOSuite with Checkers:

  /** The bits of a double, every `NaN` read as one: which `NaN` comes out is the hardware's choice
    * and not the formula's, while every other bit is the formula's.
    */
  private def bits(x: Double): Long =
    if x.isNaN then 0x7ff8000000000000L else java.lang.Double.doubleToRawLongBits(x)

  /** What the reverse sweep makes of one partial derivative of the output. */
  private def swept(partial: Double): Double = 0.0 + 1.0 * partial

  private val awkward: Gen[Double] = Gen.frequency(
    12 -> Gen.choose(-3.0, 3.0),
    2 -> Gen.choose(-1e3, 1e3),
    1 -> Gen.oneOf(
      0.0,
      -0.0,
      Double.PositiveInfinity,
      Double.NegativeInfinity,
      Double.NaN,
      1e300,
      1e-300
    )
  )

  private val positive: Gen[Double] = Gen.frequency(
    12 -> Gen.choose(1e-3, 50.0),
    1 -> Gen.oneOf(0.0, 1e-300, 1e300, Double.PositiveInfinity)
  )

  private val count: Gen[Int] = Gen.frequency(
    4 -> Gen.const(0),
    8 -> Gen.choose(1, 40),
    1 -> Gen.choose(1020, 3000)
  )

  private def vectorOf[T](gen: Gen[T]): Gen[List[T]] =
    Gen.choose(0, 12).flatMap(n => Gen.listOfN(n, gen))

  /** The value, every partial and the node count of `f` at `x`, against the expected ones. */
  private def same(
      label: String,
      f: DiffFn,
      x: IArray[Double],
      value: Double,
      gradient: IArray[Double],
      nodes: Int
  ): Expectations =
    val got = Reverse.valueAndGradient(f, x)
    val expected = (value :: gradient.toList).map(bits)
    val actual = (got.value :: got.gradient.toList).map(bits)
    expect.same(expected, actual).and(expect.same(nodes, Reverse.nodeCount(f, x))).and {
      // A function read twice gives the same tape twice.
      val again = Reverse.valueAndGradient(f, x)
      expect(
        (again.value :: again.gradient.toList).map(bits) == actual,
        s"$label: two readings differ"
      )
    }

  test("sum: left to right, and every partial is one") {
    forall(vectorOf(awkward)) { values =>
      val x = IArray.from(values)
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A = Real[A].sum(v)
      same("sum", f, x, values.foldLeft(0.0)(_ + _), x.map(_ => swept(1.0)), x.length + 1)
    }
  }

  test("logSumExp: the value LogExp gives, and the softmax as its partials") {
    forall(vectorOf(awkward)) { values =>
      val x = IArray.from(values)
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A = Real[A].logSumExp(v)
      if x.isEmpty then same("logSumExp", f, x, Double.NegativeInfinity, IArray.empty, 1)
      else
        val total = LogExp.logSumExp(x)
        if total.isInfinite then same("logSumExp", f, x, total, x.map(_ => 0.0), x.length + 1)
        else
          same(
            "logSumExp",
            f,
            x,
            total,
            x.map(p => swept(math.exp(p - total))),
            x.length + 1
          )
    }
  }

  test("poissonSum: a zero count is -rate, any other the whole log mass") {
    forall(vectorOf(count.flatMap(k => positive.map(rate => (k, rate))))) { cells =>
      val ks = IArray.from(cells.map(_._1))
      val rates = IArray.from(cells.map(_._2))
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A = Real[A].poissonSum(ks, v)
      val value = cells.foldLeft(0.0) { case (s, (k, rate)) =>
        if k == 0 then s - rate else s + k * math.log(rate) - rate - Special.lgamma(k + 1.0)
      }
      val partials = cells.map((k, rate) => swept(if k == 0 then -1.0 else k / rate - 1.0))
      same("poissonSum", f, rates, value, IArray.from(partials), rates.length + 1)
    }
  }

  test("poissonLogSum: the log mass on the log scale, and k - exp(logRate)") {
    forall(vectorOf(count.flatMap(k => awkward.map(logRate => (k, logRate))))) { cells =>
      val ks = IArray.from(cells.map(_._1))
      val logRates = IArray.from(cells.map(_._2))
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A = Real[A].poissonLogSum(ks, v)
      val value = cells.foldLeft(0.0) { case (s, (k, logRate)) =>
        s + k * logRate - math.exp(logRate) - Special.lgamma(k + 1.0)
      }
      val partials = cells.map((k, logRate) => swept(k - math.exp(logRate)))
      same("poissonLogSum", f, logRates, value, IArray.from(partials), logRates.length + 1)
    }
  }

  test("normalSum with one location and one scale") {
    forall(vectorOf(awkward).flatMap(xs => awkward.flatMap(m => positive.map(s => (xs, m, s))))) {
      (xs, m, s) =>
        val n = xs.length
        val f = new DiffFn:
          def apply[A: Real](v: IArray[A]): A =
            Real[A].normalSum(Real[A].vectorOf(n)(i => v(i)), v(n), v(n + 1))
        val zs = xs.map(x => (x - m) / s)
        val quadratic = zs.foldLeft(0.0)((acc, z) => acc + z * z)
        val value = -0.5 * quadratic - n * (math.log(s) + Real.HalfLog2Pi)
        val dMu = zs.foldLeft(0.0)((acc, z) => acc + z) / s
        val dSigma = quadratic / s - n / s
        val gradient = zs.map(z => swept(-z / s)) ++ List(swept(dMu), swept(dSigma))
        same("normalSum", f, IArray.from(xs ++ List(m, s)), value, IArray.from(gradient), n + 3)
    }
  }

  test("normalSum with a location per observation") {
    forall(
      vectorOf(awkward.flatMap(y => awkward.map(mu => (y, mu)))).flatMap(c => positive.map((c, _)))
    ) { (cells, s) =>
      val n = cells.length
      val ys = IArray.from(cells.map(_._1))
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A =
          Real[A].normalSum(ys, Real[A].vectorOf(n)(i => v(i)), v(n))
      val zs = cells.map((y, mu) => (y - mu) / s)
      val quadratic = zs.foldLeft(0.0)((acc, z) => acc + z * z)
      val value = -0.5 * quadratic - n * (math.log(s) + Real.HalfLog2Pi)
      val dSigma = quadratic / s - n / s
      val gradient = zs.map(z => swept(z / s)) ++ List(swept(dSigma))
      same(
        "normalSum",
        f,
        IArray.from(cells.map(_._2) ++ List(s)),
        value,
        IArray.from(gradient),
        n + 2
      )
    }
  }

  test("normalSum with a location and a scale per observation") {
    forall(vectorOf(awkward.flatMap(y => awkward.flatMap(mu => positive.map(s => (y, mu, s)))))) {
      cells =>
        val n = cells.length
        val ys = IArray.from(cells.map(_._1))
        val f = new DiffFn:
          def apply[A: Real](v: IArray[A]): A =
            val r = Real[A]
            r.normalSum(ys, r.vectorOf(n)(i => v(i)), r.vectorOf(n)(i => v(n + i)))
        val zs = cells.map((y, mu, s) => (y - mu) / s)
        val value = cells.indices.foldLeft(0.0) { (acc, i) =>
          acc - 0.5 * zs(i) * zs(i) - math.log(cells(i)._3) - Real.HalfLog2Pi
        }
        val gradient = cells.indices.map(i => swept(zs(i) / cells(i)._3)) ++
          cells.indices.map(i => swept((zs(i) * zs(i) - 1.0) / cells(i)._3))
        same(
          "normalSum",
          f,
          IArray.from(cells.map(_._2) ++ cells.map(_._3)),
          value,
          IArray.from(gradient),
          2 * n + 1
        )
    }
  }

  test("bernoulliLogitSum: never through the probability") {
    forall(vectorOf(Gen.oneOf(0, 1).flatMap(k => awkward.map(eta => (k, eta))))) { cells =>
      val ks = IArray.from(cells.map(_._1))
      val etas = IArray.from(cells.map(_._2))
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A = Real[A].bernoulliLogitSum(ks, v)
      val value = cells.foldLeft(0.0) { case (s, (k, eta)) =>
        s + (if k == 1 then LogExp.logInvLogit(eta) else LogExp.log1mInvLogit(eta))
      }
      val partials = cells.map((k, eta) => swept(k - LogExp.invLogit(eta)))
      same("bernoulliLogitSum", f, etas, value, IArray.from(partials), etas.length + 1)
    }
  }

  test("binomialLogitSum: both log probabilities and the coefficient") {
    val cell =
      Gen.choose(0, 60).flatMap(n => Gen.choose(0, n).flatMap(k => awkward.map(eta => (k, n, eta))))
    forall(vectorOf(cell)) { cells =>
      val ks = IArray.from(cells.map(_._1))
      val ns = IArray.from(cells.map(_._2))
      val etas = IArray.from(cells.map(_._3))
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A = Real[A].binomialLogitSum(ks, ns, v)
      val value = cells.foldLeft(0.0) { case (s, (k, n, eta)) =>
        s + k * LogExp.logInvLogit(eta) + (n - k) * LogExp.log1mInvLogit(eta) +
          Real.logBinomialCoefficient(n.toDouble, k.toDouble)
      }
      val partials = cells.map((k, n, eta) => swept(k - n * LogExp.invLogit(eta)))
      same("binomialLogitSum", f, etas, value, IArray.from(partials), etas.length + 1)
    }
  }

  test("dot: left to right, each partial the other factor") {
    forall(vectorOf(awkward.flatMap(a => awkward.map(b => (a, b))))) { pairs =>
      val n = pairs.length
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A =
          val r = Real[A]
          r.dot(r.vectorOf(n)(i => v(i)), r.vectorOf(n)(i => v(n + i)))
      val value = pairs.foldLeft(0.0) { case (s, (a, b)) => s + a * b }
      val gradient = pairs.map((_, b) => swept(b)) ++ pairs.map((a, _) => swept(a))
      same(
        "dot",
        f,
        IArray.from(pairs.map(_._1) ++ pairs.map(_._2)),
        value,
        IArray.from(gradient),
        2 * n + 1
      )
    }
  }

  test("cumulativeSum: a chain of additions, the first entry the input itself") {
    forall(
      Gen
        .choose(1, 12)
        .flatMap(n => Gen.listOfN(n, awkward))
        .flatMap(xs => Gen.choose(0, xs.length - 1).map((xs, _)))
    ) { (xs, k) =>
      val n = xs.length
      val f = new DiffFn:
        def apply[A: Real](v: IArray[A]): A = Real[A].cumulativeSum(v)(k)
      val value = xs.take(k + 1).tail.foldLeft(xs.head)(_ + _)
      // The reverse sweep hands each addition's adjoint to both its parents unchanged.
      val gradient = IArray.tabulate(n)(j => if j <= k then 1.0 else 0.0)
      same("cumulativeSum", f, IArray.from(xs), value, gradient, n + (n - 1))
    }
  }

  // --- the logistic nodes, which the ordered logistic pushes again through the hook (D-183) ----

  /** Log-odds an exponential treats differently: ordinary ones, those where `exp` underflows or
    * overflows, and both sides of each.
    */
  private val logOdds: Gen[Double] = Gen.frequency(
    8 -> awkward,
    4 -> Gen.choose(-50.0, 50.0),
    2 -> Gen.choose(-800.0, 800.0),
    1 -> Gen.oneOf(
      36.7,
      -36.7,
      709.0,
      -709.0,
      710.0,
      -710.0,
      745.0,
      -745.0,
      746.0,
      -746.0,
      Double.MinPositiveValue,
      -Double.MinPositiveValue
    )
  )

  test("the logistic nodes: the value and the derivative LogExp gives, one node each") {
    forall(logOdds) { v =>
      val x = IArray(v)
      val p = LogExp.invLogit(v)
      val invLogit = new DiffFn:
        def apply[A: Real](u: IArray[A]): A = Real[A].invLogit(u(0))
      val logInvLogit = new DiffFn:
        def apply[A: Real](u: IArray[A]): A = Real[A].logInvLogit(u(0))
      val log1mInvLogit = new DiffFn:
        def apply[A: Real](u: IArray[A]): A = Real[A].log1mInvLogit(u(0))
      val log1pExp = new DiffFn:
        def apply[A: Real](u: IArray[A]): A = Real[A].log1pExp(u(0))
      same("invLogit", invLogit, x, p, IArray(swept(p * (1.0 - p))), 2)
        .and(
          same(
            "logInvLogit",
            logInvLogit,
            x,
            LogExp.logInvLogit(v),
            IArray(swept(LogExp.invLogit(-v))),
            2
          )
        )
        .and(
          same(
            "log1mInvLogit",
            log1mInvLogit,
            x,
            LogExp.log1mInvLogit(v),
            IArray(swept(-LogExp.invLogit(v))),
            2
          )
        )
        .and(
          same(
            "log1pExp",
            log1pExp,
            x,
            LogExp.log1pExp(v),
            IArray(swept(LogExp.invLogit(v))),
            2
          )
        )
    }
  }
