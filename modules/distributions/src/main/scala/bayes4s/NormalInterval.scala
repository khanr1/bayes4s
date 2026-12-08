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

import scala.annotation.tailrec

/** The logarithm of the probability a standard normal variate puts on a half line or on an
  * interval, and its derivatives: what the ordered probit is made of (docs/design.md, D-188).
  *
  * The probability of an interval is `Phi(b) - Phi(a)`, and that subtraction is the whole of the
  * difficulty: both terms are within a rounding of each other where the interval is narrow, and
  * both are within a rounding of 0 or of 1 where it is far out. Each case below is written in the
  * form that has no such subtraction, from the two identities `Phi(x) = phi(x) R(-x)`, in which
  * `R` is Mills' ratio, and `phi(a) / phi(b) = exp((b - a)(a + b) / 2)`.
  *
  * Nothing here follows Stan Math, which takes the logarithm of the difference of the two
  * logarithms of `Phi`.
  */
private[bayes4s] object NormalInterval:

  private val InvSqrt2: Double = 1.0 / math.sqrt(2.0)
  private val InvSqrt2Pi: Double = 1.0 / math.sqrt(2.0 * math.Pi)

  /** The density `phi(x)`, with `x²` carried in two doubles. */
  private def density(x: Double): Double = Special.gaussianKernel(x) * InvSqrt2Pi

  /** `log Phi(x)`.
    *
    * Below -1 it is `log R(-x) - x²/2 - log sqrt(2 pi)`, in which nothing underflows: at -40,
    * where `Phi` is 1e-350, it is -804.6. Above 0 it is `log1p(-Phi(-x))`, which is `-Phi(-x)`
    * itself far out, where `log(Phi(x))` is the logarithm of 1.
    */
  def logBelow(x: Double): Double =
    if x.isNaN then Double.NaN
    else if x <= -1.0 then math.log(Special.millsRatio(-x)) - 0.5 * x * x - Laws.HalfLog2Pi
    else if x <= 0.0 then math.log(Special.phi(x))
    else math.log1p(-upperTail(x))

  /** `Phi(-x)` for a positive `x`: `phi(x) R(x)`, which keeps the digits of a tail that is a
    * subnormal number, where the complementary error function has lost them.
    */
  private def upperTail(x: Double): Double =
    if x < 1.0 then Special.phi(-x)
    else Special.gaussianKernel(x) * (Special.millsRatio(x) * InvSqrt2Pi)

  /** The derivative of [[logBelow]], `phi(x) / Phi(x)`: `1 / R(-x)` below 0, where both are
    * beyond the doubles and their quotient is `-x`.
    */
  def slopeBelow(x: Double): Double =
    if x.isNaN then Double.NaN
    else if x <= 0.0 then 1.0 / Special.millsRatio(-x)
    else density(x) / (1.0 - upperTail(x))

  /** The logarithm of the mass of an interval and its three derivatives: in the lower end, in the
    * upper end, and in the location the two ends are measured from.
    */
  final case class Mass(log: Double, atLower: Double, atUpper: Double, atLocation: Double)

  private val Empty: Mass = Mass(Double.NegativeInfinity, 0.0, 0.0, 0.0)

  /** `log(Phi(b) - Phi(a))` for `a <= b`, the two ends of an interval measured from a location,
    * and `gap`, their difference `b - a` as the caller knows it.
    *
    * The gap is handed in because the caller has it where this function cannot: `a` and `b` are
    * each the difference of a cut point and a location, rounded, and their difference is that of
    * two rounded numbers, where the difference of the two cut points is rounded once. Two cut
    * points 1e-13 apart and 1e5 from the location give `a = b` and a gap of 1e-13, and the mass
    * of that interval is not zero.
    *
    * By symmetry the interval is first turned to lie with its middle `m` at or below 0. With `h`
    * half the gap:
    *
    *   - **narrow**, `h max(1, |m|) <= 1/4`: the density is expanded about the middle,
    *     `phi(m + s) = phi(m) sum_n He_n(m) (-s)^n / n!` (DLMF 18.12.15), and integrated term by
    *     term over `[-h, h]`, where the odd terms vanish: the mass is `gap phi(m)` times a sum
    *     that is within `exp(1/4)` of 1, whose terms fall faster than `(1/4)^n / n!`;
    *   - **on one side**, `b <= 0`: `phi(b) (R(-b) - exp(gap m) R(-a))`, in which the second term
    *     is less than 0.62 of the first, so the subtraction costs a bit and a half at the most;
    *   - **astride 0**: one less the two tails where they hold less than a half, and half the sum
    *     of two error functions where they hold more.
    *
    * The derivatives are `phi(b) / mass`, `-phi(a) / mass` and `(phi(a) - phi(b)) / mass`, each
    * from the same form as the mass, so that none is a quotient of two numbers that have left the
    * doubles: `phi(a) - phi(b)` is `2 phi(m) exp(-h²/2) sinh(m h)`, which does not cancel.
    * They are computed only where `partials` asks for them, and are 0 otherwise.
    *
    * An interval of no width has no mass, `-Inf`, and no derivative is reported for it.
    */
  def between(a: Double, b: Double, gap: Double, partials: Boolean): Mass =
    if a.isNaN || b.isNaN || gap.isNaN then Mass(Double.NaN, Double.NaN, Double.NaN, Double.NaN)
    else if !(gap > 0.0) then Empty
    else if a == Double.NegativeInfinity && b == Double.PositiveInfinity then
      Mass(0.0, 0.0, 0.0, 0.0)
    else if a.isInfinite && b.isInfinite then Empty
    else if a == Double.NegativeInfinity then
      // Everything below `b`: the lower end is beyond the doubles, and weighs nothing.
      val slope = if partials then slopeBelow(b) else 0.0
      Mass(logBelow(b), 0.0, slope, -slope)
    else if b == Double.PositiveInfinity then
      val slope = if partials then slopeBelow(-a) else 0.0
      Mass(logBelow(-a), -slope, 0.0, slope)
    else
      val middle = 0.5 * a + 0.5 * b
      if middle <= 0.0 then turned(a, b, gap, middle, partials)
      else
        // The mirror image: the upper end becomes the lower one, and every slope changes side.
        val mirror = turned(-b, -a, gap, -middle, partials)
        Mass(mirror.log, -mirror.atUpper, -mirror.atLower, -mirror.atLocation)

  /** [[between]] for an interval whose middle `m` is at or below 0 and whose ends are finite. */
  private def turned(a: Double, b: Double, gap: Double, m: Double, partials: Boolean): Mass =
    val h = 0.5 * gap
    if h * math.max(1.0, -m) <= 0.25 then narrow(gap, h, m, partials)
    else if b <= 0.0 then oneSide(a, b, gap, m, partials)
    else astride(a, b, h, m, partials)

  /** The terms of the expansion kept: `q_n = He_n(m) h^n / n!` up to `n = 20`. With `h` and
    * `|m| h` at most a quarter the first one left out is below 1e-21 of the sum.
    */
  private val LastTerm: Int = 20

  /** `sum_{j >= 1} q_{2j} / (2j + 1)`: what the mean of `phi(m + s) / phi(m)` over `[-h, h]` is
    * more than 1. The `q_n` obey the recurrence of the Hermite polynomials (DLMF 18.9.1),
    * `(n + 1) q_{n+1} = m h q_n - h² q_{n-1}`.
    */
  private def excess(mh: Double, hh: Double): Double =
    @tailrec
    def from(n: Int, before: Double, at: Double, sum: Double): Double =
      if n >= LastTerm then sum
      else
        val next = (mh * at - hh * before) / (n + 1.0)
        from(n + 1, at, next, if n % 2 == 1 then sum + next / (n + 2.0) else sum)
    from(1, 1.0, mh, 0.0)

  private def narrow(gap: Double, h: Double, m: Double, partials: Boolean): Mass =
    val mh = m * h
    val hh = h * h
    val above = excess(mh, hh)
    val log = math.log(gap) - 0.5 * m * m - Laws.HalfLog2Pi + math.log1p(above)
    if !partials then Mass(log, 0.0, 0.0, 0.0)
    else
      val total = gap * (1.0 + above)
      val up = math.exp(-mh - 0.5 * hh) / total
      val down = math.exp(mh - 0.5 * hh) / total
      // `sinh(m h) / h`, which is `m` where `m h` is nothing, half the gap included.
      val lean = if mh == 0.0 then m else m * (math.sinh(mh) / mh)
      Mass(log, -down, up, math.exp(-0.5 * hh) * lean / (1.0 + above))

  private def oneSide(a: Double, b: Double, gap: Double, m: Double, partials: Boolean): Mass =
    val decay = gap * m
    val bracket = Special.millsRatio(-b) - math.exp(decay) * Special.millsRatio(-a)
    val log = math.log(bracket) - 0.5 * b * b - Laws.HalfLog2Pi
    if !partials then Mass(log, 0.0, 0.0, 0.0)
    else Mass(log, -math.exp(decay) / bracket, 1.0 / bracket, math.expm1(decay) / bracket)

  private def astride(a: Double, b: Double, h: Double, m: Double, partials: Boolean): Mass =
    val tails = Special.phi(a) + Special.phi(-b)
    val mass =
      if tails < 0.5 then 1.0 - tails
      else 0.5 * (Special.erf(b * InvSqrt2) + Special.erf(-a * InvSqrt2))
    val log = if tails < 0.5 then math.log1p(-tails) else math.log(mass)
    if !partials then Mass(log, 0.0, 0.0, 0.0)
    else
      val lower = density(a)
      val upper = density(b)
      val mh = m * h
      val difference =
        if math.abs(mh) < 1.0 then 2.0 * density(m) * math.exp(-0.5 * h * h) * math.sinh(mh)
        else lower - upper
      Mass(log, -lower / mass, upper / mass, difference / mass)
