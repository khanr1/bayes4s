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

/** The Bessel functions of integer order, `J_n`, `Y_n`, `I_n` and `K_n`, each with its derivative
  * in the argument, and the logarithm of `I_v` of real order with its derivatives in the order and
  * the argument (docs/design.md, D-184).
  *
  * Everything here is written from DLMF chapter 10; nothing follows Boost, which is where Stan
  * takes these from. Each function changes method where the one before stops being the accurate
  * one:
  *
  *   - `J_n` and `Y_n` below 25: Miller's backward recurrence for `J`, normalised by
  *     `J_0² + 2 sum J_k² = 1` (DLMF 10.23.3), whose terms are all positive; `Y_0` and `Y_1` from
  *     Neumann's series in the same `J_k` (DLMF 10.8.3 and its derivative), and `Y_n` by the
  *     forward recurrence, in which `Y` is the solution that grows.
  *   - From 25, Hankel's expansion (DLMF 10.17.3 and 10.17.4) for an order whose square is at most
  *     four times the argument, with the angle `x - pi/4` formed in two doubles: in one, it would
  *     lose `x / 2^53` of a radian, which near a zero of the function is all there is of it.
  *   - From 25 and for a larger order, the forward recurrence from Hankel's `J_0` and `J_1`, or
  *     `Y_0` and `Y_1`, carried in two doubles, up to an order near the argument; beyond it `J`
  *     decays and the forward recurrence would grow the other solution, so `J` is Miller's again.
  *   - `I_n` and `log I_v`: the ascending series (DLMF 10.25.2), whose terms are positive; Hankel's
  *     expansion (DLMF 10.40.1) from 30 for an order whose square is at most twice the argument;
  *     and the uniform expansion in the order (DLMF 10.41.3), which holds for every argument, from
  *     order 20 and, from the argument 30, for the orders below 20 that Hankel's does not reach.
  *   - `K_0` and `K_1`: their series (DLMF 10.31.1 and 10.31.2) up to 1, and beyond it the
  *     trapezoidal rule on `K_v(z) = int_0^inf exp(-z cosh t) cosh(v t) dt` (DLMF 10.32.9), whose
  *     error falls faster than any power of the step. `K_n` by the forward recurrence, whose terms
  *     are all positive, and from order 20 by the uniform expansion (DLMF 10.41.4).
  *
  * A derivative in the argument is the difference or the sum of the two neighbouring orders
  * (DLMF 10.6.1 and 10.29.1), or the function times the derivative of its logarithm where the
  * same sums give that. The derivative of `log I_v` in the order is each expansion differentiated
  * term by term: DLMF 10.38.1 for the series.
  *
  * A recurrence is given a million steps; an order beyond that which no expansion reaches gives
  * `NaN`.
  */
private[bayes4s] object Bessel:

  // ---- the first and second kinds ---------------------------------------------------------------

  /** `(J_n(x), J_n'(x))` for every integer order and real argument; `NaN` at `NaN`. A negative
    * order or argument turns the sign for an odd order: `J_-n(x) = J_n(-x) = (-1)^n J_n(x)`
    * (DLMF 10.4.1).
    */
  def firstKind(n: Int, x: Double): (Double, Double) =
    if x.isNaN then (Double.NaN, Double.NaN)
    else
      val m = math.abs(n.toLong)
      val a = math.abs(x)
      val (below, at, above) =
        if a == 0.0 then (if m == 1L then 1.0 else 0.0, if m == 0L then 1.0 else 0.0, 0.0)
        else if a == Double.PositiveInfinity then (0.0, 0.0, 0.0)
        else firstThree(m, a)
      val slope = 0.5 * (below - above)
      val turned = (m & 1L) == 1L && ((n < 0) != (x < 0.0))
      // The derivative turns once more with the argument.
      (if turned then -at else at, if turned != (x < 0.0) then -slope else slope)

  /** `(Y_n(x), Y_n'(x))` for every integer order and `x > 0`: `NaN` below 0, and `-Inf` rising at
    * 0, where Stan throws. `Y_-n = (-1)^n Y_n` (DLMF 10.4.1). Where `Y_n` has overflowed, its
    * derivative is `+Inf`.
    */
  def secondKind(n: Int, x: Double): (Double, Double) =
    if x.isNaN || x < 0.0 then (Double.NaN, Double.NaN)
    else
      val m = math.abs(n.toLong)
      val (below, at, above) =
        if x == 0.0 then Overflowed
        else if x == Double.PositiveInfinity then (0.0, 0.0, 0.0)
        else secondThree(m, x)
      val slope =
        if at == Double.NegativeInfinity then Double.PositiveInfinity else 0.5 * (below - above)
      if n < 0 && (m & 1L) == 1L then (-at, -slope) else (at, slope)

  private val Overflowed: (Double, Double, Double) =
    (Double.NegativeInfinity, Double.NegativeInfinity, Double.NegativeInfinity)

  private val Unreached: (Double, Double, Double) = (Double.NaN, Double.NaN, Double.NaN)

  /** `(J_{m-1}, J_m, J_{m+1})` at `0 < x < Inf`, with `J_-1 = -J_1`. */
  private def firstThree(m: Long, x: Double): (Double, Double, Double) =
    if m >= 2L && kapteyn(m - 1.0, x) < Underflow then (0.0, 0.0, 0.0)
    else if x < SmallArgument then firstSmall(m, x)
    else if x < HankelFrom then backward(m, x).three
    else if hankelReaches(m, x) then
      if m == 0L then
        val one = hankel(1L, x)._1
        (-one, hankel(0L, x)._1, one)
      else (hankel(m - 1L, x)._1, hankel(m, x)._1, hankel(m + 1L, x)._1)
    else if m + 1.0 <= x + math.cbrt(x) then forward(hankel(0L, x)._1, hankel(1L, x)._1, m, x)
    else backward(m, x).three

  /** `(Y_{m-1}, Y_m, Y_{m+1})` at `0 < x < Inf`, with `Y_-1 = -Y_1`.
    *
    * Below the order, `J` and `-Y` are positive, so the Wronskian `J_{v+1} Y_v - J_v Y_{v+1} =
    * 2/(pi x)` (DLMF 10.5.2) gives `|Y_{v+1}| > 2/(pi x J_v)`, and Kapteyn's bound on `J_v` one
    * from below on `|Y_{v+1}|`: where that is beyond the largest double, all three are `-Inf`
    * without a recurrence of `m` steps.
    */
  private def secondThree(m: Long, x: Double): (Double, Double, Double) =
    val overflows =
      m >= 3L && x < m - 2.0 && math.log(TwoOverPi / x) - kapteyn(m - 2.0, x) > Overflow
    if overflows then Overflowed
    else if x < HankelFrom then
      val (zero, one) = if x < SmallArgument then secondSmall(x) else neumann(backward(0L, x), x)
      climb(zero, one, m, x)
    else if hankelReaches(m, x) then
      if m == 0L then
        val one = hankel(1L, x)._2
        (-one, hankel(0L, x)._2, one)
      else (hankel(m - 1L, x)._2, hankel(m, x)._2, hankel(m + 1L, x)._2)
    else forward(hankel(0L, x)._2, hankel(1L, x)._2, m, x)

  /** An upper bound of `log J_v(x)` below the order, 0 at and above it: Kapteyn's inequality,
    * `J_v(v r) <= r^v exp(v sqrt(1 - r²)) / (1 + sqrt(1 - r²))^v` for `0 < r <= 1` (DLMF 10.14.5).
    */
  private def kapteyn(v: Double, x: Double): Double =
    if x >= v then 0.0
    else
      val r = x / v
      val w = math.sqrt((1.0 - r) * (1.0 + r))
      v * (w + math.log(r / (1.0 + w)))

  /** Below 1e-5 the first two terms of the ascending series (DLMF 10.2.2) are all of it to a
    * double: `J_k(x) = (x/2)^k / k! (1 - x²/(4(k + 1)))`, the next term being below 1e-21 of it.
    * The power is a product of `k` factors `x/(2i)`, each below 1e-5, which reaches 0 within
    * seventy.
    */
  private def firstSmall(m: Long, x: Double): (Double, Double, Double) =
    val q = 0.25 * x * x
    def corrected(k: Long, power: Double): Double = power * (1.0 - q / (k + 1.0))
    @annotation.tailrec
    def loop(k: Long, before: Double, power: Double): (Double, Double, Double) =
      val after = power * (x / (2.0 * (k + 1.0)))
      if k == m then (corrected(k - 1L, before), corrected(k, power), corrected(k + 1L, after))
      else if power == 0.0 then (0.0, 0.0, 0.0)
      else loop(k + 1L, power, after)
    if m == 0L then
      val one = corrected(1L, 0.5 * x)
      (-one, corrected(0L, 1.0), one)
    else loop(1L, 1.0, 0.5 * x)

  /** `(Y_0, Y_1)` below 1e-5, from the first terms of DLMF 10.8.1:
    * `Y_0 = (2/pi) ((log(x/2) + gamma) J_0 + x²/4)` and
    * `Y_1 = -2/(pi x) + (x/pi)(log(x/2) + gamma - 1/2)`, what is left being below 1e-19 of each.
    */
  private def secondSmall(x: Double): (Double, Double) =
    val l = logHalf(x) + EulerGamma
    val q = 0.25 * x * x
    (TwoOverPi * (l * (1.0 - q) + q), -TwoOverPi / x + (x / math.Pi) * (l - 0.5))

  /** What Miller's recurrence leaves: the three orders about `m`, `J_0` and `J_1`, and the two
    * sums of Neumann's series, `sum_{i>=1} (-1)^i J_2i / i` and
    * `sum_{i>=1} (-1)^i (J_{2i-1} - J_{2i+1}) / i`.
    */
  final private case class Backward(
      below: Double,
      at: Double,
      above: Double,
      zero: Double,
      one: Double,
      even: Double,
      odd: Double
  ):
    def three: (Double, Double, Double) = (below, at, above)

  /** Miller's algorithm: from an order well above the argument and the one wanted, where `J` is
    * taken as 0 and 1, the recurrence `J_{k-1} = (2k/x) J_k - J_{k+1}` (DLMF 10.6.1) run backwards
    * grows the solution that is `J` and leaves the other behind; the result is `J` times an
    * unknown factor, which `J_0² + 2 sum_{k>=1} J_k² = 1` (DLMF 10.23.3) gives, every term being
    * positive. The values are scaled down by 1e-100 whenever they pass 1e100.
    *
    * It starts `9 cbrt(b) + 12` above `b`, the larger of the order and the argument: beyond the
    * order, `J` falls by a factor that the cube root of the order sets, and that distance leaves
    * the starting values below a unit of roundoff of what is kept.
    */
  private def backward(m: Long, x: Double): Backward =
    val big = math.max(m + 1.0, math.max(x, 2.0))
    val reach = math.ceil(big + 9.0 * math.cbrt(big) + 12.0)
    if reach > MaxSteps then
      Backward(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
    else
      @annotation.tailrec
      def loop(
          k: Long,
          a: Double,
          b: Double,
          squares: Double,
          even: Double,
          odd: Double,
          above: Double,
          at: Double,
          below: Double
      ): Backward =
        // a is J_{k+1} and b is J_k, to the common factor.
        if k == 0L then
          val scale = 1.0 / math.sqrt(squares + b * b)
          val zero = b * scale
          val one = a * scale
          Backward(
            if m == 0L then -one else if m == 1L then zero else below * scale,
            if m == 0L then zero else at * scale,
            above * scale,
            zero,
            one,
            even * scale,
            odd * scale
          )
        else
          val next = (2.0 * k / x) * b - a
          val pair = (k & 1L) == 0L
          val half = (k / 2L).toDouble
          val sign = if ((k / 2L) & 1L) == 0L then 1.0 else -1.0
          val even1 = if pair then even + sign * b / half else even
          val odd1 = if pair then odd + sign * (next - a) / half else odd
          val squares1 = squares + 2.0 * b * b
          val above1 = if k == m + 1L then b else above
          val at1 = if k == m then b else at
          val below1 = if k == m - 1L then b else below
          if math.abs(next) > Large then
            loop(
              k - 1L,
              b * Small,
              next * Small,
              squares1 * Small * Small,
              even1 * Small,
              odd1 * Small,
              above1 * Small,
              at1 * Small,
              below1 * Small
            )
          else loop(k - 1L, b, next, squares1, even1, odd1, above1, at1, below1)
      val start = reach.toLong + (reach.toLong & 1L)
      loop(start, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)

  /** `(Y_0, Y_1)` from Neumann's series (DLMF 10.8.3):
    * `Y_0 = (2/pi)(log(x/2) + gamma) J_0 - (4/pi) sum_{i>=1} (-1)^i J_2i / i`, and its derivative
    * with `J_k' = (J_{k-1} - J_{k+1})/2`, which is `-Y_1`.
    */
  private def neumann(b: Backward, x: Double): (Double, Double) =
    val l = logHalf(x) + EulerGamma
    (TwoOverPi * (l * b.zero - 2.0 * b.even), TwoOverPi * (l * b.one + b.odd - b.zero / x))

  /** `(Y_{m-1}, Y_m, Y_{m+1})` from `Y_0` and `Y_1` by `Y_{k+1} = (2k/x) Y_k - Y_{k-1}`
    * (DLMF 10.6.1). Above the argument `Y` grows with the order, so each step's rounding stays the
    * size of the step; once it overflows, it stays `-Inf`.
    */
  private def climb(zero: Double, one: Double, m: Long, x: Double): (Double, Double, Double) =
    @annotation.tailrec
    def loop(k: Long, a: Double, b: Double): (Double, Double, Double) =
      val c = if b == Double.NegativeInfinity then b else (2.0 * k / x) * b - a
      if k == m then (a, b, c)
      else if c == Double.NegativeInfinity then Overflowed
      else loop(k + 1L, b, c)
    if m == 0L then (-one, zero, one) else loop(1L, zero, one)

  /** Whether Hankel's expansion reaches the order `m` at `x`: `m² <= 4x`, where its terms, which
    * begin as `(4m² - 1)/(8x)`, stay below 2 and fall from the second on.
    */
  private def hankelReaches(m: Long, x: Double): Boolean =
    m.toDouble * m.toDouble <= 4.0 * x

  /** `(J_n(x), Y_n(x))` by Hankel's expansion for a large argument (DLMF 10.17.3 and 10.17.4):
    * `J = sqrt(2/(pi x)) (P cos w - Q sin w)` and `Y = sqrt(2/(pi x)) (P sin w + Q cos w)` with
    * `w = x - n pi/2 - pi/4`, `P = sum_j (-1)^j a_2j / x^2j`, `Q = sum_j (-1)^j a_{2j+1} /
    * x^(2j+1)` and `a_k = prod_{i<=k} (4n² - (2i - 1)²) / (8i)`. The series is asymptotic: its
    * terms fall until `k` is near `2x`, to `exp(-2x)`, and it is summed until they are below a
    * unit of roundoff of the smaller of `P` and `Q`, or begin to grow.
    */
  private def hankel(n: Long, x: Double): (Double, Double) =
    val order = n.toDouble
    val mu = 4.0 * order * order
    @annotation.tailrec
    def sums(k: Int, t: Double, p: Double, q: Double): (Double, Double) =
      val odd = 2.0 * k - 1.0
      val next = t * (mu - odd * odd) / (8.0 * k * x)
      if odd > 2.0 * order && math.abs(next) > math.abs(t) then (p, q)
      else
        val signed = if ((k / 2) & 1) == 0 then next else -next
        val p1 = if (k & 1) == 0 then p + signed else p
        val q1 = if (k & 1) == 1 then q + signed else q
        if math.abs(next) <= Eps * math.min(math.abs(p1), math.abs(q1)) then (p1, q1)
        else sums(k + 1, next, p1, q1)
    val (p, q) = sums(1, 1.0, 1.0, 0.0)
    val (c, s) = phase(n, x)
    val a = math.sqrt(TwoOverPi / x)
    (a * (p * c - q * s), a * (p * s + q * c))

  /** The cosine and sine of `x - pi/4 - n pi/2`. `x - pi/4` is formed in two doubles, `pi/4`
    * itself being given in two, and the second enters by the addition formulas; `n pi/2` is a
    * quarter turn `n` times, which only exchanges the two and their signs.
    */
  private def phase(n: Long, x: Double): (Double, Double) =
    val hi = x - PiOver4Hi
    val v = hi - x
    val lo = (x - (hi - v)) + (-PiOver4Hi - v) - PiOver4Lo
    val (ch, sh) = (math.cos(hi), math.sin(hi))
    val (cl, sl) = (math.cos(lo), math.sin(lo))
    val c = ch * cl - sh * sl
    val s = sh * cl + ch * sl
    (n & 3L) match
      case 0L => (c, s)
      case 1L => (s, -c)
      case 2L => (-c, -s)
      case _ => (-s, c)

  /** `(f_{m-1}, f_m, f_{m+1})` from `f_0` and `f_1` by `f_{k+1} = (2k/x) f_k - f_{k-1}`
    * (DLMF 10.6.1), each value carried in two doubles. Below the argument both solutions
    * oscillate with the same amplitude, so the recurrence neither damps nor grows a rounding
    * error, and the errors of `m` steps add up: in two doubles they add up to nothing that a
    * double holds. A value that overflows stays infinite; more than a million steps give `NaN`.
    */
  private def forward(f0: Double, f1: Double, m: Long, x: Double): (Double, Double, Double) =
    @annotation.tailrec
    def loop(
        k: Long,
        aHi: Double,
        aLo: Double,
        bHi: Double,
        bLo: Double
    ): (Double, Double, Double) =
      val twice = 2.0 * k
      val pHi = bHi * twice
      val pLo = java.lang.Math.fma(bHi, twice, -pHi) + bLo * twice
      val qHi = pHi / x
      val qLo = (java.lang.Math.fma(-qHi, x, pHi) + pLo) / x
      val s = qHi - aHi
      val v = s - qHi
      val e = (qHi - (s - v)) + (-aHi - v) + (qLo - aLo)
      val cHi = s + e
      val cLo = e - (cHi - s)
      if !(math.abs(cHi) < Double.PositiveInfinity) then
        val infinite = if bHi < 0.0 then Double.NegativeInfinity else Double.PositiveInfinity
        (infinite, infinite, infinite)
      else if k == m then (aHi, bHi, cHi)
      else if k >= MaxSteps then Unreached
      else loop(k + 1L, bHi, bLo, cHi, cLo)
    if m == 0L then (-f1, f0, f1) else loop(1L, f0, 0.0, f1, 0.0)

  // ---- the modified functions -------------------------------------------------------------------

  /** `(I_n(z), I_n'(z))` for every integer order and real argument; `NaN` at `NaN`.
    * `I_-n = I_n` and `I_n(-z) = (-1)^n I_n(z)` (DLMF 10.27.1 and 10.11.1 with 10.27.6).
    */
  def modifiedFirstKind(n: Int, z: Double): (Double, Double) =
    if z.isNaN then (Double.NaN, Double.NaN)
    else
      val m = math.abs(n.toLong)
      val odd = (m & 1L) == 1L
      val a = math.abs(z)
      val (value, slope) =
        if a == 0.0 then (if m == 0L then 1.0 else 0.0, if m == 1L then 0.5 else 0.0)
        else if a == Double.PositiveInfinity then (a, a)
        else if m == 0L then (modifiedFirst(0L, a)._1, modifiedFirst(1L, a)._1)
        else modifiedFirst(m, a)
      if z < 0.0 then (if odd then -value else value, if odd then slope else -slope)
      else (value, slope)

  /** `(K_n(z), K_n'(z))` for every integer order and `z > 0`: `NaN` below 0, and `+Inf` falling at
    * 0, where Stan throws. `K_-n = K_n` (DLMF 10.27.3).
    */
  def modifiedSecondKind(n: Int, z: Double): (Double, Double) =
    if z.isNaN || z < 0.0 then (Double.NaN, Double.NaN)
    else if z == 0.0 then (Double.PositiveInfinity, Double.NegativeInfinity)
    else if z == Double.PositiveInfinity then (0.0, -0.0)
    else
      val m = math.abs(n.toLong)
      val v = m.toDouble
      if v < LargeOrder then modifiedSecondClimb(m, z)
      else
        val h = math.hypot(v, z)
        val growth = v * asinhOver(v, z) - h
        val exponent = growth + 0.5 * math.log(0.5 * math.Pi / h)
        if exponent > Overflow then (Double.PositiveInfinity, Double.NegativeInfinity)
        else if exponent + math.log(h / z) < Underflow then (0.0, -0.0)
        else if z < 0.25 * v then modifiedSecondClimb(m, z)
        else
          val p = v / h
          val zh = z / h
          val (s, sd, _) = debye(v, p, -1.0)
          val (hi, lo) = debyeExponent(v, z, h)
          val value = expTimes(-hi, -lo, math.sqrt(0.5 * math.Pi / h) * s)
          (value, value * (-h / z - 0.5 * zh / h - (zh * p / h) * sd / s))

  /** `(log I_v(z), d/dv, d/dz)` for a real order `v >= -1` and `z >= 0`; `NaN` outside, where
    * Stan throws, and at an infinite order.
    *
    * At `z = 0` it is 0 for `v = 0`, `-Inf` above it and `+Inf` between -1 and 0, with the limits
    * of the derivatives. At `v = -1`, `I_-1 = I_1`, and the derivative in the order follows from
    * `I_-v = I_v + (2/pi) sin(v pi) K_v` (DLMF 10.27.2): it is `2 K_1 / I_1` less that of `I_1`.
    */
  def logModifiedFirstKind(v: Double, z: Double): (Double, Double, Double) =
    if !(v >= -1.0) || v == Double.PositiveInfinity || !(z >= 0.0) then
      (Double.NaN, Double.NaN, Double.NaN)
    else if z == 0.0 then
      if v == 0.0 then (0.0, Double.NegativeInfinity, 0.0)
      else if v > 0.0 then
        (Double.NegativeInfinity, Double.NegativeInfinity, Double.PositiveInfinity)
      else if v == -1.0 then
        (Double.NegativeInfinity, Double.PositiveInfinity, Double.PositiveInfinity)
      else (Double.PositiveInfinity, Double.NegativeInfinity, Double.NegativeInfinity)
    else if z == Double.PositiveInfinity then (z, -0.0, 1.0)
    else if v == -1.0 then
      val (value, dv, dz) = logModifiedFirstKind(1.0, z)
      (value, 2.0 * modifiedSecondClimb(1L, z)._1 * math.exp(-value) - dv, dz)
    else if uniformReaches(v, z) then
      val h = math.hypot(v, z)
      val p = v / h
      val zh = z / h
      val a = asinhOver(v, z)
      val (s, sd, sk) = debye(v, p, 1.0)
      (
        h - v * a - 0.5 * math.log(2.0 * math.Pi * h) + math.log(s),
        -a - 0.5 * p / h + (sd * zh * zh / h - sk / v) / s,
        h / z - 0.5 * zh / h - (zh * p / h) * sd / s
      )
    else if z >= ModifiedHankelFrom then
      val (s, sk, sn) = modifiedHankel(v, z)
      (
        z - 0.5 * math.log(2.0 * math.Pi * z) + math.log(s),
        sn / s,
        1.0 - 0.5 / z - sk / (z * s)
      )
    else
      val q = 0.25 * z * z
      val l = logHalf(z)
      if v >= 0.0 then
        // I_v = (z/2)^v / Gamma(v + 1) (1 + t_1 + t_2 + ...), t_1 = q/(v + 1).
        val first = q / (v + 1.0)
        val (s, sk, sw) = ascending(v, q, 1.0 / (v + 1.0))
        val sum = 1.0 + first * s
        (
          v * l - Special.lgamma(v + 1.0) + math.log1p(first * s),
          l - Special.digamma(v + 1.0) - first * sw / sum,
          v / z + 0.5 * z / (v + 1.0) * sk / sum
        )
      else
        // Between -1 and 0 the first term's 1/Gamma(v + 1) goes to 0 with v + 1: the series is
        // taken as (z/2)^v / Gamma(v + 2) ((v + 1) + q (1 + ...)), whose terms stay finite.
        val (s, sk, sw) = ascending(v, q, 0.0)
        val sum = (v + 1.0) + q * s
        (
          v * l - Special.lgamma(v + 2.0) + math.log(sum),
          l - Special.digamma(v + 2.0) + (1.0 - q * sw) / sum,
          v / z + 0.5 * z * sk / sum
        )

  /** `(log I_0(z) - z, I_1(z)/I_0(z) - 1)` for `z >= 0`: the logarithm of the exponentially
    * scaled `I_0` and its derivative; `NaN` below 0, and `-Inf` with a slope of 0 at `+Inf`.
    *
    * It is the normalising constant of the von Mises density, which is `exp(kappa cos(d))` over
    * `2 pi I_0(kappa)`: at a concentration of 10 000 both logarithms are near 10 000 and their
    * difference near the mode is 5, so `kappa cos(d) - log I_0(kappa)` keeps twelve digits where
    * `kappa (cos(d) - 1) - (log I_0(kappa) - kappa)` keeps them all. From 30 Hankel's expansion
    * gives the scaled function with no subtraction; below, `z` is small enough to subtract.
    */
  def logModifiedFirstKindZeroScaled(z: Double): (Double, Double) =
    if !(z >= 0.0) then (Double.NaN, Double.NaN)
    else if z >= ModifiedHankelFrom then
      val (s, sk, _) = modifiedHankel(0.0, z)
      (-0.5 * math.log(2.0 * math.Pi * z) + math.log(s), -0.5 / z - sk / (z * s))
    else
      val (value, _, slope) = logModifiedFirstKind(0.0, z)
      (value - z, slope - 1.0)

  /** `(I_m(z), I_m'(z))` at `0 < z < Inf`, for `m >= 1`; for `m = 0` the value only, the
    * derivative being `I_1`.
    *
    * Where the uniform expansion is used ([[uniformReaches]]) it gives the logarithm of the value
    * first: where it is below that of the least double, and the derivative's too, both are 0.
    * Below a quarter of the order the exponent `h - v asinh(v/z)` is several times the order and
    * its rounding would show, so the series takes that stretch, with its power as a product.
    */
  private def modifiedFirst(m: Long, z: Double): (Double, Double) =
    val v = m.toDouble
    if uniformReaches(v, z) then
      val h = math.hypot(v, z)
      val growth = h - v * asinhOver(v, z)
      val exponent = growth - 0.5 * math.log(2.0 * math.Pi * h)
      if exponent + math.log(h / z) < Underflow then (0.0, 0.0)
      else if z < 0.25 * v then modifiedFirstSeries(m, z)
      else
        val p = v / h
        val zh = z / h
        val (s, sd, _) = debye(v, p, 1.0)
        val (hi, lo) = debyeExponent(v, z, h)
        val value = expTimes(hi, lo, s / math.sqrt(2.0 * math.Pi * h))
        (value, value * (h / z - 0.5 * zh / h - (zh * p / h) * sd / s))
    else if z >= ModifiedHankelFrom then
      val (s, sk, _) = modifiedHankel(v, z)
      val half = math.exp(0.5 * z)
      val value = half * (s / math.sqrt(2.0 * math.Pi * z)) * half
      (value, value * (1.0 - 0.5 / z - sk / (z * s)))
    else modifiedFirstSeries(m, z)

  /** Whether `I_v(z)` is taken from the uniform expansion in the order: from order 20 at every
    * argument, and below it from the argument 30 for an order whose square is more than twice the
    * argument, which Hankel's expansion does not reach. There the series would take hundreds of
    * terms, and their rounding added up to 42 units of roundoff at `I_19(150)`; the uniform
    * expansion's remainder, measured over that stretch, is at most 0.31 units.
    */
  private def uniformReaches(v: Double, z: Double): Boolean =
    v >= LargeOrder || (z >= ModifiedHankelFrom && v * v > 2.0 * z)

  /** `(I_m, I_m')` by the ascending series (DLMF 10.25.2), `I_m = P_m S` with
    * `P_m = (z/2)^m / m!` a product of `m` factors and `S = 1 + t_1 + ...`. The derivative is
    * `P_{m-1} (S/2 + sum k t_k / m)`, from `I_m' = (m/z) I_m + I_{m+1}` (DLMF 10.29.2) and
    * `P_m m/z = P_{m-1}/2`: it has no division by `z`, and keeps its digits where `I_m` itself is
    * subnormal, as `I_2` is at 1e-160, where `I_2'` is 2.5e-161.
    */
  private def modifiedFirstSeries(m: Long, z: Double): (Double, Double) =
    val v = m.toDouble
    val q = 0.25 * z * z
    val first = q / (v + 1.0)
    val (s, sk, _) = ascending(v, q, 0.0)
    val sum = 1.0 + first * s
    @annotation.tailrec
    def power(k: Long, before: Double, p: Double): (Double, Double) =
      if k == m then (before, p)
      else if p == 0.0 then (0.0, 0.0)
      else power(k + 1L, p, p * (z / (2.0 * (k + 1.0))))
    if m == 0L then (sum, Double.NaN)
    else
      val (before, p) = power(1L, 1.0, 0.5 * z)
      (p * sum, before * (0.5 * sum + first * sk / v))

  /** The sums of the ascending series from its second term, in units of that term: with
    * `r_1 = 1` and `r_{k+1} = r_k q / ((k + 1)(v + k + 1))`, `(sum r_k, sum k r_k, sum r_k w_k)`
    * for `w_1 = weight` and `w_{k+1} = w_k + 1/(v + k + 1)`. Every term is positive. The weights
    * are what the derivative in the order needs: `d/dv` of `1/(v + 1)_k` is minus itself times
    * `sum_{j<=k} 1/(v + j)` (DLMF 10.38.1 writes it with the digamma function).
    */
  private def ascending(v: Double, q: Double, weight: Double): (Double, Double, Double) =
    @annotation.tailrec
    def sum(
        k: Int,
        r: Double,
        w: Double,
        s: Double,
        sk: Double,
        sw: Double
    ): (Double, Double, Double) =
      if k > MaxTerms then (Double.NaN, Double.NaN, Double.NaN)
      else
        val next = k + 1.0
        val divisor = next * (v + next)
        val term = r * q / divisor
        val weighted = w + 1.0 / (v + next)
        val s1 = s + term
        val sk1 = sk + next * term
        val sw1 = sw + term * weighted
        val done = divisor > 2.0 * q && next * term <= Eps * sk1 && term * weighted <= Eps * sw1
        if done then (s1, sk1, sw1) else sum(k + 1, term, weighted, s1, sk1, sw1)
    sum(1, 1.0, weight, 1.0, 1.0, weight)

  /** The sums of Hankel's expansion of `I_v` for a large argument (DLMF 10.40.1),
    * `I_v = exp(z) / sqrt(2 pi z) sum_k t_k` with `t_k = prod_{i<=k} -(4v² - (2i - 1)²) / (8 i z)`:
    * `(sum t_k, sum k t_k, sum dt_k/dv)`. Summed until the terms are below a unit of roundoff or
    * begin to grow; from 30 they reach `exp(-60)`.
    */
  private def modifiedHankel(v: Double, z: Double): (Double, Double, Double) =
    val mu = 4.0 * v * v
    @annotation.tailrec
    def sums(
        k: Int,
        t: Double,
        dt: Double,
        s: Double,
        sk: Double,
        sn: Double
    ): (Double, Double, Double) =
      val odd = 2.0 * k - 1.0
      val factor = -(mu - odd * odd) / (8.0 * k * z)
      val next = t * factor
      val nextSlope = dt * factor - t * v / (k * z)
      if odd > 2.0 * math.abs(v) && math.abs(next) > math.abs(t) then (s, sk, sn)
      else
        val s1 = s + next
        val sk1 = sk + k * next
        val sn1 = sn + nextSlope
        val done = math.abs(next) <= Eps * math.abs(s1) &&
          math.abs(nextSlope) <= Eps * (math.abs(sn1) + math.abs(s1))
        if done then (s1, sk1, sn1) else sums(k + 1, next, nextSlope, s1, sk1, sn1)
    sums(1, 1.0, 0.0, 1.0, 0.0, 0.0)

  /** The sums of the uniform expansions for a large order (DLMF 10.41.3 and 10.41.4):
    * `I_v(v x) = exp(v eta) / sqrt(2 pi v) / (1 + x²)^(1/4) sum_k U_k(p) / v^k` and
    * `K_v(v x) = sqrt(pi/(2v)) exp(-v eta) / (1 + x²)^(1/4) sum_k (-1)^k U_k(p) / v^k`, with
    * `p = 1/sqrt(1 + x²)` and `eta = sqrt(1 + x²) + log(x / (1 + sqrt(1 + x²)))`. With
    * `w = sign / v`: `(sum U_k(p) w^k, sum U_k'(p) w^k, sum k U_k(p) w^k)`, to `k = 14`. From
    * order 20 what is left is at most 0.22 units of roundoff of the sum, for `I` and for `K`, at
    * every argument from 1e-4 to 1e4 times the order; to `k = 10` it would be 57, and to 12, 5.
    */
  private def debye(v: Double, p: Double, sign: Double): (Double, Double, Double) =
    val p2 = p * p
    val w = sign / v
    @annotation.tailrec
    def horner(c: IArray[Double], i: Int, value: Double, slope: Double): (Double, Double) =
      if i < 0 then (value, slope) else horner(c, i - 1, value * p2 + c(i), slope * p2 + value)
    @annotation.tailrec
    def sum(
        k: Int,
        power: Double,
        weight: Double,
        s: Double,
        sd: Double,
        sk: Double
    ): (Double, Double, Double) =
      // power is p^(k-1) and weight is w^k.
      if k == DebyePolynomials.length then (s, sd, sk)
      else
        val (value, slope) = horner(DebyePolynomials(k), k, 0.0, 0.0)
        val u = power * p * value
        val du = power * (k * value + 2.0 * p2 * slope)
        sum(k + 1, power * p, weight * w, s + weight * u, sd + weight * du, sk + k * weight * u)
    sum(1, 1.0, w, 1.0, 0.0, 0.0)

  /** The exponent of the uniform expansions, `v eta = h - v asinh(v/z)` with `h = sqrt(v² + z²)`,
    * in two doubles. In one, its rounding is half a unit in its last place, and the exponential
    * turns that into as many units of roundoff of `I_v` and `K_v` as the exponent is large — up to
    * 512 at `I_43(650)` — which the derivative, the function times a factor near 1, would carry
    * too.
    *
    * `h` is the rounded root and what is left of it, `(v² + z² - h²) / (2h)`, the squares by fused
    * multiply-adds. `asinh(v/z) = log((v + h)/z)` is a difference of two logarithms in two doubles
    * where `v/z` is at least 1/8; below that the logarithms would cancel, and `log1p` in one
    * double is then enough, `v asinh(v/z)` being small against the exponent.
    */
  private def debyeExponent(v: Double, z: Double, h: Double): (Double, Double) =
    if !(h < HalfRange) then (h - v * asinhOver(v, z), 0.0)
    else
      val vv = v * v
      val zz = z * z
      val hh = h * h
      val squares = vv + zz
      val carried = squares - vv
      val squaresLo = (vv - (squares - carried)) + (zz - carried) +
        java.lang.Math.fma(v, v, -vv) + java.lang.Math.fma(z, z, -zz)
      val hLo = ((squares - hh) + (squaresLo - java.lang.Math.fma(h, h, -hh))) / (2.0 * h)
      val (a, aLo) =
        if v < 0.125 * z then (asinhOver(v, z), 0.0)
        else
          val top = v + h
          val moved = top - v
          val topLo = (v - (top - moved)) + (h - moved) + hLo
          val (n, nLo) = Incomplete.logTwo(top, topLo)
          val (d, dLo) = Incomplete.logTwo(z, 0.0)
          val quotient = n - d
          val shift = quotient - n
          (quotient, (n - (quotient - shift)) + (-d - shift) + (nLo - dLo))
      val t = v * a
      val tLo = java.lang.Math.fma(v, a, -t) + v * aLo
      val g = h - t
      val back = g - h
      (g, (h - (g - back)) + (-t - back) + (hLo - tLo))

  /** `exp(hi)(1 + lo) f` for an exponent in two doubles: in two halves where `exp(hi)` alone
    * would overflow and the product does not, and by [[Incomplete.expTimes]] elsewhere, which
    * rounds a subnormal product once.
    */
  private def expTimes(hi: Double, lo: Double, f: Double): Double =
    if hi > NearOverflow then
      val half = math.exp(0.5 * hi)
      half * ((1.0 + lo) * f) * half
    else Incomplete.expTimes(hi, lo, f)

  /** `U_k(p) / p^k` as a polynomial in `p²`, from the constant up, for `k = 0` to 14: generated,
    * exactly and then rounded once, by `reference/build_debye_polynomials.py` from the recurrence
    * DLMF 10.41.9.
    */
  private val DebyePolynomials: IArray[IArray[Double]] = IArray(
    IArray(1.0),
    IArray(0.125, -0.20833333333333334),
    IArray(0.0703125, -0.4010416666666667, 0.3342013888888889),
    IArray(0.0732421875, -0.8912109375, 1.8464626736111112, -1.0258125964506173),
    IArray(
      0.112152099609375, -2.3640869140625, 8.78912353515625, -11.207002616222994, 4.669584423426247
    ),
    IArray(
      0.22710800170898438, -7.368794359479632, 42.53499874538846, -91.81824154324002,
      84.63621767460073, -28.212072558200244
    ),
    IArray(
      0.5725014209747314, -26.491430486951554, 218.1905117442116, -699.5796273761325,
      1059.9904525279999, -765.2524681411817, 212.57013003921713
    ),
    IArray(
      1.7277275025844574, -108.09091978839466, 1200.9029132163525, -5305.646978613403,
      11655.393336864534, -13586.550006434138, 8061.722181737309, -1919.457662318407
    ),
    IArray(
      6.074042001273483, -493.915304773088, 7109.514302489364, -41192.65496889755,
      122200.46498301746, -203400.17728041555, 192547.00123253153, -96980.59838863752,
      20204.29133096615
    ),
    IArray(
      24.380529699556064, -2499.8304818112097, 45218.76898136273, -331645.1724845636,
      1268365.2733216248, -2813563.226586534, 3763271.297656404, -2998015.9185381066,
      1311763.6146629772, -242919.18790055133
    ),
    IArray(
      110.01714026924674, -13886.08975371704, 308186.4046126624, -2785618.1280864547,
      13288767.166421818, -37567176.66076335, 66344512.27472903, -74105148.21153265,
      50952602.49266464, -19706819.118432228, 3284469.853072038
    ),
    IArray(
      551.3358961220206, -84005.43360302408, 2243768.1779224495, -24474062.72573873,
      142062907.7975331, -495889784.2750303, 1106842816.8230145, -1621080552.1083372,
      1553596899.57058, -939462359.6815784, 325573074.18576574, -49329253.66450996
    ),
    IArray(
      3038.090510922384, -549842.3275722887, 17395107.553978164, -225105661.88941526,
      1559279864.8792574, -6563293792.619285, 17954213731.1556, -33026599749.800724,
      41280185579.753975, -34632043388.158775, 18688207509.295826, -5866481492.051847,
      814789096.1183121
    ),
    IArray(
      18257.755474293175, -3871833.442572613, 143157876.71888897, -2167164983.223795,
      17634730606.83497, -87867072178.02327, 287900649906.1506, -645364869245.3765,
      1008158106865.3821, -1098375156081.2233, 819218669548.5773, -399096175224.4665,
      114498237732.0258, -14679261247.695616
    ),
    IArray(
      118838.42625678325, -29188388.122220814, 1247009293.5127103, -21822927757.529224,
      205914503232.41, -1196552880196.1816, 4612725780849.132, -12320491305598.287,
      23348364044581.84, -31667088584785.16, 30565125519935.32, -20516899410934.438,
      9109341185239.898, -2406297900028.504, 286464035717.679
    )
  )

  /** `(K_m(z), K_m'(z))` from `K_0` and `K_1` by `K_{k+1} = K_{k-1} + (2k/z) K_k`
    * (DLMF 10.29.1), whose terms are positive; the derivative is `-K_{m-1} - (m/z) K_m`
    * (DLMF 10.29.2), two terms of one sign.
    */
  private def modifiedSecondClimb(m: Long, z: Double): (Double, Double) =
    val (zero, one) = modifiedSecondSeeds(z)
    if m == 0L then (zero, -one)
    else
      @annotation.tailrec
      def loop(k: Long, a: Double, b: Double): (Double, Double) =
        if k == m || b == Double.PositiveInfinity then (a, b)
        else loop(k + 1L, b, a + (2.0 * k / z) * b)
      val (a, b) = loop(1L, zero, one)
      (b, -a - (m / z) * b)

  private def modifiedSecondSeeds(z: Double): (Double, Double) =
    if z <= SeedSeriesTo then seedsBySeries(z) else seedsByQuadrature(z)

  /** `(K_0, K_1)` up to 1 (DLMF 10.31.2 and 10.31.1, with the series 10.25.2 of `I_0` and `I_1`):
    * `K_0 = -(log(z/2) + gamma) I_0 + sum_{k>=1} q^k / (k!)² H_k` with `q = z²/4` and `H_k` the
    * harmonic numbers, and `K_1 = 1/z + log(z/2) I_1 - (z/4) sum_k (psi(k + 1) + psi(k + 2)) q^k /
    * (k! (k + 1)!)`. Up to 1 the logarithm is negative and nothing cancels in `K_0`.
    */
  private def seedsBySeries(z: Double): (Double, Double) =
    val q = 0.25 * z * z
    val l = logHalf(z)
    @annotation.tailrec
    def sum(
        k: Int,
        t0: Double,
        t1: Double,
        harmonic: Double,
        i0: Double,
        s0: Double,
        i1: Double,
        s1: Double
    ): (Double, Double, Double, Double) =
      val u0 = t0 * q / (k.toDouble * k)
      val u1 = t1 * q / (k * (k + 1.0))
      val h = harmonic + 1.0 / k
      val i0n = i0 + u0
      val s0n = s0 + u0 * h
      val i1n = i1 + u1
      val s1n = s1 + u1 * (2.0 * h + 1.0 / (k + 1.0) - 2.0 * EulerGamma)
      if u0 * h <= 0.25 * Eps * i0n then (i0n, s0n, i1n, s1n)
      else sum(k + 1, u0, u1, h, i0n, s0n, i1n, s1n)
    val (i0, s0, i1, s1) = sum(1, 1.0, 1.0, 0.0, 1.0, 0.0, 1.0, 1.0 - 2.0 * EulerGamma)
    (s0 - (l + EulerGamma) * i0, 1.0 / z + 0.5 * z * (l * i1 - 0.5 * s1))

  /** `(K_0, K_1)` above 1, by the trapezoidal rule on DLMF 10.32.9,
    * `exp(z) K_v(z) = int_0^inf exp(-z (cosh t - 1)) cosh(v t) dt`, with `cosh t - 1 =
    * 2 sinh²(t/2)`. The integrand is even and analytic, so the rule's error falls like
    * `exp(-c / h)` in the step `h`: a step of 0.2, or of `0.5/sqrt z` once the integrand is
    * narrower than that, leaves it below a unit of roundoff, in about twenty points.
    */
  private def seedsByQuadrature(z: Double): (Double, Double) =
    val step = math.min(QuadratureStep, 0.5 / math.sqrt(z))
    @annotation.tailrec
    def sum(j: Int, s0: Double, s1: Double): (Double, Double) =
      val half = math.sinh(0.5 * j * step)
      val twice = 2.0 * half * half
      val weight = math.exp(-z * twice)
      val second = weight * (1.0 + twice)
      val a = s0 + weight
      val b = s1 + second
      if second <= 0.125 * Eps * b then (a, b) else sum(j + 1, a, b)
    val (s0, s1) = sum(1, 0.5, 0.5)
    val scale = step * math.exp(-z)
    (scale * s0, scale * s1)

  // ---- shared -----------------------------------------------------------------------------------

  /** `asinh(v/z)` for `v >= 0` and `z > 0`: `log1p(r + r²/(1 + sqrt(1 + r²)))` for the quotient
    * `r`, `log(2r)` beyond 2^28, and from the two logarithms where the quotient overflows.
    */
  private def asinhOver(v: Double, z: Double): Double =
    val r = v / z
    if r <= AsinhLarge then math.log1p(r + r * r / (1.0 + math.sqrt(1.0 + r * r)))
    else if r < Double.PositiveInfinity then math.log(r) + Ln2
    else math.log(v) - math.log(z) + Ln2

  /** `log(z/2)`; a subnormal `z/2` would lose a bit of `z`. */
  private def logHalf(z: Double): Double =
    if z >= 1e-300 then math.log(0.5 * z) else math.log(z) - Ln2

  /** A sum is done when its next term is below this fraction of it. */
  private val Eps: Double = math.ulp(1.0) / 2.0

  /** The most terms a series is given. */
  final private val MaxTerms = 1000000

  /** The most steps a recurrence is given. */
  final private val MaxSteps = 1000000L

  /** Below this argument `J` and `Y` are the first terms of their series. */
  private val SmallArgument: Double = 1e-5

  /** From this argument `J` and `Y` come from Hankel's expansion, or from a recurrence that starts
    * from it: at 25 its smallest term is `exp(-50)`.
    */
  private val HankelFrom: Double = 25.0

  /** From this argument `I` comes from Hankel's expansion, for an order it reaches. */
  private val ModifiedHankelFrom: Double = 30.0

  /** From this order `I` and `K` come from the uniform expansion in the order. */
  private val LargeOrder: Double = 20.0

  /** Up to this argument `K_0` and `K_1` come from their series. */
  private val SeedSeriesTo: Double = 1.0

  /** The trapezoidal rule's step for `K_0` and `K_1`. */
  private val QuadratureStep: Double = 0.2

  /** Below this exponent `exp` is below half the least double, and rounds to 0. */
  private val Underflow: Double = -746.0

  /** Above this exponent `exp` is beyond the largest double. */
  private val Overflow: Double = 710.0

  /** Above this exponent `exp` is taken in two halves. */
  private val NearOverflow: Double = 700.0

  /** Below this, a square does not overflow. */
  private val HalfRange: Double = 1e150

  private val Large: Double = 1e100
  private val Small: Double = 1e-100
  private val AsinhLarge: Double = 268435456.0
  private val Ln2: Double = 0.6931471805599453
  private val EulerGamma: Double = 0.5772156649015329
  private val TwoOverPi: Double = 2.0 / math.Pi

  /** `pi/4` in two doubles: the nearest double, and what is left of it. */
  private val PiOver4Hi: Double = 0.7853981633974483
  private val PiOver4Lo: Double = 3.061616997868383e-17
