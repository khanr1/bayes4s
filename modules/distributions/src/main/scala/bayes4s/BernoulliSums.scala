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

/** The law of the number of successes among independent trials of unequal probabilities — the
  * Poisson binomial — by the recurrence that adds one trial at a time, in numbers that cannot
  * leave the doubles (docs/design.md, D-188).
  *
  * With `f_i(j)` the probability of `j` successes among the first `i` trials,
  *
  * {{{f_i(j) = (1 - theta_i) f_{i-1}(j) + theta_i f_{i-1}(j - 1)}}}
  *
  * Every term is positive, so nothing cancels: a step rounds `1 - theta`, a product and a sum,
  * and `N` steps are within `3 N` units of roundoff of the probability. Stan Math runs the same
  * recurrence on the logarithms, where a step is a `log_sum_exp` and its rounding is a unit of
  * the logarithm, hundreds of times larger in a tail; nothing here follows it.
  *
  * **A probability is kept as a mantissa and a power of two.** A thousand trials of probability
  * 0.001 give 500 successes with probability 1e-1200, and the entries of one row span more than
  * the doubles do, so no common scale of a row will hold them. Each entry is therefore
  * `mantissa * 2^exponent`, with the exponent an `Int` of its own. A step takes the larger of the
  * two exponents it adds as the new one and shifts the other term to it, which `scalb` does
  * exactly; the mantissas, which a step can at most quadruple, are brought back between 1 and 2
  * every [[Renormalise]] steps.
  *
  * **The derivative in a trial's probability** is `(Q(k - 1) - Q(k)) / P(k)`, in which `Q` is the
  * law of the other trials: the convolution of the law of the trials before it and of the law of
  * those after it, each row of which the recurrence has already built, forwards and backwards.
  * The mass is linear in each probability, so the derivative exists at 0 and at 1.
  *
  * Whichever of the successes and the failures is the fewer is the one counted, which changes no
  * rounding and bounds the table at half the trials.
  */
private[bayes4s] object BernoulliSums:

  /** The exponent of zero: below that of any product of probabilities. */
  private val Zero: Int = -(1 << 30)

  /** The steps between two normalisations: a mantissa is then below `2^257`, and the product of
    * two of them, which the convolution forms, is a double.
    */
  private val Renormalise: Int = 128

  /** No shift is taken further than this: beyond it a term is nothing beside the other. */
  private val FurthestShift: Int = -2000

  private val TwoTo64: Double = Math.scalb(1.0, 64)

  /** The entries `0, ..., length - 1` of a law of a number of successes. */
  final private class Row(val mantissa: IArray[Double], val exponent: IArray[Int]):
    def length: Int = mantissa.length

  /** The power of two of a probability, a subnormal one included, and [[Zero]] for 0. */
  private def exponentOf(x: Double): Int =
    if x == 0.0 then Zero
    else if x < java.lang.Double.MIN_NORMAL then Math.getExponent(x * TwoTo64) - 64
    else Math.getExponent(x)

  private def shift(from: Int, to: Int): Int = math.max(from - to, FurthestShift)

  private val Certain: Row = Row(IArray(1.0), IArray(0))

  /** The law after one more trial, of which `hit` is the probability of what is counted and
    * `miss` of what is not, kept to its first `width` entries.
    */
  private def step(row: Row, hit: Double, miss: Double, width: Int): Row =
    val hitExponent = exponentOf(hit)
    val hitMantissa = if hit == 0.0 then 0.0 else Math.scalb(hit, -hitExponent)
    val missExponent = exponentOf(miss)
    val missMantissa = if miss == 0.0 then 0.0 else Math.scalb(miss, -missExponent)
    val had = row.length
    def stayed(j: Int): Int =
      if j < had then math.max(Zero, row.exponent(j) + missExponent) else Zero
    def moved(j: Int): Int =
      if j >= 1 then math.max(Zero, row.exponent(j - 1) + hitExponent) else Zero
    val exponent = Unboxed.ints(width)(j => math.max(stayed(j), moved(j)))
    val mantissa = Unboxed.doubles(width) { j =>
      val to = exponent(j)
      val stay =
        if j < had then Math.scalb(row.mantissa(j) * missMantissa, shift(stayed(j), to)) else 0.0
      val move =
        if j >= 1 then Math.scalb(row.mantissa(j - 1) * hitMantissa, shift(moved(j), to)) else 0.0
      stay + move
    }
    Row(mantissa, exponent)

  /** The same row, with every mantissa between 1 and 2. */
  private def normalised(row: Row): Row =
    val exponent = Unboxed.ints(row.length) { j =>
      val m = row.mantissa(j)
      if m == 0.0 then Zero else row.exponent(j) + Math.getExponent(m)
    }
    val mantissa = Unboxed.doubles(row.length) { j =>
      val m = row.mantissa(j)
      if m == 0.0 then 0.0 else Math.scalb(m, -Math.getExponent(m))
    }
    Row(mantissa, exponent)

  /** One more trial, and a normalisation at every [[Renormalise]]-th. */
  private def grown(row: Row, taken: Int, hit: Double, miss: Double, counted: Int): Row =
    val next = step(row, hit, miss, math.min(taken, counted) + 1)
    if taken % Renormalise == 0 then normalised(next) else next

  /** What a mass is made of: which outcome is counted, and how many of it. */
  final private class Reading(theta: IArray[Double], successes: Int):
    val trials: Int = theta.length

    /** Failures are counted where they are the fewer, and every derivative then changes sign. */
    val turned: Boolean = successes > trials - successes
    val counted: Int = if turned then trials - successes else successes
    def hit(i: Int): Double = if turned then 1.0 - theta(i) else theta(i)
    def miss(i: Int): Double = if turned then theta(i) else 1.0 - theta(i)

  private def logOf(row: Row, j: Int): Double =
    if j >= row.length || row.mantissa(j) == 0.0 then Double.NegativeInfinity
    else math.log(row.mantissa(j)) + row.exponent(j) * Laws.Log2

  /** `log P(successes)` among trials of probabilities `theta`, each of which is in `[0, 1]`, for
    * a number of successes between 0 and the number of trials.
    */
  def logMass(theta: IArray[Double], successes: Int): Double =
    val reading = Reading(theta, successes)
    @tailrec
    def from(i: Int, row: Row): Row =
      if i >= reading.trials then row
      else from(i + 1, grown(row, i + 1, reading.hit(i), reading.miss(i), reading.counted))
    logOf(from(0, Certain), reading.counted)

  /** The convolution of two rows at `total`, as a mantissa and an exponent: the probability that
    * the two sets of trials count `total` between them. Zero below 0.
    */
  private def together(before: Row, after: Row, total: Int): (Double, Int) =
    val first = math.max(0, total - (after.length - 1))
    val last = math.min(total, before.length - 1)
    @tailrec
    def highest(j: Int, top: Int): Int =
      if j > last then top
      else if before.mantissa(j) == 0.0 || after.mantissa(total - j) == 0.0 then highest(j + 1, top)
      else highest(j + 1, math.max(top, before.exponent(j) + after.exponent(total - j)))
    val to = if total < 0 then Zero else highest(first, 2 * Zero)
    @tailrec
    def sum(j: Int, held: Double): Double =
      if j > last then held
      else
        val term = Math.scalb(
          before.mantissa(j) * after.mantissa(total - j),
          shift(before.exponent(j) + after.exponent(total - j), to)
        )
        sum(j + 1, held + term)
    if total < 0 then (0.0, Zero) else (sum(first, 0.0), to)

  /** `log P(successes)` and its derivative in each probability; no derivative where the outcome
    * is impossible.
    */
  def logMassAndPartials(theta: IArray[Double], successes: Int): (Double, IArray[Double]) =
    val reading = Reading(theta, successes)
    val n = reading.trials
    val counted = reading.counted
    // `forward(i)` is the law of the trials before `i`, and `backward(i)` of those from `i` on.
    // The forward rows are built by the steps of [[logMass]], so the mass is the same double.
    val forward = (0 until n).scanLeft(Certain) { (row, i) =>
      grown(row, i + 1, reading.hit(i), reading.miss(i), counted)
    }
    val backward = (0 until n).scanRight(Certain) { (i, row) =>
      grown(row, n - i, reading.hit(i), reading.miss(i), counted)
    }
    val all = forward(n)
    val log = logOf(all, counted)
    if log == Double.NegativeInfinity then (log, IArray.fill(n)(0.0))
    else
      val mass = all.mantissa(counted)
      val massExponent = all.exponent(counted)
      def over(q: (Double, Int)): Double =
        if q._1 == 0.0 then 0.0
        else Math.scalb(q._1 / mass, math.max(math.min(q._2 - massExponent, 4000), -4000))
      val sign = if reading.turned then -1.0 else 1.0
      val partials = Unboxed.doubles(n) { i =>
        val others = (before: Int) => over(together(forward(i), backward(i + 1), before))
        sign * (others(counted - 1) - others(counted))
      }
      (log, partials)
