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

/** The generalized hypergeometric function `pFq(a; b; z) = sum_k (a_1)_k ... (a_p)_k / ((b_1)_k ...
  * (b_q)_k) z^k / k!` (DLMF 16.2.1), with its partial derivatives in every parameter and in `z`,
  * and the members of its family that have more than the series: `1F0`, Gauss's `2F1` and
  * Kummer's `1F1` (docs/design.md, D-185).
  *
  * Everything here is written from DLMF chapters 13, 15 and 16. Nothing follows Boost, which is
  * where Stan takes its values from, and none of Stan Math's own series is ported.
  *
  * **One series, in two doubles.** A term is the one before it times `z prod (a_i + k) / ((k + 1)
  * prod (b_j + k))`, and its derivative in a parameter obeys the same recurrence with one more
  * term, which stays finite where a parameter is a negative integer and the series ends. Every
  * term, product and sum is carried in two doubles, so a series whose terms cancel by ten digits
  * still gives a double. Each pass keeps a bound on what rounding left in its sum: the `k`-th term
  * is a product of `k` rounded ratios, so the terms are summed weighted by their index, and the
  * partial sums with them. An output for which that bound is more than a quarter of a unit of
  * roundoff of its own scale is `NaN`. Nothing is returned that the arithmetic cannot vouch for.
  *
  * **Where the series is summed.** One that ends, because an upper parameter is 0 or a negative
  * integer, at every `z`. One that does not: for `p <= q` at every `z`; for `p = q + 1` inside the
  * unit circle; for `p > q + 1` nowhere but at 0.
  *
  * **Beyond the series.** `2F1` below 0 by Pfaff's transformation (DLMF 15.8.1), which moves `z`
  * to `z/(z - 1)`, between 0 and 1; at 1 by Gauss's sum (DLMF 15.4.20). `1F1` by Kummer's
  * transformation (DLMF 13.2.39) where its terms alternate. Where more than one way is open and
  * none is known to have terms of one sign, each is summed once and the one whose terms cancel
  * least is kept.
  */
private[bayes4s] object HypergeometricFunctions:

  /** A value and its partial derivatives: those in the upper parameters, then in the lower ones,
    * then in `z`; none where none were asked for.
    */
  final case class Result(value: Double, partials: IArray[Double]):
    /** The partial at `index`, 0 where none were asked for. */
    def partial(index: Int): Double = if index < partials.length then partials(index) else 0.0

  // ---- the entry points -------------------------------------------------------------------------

  /** `1F0(a; ; z) = (1 - z)^-a` (DLMF 15.4.6) with its derivatives in `a` and `z`, for every
    * `z < 1`: the exponent `-a log(1 - z)` is formed in two doubles.
    *
    * At 1 it is the limit: 0 for a negative `a`, 1 at 0 and `+Inf` above. Beyond 1 it is real only
    * for `a` at 0 or a negative integer, where it is the polynomial `(1 - z)^n` and has no
    * derivative in `a`. `NaN` elsewhere and at a non-finite argument.
    */
  def oneF0(a: Double, z: Double): Result =
    if !(isFinite(a) && isFinite(z)) then lost(2, partials = true)
    else if z < 1.0 then
      val rest = Two.sum(1.0, -z)
      val log = logOf(rest)
      val exponent = log * (-a)
      def times(factor: Double): Double = Incomplete.expTimes(exponent.hi, exponent.lo, factor)
      Result(times(1.0), IArray(times(0.0 - log.toDouble), times(a / rest.toDouble)))
    else if z == 1.0 then
      if a > 0.0 then
        Result(Double.PositiveInfinity, IArray(Double.PositiveInfinity, Double.PositiveInfinity))
      else if a == 0.0 then Result(1.0, IArray(Double.PositiveInfinity, 0.0))
      else
        val slope = if a < -1.0 then 0.0 else if a == -1.0 then -1.0 else Double.NegativeInfinity
        Result(0.0, IArray(0.0, slope))
    else if isNonPositiveInteger(a) then
      val slope = if a == 0.0 then 0.0 else a * math.pow(1.0 - z, -a - 1.0)
      Result(math.pow(1.0 - z, -a), IArray(Double.NaN, slope))
    else lost(2, partials = true)

  /** Gauss's `2F1(a, b; c; z)` with its partial derivatives in `a`, `b`, `c` and `z`.
    *
    *   - A series that ends (`a` or `b` at 0 or a negative integer): the polynomial, at every `z`,
    *     summed as it stands or after Pfaff's transformation, whichever cancels less.
    *   - `0 < z < 1`: the series (DLMF 15.2.1).
    *   - `z < 0`: Pfaff's transformation, `(1 - z)^-a F(a, c - b; c; w)` or `(1 - z)^-b F(c - a,
    *     b; c; w)` with `w = z/(z - 1)`: the one whose terms are all positive where the parameters
    *     say so, and otherwise the way whose terms cancel least.
    *   - `z = 1`: Gauss's sum where `c > a + b`, and the infinite limit where it is not.
    *   - `NaN` beyond 1, at a non-finite argument, where `c` is 0 or a negative integer that the
    *     series reaches, and where a series takes more than a million terms: within about 4e-5 of
    *     1, and below about -27000.
    */
  def twoF1(a: Double, b: Double, c: Double, z: Double, partials: Boolean): Result =
    val args = IArray(a, b, c, z)
    val endsAtA = isNonPositiveInteger(a)
    val endsAtB = isNonPositiveInteger(b)
    if !args.forall(isFinite) then lost(4, partials)
    else if z == 0.0 then atZero(IArray(a, b), IArray(c), partials)
    else if z == 1.0 then atOne(a, b, c, partials)
    else if z > 1.0 && !(endsAtA || endsAtB) then lost(4, partials)
    else
      val series = plain(IArray(Two.of(a), Two.of(b)), IArray(Two.of(c)), Two.of(z))
      val byA = pfaff(a, b, c, z, 0)
      val byB = pfaff(a, b, c, z, 1)
      if endsAtA || endsAtB then
        // The series, and each transformation whose own series ends too.
        val ending = List((endsAtA, byA), (endsAtB, byB)).collect { case (true, route) => route }
        evaluate(series :: ending, args, partials)
      else if z > 0.0 then
        if a > 0.0 && b > 0.0 && c > 0.0 then preferring(series, List(byA, byB), args, partials)
        else evaluate(List(series, byA, byB), args, partials)
      else if c > 0.0 && a > 0.0 && c > b then preferring(byA, List(byB, series), args, partials)
      else if c > 0.0 && b > 0.0 && c > a then preferring(byB, List(byA, series), args, partials)
      else evaluate(List(series, byA, byB), args, partials)

  /** `pFq(a; b; z)` with its partial derivatives in every `a_i`, every `b_j` and `z`, in that
    * order. `0F0` is `exp`, `1F0` is [[oneF0]] and `2F1` is [[twoF1]]; `1F1` is the series or
    * Kummer's transformation of it, `e^z 1F1(b - a; b; -z)`; every other shape is the series,
    * where it can be summed.
    */
  def pFq(a: IArray[Double], b: IArray[Double], z: Double, partials: Boolean): Result =
    val p = a.length
    val q = b.length
    if !(a.forall(isFinite) && b.forall(isFinite) && isFinite(z)) then lost(p + q + 1, partials)
    else if p == 0 && q == 0 then
      val value = math.exp(z)
      Result(value, if partials then IArray(value) else IArray.empty[Double])
    else if p == 1 && q == 0 then
      val result = oneF0(a(0), z)
      if partials then result else Result(result.value, IArray.empty[Double])
    else if p == 2 && q == 1 then twoF1(a(0), a(1), b(0), z, partials)
    else if z == 0.0 then atZero(a, b, partials)
    else
      val series = plain(a.map(Two.of), b.map(Two.of), Two.of(z))
      val args = a ++ b :+ z
      if p != 1 || q != 1 then evaluate(List(series), args, partials)
      else
        val other = kummer(a(0), b(0), z)
        if a(0) > 0.0 && b(0) > 0.0 && z > 0.0 then preferring(series, List(other), args, partials)
        else if b(0) > a(0) && b(0) > 0.0 && z < 0.0 then
          preferring(other, List(series), args, partials)
        else evaluate(List(series, other), args, partials)

  // ---- two doubles ------------------------------------------------------------------------------

  /** A number as the sum of two doubles, the second at most half a unit in the last place of the
    * first: 106 bits. The sums and products are Dekker's and Knuth's, the product's remainder from
    * a fused multiply-add; each is good to a few units of `2^-106` of its result.
    */
  final private case class Two(hi: Double, lo: Double):
    def +(that: Two): Two =
      val s = hi + that.hi
      val v = s - hi
      Two.normal(s, ((hi - (s - v)) + (that.hi - v)) + (lo + that.lo))

    def -(that: Two): Two = this + that.negated

    def *(that: Two): Two =
      val p = hi * that.hi
      Two.normal(p, java.lang.Math.fma(hi, that.hi, -p) + (hi * that.lo + lo * that.hi))

    def *(x: Double): Two =
      val p = hi * x
      Two.normal(p, java.lang.Math.fma(hi, x, -p) + lo * x)

    def /(that: Two): Two =
      val q = hi / that.hi
      Two.normal(q, (java.lang.Math.fma(-q, that.hi, hi) + lo - q * that.lo) / that.hi)

    def negated: Two = Two(-hi, -lo)
    def toDouble: Double = hi + lo

  private object Two:
    val Zero: Two = Two(0.0, 0.0)
    val One: Two = Two(1.0, 0.0)
    val Half: Two = Two(0.5, 0.0)
    val Lost: Two = Two(Double.NaN, Double.NaN)

    def of(x: Double): Two = Two(x, 0.0)

    /** `a + b`, exactly. */
    def sum(a: Double, b: Double): Two =
      val s = a + b
      val v = s - a
      Two(s, (a - (s - v)) + (b - v))

    /** `s + e` with the second part brought below the first; a sum that is not finite stays as it
      * is.
      */
    def normal(s: Double, e: Double): Two =
      if !isFinite(s) then Two(s, 0.0)
      else
        val hi = s + e
        Two(hi, e - (hi - s))

  /** `log(x)` of a positive number in two doubles, in two doubles. */
  private def logOf(x: Two): Two =
    val (hi, lo) = Incomplete.logTwo(x.hi, x.lo)
    Two(hi, lo)

  // ---- the series -------------------------------------------------------------------------------

  /** What one pass of the series leaves: its sum, the sum of the magnitudes of what it added, and
    * a bound on what rounding left in it. A pass that could not be finished leaves `NaN`.
    *
    * The bound has two parts. The `k`-th term is a product of `k` ratios, each rounded, so it is
    * off by `k` times [[stepError]] of itself, and the terms weighted by their index are summed for
    * that. And each addition leaves `2^-104` of what it adds, so the partial sums are summed too.
    */
  final private case class Sum(total: Two, magnitude: Double, error: Double):
    /** Whether the pass was finished. */
    def finished: Boolean = !total.hi.isNaN

    /** How much the terms cancelled: the most there is for a sum that is exactly 0 or has
      * overflowed.
      */
    def cancellation: Double =
      if total.hi == 0.0 || total.hi.isInfinite then Double.MaxValue
      else magnitude / math.abs(total.hi)

    def estimate: Estimate = Estimate(total, error)

  /** The sums a pass keeps for its bound: the terms weighted by their index, and the partial sums
    * with the terms.
    */
  final private case class Rounding(weighted: Double, added: Double):
    def next(index: Int, term: Double, sum: Double): Rounding =
      Rounding(weighted + index * math.abs(term), added + math.abs(sum) + math.abs(term))

    def bound(unit: Double): Double = unit * weighted + AdditionError * added

  private val LostSum: Sum = Sum(Two.Lost, Double.NaN, Double.NaN)

  /** A quantity in two doubles and a bound on its error, carried through the sums and products
    * that a transformation makes of the series.
    */
  final private case class Estimate(value: Two, error: Double):
    def +(that: Estimate): Estimate = Estimate(value + that.value, error + that.error)
    def -(that: Estimate): Estimate = Estimate(value - that.value, error + that.error)
    def *(factor: Two): Estimate = Estimate(value * factor, error * math.abs(factor.hi))
    def /(factor: Two): Estimate = Estimate(value / factor, error / math.abs(factor.hi))
    def negated: Estimate = Estimate(value.negated, error)

  private val LostEstimate: Estimate = Estimate(Two.Lost, Double.NaN)

  /** The value of a function and its slopes: in the upper parameters, then the lower ones, then
    * `z`; only the last where the others were not asked for.
    */
  final private case class Sums(value: Estimate, slopes: IArray[Estimate])

  /** `start prod_i (xs_i + k)`, leaving out the factor at `skip`. */
  private def shifted(xs: IArray[Two], skip: Int, k: Double, start: Two): Two =
    @annotation.tailrec
    def loop(i: Int, acc: Two): Two =
      if i >= xs.length then acc
      else if i == skip then loop(i + 1, acc)
      else loop(i + 1, acc * (xs(i) + Two.of(k)))
    loop(0, start)

  /** Whether the series ends: an upper parameter other than the one at `skip` is 0 or a negative
    * integer.
    */
  private def ends(a: IArray[Two], skip: Int): Boolean =
    a.indices.exists(i => i != skip && a(i).lo == 0.0 && isNonPositiveInteger(a(i).hi))

  /** What a series of this shape is stopped by: [[later]] and the term from which it holds. */
  final private case class Stop(uppers: IArray[Double], lowers: IArray[Double], size: Double):
    /** Past this many terms every factor `a_i + k` and `b_j + k` is positive and at least 1. */
    val from: Double =
      1.0 + math.max(
        uppers.foldLeft(0.0)((m, x) => math.max(m, math.abs(x))),
        lowers.foldLeft(0.0)((m, x) => math.max(m, math.abs(x)))
      )

    /** A bound on the ratio of every term from the `k`-th on to the one before it, for `k` past
      * [[from]].
      *
      * The ratio is `|z|` times a product of quotients `(a_i + k)/(b_j + k)`, the `k + 1` of the
      * factorial being one of the `b_j + k`, and of the reciprocals `1/(b_j + k)` left over where
      * `p <= q`. Each quotient moves towards 1 from one side as `k` grows, so the larger of it and
      * 1 bounds it from `k` on; each reciprocal only falls. The parameters are paired in order of
      * size, which keeps the quotients near 1. With more upper parameters than that, no bound
      * holds, and the series is summed only if it ends.
      */
    def later(k: Double): Double =
      if uppers.length > lowers.length then Double.PositiveInfinity
      else
        lowers.indices.foldLeft(size) { (bound, i) =>
          if i < uppers.length then bound * math.max((uppers(i) + k) / (lowers(i) + k), 1.0)
          else bound / (lowers(i) + k)
        }

  private def stopOf(a: IArray[Two], b: IArray[Two], z: Two): Stop =
    Stop(
      a.map(_.hi).sorted(using Ordering.Double.TotalOrdering.reverse),
      (b.map(_.hi) :+ 1.0).sorted(using Ordering.Double.TotalOrdering.reverse),
      math.abs(z.hi)
    )

  /** The stop rule of a series of these parameters at `z`: the term from which its bound holds,
    * and the bound on the ratio of every term from the `k`-th on to the one before it. The suite
    * holds the bound against the ratios themselves.
    */
  private[bayes4s] def laterRatios(
      a: IArray[Double],
      b: IArray[Double],
      z: Double
  ): (Double, Double => Double) =
    val stop = stopOf(a.map(Two.of), b.map(Two.of), Two.of(z))
    (stop.from, stop.later)

  /** Whether a series of this shape, which does not end, can be summed at `z`. */
  private def converges(p: Int, q: Int, size: Double): Boolean =
    p <= q || (p == q + 1 && size < 1.0)

  /** Whether what is left of a sum no longer matters: below an eighth of a unit of roundoff of
    * the sum, or below what two doubles hold of the magnitudes already added.
    */
  private def settled(tail: Double, total: Double, magnitude: Double): Boolean =
    tail <= Settled * math.abs(total) || tail <= Resolution * magnitude

  /** A sum that has overflowed: infinite with the sign of its terms where they share one, and
    * `NaN` where they do not.
    */
  private def overflowed(total: Two, magnitude: Double, term: Double): Sum =
    val oneSign = math.abs(total.hi) >= 0.5 * magnitude && total.hi * term > 0.0
    if !oneSign then LostSum
    else
      val infinite = if term > 0.0 then Double.PositiveInfinity else Double.NegativeInfinity
      Sum(Two.of(infinite), Double.PositiveInfinity, Double.PositiveInfinity)

  /** What one step of the term's recurrence adds to its relative error: `p + q + 3` products and a
    * quotient in two doubles, each within a few units of `2^-106`.
    */
  private def stepError(p: Int, q: Int): Double = (p + q + 6) * java.lang.Math.scalb(1.0, -103)

  /** The series and its derivative in `z`: `(sum t_k, sum k t_k / z)`.
    *
    * `t_{k+1} / z = t_k prod (a_i + k) / ((k + 1) prod (b_j + k))` is formed first, so that the
    * derivative needs no division by `z`. A series that does not end stops when what is left of
    * each sum is bounded, by the geometric series of [[Stop.later]], below what [[settled]] asks.
    */
  private def values(a: IArray[Two], b: IArray[Two], z: Two): (Sum, Sum) =
    val p = a.length
    val q = b.length
    val stop = stopOf(a, b, z)
    if !ends(a, -1) && !converges(p, q, stop.size) then (LostSum, LostSum)
    else
      val unit = stepError(p, q)
      @annotation.tailrec
      def loop(
          k: Int,
          t: Two,
          s: Two,
          sAbs: Double,
          sRound: Rounding,
          w: Two,
          wAbs: Double,
          wRound: Rounding
      ): (Sum, Sum) =
        val at = k.toDouble
        val below = shifted(b, -1, at, Two.of(at + 1.0))
        if below.hi == 0.0 then (LostSum, LostSum)
        else
          val c = t * shifted(a, -1, at, Two.One) / below
          val next = c * z
          val weighted = c * (at + 1.0)
          val n = k + 1
          val s1 = s + next
          val sAbs1 = sAbs + math.abs(next.hi)
          val sRound1 = sRound.next(n, next.hi, s1.hi)
          val w1 = w + weighted
          val wAbs1 = wAbs + math.abs(weighted.hi)
          val wRound1 = wRound.next(n, weighted.hi, w1.hi)
          def sums = (Sum(s1, sAbs1, sRound1.bound(unit)), Sum(w1, wAbs1, wRound1.bound(unit)))
          if c.hi == 0.0 then sums
          else if !(sAbs1 < Double.PositiveInfinity && wAbs1 < Double.PositiveInfinity) then
            (overflowed(s, sAbs, next.hi), overflowed(w, wAbs, weighted.hi))
          else
            val rho = if n > stop.from then stop.later(n.toDouble) else Double.PositiveInfinity
            val gap = 1.0 - rho
            val done = rho < 1.0 &&
              settled(math.abs(next.hi) * rho / gap, s1.hi, sAbs1) &&
              settled(math.abs(weighted.hi) * rho / gap * (1.0 + 1.0 / (n * gap)), w1.hi, wAbs1)
            if done then sums
            else if n >= MaxTerms then (LostSum, LostSum)
            else loop(n, next, s1, sAbs1, sRound1, w1, wAbs1, wRound1)
      val none = Rounding(0.0, 0.0)
      loop(0, Two.One, Two.One, 1.0, none, Two.Zero, 0.0, none)

  /** The derivative of the series in one parameter: the upper one at `index`, or the lower one at
    * `index - p`.
    *
    * With `r_k` the ratio of two terms, `d_{k+1} = r_k d_k + t_k dr_k`, and `dr_k` is `r_k / (a_m +
    * k)` for an upper parameter and `-r_k / (b_m + k)` for a lower one. The first is formed as the
    * ratio without its factor `a_m + k`, so it stays finite where that factor is 0: the series of
    * a negative integer ends there, and its derivative in that parameter goes on, a series that
    * converges where one that does not end would.
    *
    * The two parts of a step may cancel, so the bound on its rounding is not taken from the step
    * itself: the same recurrence is run on magnitudes, in one double, and the `k`-th step is off
    * by `k` times twice [[stepError]] of that.
    */
  private def slope(a: IArray[Two], b: IArray[Two], z: Two, index: Int): Sum =
    val p = a.length
    val q = b.length
    val upper = index < p
    val skip = if upper then index else -1
    val stop = stopOf(a, b, z)
    if !ends(a, skip) && !converges(p, q, stop.size) then LostSum
    else
      val unit = 2.0 * stepError(p, q)
      val own = if upper then a(index) else b(index - p)
      @annotation.tailrec
      def loop(k: Int, t: Two, d: Two, size: Double, s: Two, sAbs: Double, round: Rounding): Sum =
        val at = k.toDouble
        val below = shifted(b, -1, at, Two.of(at + 1.0))
        if below.hi == 0.0 then LostSum
        else
          val factor = own + Two.of(at)
          val rest = shifted(a, skip, at, Two.One)
          val c = t * rest / below
          val carried = d * rest / below
          val next = if upper then c * factor * z else c * z
          val step = if upper then (carried * factor + c) * z else carried * z - next / factor
          val ratio = math.abs(z.hi * rest.hi * (if upper then factor.hi else 1.0) / below.hi)
          val grown = if upper then math.abs(c.hi * z.hi) else math.abs(next.hi / factor.hi)
          val size1 = ratio * size + grown
          val n = k + 1
          val s1 = s + step
          val sAbs1 = sAbs + math.abs(step.hi)
          val round1 = round.next(n, size1, s1.hi)
          def sum = Sum(s1, sAbs1, round1.bound(unit))
          if next.hi == 0.0 && step.hi == 0.0 then sum
          else if !(sAbs1 < Double.PositiveInfinity) then LostSum
          else
            // Past `from` the weight of dr_k, 1/|a_m + k| or 1/|b_m + k|, is at most 1, so that
            // |d_{k+1}| <= rho (|d_k| + |t_k|) from here on.
            val rho = if n > stop.from then stop.later(n.toDouble) else Double.PositiveInfinity
            val gap = 1.0 - rho
            val left = (math.abs(step.hi) + math.abs(next.hi) / gap) * rho / gap
            if rho < 1.0 && settled(left, s1.hi, sAbs1) then sum
            else if n >= MaxTerms then LostSum
            else loop(n, next, step, size1, s1, sAbs1, round1)
      loop(0, Two.One, Two.Zero, 0.0, Two.Zero, 0.0, Rounding(0.0, 0.0))

  /** The series and, where asked for, its derivative in every parameter: one more pass each. */
  private def summed(
      a: IArray[Two],
      b: IArray[Two],
      z: Two,
      pass: (Sum, Sum),
      partials: Boolean
  ): Sums =
    val inShapes =
      if !partials then IArray.empty[Estimate]
      else if !pass._1.finished then IArray.fill(a.length + b.length)(LostEstimate)
      else IArray.tabulate(a.length + b.length)(i => slope(a, b, z, i).estimate)
    Sums(pass._1.estimate, inShapes :+ pass._2.estimate)

  // ---- more than one way ------------------------------------------------------------------------

  /** One way of computing a function: a series, how the function and its slopes are made of the
    * series' own, over a factor, and how that factor is put back as the result is rounded.
    * `scaled` says that there is such a factor, so that a series that overflows says nothing of
    * the function.
    */
  final private case class Route(
      a: IArray[Two],
      b: IArray[Two],
      z: Two,
      assemble: (Sums, Boolean) => Sums,
      emit: Two => Double,
      scaled: Boolean
  )

  /** The series as it stands. */
  private def plain(a: IArray[Two], b: IArray[Two], z: Two): Route =
    Route(a, b, z, (sums, _) => sums, _.toDouble, scaled = false)

  /** The function by the way whose terms cancel least, each measured by one pass for the value;
    * by the next where that one cannot vouch for the value. A partial derivative that the way
    * kept cannot give — the one in a parameter that ends the series, beyond the unit circle — is
    * taken from the next that can.
    *
    * The value is settled before any partial is summed, and from the passes for the value alone:
    * it is the same double whether or not the partials are asked for.
    */
  private def evaluate(routes: List[Route], args: IArray[Double], partials: Boolean): Result =
    def value(route: Route, pass: (Sum, Sum)): Result =
      finish(
        route.assemble(summed(route.a, route.b, route.z, pass, false), false),
        args,
        false,
        route
      )
    def all(route: Route, pass: (Sum, Sum)): Result =
      finish(route.assemble(summed(route.a, route.b, route.z, pass, true), true), args, true, route)
    @annotation.tailrec
    def from(rest: List[(Route, (Sum, Sum))]): Result =
      rest match
        case Nil => lost(args.length, partials)
        case (route, pass) :: others =>
          val first = value(route, pass)
          if first.value.isNaN then from(others)
          else if !partials then first
          else
            others.foldLeft(all(route, pass)) { (kept, next) =>
              if !kept.partials.exists(_.isNaN) || value(next._1, next._2).value.isNaN then kept
              else
                val other = all(next._1, next._2)
                Result(
                  kept.value,
                  IArray.tabulate(kept.partials.length) { i =>
                    if kept.partials(i).isNaN then other.partials(i) else kept.partials(i)
                  }
                )
            }
    from(
      routes
        .map(route => (route, values(route.a, route.b, route.z)))
        .filter((_, pass) => pass._1.finished)
        .sortBy((_, pass) => pass._1.cancellation)
    )

  /** The function by `first`, a way whose terms are known to share a sign, measured against
    * nothing; and by the best of them all where that one cannot vouch for the value: its series
    * overflows before its factor brings it back.
    *
    * A partial derivative that `first` cannot vouch for, two parts of it cancelling, is taken from
    * the best of the others. The value stays the one of `first`, so that it is the same double
    * whether or not the partials are asked for.
    */
  private def preferring(
      first: Route,
      others: List[Route],
      args: IArray[Double],
      partials: Boolean
  ): Result =
    val result = evaluate(List(first), args, partials)
    if result.value.isNaN then evaluate(first :: others, args, partials)
    else if !result.partials.exists(_.isNaN) then result
    else
      val rest = evaluate(others, args, partials)
      Result(
        result.value,
        IArray.tabulate(result.partials.length) { i =>
          if result.partials(i).isNaN then rest.partials(i) else result.partials(i)
        }
      )

  /** The doubles that the estimates give, each `NaN` where its error is more than a quarter of a
    * unit of roundoff of its own scale: for the value, its size and what a rounding of `z` does to
    * it; for a partial, its size and the function's scale over the argument's (at least 1), which
    * is the bound the suites hold it to (D-181). The value is judged from the slope in `z` alone,
    * so that it is the same double whether or not the partials are asked for.
    */
  private def finish(sums: Sums, args: IArray[Double], partials: Boolean, route: Route): Result =
    val count = args.length
    val value = sums.value
    val inArgument = sums.slopes(sums.slopes.length - 1)
    val own = math.abs(value.value.hi) + math.abs(args(count - 1) * inArgument.value.hi)
    val vouched = value.error <= Accepted * own && !(route.scaled && !isFinite(value.value.hi))
    if !vouched then lost(count, partials)
    else if !partials then Result(route.emit(value.value), IArray.empty[Double])
    else
      val scale = math.abs(value.value.hi) + args.indices.foldLeft(0.0) { (total, i) =>
        val term = math.abs(args(i) * sums.slopes(i).value.hi)
        if term < Double.PositiveInfinity then total + term else total
      }
      val out = IArray.tabulate(count) { i =>
        val g = sums.slopes(i)
        val bound = Accepted * (math.abs(g.value.hi) + scale / math.max(1.0, math.abs(args(i))))
        if g.error <= bound then route.emit(g.value) else Double.NaN
      }
      Result(route.emit(value.value), out)

  private def lost(count: Int, partials: Boolean): Result =
    Result(Double.NaN, if partials then IArray.fill(count)(Double.NaN) else IArray.empty[Double])

  /** At 0 every function is 1, with the slope `prod a / prod b` in `z` and 0 in the parameters;
    * `NaN` where a lower parameter is 0 or a negative integer that the series reaches.
    */
  private def atZero(a: IArray[Double], b: IArray[Double], partials: Boolean): Result =
    val count = a.length + b.length + 1
    val ending = a.filter(isNonPositiveInteger).maxOption
    if b.exists(x => isNonPositiveInteger(x) && !ending.exists(_ > x)) then lost(count, partials)
    else if !partials then Result(1.0, IArray.empty[Double])
    else
      val slope = a.foldLeft(1.0)(_ * _) / b.foldLeft(1.0)(_ * _)
      Result(1.0, IArray.tabulate(count)(i => if i == count - 1 then slope else 0.0))

  // ---- transformations --------------------------------------------------------------------------

  /** Pfaff's transformation of `2F1` (DLMF 15.8.1), with `w = z/(z - 1)` and the upper parameter
    * at `power` as the power: `F(a, b; c; z) = (1 - z)^-a F(a, c - b; c; w)` for the first, and
    * `(1 - z)^-b F(c - a, b; c; w)` for the second.
    *
    * `c - b`, `1 - z` and `w` are carried in two doubles: as `z` goes to `-Inf`, `w` goes to 1 and
    * the function depends on `1 - w`. The partial derivatives are those of the series by the chain
    * rule, each formed in two doubles with its error: `log(1 - z)` enters the one in the parameter
    * that is the power, and `dw/dz = -1/(1 - z)²`. The power itself is `exp` of an exponent in two
    * doubles. Beyond 1, where the transformation holds for a power `-n` only, `(1 - z)^n` has the
    * sign of `(-1)^n` and no derivative in `n`.
    */
  private def pfaff(a: Double, b: Double, c: Double, z: Double, power: Int): Route =
    val rest = Two.sum(1.0, -z)
    val below = rest.hi > 0.0
    val w = Two.of(z) / rest.negated
    val exponentOf = if power == 0 then a else b
    val log = logOf(if below then rest else rest.negated)
    val exponent = log * (-exponentOf)
    val sign = if !below && (exponentOf.toLong & 1L) != 0L then -1.0 else 1.0
    val upper =
      if power == 0 then IArray(Two.of(a), Two.sum(c, -b)) else IArray(Two.sum(c, -a), Two.of(b))
    def assemble(g: Sums, partials: Boolean): Sums =
      val inW = g.slopes(g.slopes.length - 1)
      val inZ = g.value * Two.of(exponentOf) / rest - inW / (rest * rest)
      if !partials then Sums(g.value, IArray(inZ))
      else
        val own = if below then g.slopes(power) - g.value * log else LostEstimate
        if power == 0 then
          Sums(g.value, IArray(own, g.slopes(1).negated, g.slopes(1) + g.slopes(2), inZ))
        else Sums(g.value, IArray(g.slopes(0).negated, own, g.slopes(0) + g.slopes(2), inZ))
    Route(
      upper,
      IArray(Two.of(c)),
      w,
      assemble,
      x => Incomplete.expTimes(exponent.hi, exponent.lo, sign * x.toDouble),
      scaled = true
    )

  /** Kummer's transformation of `1F1` (DLMF 13.2.39): `M(a; b; z) = e^z M(b - a; b; -z)`, whose
    * terms are positive below 0 where those of the series alternate.
    */
  private def kummer(a: Double, b: Double, z: Double): Route =
    def assemble(g: Sums, partials: Boolean): Sums =
      val inZ = g.value - g.slopes(g.slopes.length - 1)
      if !partials then Sums(g.value, IArray(inZ))
      else Sums(g.value, IArray(g.slopes(0).negated, g.slopes(0) + g.slopes(1), inZ))
    Route(
      IArray(Two.sum(b, -a)),
      IArray(Two.of(b)),
      Two.of(-z),
      assemble,
      x => Incomplete.expTimes(z, 0.0, x.toDouble),
      scaled = true
    )

  // ---- 2F1 at 1 ---------------------------------------------------------------------------------

  /** `2F1(a, b; c; 1)`: Gauss's sum where `c > a + b`; the polynomial's own sum where the series
    * ends and Gauss's sum does not hold; and elsewhere the limit from below, which is infinite
    * with the sign of `Gamma(c) / (Gamma(a) Gamma(b))`, the coefficient of `(1 - z)^(c - a - b)`
    * (DLMF 15.4.23), the derivatives in `a`, `b` and `z` growing with it and the one in `c`
    * against it.
    */
  private def atOne(a: Double, b: Double, c: Double, partials: Boolean): Result =
    val ending = isNonPositiveInteger(a) || isNonPositiveInteger(b)
    val ca = Two.sum(c, -a)
    val cb = Two.sum(c, -b)
    val gap = ca + Two.of(-b)
    val converging = gap.hi > 0.0
    if isNonPositiveInteger(c) && !ending then lost(4, partials)
    else if isNonPositiveInteger(c) || (ending && !converging) then
      val series = plain(IArray(Two.of(a), Two.of(b)), IArray(Two.of(c)), Two.One)
      evaluate(List(series), IArray(a, b, c, 1.0), partials)
    else if converging then gauss(a, b, c, ca, cb, gap, partials)
    else
      val sign = gammaSign(c) * gammaSign(a) * gammaSign(b)
      val infinite = sign * Double.PositiveInfinity
      Result(
        infinite,
        if partials then IArray(infinite, infinite, -infinite, infinite) else IArray.empty[Double]
      )

  /** `Gamma(c) Gamma(c - a - b) / (Gamma(c - a) Gamma(c - b))` for `c - a - b > 0` (DLMF 15.4.20),
    * with its partial derivatives.
    *
    * The four log-gammas are formed in two doubles: the function is near 1 where `a` or `b` is
    * small, however large `c` is, and four log-gammas of 2000 each in one double would leave it
    * a thousand units of roundoff. The derivatives in the parameters are the function times
    * differences of digammas, each formed as a difference ([[digammaStep]]). The one in `z` is
    * `a b / (c - a - b - 1)` times the function where `c - a - b > 1`; below that it is infinite,
    * unless the series ends, where it is Chu and Vandermonde's sum for the polynomial's
    * derivative.
    */
  private def gauss(
      a: Double,
      b: Double,
      c: Double,
      ca: Two,
      cb: Two,
      gap: Two,
      partials: Boolean
  ): Result =
    if isPole(ca) || isPole(cb) then gaussAtZero(a, b, c, ca, cb, gap.toDouble, partials)
    else
      val log = logGamma(Two.of(c)) + logGamma(gap) - logGamma(ca) - logGamma(cb)
      val sign = gammaSign(c) * gammaSign(ca.hi) * gammaSign(cb.hi)
      val value = Incomplete.expTimes(log.hi, log.lo, sign)
      if !partials then Result(value, IArray.empty[Double])
      else
        val s = gap.toDouble
        val (inA, inB, inC) =
          if c > 0.0 && ca.hi > 0.0 && cb.hi > 0.0 then
            // psi(c - a) - psi(s) and psi(c - b) - psi(s); the derivative in c is the difference
            // of two such steps, taken in the smaller of a and b.
            val stepB = digammaStep(s, b)
            val stepA = digammaStep(s, a)
            val mixed =
              if math.abs(a) <= math.abs(b) then digammaStep(ca.toDouble, a) - stepA
              else digammaStep(cb.toDouble, b) - stepB
            (stepB, stepA, mixed)
          else
            val (pc, ps) = (Special.digamma(c), Special.digamma(s))
            val (pa, pb) = (digamma(ca), digamma(cb))
            (pa - ps, pb - ps, pc + ps - pa - pb)
        val inZ =
          if s > 1.0 then value * (a * b / (gap - Two.One).toDouble)
          else if isNonPositiveInteger(a) || isNonPositiveInteger(b) then
            // (a b / c) F(a + 1, b + 1; c + 1; 1), a polynomial of degree n - 1.
            val endsAtA = isNonPositiveInteger(a) && (!isNonPositiveInteger(b) || a >= b)
            val (degree, other) = if endsAtA then (-a, b) else (-b, a)
            if degree == 0.0 then 0.0
            else (a * b / c) * pochhammerRatio(c - other, c + 1.0, degree - 1.0)
          else gammaSign(c) * gammaSign(a) * gammaSign(b) * Double.PositiveInfinity
        Result(value, IArray(value * inA, value * inB, value * inC, inZ))

  /** Gauss's sum where `c - a` or `c - b` is 0 or a negative integer `-m`: the function is 0 at
    * 1, being `(1 - z)^(c - a - b)` times a polynomial (DLMF 15.8.1), and its derivatives in the
    * parameters are those of `1/Gamma` at its zero, `(-1)^m m!`.
    */
  private def gaussAtZero(
      a: Double,
      b: Double,
      c: Double,
      ca: Two,
      cb: Two,
      gap: Double,
      partials: Boolean
  ): Result =
    if !partials then Result(0.0, IArray.empty[Double])
    else
      val atA = isPole(ca)
      val m = if atA then -ca.hi else -cb.hi
      val (other, moving) = if atA then (cb, b) else (ca, a)
      // The polynomial at 1, by Chu and Vandermonde: (moving)_m / (c)_m.
      val atOne = pochhammerRatio(moving, c, m)
      val inZ =
        if gap > 1.0 then 0.0
        else if gap == 1.0 then -atOne
        else if atOne > 0.0 then Double.NegativeInfinity
        else if atOne < 0.0 then Double.PositiveInfinity
        else Double.NaN
      if isPole(other) then Result(0.0, IArray(0.0, 0.0, 0.0, inZ))
      else
        val parity = if (m.toLong & 1L) == 0L then 1.0 else -1.0
        val sign = parity * gammaSign(c) * gammaSign(other.hi)
        val size = math.exp(
          Special.lgamma(m + 1.0) + Special.lgamma(c) + Special.lgamma(gap) -
            Special.lgamma(other.toDouble)
        )
        val inOwn = -sign * size
        if atA then Result(0.0, IArray(inOwn, 0.0, -inOwn, inZ))
        else Result(0.0, IArray(0.0, inOwn, -inOwn, inZ))

  /** `(x)_m / (y)_m` for a whole `m >= 0`. */
  private def pochhammerRatio(x: Double, y: Double, m: Double): Double =
    @annotation.tailrec
    def loop(k: Double, acc: Double): Double =
      if k >= m then acc else loop(k + 1.0, acc * ((x + k) / (y + k)))
    loop(0.0, 1.0)

  private def isPole(x: Two): Boolean = x.lo == 0.0 && isNonPositiveInteger(x.hi)

  /** The sign of `Gamma(x)` away from its poles. */
  private def gammaSign(x: Double): Double =
    if x > 0.0 || (math.floor(x).toLong & 1L) == 0L then 1.0 else -1.0

  /** `log |Gamma(x)| - log(2 pi)/2` in two doubles, away from the poles.
    *
    * For a positive `x`, Stirling's series (DLMF 5.11.1) from 20, where what is left of it is
    * below 1e-21, reached by the recurrence `Gamma(x + 1) = x Gamma(x)` with the product in two
    * doubles. For a negative one, the reflection formula (DLMF 5.5.3). The constant is left out
    * because Gauss's sum has two log-gammas above and two below.
    */
  private def logGamma(x: Two): Two =
    if x.hi > 0.0 then
      @annotation.tailrec
      def lift(y: Two, product: Two): (Two, Two) =
        if y.hi >= StirlingFrom then (y, product) else lift(y + Two.One, product * y)
      val (y, product) = lift(x, Two.One)
      val main = (y - Two.Half) * logOf(y) - y + Two.of(Incomplete.stirlingRemainder(y.hi))
      if y.hi == x.hi then main else main - logOf(product)
    else
      val fraction = (x.hi - math.rint(x.hi)) + x.lo
      val sine = math.abs(math.sin(math.Pi * fraction))
      Two.of(-math.log(2.0 * sine)) - logGamma(Two.One - x)

  /** `psi(x)` of a number in two doubles, away from the poles. Below 0 it is the reflection
    * formula (DLMF 5.5.4) with the distance to the nearest pole taken from both doubles: next to
    * a pole the function is the reciprocal of that distance, and `c - a` rounded to one double has
    * lost its last digits.
    */
  private def digamma(x: Two): Double =
    if x.hi > 0.0 then Special.digamma(x.toDouble)
    else
      val fraction = (x.hi - math.rint(x.hi)) + x.lo
      Special.digamma((Two.One - x).toDouble) - math.Pi / math.tan(math.Pi * fraction)

  /** `psi(x + d) - psi(x)` for `x > 0` and `x + d > 0`, as a difference: where `d` is small the
    * two digammas share their digits.
    *
    * Both are lifted to 16 by the recurrence, whose terms `1/(x + j) - 1/(x + d + j)` are formed
    * as `d / ((x + j)(x + d + j))`; from there the asymptotic series (DLMF 5.11.2) is differenced
    * term by term, with `log1p(d/x)` for the logarithms and `expm1` for the powers.
    */
  private def digammaStep(x: Double, d: Double): Double =
    @annotation.tailrec
    def lift(y: Double, total: Double): (Double, Double) =
      if math.min(y, y + d) >= DigammaFrom then (y, total)
      else lift(y + 1.0, total + d / (y * (y + d)))
    val (y, lifted) = lift(x, 0.0)
    val log = math.log1p(d / y)
    val inverse = 1.0 / (y * y)
    // (y + d)^-2k - y^-2k = y^-2k expm1(-2k log1p(d/y))
    def power(k: Int): Double = math.expm1(-2.0 * k * log)
    val series = inverse * (power(1) / 12.0 + inverse * (-power(2) / 120.0 + inverse * (power(3) /
      252.0 + inverse * (-power(4) / 240.0 + inverse * (power(5) / 132.0 + inverse *
        (-691.0 * power(6) / 32760.0))))))
    lifted + log + 0.5 * d / (y * (y + d)) - series

  // ---- shared -----------------------------------------------------------------------------------

  private def isFinite(x: Double): Boolean = !x.isNaN && !x.isInfinite

  private def isNonPositiveInteger(x: Double): Boolean = x <= 0.0 && x == math.rint(x)

  /** A sum is done when what is left of it is below this fraction of it: an eighth of a unit of
    * roundoff.
    */
  private val Settled: Double = math.ulp(1.0) / 16.0

  /** What one addition in two doubles leaves, of what it adds. */
  private val AdditionError: Double = java.lang.Math.scalb(1.0, -104)

  /** What two doubles hold of a sum's magnitude: `2^-106`. */
  private val Resolution: Double = java.lang.Math.scalb(1.0, -106)

  /** An output is given where its error is at most this fraction of its scale: a quarter of a unit
    * of roundoff.
    */
  private val Accepted: Double = math.ulp(1.0) / 8.0

  /** The most terms a series is given. */
  final private val MaxTerms = 1000000

  /** From this argument Stirling's series is used for the log-gamma. */
  private val StirlingFrom: Double = 20.0

  /** From this argument the asymptotic series is used for the digamma's differences. */
  private val DigammaFrom: Double = 16.0
