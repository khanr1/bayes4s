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

import org.apache.commons.numbers.gamma.RegularizedBeta
import org.apache.commons.numbers.gamma.RegularizedGamma

/** The regularized incomplete gamma and beta functions and their partial derivatives in every
  * argument, the shapes included (docs/design.md, D-182).
  *
  * The values are Apache Commons Numbers', except the incomplete beta's where a shape is large
  * ([[incBeta]]). The derivatives in the shapes are written here from the series and continued
  * fractions of DLMF chapters 8 and 15, each differentiated term by term, and each evaluated where
  * the two terms of the derivative do not cancel: below the mean `P(a, z) = D S` with `S` the
  * series of DLMF 8.7.1, above it `Q(a, z) = a D F` with `F` Legendre's fraction (DLMF 8.9.2); for
  * the beta, the series of DLMF 8.17.8 and 8.17.7 and the fraction of DLMF 8.17.22, on the side
  * whose measured cancellation is smallest. The prefix `D`, `z^a e^-z / Gamma(a + 1)`, is a number
  * like `exp(-400)` for a large shape, and an exponent held in one double would cost 400 units of
  * roundoff; it is carried in two.
  *
  * Every series and fraction is summed until its terms vanish, to at most a million terms; a sum
  * that has not converged by then gives `NaN`, as Stan's throws. That happens to the incomplete
  * gamma's series a few standard deviations below the mean of a shape of 1e11 or more; the beta's
  * sums converge at the mean of two shapes of 1e12.
  */
private[bayes4s] object Incomplete:

  // ---- the incomplete gamma ---------------------------------------------------------------------

  /** `P(a, z)`, `NaN` unless `a` is positive and finite and `z >= 0`. */
  def gammaP(a: Double, z: Double): Double =
    if !gammaDomain(a, z) then Double.NaN
    else if z == 0.0 then 0.0
    else if z == Double.PositiveInfinity then 1.0
    else RegularizedGamma.P.value(a, z)

  /** `Q(a, z) = 1 - P(a, z)`, computed directly where it is the smaller. */
  def gammaQ(a: Double, z: Double): Double =
    if !gammaDomain(a, z) then Double.NaN
    else if z == 0.0 then 1.0
    else if z == Double.PositiveInfinity then 0.0
    else RegularizedGamma.Q.value(a, z)

  /** `dP/da`, the negative of `dQ/da`; the limit 0 at `z = 0` and at `z = +Inf`. */
  def gammaPShape(a: Double, z: Double): Double =
    if !gammaDomain(a, z) then Double.NaN
    else if z == 0.0 || z == Double.PositiveInfinity then 0.0
    else if z < a + math.sqrt(a) || z <= 1.1 then lowerShape(a, z)
    else 0.0 - upperShape(a, z)

  /** `dP/dz = z^(a - 1) e^-z / Gamma(a)`, the negative of `dQ/dz`; at `z = 0` its limit, `+Inf`,
    * 1 or 0 as `a` is below, at or above 1, and 0 at `z = +Inf`. It is `D a / z`, with `D` the
    * prefix of [[gammaKernelExponent]], and `log(a/z)` joins `D`'s exponent in two doubles: at
    * `(1e-6, 1e-300)` the exponent is near 690, and in one double it would cost 300 units of
    * roundoff; and `D` itself would be subnormal at `(10, 1e-31)`, where the density is not.
    */
  def gammaPArgument(a: Double, z: Double): Double =
    if !gammaDomain(a, z) then Double.NaN
    else if z == 0.0 then if a < 1.0 then Double.PositiveInfinity else if a == 1.0 then 1.0 else 0.0
    else if z == Double.PositiveInfinity then 0.0
    else
      val (kHi, kLo) = gammaKernelExponent(a, z)
      val (aHi, aLo) = logTwo(a, 0.0)
      val (zHi, zLo) = logTwo(z, 0.0)
      val (sHi, sLo) = twoSum(kHi, aHi)
      val (tHi, tLo) = twoSum(sHi, -zHi)
      math.exp(tHi) * (1.0 + (tLo + sLo + kLo + aLo - zLo))

  private def gammaDomain(a: Double, z: Double): Boolean =
    a > 0.0 && a < Double.PositiveInfinity && z >= 0.0

  /** `dP/da = D [(log z - psi(a + 1)) S - T]` below the mean, where `P = D S`,
    * `S = sum_k t_k` with `t_k = z^k / (a + 1)_k` (DLMF 8.7.1), and `T = sum_k t_k H_k` with
    * `H_k = sum_{j=1..k} 1/(a + j)`, the derivative of `-log (a + 1)_k`. For `z < a + 1/2` both
    * terms are negative; up to `a + sqrt(a)` the first is small and positive, and nothing cancels
    * that matters.
    */
  private def lowerShape(a: Double, z: Double): Double =
    val l =
      if a < 1.0 then math.log(z) - Special.digamma(a + 1.0)
      else logRatio(z, a) - (digammaMinusLog(a) + 1.0 / a)
    @annotation.tailrec
    def sum(k: Int, t: Double, h: Double, s: Double, w: Double): Double =
      if k > MaxTerms then Double.NaN
      else
        val next = k + 1
        val term = t * z / (a + next)
        val harmonic = h + 1.0 / (a + next)
        val total = s + term
        val weighted = w + term * harmonic
        if z < a + next && term <= Eps * total && term * harmonic <= Eps * weighted then
          l * total - weighted
        else sum(next, term, harmonic, total, weighted)
    val (hi, lo) = gammaKernelExponent(a, z)
    expTimes(hi, lo, sum(0, 1.0, 0.0, 1.0, 0.0))

  /** `dQ/da = a D [(log z - psi(a)) F + F']` above the mean, where `Q = a D F` and `F` is
    * Legendre's fraction in its even contraction, `1/(b_1 + a_2/(b_2 + a_3/(b_3 + ...)))` with
    * `b_n = z + 2n - 1 - a` and `a_n = -(n - 1)(n - 1 - a)` (DLMF 8.9.2). Both terms are positive.
    *
    * `G = 1/F` is evaluated by Lentz's method, `G = b_1 prod_n C_n D_n`, and differentiated with
    * it: `G'/G = b_1'/b_1 + sum_n (C_n'/C_n + D_n'/D_n)`. Within `sqrt(a)` of the mean the sum
    * alternates and loses digits, which is why the series takes that stretch.
    */
  private def upperShape(a: Double, z: Double): Double =
    val l =
      if a < 1.0 then math.log(z) - Special.digamma(a)
      else logRatio(z, a) - digammaMinusLog(a)
    val first = z + 1.0 - a
    @annotation.tailrec
    def fraction(
        n: Int,
        c: Double,
        dc: Double,
        d: Double,
        dd: Double,
        g: Double,
        s: Double
    ): Double =
      if n > MaxTerms then Double.NaN
      else
        val an = -(n - 1.0) * (n - 1.0 - a)
        val dan = n - 1.0
        val bn = z + 2.0 * n - 1.0 - a
        val dNext = 1.0 / (bn + an * d)
        val ddNext = -(-1.0 + dan * d + an * dd) * dNext * dNext
        val cNext = bn + an / c
        val dcNext = -1.0 + dan / c - an * dc / (c * c)
        val delta = cNext * dNext
        val term = dcNext / cNext + ddNext / dNext
        val total = s + term
        if math.abs(delta - 1.0) <= Eps && math.abs(term) <= Eps * math.abs(total) then
          val f = 1.0 / (g * delta)
          l * f - f * total
        else fraction(n + 1, cNext, dcNext, dNext, ddNext, g * delta, total)
    val (hi, lo) = gammaKernelExponent(a, z)
    expTimes(hi, lo, a * fraction(2, first, -1.0, 0.0, 0.0, first, -1.0 / first))

  /** The logarithm of `D = z^a e^-z / Gamma(a + 1)` in two doubles, exponentiated by [[expTimes]]:
    * `a log z - z` is -650 at `(0.5, 650)`, and in one double it carries half an ulp of 650, 512
    * units of roundoff of `D`.
    *
    * For a large shape, `log D = a log1pmx((z - a)/a) - log(2 pi a)/2 - mu(a)`, with `mu` the
    * remainder of Stirling's series and `log1pmx(x) = log(1 + x) - x` ([[shapeTerm]]).
    */
  private def gammaKernelExponent(a: Double, z: Double): (Double, Double) =
    if a < LargeShape then
      val (lHi, lLo) = scaledLog(a, z, 0.0)
      val (sHi, sLo) = plus(lHi, lLo, -z)
      plus(sHi, sLo, -Special.lgamma(a + 1.0))
    else
      val (dHi, dLo) = twoSum(z, -a)
      val (eHi, eLo) = shapeTerm(a, dHi, dLo)
      plus(eHi, eLo, -0.5 * math.log(2.0 * math.Pi * a) - stirlingRemainder(a))

  // ---- the incomplete beta ----------------------------------------------------------------------

  /** `I_x(a, b)`, `NaN` unless `a` and `b` are positive and finite and `0 <= x <= 1`.
    *
    * Where both shapes are below [[LargeShape]] it is Commons Numbers' `RegularizedBeta`; where
    * either is at least that, `P W` or `1 - P W` from the same evaluation as the derivatives
    * ([[incBetaWithGradient]]), whose prefix `P` is formed from Stirling's series with its exponent
    * in two doubles. Commons Numbers, like SciPy, both after Boost's `ibeta`, loses up to 1e5
    * units of roundoff there — at `(2, 1e6, 2.7071e-6)`, where `I = 1 - y^n - n x y^(n-1)` with
    * `n = 1e6 + 1` gives it exactly, Commons' value is 1.1e5 units off and this one 3.
    */
  def incBeta(a: Double, b: Double, x: Double): Double =
    if !betaShapes(a, b) || !(x >= 0.0 && x <= 1.0) then Double.NaN
    else if x == 0.0 then 0.0
    else if x == 1.0 then 1.0
    else if math.max(a, b) < LargeShape then RegularizedBeta.value(x, a, b)
    else evaluate(a, b, x)._1

  /** `(I_x(a, b), dI/da, dI/db, dI/dx)` from one evaluation, the value as [[incBeta]]'s. At
    * `x = 0` and `x = 1` the derivatives in the shapes are 0 and the one in `x` is the limit of the
    * density: `+Inf`, `1/B` or 0 as the shape of that end is below, at or above 1.
    *
    * Inside, `I = P W` with `P = x^a (1 - x)^b / (a B(a, b))` and `W = 2F1(a + b, 1; a + 1; x)`,
    * by its series ([[betaSeries]]) or by the fraction of DLMF 8.17.22 ([[betaFraction]]), as
    * [[sums]] decides, so that `dI/da = P (W L_a + W_a)` and `dI/db = P (W L_b + W_b)`
    * with `L_a = log x + psi(a + b) - psi(a) - 1/a` and `L_b = log(1 - x) + psi(a + b) - psi(b)`,
    * the derivatives of `log P`. Below the mean `L_a` and `W_a` are both negative (for `b > 1`;
    * below 1 `W_a` is small), and `L_b` and `W_b` both positive; above it the same holds for the
    * mirror image `I_(1-x)(b, a) = 1 - I_x(a, b)`, whose derivatives are taken and negated.
    */
  def incBetaWithGradient(a: Double, b: Double, x: Double): (Double, Double, Double, Double) =
    val (own, da, db, dx) = evaluate(a, b, x)
    val value =
      if betaShapes(a, b) && x > 0.0 && x < 1.0 && math.max(a, b) < LargeShape then
        RegularizedBeta.value(x, a, b)
      else own
    (value, da, db, dx)

  /** `(I, dI/da, dI/db, dI/dx)` on the side [[sums]] chooses: `I = P W`, or on the mirror side
    * `I = 1 - P' W'` — unless `P' W'` is above 1/2, where `1 - P' W'` would keep only an absolute
    * accuracy, and `I` is Commons Numbers'. On the 3565 points of D-182's grids that happens only
    * for `a > b`, where Commons' values keep their digits; on `x`'s side `I` would need the
    * fraction, which at `(1e5, 1e-6, 1 - 1e-11)`, where `I` is below 1/2 at every double below 1,
    * does not converge in a million terms.
    */
  private def evaluate(a: Double, b: Double, x: Double): (Double, Double, Double, Double) =
    if !betaShapes(a, b) || !(x >= 0.0 && x <= 1.0) then
      (Double.NaN, Double.NaN, Double.NaN, Double.NaN)
    else if x == 0.0 then (0.0, 0.0, 0.0, densityAtEnd(a, b))
    else if x == 1.0 then (1.0, 0.0, 0.0, densityAtEnd(b, a))
    else
      val (wHi, wLo) = excess(x, a, b)
      val (yHi, yLo) = twoSum(1.0, -x)
      val Sums(mirrored, w, sa, sb) =
        sums(a, b, x, yHi, math.log(x), math.log1p(-x), wHi, wLo)
      if !mirrored then
        val (hi, lo) = powerExponent(a, b, x, 0.0, yHi, yLo, wHi, wLo)
        (
          expTimes(hi, lo, w / a),
          expTimes(hi, lo, sa / a),
          expTimes(hi, lo, sb / a),
          expOver(hi, lo, x, yHi)
        )
      else
        val (hi, lo) = powerExponent(b, a, yHi, yLo, x, 0.0, -wHi, -wLo)
        val complement = expTimes(hi, lo, w / b)
        val value = if complement <= 0.5 then 1.0 - complement else RegularizedBeta.value(x, a, b)
        (
          value,
          0.0 - expTimes(hi, lo, sa / b),
          0.0 - expTimes(hi, lo, sb / b),
          expOver(hi, lo, x, yHi)
        )

  /** The double next to the `x` with `I_x(a, b) = p`. */
  def invIncBeta(a: Double, b: Double, p: Double): Double =
    if !betaShapes(a, b) || !(p >= 0.0 && p <= 1.0) then Double.NaN
    else if p == 0.0 then 0.0
    else if p == 1.0 then 1.0
    else root(a, b, p)._1

  /** `(x, dx/da, dx/db, dx/dp)` for the `x` of [[invIncBeta]], by the implicit function theorem,
    * `dx/da = -(dI/da)/(dI/dx)` and `dx/dp = 1/(dI/dx)`.
    *
    * At the root `P = p / W`, so the prefix `P` — `x^a (1 - x)^b`, which moves by `a` units of
    * roundoff when `x` moves by one — need not be formed: on `x`'s side
    * `dx/dp = x (1 - x) W / (a p)`, `dx/da = -x (1 - x) (W L_a + W_a) / a` and the same for `b`;
    * on the mirror side the same for the mirror image, with `1 - p`; the side is [[sums]]'. The
    * smaller of `x` and `1 - x`, which may be subnormal, is the last factor, so that the products
    * round once.
    *
    * The partials are those at the root, not at the double returned. They are near each other,
    * since `P` is not formed, wherever the doubles are a unit of roundoff apart. Among the
    * subnormals they can be far apart: at `(0.5, 1, 1e-160)` the root is `p² = 1e-320`, about 2024
    * times the least double, and one part in 90000 from its double. So there the root's offset
    * from the double, `log(root/x)`, joins the partials, from `I = C x^a` as in
    * [[nearerSubnormal]]: it multiplies `x`, and adds to the sum whose `L` holds `log x`, or
    * `log(1 - x)` on the mirror side.
    */
  def invIncBetaWithGradient(a: Double, b: Double, p: Double): (Double, Double, Double, Double) =
    if !betaShapes(a, b) || !(p >= 0.0 && p <= 1.0) then
      (Double.NaN, Double.NaN, Double.NaN, Double.NaN)
    else if p == 0.0 then (0.0, 0.0, 0.0, 1.0 / densityAtEnd(a, b))
    else if p == 1.0 then (1.0, 0.0, 0.0, 1.0 / densityAtEnd(b, a))
    else
      val (x, y) = root(a, b, p)
      if x == 0.0 || y == 0.0 then (x, 0.0, 0.0, 0.0)
      else
        val (logX, logY, wHi, wLo) =
          if x <= y then
            val (h, l) = excess(x, a, b)
            (math.log(x), math.log1p(-x), h, l)
          else
            val (h, l) = excess(y, b, a)
            (math.log1p(-y), math.log(y), -h, -l)
        val Sums(mirrored, w, sa0, sb0) = sums(a, b, x, y, logX, logY, wHi, wLo)
        val (small, large) = if x <= y then (x, y) else (y, x)
        val offset =
          if small >= java.lang.Double.MIN_NORMAL then 0.0
          else if x <= y then math.log(p / incBeta(a, b, x)) / a
          else math.log((1.0 - p) / incBeta(b, a, y)) / b
        val (sa, sb) =
          if offset == 0.0 then (sa0, sb0)
          else if x <= y then (sa0 + w * offset, sb0)
          else (sa0, sb0 + w * offset)
        val grown = math.exp(offset) * large
        if !mirrored then
          (
            x,
            -small * (grown * (sa / a)),
            -small * (grown * (sb / a)),
            timesOver(small, grown * (w / a), p)
          )
        else
          (
            x,
            small * (grown * (sa / b)),
            small * (grown * (sb / b)),
            timesOver(small, grown * (w / b), 1.0 - p)
          )

  /** `s f / q`, with `s` and `q` exact and possibly subnormal: `f / q` first, and `s / q` where
    * that overflows, each rounded once.
    */
  private def timesOver(s: Double, f: Double, q: Double): Double =
    val r = f / q
    if r < Double.PositiveInfinity then s * r else (s / q) * f

  /** `W` and the sums `W L_a + W_a` and `W L_b + W_b` on one side: `I_x(a, b) = P W` itself, or
    * its mirror image `I_(1-x)(b, a)`, whose derivatives are those of `I` negated.
    */
  final private case class Sums(mirrored: Boolean, w: Double, a: Double, b: Double)

  /** [[Sums]] on the side whose first shape is the smaller, from the series ([[betaSeries]]) where
    * its argument is at most [[SeriesArgument]] and its sums keep their digits — their
    * cancellation times the square root of the series' length, at least 16, within
    * [[SeriesBudget]], since the rounding of `n` terms grows as `sqrt(n)`; failing that, for a
    * first shape below 1, from [[smallShapeSeries]], held to the same budget; and otherwise from
    * the fraction, on `x`'s tail.
    *
    * Below the mean of a side, `W L_a` and `W_a` are both negative and `W L_b` and `W_b` both
    * positive; above it they cancel, more as `I` nears 1, so that the side whose value is the tail
    * needs no cancellation at all, and the fraction is used there. But near the mean of two large
    * shapes the fraction needs hundreds of terms and loses digits the series keeps; and for a small
    * first shape `a`, `I` is near 1 wherever `b x` is below a few, while the mirror image's
    * fraction, with one shape near 0 and its argument near 1, needs thousands of terms until
    * `b x` is near 1. There `W L_b + W_b` cancels by about `b x/a`, since `dI/db` is of the order
    * of `a`, and [[smallShapeSeries]], which has `a` as a factor, cancels by `e^(b x)` at most. So
    * the series are tried first, and their cancellation measured rather than predicted.
    */
  private def sums(
      a: Double,
      b: Double,
      x: Double,
      y: Double,
      logX: Double,
      logY: Double,
      wHi: Double,
      wLo: Double
  ): Sums =
    def assemble(mirrored: Boolean, w: Double, wa: Double, wb: Double): (Sums, Double) =
      val (la, lb) =
        if !mirrored then logTerms(a, b, logX, logY, wHi + wLo)
        else logTerms(b, a, logY, logX, -(wHi + wLo)).swap
      (Sums(mirrored, w, w * la + wa, w * lb + wb), cancellation(w * la, wa, w * lb, wb))
    val fromSeries =
      if a <= b && x <= SeriesArgument && seriesPeak(a, b, x) <= SeriesMost then
        val (w, wa, wb, n) = betaSeries(a, b, x)
        Some((assemble(false, w, wa, wb), n))
      else if a > b && y <= SeriesArgument && seriesPeak(b, a, y) <= SeriesMost then
        val (w, wb, wa, n) = betaSeries(b, a, y)
        Some((assemble(true, w, wa, wb), n))
      else None
    def bySmallShape(mirrored: Boolean): Option[((Sums, Double), Int)] =
      val (s, r, u, logU, logV, w) =
        if !mirrored then (a, b, x, logX, logY, wHi + wLo) else (b, a, y, logY, logX, -(wHi + wLo))
      if !(s < 1.0 && u <= SeriesArgument && r * u <= SmallShapeReach) then None
      else
        val t = smallShapeSeries(s, r, u)
        val ls = logTerms(s, r, logU, logV, w)._1
        val lr = Special.digammaDifference(r, s)
        val sumS = ls * t.f + t.fs
        val sumR = lr * t.f + t.fr
        val cancel = math.max(
          (math.abs(ls) * t.fAbs + t.fsAbs) / math.abs(sumS),
          (math.abs(lr) * t.fAbs + t.frAbs) / math.abs(sumR)
        )
        val scale = math.exp(-r * logV)
        val (sa, sb) = if !mirrored then (sumS, sumR) else (sumR, sumS)
        Some(((Sums(mirrored, scale * t.f, scale * sa, scale * sb), cancel), t.n))
    def keeps(candidate: ((Sums, Double), Int)): Boolean =
      candidate._1._2 * math.sqrt(math.max(candidate._2, 16).toDouble) <= SeriesBudget
    fromSeries
      .filter(keeps)
      .orElse(bySmallShape(a > b).filter(keeps))
      .map(_._1._1)
      .getOrElse(
        if wHi > 0.0 then
          val (w, wb, wa) = betaFraction(b, a, y, x)
          assemble(true, w, wa, wb)._1
        else
          val (w, wa, wb) = betaFraction(a, b, x, y)
          assemble(false, w, wa, wb)._1
      )

  /** `F = 2F1(s, 1 - r; s + 1; u)`, its derivatives in `s` and `r`, and the sums of the magnitudes
    * of their terms, from [[smallShapeSeries]].
    */
  final private case class SmallShapeTerms(
      f: Double,
      fs: Double,
      fr: Double,
      fAbs: Double,
      fsAbs: Double,
      frAbs: Double,
      n: Int
  )

  /** [[SmallShapeTerms]] for `F = 2F1(s, 1 - r; s + 1; u) = 1 + s sum_{k>=1} t_k/(s + k)`, with
    * `t_k = (1 - r)_k u^k / k!` (DLMF 15.2.1), so that `B_u(s, r) = u^s F / s` (DLMF 8.17.7) and
    * `I_u(s, r) = R F` with `R = u^s Gamma(s + r)/(Gamma(s + 1) Gamma(r))`. Then
    * `dI/ds = R (L_s F + F_s)` and `dI/dr = R ((psi(s + r) - psi(r)) F + F_r)`, where the small
    * shape `s` is a factor of `F - 1` and of `F_r`, and of `psi(s + r) - psi(r)`: nothing of order
    * 1 cancels in them, as `log(1 - u)` and `W_r` do in [[betaSeries]]'s.
    *
    * `F_s = sum_k t_k k/(s + k)²` and `F_r = s sum_k t_k'/(s + k)`, where
    * `t_k' = (t_(k-1)' (k - r) - t_(k-1)) u / k` is carried by the recurrence, which never divides
    * by `k - r`. For `r` above 1 the terms alternate, and their magnitudes, which grow to
    * `e^(r u)`, are summed beside them for the caller's measure of cancellation.
    */
  private def smallShapeSeries(s: Double, r: Double, u: Double): SmallShapeTerms =
    @annotation.tailrec
    def sum(
        k: Int,
        t: Double,
        dt: Double,
        g: Double,
        fs: Double,
        gr: Double,
        gAbs: Double,
        fsAbs: Double,
        grAbs: Double
    ): SmallShapeTerms =
      if k > MaxTerms then
        SmallShapeTerms(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, k)
      else
        val nextT = t * (k - r) * u / k
        val nextDt = (dt * (k - r) - t) * u / k
        val inv = 1.0 / (s + k)
        val termG = nextT * inv
        val termFs = termG * k * inv
        val termGr = nextDt * inv
        val (g1, fs1, gr1) = (g + termG, fs + termFs, gr + termGr)
        val (gAbs1, fsAbs1, grAbs1) =
          (gAbs + math.abs(termG), fsAbs + math.abs(termFs), grAbs + math.abs(termGr))
        if math.abs(k + 1.0 - r) * u < k + 1.0 && math.abs(termG) <= Eps * gAbs1 &&
          math.abs(termFs) <= Eps * fsAbs1 && math.abs(termGr) <= Eps * grAbs1
        then SmallShapeTerms(1.0 + s * g1, fs1, s * gr1, 1.0 + s * gAbs1, fsAbs1, s * grAbs1, k)
        else sum(k + 1, nextT, nextDt, g1, fs1, gr1, gAbs1, fsAbs1, grAbs1)
    sum(1, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)

  /** Where the terms of [[betaSeries]] stop growing: the ratio of term `k + 1` to term `k`,
    * `(a + b + k) x / (a + 1 + k)`, falls to 1 at `k = ((a + b) x - a - 1)/(1 - x)`. The series is
    * at least that long, and not tried beyond [[SeriesMost]].
    */
  private def seriesPeak(a: Double, b: Double, x: Double): Double =
    ((a + b) * x - a - 1.0) / (1.0 - x)

  /** The larger of the two sums' cancellations, `(|u| + |v|)/|u + v|`. */
  private def cancellation(ua: Double, va: Double, ub: Double, vb: Double): Double =
    math.max(
      (math.abs(ua) + math.abs(va)) / math.abs(ua + va),
      (math.abs(ub) + math.abs(vb)) / math.abs(ub + vb)
    )

  /** The series is tried where its argument is at most this, and needs a few dozen terms. */
  private val SeriesArgument: Double = 0.75

  /** [[smallShapeSeries]] is tried where `r u` is at most this: its terms grow to `e^(r u)` while
    * their sum is near `e^(-r u)`, so that beyond a few [[SeriesBudget]] refuses it; and from
    * `r u = 1` the mirror image's fraction, which takes over, needs at most a few hundred terms.
    */
  private val SmallShapeReach: Double = 8.0

  /** The most a sum from the series may cancel, times the square root of its length (at least
    * 16), before the fraction is used: 64 for a short series, 2.4 for one of 11000 terms.
    */
  private val SeriesBudget: Double = 256.0

  /** The longest series [[SeriesBudget]] can accept, `256²` terms, with nothing cancelling: a
    * longer one is not summed, which far above the mean of a large shape — at `(100, 1e6, 0.5)`,
    * where its terms grow for a million — would take milliseconds to be refused.
    */
  private val SeriesMost: Int = 65536

  private def betaShapes(a: Double, b: Double): Boolean =
    a > 0.0 && a < Double.PositiveInfinity && b > 0.0 && b < Double.PositiveInfinity

  /** The density's limit at the end whose shape is `s`, the other being `t`: `+Inf`, `1/B(1, t)
    * = t` or 0.
    */
  private def densityAtEnd(s: Double, t: Double): Double =
    if s < 1.0 then Double.PositiveInfinity else if s == 1.0 then t else 0.0

  /** `(x, 1 - x)` for the root of `I_x(a, b) = p`: `x` found directly where it is at most 1/2 or
    * `p` is, and otherwise `1 - x`, from the mirror image `I_(1-x)(b, a) = 1 - p`. A root below 1/2
    * keeps its digits only if found as itself: `1 - y` keeps the absolute accuracy of a `y` near 1,
    * which at `(2, 1e6, 0.6)`, where `x` is 2e-6, is 1e5 units of roundoff of `x`. And for `p`
    * below 1/2, `1 - p` would round.
    */
  private def root(a: Double, b: Double, p: Double): (Double, Double) =
    if p <= 0.5 || p <= incBeta(a, b, 0.5) then
      val x = solve(a, b, p)
      (x, 1.0 - x)
    else
      val y = solve(b, a, 1.0 - p)
      (1.0 - y, y)

  /** The double next to the root of `I_x(a, b) = p`, for `0 < p < 1`: Newton's method on
    * `log I` in `log x`, where the left tail, `I ~ x^a / (a B)`, is a straight line, started from
    * that line, and kept inside a bracket that every step narrows. A step that leaves the
    * bracket is replaced by its midpoint in the bits of the double, which halves the doubles left
    * between its ends, so that 64 steps would find the root without Newton's help. The values
    * are [[incBeta]]'s, on which the choice between the two doubles around the root rests: the
    * one whose value is nearer `p`, or among the subnormals, [[nearerSubnormal]]. The slope of
    * `log I` is `x I' / I`, and near 0, where the density overflows, its limit `a`; where the
    * density underflows the step is infinite, and the bracket's midpoint is taken.
    */
  private def solve(a: Double, b: Double, p: Double): Double =
    val logP = math.log(p)
    val start = math.exp((logP + math.log(a) + Special.lbeta(a, b)) / a)
    @annotation.tailrec
    def iterate(step: Int, x: Double, lo: Double, low: Double, hi: Double, high: Double): Double =
      val value = incBeta(a, b, x)
      val (lo1, low1, hi1, high1) =
        if value < p then (x, value - p, hi, high) else (lo, low, x, value - p)
      if value == p || step >= MaxSolveSteps || math.nextUp(lo1) >= hi1 then
        if value == p then x
        else if hi1 < java.lang.Double.MIN_NORMAL then nearerSubnormal(a, b, p, lo1, hi1)
        else if -low1 <= high1 then lo1
        else hi1
      else
        val slope = x * RegularizedBeta.derivative(x, a, b) / value
        val tangent = if slope == Double.PositiveInfinity then a else slope
        val newton = x * math.exp(-(math.log(value) - logP) / tangent)
        val towards = if value < p then math.nextUp(x) else math.nextDown(x)
        val candidate = if newton == x then towards else newton
        val next =
          if candidate > lo1 && candidate < hi1 then candidate else bitMidpoint(lo1, hi1)
        iterate(step + 1, next, lo1, low1, hi1, high1)
    val first = if start > 0.0 && start < 1.0 then start else a / (a + b)
    iterate(0, first, 0.0, -p, 1.0, 1.0 - p)

  /** Of two neighbouring subnormal doubles, or 0 and the least one, the nearer to the root of
    * `I_x(a, b) = p` between them. They are far apart for their size, and `I` is no straight line
    * between them; but there `I = C x^a` to the double's precision, so the root is
    * `hi (p / I(hi))^(1/a)`. At `(1e-3, 1e5, 0.3)` it is near 1e-528, nearer 0 than 5e-324, though
    * `I` is nearer `p` at 5e-324 than at 0.
    */
  private def nearerSubnormal(a: Double, b: Double, p: Double, lo: Double, hi: Double): Double =
    val toRoot = math.log(p / incBeta(a, b, hi)) / a
    if toRoot < math.log1p((lo - hi) / (2.0 * hi)) then lo else hi

  /** The double halfway between two non-negative doubles in the order of their bits. */
  private def bitMidpoint(lo: Double, hi: Double): Double =
    java.lang.Double.longBitsToDouble(
      (java.lang.Double.doubleToRawLongBits(lo) + java.lang.Double.doubleToRawLongBits(hi)) >>> 1
    )

  final private val MaxSolveSteps = 200

  /** `w = x (a + b) - a` in two doubles: how far `x` is above the mean `a / (a + b)`, scaled by
    * `a + b`, with `a + b` and the product carried exactly.
    */
  private def excess(x: Double, a: Double, b: Double): (Double, Double) =
    val (sHi, sLo) = twoSum(a, b)
    val pHi = x * sHi
    val pLo = java.lang.Math.fma(x, sHi, -pHi)
    val (wHi, wLo) = twoSum(pHi, -a)
    twoSum(wHi, wLo + pLo + x * sLo)

  /** The logarithm of `x^a y^b / B(a, b)` in two doubles, from `x` and `y = 1 - x`, each in two
    * doubles, and the excess `w`.
    *
    * It is a sum of terms that can each be in the thousands — `a log x` is -1381 at
    * `(100, 1e6, 1e-6)` — and one double carries such a term to half a unit in its last place,
    * which `exp` turns into as many units of roundoff of the result. So each term is formed in two
    * doubles ([[logTwo]]), and the sum is exponentiated by [[expTimes]] or [[expOver]].
    *
    * For two large shapes it is Stirling's form,
    * `sqrt(ab / (2 pi (a + b))) exp(a log1pmx(w/a) + b log1pmx(-w/b) + mu(a + b) - mu(a) - mu(b))`,
    * since `x (a + b)/a = 1 + w/a` and `y (a + b)/b = 1 - w/b` ([[shapeTerm]]). For one small shape
    * `s` and one large `l`, `log B = lgamma(s) - s log l - l log1pmx(s/l) - (s - 1/2) log1p(s/l) -
    * mu(l + s) + mu(l)`, by Stirling's series for the two large gamma functions, and its `s log l`
    * joins the small shape's own term as `s log(x l)`: `Special.lbeta` forms `log1p(-l/(l + s))`,
    * where `1 - l/(l + s)` keeps four digits at `(30, 1e6)`. Below 10 for both, `log B` is a few
    * units at most, and `Special.lbeta`'s.
    */
  private def powerExponent(
      a: Double,
      b: Double,
      xHi: Double,
      xLo: Double,
      yHi: Double,
      yLo: Double,
      wHi: Double,
      wLo: Double
  ): (Double, Double) =
    if math.min(a, b) >= LargeShape then
      val (eaHi, eaLo) = shapeTerm(a, wHi, wLo)
      val (ebHi, ebLo) = shapeTerm(b, -wHi, -wLo)
      val (sHi, sLo) = twoSum(eaHi, ebHi)
      plus(
        sHi,
        sLo + eaLo + ebLo,
        0.5 * math.log(a * b / (2.0 * math.Pi * (a + b))) +
          stirlingRemainder(a + b) - stirlingRemainder(a) - stirlingRemainder(b)
      )
    else if math.max(a, b) < LargeShape then
      val (axHi, axLo) = scaledLog(a, xHi, xLo)
      val (byHi, byLo) = scaledLog(b, yHi, yLo)
      val (sHi, sLo) = twoSum(axHi, byHi)
      plus(sHi, sLo + axLo + byLo, -Special.lbeta(a, b))
    else
      val small = math.min(a, b)
      val large = math.max(a, b)
      // the small shape's power times large^small, and the large shape's power
      val (oneHi, oneLo, twoHi, twoLo) =
        if a < b then
          val (pHi, pLo) = twoProduct(xHi, large)
          val (fHi, fLo) = scaledLog(a, pHi, pLo + xLo * large)
          val (gHi, gLo) = scaledLog(b, yHi, yLo)
          (fHi, fLo, gHi, gLo)
        else
          val (pHi, pLo) = twoProduct(yHi, large)
          val (fHi, fLo) = scaledLog(b, pHi, pLo + yLo * large)
          val (gHi, gLo) = scaledLog(a, xHi, xLo)
          (fHi, fLo, gHi, gLo)
      val (rHi, rLo) = shapeTerm(large, small, 0.0)
      val (sHi, sLo) = twoSum(oneHi, twoHi)
      val (tHi, tLo) = twoSum(sHi, rHi)
      plus(
        tHi,
        tLo + sLo + oneLo + twoLo + rLo,
        -Special.lgamma(small) +
          (small - 0.5) * math.log1p(small / large) + stirlingRemainder(large + small) -
          stirlingRemainder(large)
      )

  /** `(L_a, L_b)`, the derivatives of `log P` in the two shapes, given `log x`, `log y` and the
    * excess `w`. Near the mean of two large shapes `log x` and `psi(a + b) - psi(a)` share their
    * leading digits, so `L_a` is formed as `log1p(w/a)`, `log((a + b) x / a)`, plus the small
    * remainders `psi(s) - log(s)`; elsewhere from the difference of digammas directly, `L_a` as
    * `psi(a + 1 + b) - psi(a + 1) - 1/(a + b)`: `psi(a + b) - psi(a)` and `1/a` are both near
    * `1/a` for a small `a`, and their difference would keep none of its digits at `a = 1e-6`.
    */
  private def logTerms(
      a: Double,
      b: Double,
      logX: Double,
      logY: Double,
      w: Double
  ): (Double, Double) =
    if math.min(a, b) >= LargeShape && -0.5 * a <= w && w <= a && -b <= w && w <= 0.5 * b then
      val whole = digammaMinusLog(a + b)
      (
        math.log1p(w / a) + whole - digammaMinusLog(a) - 1.0 / a,
        math.log1p(-w / b) + whole - digammaMinusLog(b)
      )
    else
      (
        logX + Special.digammaDifference(a + 1.0, b) - 1.0 / (a + b),
        logY + Special.digammaDifference(b, a)
      )

  /** `(W, dW/dp, dW/dq)` for `W = 2F1(p + q, 1; p + 1; t)`, from the fraction of DLMF 8.17.22,
    * `W = 1/(1 + d_1/(1 + d_2/(1 + ...)))` with `d_2m = m (q - m) t / ((p + 2m - 1)(p + 2m))` and
    * `d_2m+1 = -(p + m)(p + q + m) t / ((p + 2m)(p + 2m + 1))`, contracted to its odd part:
    * `1/W = beta_0 + alpha_1/(beta_1 + alpha_2/(beta_2 + ...))` with `alpha_m = -d_2m-1 d_2m` and
    * `beta_m = 1 + d_2m + d_2m+1`, evaluated by Lentz's method and differentiated with it.
    *
    * Where `t` is near 1 and `p` is large, `d_2m+1` is near -1 and `1 + d_2m+1` keeps few digits;
    * so `beta_m = 1 - t s_m` is also written `c_m + u s_m`, with `u = 1 - t` given exactly by the
    * caller (the argument `x` itself, on the mirror side) and `c_m = 1 - s_m` in a closed form,
    * `((2m + 1 - q) p + 2m² + q - 1)/((p + 2m - 1)(p + 2m + 1))`, whose cubic terms cancel in the
    * algebra and not in the arithmetic. Each `beta_m` takes the form whose rounding is the smaller,
    * `t s_m` against `|c_m| + u s_m`; its derivatives are `-t ds_m`, with no difference in either.
    * The logarithmic derivatives of the `d_n` are written with their differences done:
    * `1/(p + m) - 1/(p + 2m) = m/((p + m)(p + 2m))`. A sum of logarithmic derivatives can cancel
    * to nothing (at `q = 1`, `W = 1/(1 - t)` does not depend on `p`), so each is done when its
    * terms are below the sum of their magnitudes.
    */
  private def betaFraction(
      p: Double,
      q: Double,
      t: Double,
      u: Double
  ): (Double, Double, Double) =
    def chosen(c: Double, s: Double): Double =
      if math.abs(c) + u * s < t * s then c + u * s else 1.0 - t * s
    @annotation.tailrec
    def loop(
        m: Int,
        c: Double,
        dcp: Double,
        dcq: Double,
        d: Double,
        ddp: Double,
        ddq: Double,
        g: Double,
        sp: Double,
        sq: Double,
        scaleP: Double,
        scaleQ: Double
    ): (Double, Double, Double) =
      if m > MaxTerms then (Double.NaN, Double.NaN, Double.NaN)
      else
        val e1 = p + 2.0 * m - 1.0
        val e0 = p + 2.0 * m
        val e2 = p + 2.0 * m + 1.0
        val first = (p + m) * (p + q + m) / (e0 * e2)
        val second = m * (q - m) / (e1 * e0)
        val beta =
          chosen(((2.0 * m + 1.0 - q) * p + 2.0 * m * m + q - 1.0) / (e1 * e2), first - second)
        val betaP = -t * (first * (m / ((p + m) * e0) + (m + 1.0 - q) / ((p + q + m) * e2)) +
          second * (1.0 / e1 + 1.0 / e0))
        val betaQ = -t * (first / (p + q + m) - m / (e1 * e0))
        val k = m - 1.0
        val odd = -t * (p + k) * (p + q + k) / ((p + 2.0 * k) * (p + 2.0 * k + 1.0))
        val oddP = odd * (k / ((p + k) * (p + 2.0 * k)) +
          (k + 1.0 - q) / ((p + q + k) * (p + 2.0 * k + 1.0)))
        val oddQ = odd / (p + q + k)
        val even = t * second
        val evenP = -even * (1.0 / e1 + 1.0 / e0)
        val evenQ = t * m / (e1 * e0)
        val alpha = -odd * even
        val alphaP = -(oddP * even + odd * evenP)
        val alphaQ = -(oddQ * even + odd * evenQ)
        val dNext = nonZero(1.0 / nonZero(beta + alpha * d))
        val ddpNext = -(betaP + alphaP * d + alpha * ddp) * dNext * dNext
        val ddqNext = -(betaQ + alphaQ * d + alpha * ddq) * dNext * dNext
        val cNext = nonZero(beta + alpha / c)
        val dcpNext = betaP + alphaP / c - alpha * dcp / (c * c)
        val dcqNext = betaQ + alphaQ / c - alpha * dcq / (c * c)
        val delta = cNext * dNext
        val tp = dcpNext / cNext + ddpNext / dNext
        val tq = dcqNext / cNext + ddqNext / dNext
        val totalP = sp + tp
        val totalQ = sq + tq
        val nextScaleP = scaleP + math.abs(tp)
        val nextScaleQ = scaleQ + math.abs(tq)
        if math.abs(delta - 1.0) <= Eps && math.abs(tp) <= Eps * nextScaleP &&
          math.abs(tq) <= Eps * nextScaleQ
        then
          val w = 1.0 / (g * delta)
          (w, -w * totalP, -w * totalQ)
        else
          loop(
            m + 1,
            cNext,
            dcpNext,
            dcqNext,
            dNext,
            ddpNext,
            ddqNext,
            g * delta,
            totalP,
            totalQ,
            nextScaleP,
            nextScaleQ
          )
    val beta0 = nonZero(chosen((1.0 - q) / (p + 1.0), (p + q) / (p + 1.0)))
    val beta0P = -t * (1.0 - q) / ((p + 1.0) * (p + 1.0))
    val beta0Q = -t / (p + 1.0)
    loop(
      1,
      beta0,
      beta0P,
      beta0Q,
      0.0,
      0.0,
      0.0,
      beta0,
      beta0P / beta0,
      beta0Q / beta0,
      math.abs(beta0P / beta0),
      math.abs(beta0Q / beta0)
    )

  /** `(W, dW/da, dW/db, terms)` for `W = 2F1(a + b, 1; a + 1; x) = sum_k c_k x^k`, with
    * `c_k = prod_{j<k} (a + b + j)/(a + 1 + j)` (DLMF 15.2.1): positive terms, whose derivatives
    * are `c_k x^k` times `sum_{j<k} (1 - b)/((a + b + j)(a + 1 + j))`, the difference
    * `1/(a + b + j) - 1/(a + 1 + j)` done, and `sum_{j<k} 1/(a + b + j)`.
    * It is used where `x` is below its mean or a little above it, with `a` the smaller shape, where
    * it needs a few dozen terms near the mean for every pair of shapes, and keeps its digits there
    * where the fraction does not.
    */
  private def betaSeries(a: Double, b: Double, x: Double): (Double, Double, Double, Int) =
    @annotation.tailrec
    def sum(
        k: Int,
        t: Double,
        ha: Double,
        hb: Double,
        w: Double,
        wa: Double,
        wb: Double,
        scale: Double
    ): (Double, Double, Double, Int) =
      if k > SeriesMost then (Double.NaN, Double.NaN, Double.NaN, k)
      else
        val term = t * (a + b + k) / (a + 1.0 + k) * x
        val nextA = ha + (1.0 - b) / ((a + b + k) * (a + 1.0 + k))
        val nextB = hb + 1.0 / (a + b + k)
        val total = w + term
        val totalA = wa + term * nextA
        val totalB = wb + term * nextB
        val nextScale = scale + term * math.abs(nextA)
        if (a + b + k + 1.0) * x < a + k + 2.0 && term <= Eps * total &&
          term * math.abs(nextA) <= Eps * nextScale && term * nextB <= Eps * totalB
        then (total, totalA, totalB, k + 1)
        else sum(k + 1, term, nextA, nextB, total, totalA, totalB, nextScale)
    sum(0, 1.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)

  /** Lentz's guard: a convergent of exactly zero is replaced by a tiny one. */
  private def nonZero(v: Double): Double = if v == 0.0 then 1e-300 else v

  // ---- shared -----------------------------------------------------------------------------------

  /** A sum is done when its next term is below this fraction of it. */
  private val Eps: Double = math.ulp(1.0) / 2.0

  /** The most terms a series or fraction is given. */
  final private val MaxTerms = 1000000

  /** From this shape up, the prefixes are formed from Stirling's series with the exponent in two
    * doubles; below it, from `lgamma`, whose error is then a few units.
    */
  private val LargeShape: Double = 10.0

  /** `exp(hi)(1 + lo) f`, for an exponent `hi + lo` in two doubles. Where `exp(hi)` is near the
    * subnormal range, `log |f|` joins the exponent first, so that the product is rounded once, as
    * a subnormal if it is one: rounded first, a subnormal factor keeps an absolute accuracy that
    * `f` multiplies. At `(10, 1e-31)` the incomplete gamma's `D` is subnormal and `dP/da` is 74
    * times it, which would cost 37 units in the last place of `dP/da`.
    */
  private[bayes4s] def expTimes(hi: Double, lo: Double, f: Double): Double =
    val m = math.abs(f)
    if hi >= NearSubnormal || !(m > 0.0 && m < Double.PositiveInfinity) then
      math.exp(hi) * (1.0 + lo) * f
    else
      val (fHi, fLo) = logTwo(m, 0.0)
      val (sHi, sLo) = twoSum(hi, fHi)
      math.signum(f) * (math.exp(sHi) * (1.0 + (sLo + lo + fLo)))

  /** `exp(hi)(1 + lo) / (x y)`, the beta's density from the exponent of [[powerExponent]] and
    * `x y`, with `log x` and `log y` joining the exponent where `x y` or `exp(hi)` is near the
    * subnormal range, as in [[expTimes]]: at `(1, 1, 1e-320)` the density is 1, though both the
    * prefix and `x` are subnormal, and `1/x` overflows below 5.6e-309.
    */
  private def expOver(hi: Double, lo: Double, x: Double, y: Double): Double =
    val q = x * y
    if hi >= NearSubnormal && q >= java.lang.Double.MIN_NORMAL then math.exp(hi) * (1.0 + lo) / q
    else
      val (xHi, xLo) = logTwo(x, 0.0)
      val (yHi, yLo) = logTwo(y, 0.0)
      val (sHi, sLo) = twoSum(hi, -xHi)
      val (tHi, tLo) = twoSum(sHi, -yHi)
      math.exp(tHi) * (1.0 + (tLo + sLo + lo - xLo - yLo))

  /** An exponent below which `exp` is within a factor `e^8` of the subnormal range. */
  private val NearSubnormal: Double = -700.0

  /** `log(z / a)`, by `log1p` of `(z - a)/a` where `z - a` is exact (Sterbenz's lemma). */
  private def logRatio(z: Double, a: Double): Double =
    if 0.5 * a <= z && z <= 2.0 * a then math.log1p((z - a) / a) else math.log(z / a)

  /** `psi(a) - log(a)`, about `-1/(2a)`: for `a >= 10` by its asymptotic series (DLMF 5.11.2),
    * whose terms beyond the last kept are below 1e-20 there, so that it keeps its digits where
    * `psi(a)` and `log(a)` share them all.
    */
  private def digammaMinusLog(a: Double): Double =
    if a < LargeShape then Special.digamma(a) - math.log(a)
    else
      val inv = 1.0 / a
      val inv2 = inv * inv
      -0.5 * inv - inv2 * (1.0 / 12.0 + inv2 * (-1.0 / 120.0 + inv2 * (1.0 / 252.0 +
        inv2 * (-1.0 / 240.0 + inv2 * (1.0 / 132.0 + inv2 * (-691.0 / 32760.0 + inv2 / 12.0))))))

  /** `mu(a) = lgamma(a) - (a - 1/2) log a + a - log(2 pi)/2`, for `a >= 10`, by Stirling's series
    * (DLMF 5.11.1) to the term in `a^-13`, the next being below 3e-17 at `a = 10`.
    */
  private[bayes4s] def stirlingRemainder(a: Double): Double =
    val inv = 1.0 / a
    val inv2 = inv * inv
    inv * (1.0 / 12.0 + inv2 * (-1.0 / 360.0 + inv2 * (1.0 / 1260.0 + inv2 * (-1.0 / 1680.0 +
      inv2 * (1.0 / 1188.0 + inv2 * (-691.0 / 360360.0 + inv2 / 156.0))))))

  /** `R(s) = sum_k s^k / (2k + 3)`, for `0 <= s <= 0.81`, so that
    * `atanh(t) = t + t³ R(t²)`.
    */
  private def oddSeries(q: Double, first: Int): Double =
    @annotation.tailrec
    def sum(k: Int, power: Double, total: Double): Double =
      val term = power / (2 * k + first)
      if term <= Eps * total then total + term else sum(k + 1, power * q, total + term)
    sum(0, 1.0, 0.0)

  /** `2 atanh(t) - 2t = 2t³ R(t²)` in two doubles, with `R(q) = sum_k q^k/(2k + 3)`, for
    * `t = tHi + tLo` with `|t| <= 0.1716`: its leading part `2t³/3` is formed in two doubles, `t³`
    * by fused multiply-adds and the division by 3 with its remainder; the rest,
    * `2t³ q sum_k q^k/(2k + 5)`, is at most 0.018 of it and needs one double. So it is held to a
    * hundredth of a unit of roundoff of itself, where in one double it would carry a few: at
    * `s = 1e4` that is the difference between one and 140 units of roundoff of a prefix.
    */
  private def atanhCubic(tHi: Double, tLo: Double): (Double, Double) =
    val (sqHi, sqLo0) = twoProduct(tHi, tHi)
    val sqLo = sqLo0 + 2.0 * tHi * tLo
    val (cuHi, cuLo0) = twoProduct(sqHi, tHi)
    val cuLo = cuLo0 + sqLo * tHi + sqHi * tLo
    val third = 2.0 * cuHi / 3.0
    val thirdLo = (java.lang.Math.fma(-third, 3.0, 2.0 * cuHi) + 2.0 * cuLo) / 3.0
    val (hi, lo) = twoSum(third, 2.0 * cuHi * sqHi * oddSeries(sqHi, 5))
    twoSum(hi, lo + thirdLo)

  /** `s log1pmx(w/s) = s log(1 + w/s) - w` in two doubles, for `w = wHi + wLo` near 0
    * ([[nearZero]]).
    *
    * With `t = w/(2s + w)`, `log(1 + w/s) = 2 atanh(t)`, so that
    * `s log1pmx(w/s) = -w²/(2s + w) + 2s t³ R(t²)`. The first term holds nearly all of it and is
    * formed in two doubles from `w` and `2s + w` carried exactly; the second is smaller by `t/3`.
    * A large shape's prefix is the exponential of a number like -400, and an exponent held in one
    * double would cost 400 units of roundoff.
    */
  private def scaledLog1pmx(s: Double, wHi: Double, wLo: Double): (Double, Double) =
    val (dHi, dLo) = twoSum(2.0 * s, wHi)
    val tHi = wHi / dHi
    val tLo = (java.lang.Math.fma(-tHi, dHi, wHi) + wLo - tHi * (dLo + wLo)) / dHi
    val (qHi, qLo) = squareOver(wHi, wLo, dHi, dLo + wLo)
    val (cHi, cLo) = atanhCubic(tHi, tLo)
    val (pHi, pLo) = twoProduct(s, cHi)
    val (hi, lo) = twoSum(-qHi, pHi)
    twoSum(hi, lo + pLo + s * cLo - qLo)

  /** Whether `t = w/(2s + w)` is within [[AtanhReach]] of 0, where [[atanhCubic]] holds. */
  private def nearZero(s: Double, w: Double): Boolean =
    math.abs(w) <= AtanhReach * math.abs(2.0 * s + w)

  /** `(sqrt 2 - 1)/(sqrt 2 + 1)`: the largest `|t|` of [[logTwo]], whose argument is reduced to
    * within a factor `sqrt 2` of 1.
    */
  private val AtanhReach: Double = 0.17157287525380990

  /** `s log1pmx(w/s) = s log(1 + w/s) - w` in two doubles, with `s + w` exact in two doubles:
    * by [[scaledLog1pmx]] where `w/s` is near 0, and from [[scaledLog]] of `(s + w)/s` otherwise,
    * where `logTwo` reduces its argument and its cubic term is small again.
    */
  private def shapeTerm(s: Double, wHi: Double, wLo: Double): (Double, Double) =
    if nearZero(s, wHi) then scaledLog1pmx(s, wHi, wLo)
    else
      val (nHi, nLo) = twoSum(s, wHi)
      val rHi = nHi / s
      val rLo = (java.lang.Math.fma(-rHi, s, nHi) + nLo + wLo) / s
      val (hHi, hLo) = scaledLog(s, rHi, rLo)
      val (t, e) = twoSum(hHi, -wHi)
      twoSum(t, e + hLo - wLo)

  /** `s log(hi + lo)` in two doubles, normalised. */
  private def scaledLog(s: Double, hi: Double, lo: Double): (Double, Double) =
    val (h, l) = logTwo(hi, lo)
    val (p, e) = twoProduct(s, h)
    twoSum(p, e + s * l)

  /** `log(hi + lo)` in two doubles, for `hi + lo > 0`, normalised first. `hi + lo = 2^k m`
    * with `m` within a factor `sqrt 2` of 1, and `log m = 2 atanh(t) = 2t + 2t³ R(t²)` with
    * `t = (m - 1)/(m + 1)` in two doubles, `|t| <= 0.172`, so that [[atanhCubic]] needs a dozen
    * terms; `ln 2` is split so that `k ln2_hi` is exact. The result is normalised, its second part
    * below an ulp of the first, so that a multiple of it stays in two doubles. Its error is a few
    * hundredths of a unit of roundoff of 1, where `math.log`'s is half an ulp of the logarithm: 345
    * such units at 1e-300.
    */
  private[bayes4s] def logTwo(hi0: Double, lo0: Double): (Double, Double) =
    val (hi, lo) = twoSum(hi0, lo0)
    val subnormal = hi < java.lang.Double.MIN_NORMAL
    val (h, l, shift) = if subnormal then (hi * Two54, lo * Two54, -54) else (hi, lo, 0)
    val e = java.lang.Math.getExponent(h)
    val k = if java.lang.Math.scalb(h, -e) > Sqrt2 then e + 1 else e
    val m = java.lang.Math.scalb(h, -k)
    val mLo = java.lang.Math.scalb(l, -k)
    val (nHi, nLo) = twoSum(m - 1.0, mLo)
    val (dHi, dLo) = twoSum(m, 1.0)
    val tHi = nHi / dHi
    val tLo = (java.lang.Math.fma(-tHi, dHi, nHi) + nLo - tHi * (dLo + mLo)) / dHi
    val n = (k + shift).toDouble
    val (rHi, rLo) = twoSum(n * Ln2Hi, 2.0 * tHi)
    val (cHi, cLo) = atanhCubic(tHi, tLo)
    val (sHi, sLo) = twoSum(rHi, cHi)
    twoSum(sHi, sLo + rLo + cLo + n * Ln2Lo + 2.0 * tLo)

  /** `ln 2` in two parts, the first with 40 significant bits, so that `k ln2_hi` is exact for every
    * binary exponent `k`; the rest of `ln 2` is below 2e-31.
    */
  private val Ln2Hi: Double = 0.6931471805592082
  private val Ln2Lo: Double = 7.371002565167799e-13
  private val Sqrt2: Double = 1.4142135623730951
  private val Two54: Double = 18014398509481984.0

  /** `(hi, lo)` with `hi = a b` rounded and `hi + lo = a b` exactly, by a fused multiply-add. */
  private def twoProduct(a: Double, b: Double): (Double, Double) =
    val p = a * b
    (p, java.lang.Math.fma(a, b, -p))

  /** `hi + lo + c` in two doubles, normalised: the second below an ulp of the first. */
  private def plus(hi: Double, lo: Double, c: Double): (Double, Double) =
    val (s, e) = twoSum(hi, c)
    twoSum(s, e + lo)

  /** `(hi, lo)` with `hi = a + b` rounded and `hi + lo = a + b` exactly (Knuth's two-sum). */
  private def twoSum(a: Double, b: Double): (Double, Double) =
    val s = a + b
    val bb = s - a
    (s, (a - (s - bb)) + (b - bb))

  /** `d²/s` in two doubles, for `d = dHi + dLo` and `s = sHi + sLo` each in two. */
  private def squareOver(dHi: Double, dLo: Double, sHi: Double, sLo: Double): (Double, Double) =
    val p = dHi * dHi
    val e = java.lang.Math.fma(dHi, dHi, -p) + 2.0 * dHi * dLo
    val q = p / sHi
    val r = java.lang.Math.fma(-q, sHi, p) + e - q * sLo
    (q, r / sHi)
