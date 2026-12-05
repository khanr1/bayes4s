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

/** Empirical quantiles of type 7: the default of R, of NumPy's `linear` and of
  * `stan::math::quantile`.
  *
  * Every interval and every summary in the library reduces to this definition, so it is written
  * once and compared against the values NumPy and R assert rather than against an idea of what a
  * quantile should be.
  * **Example.**
  * ```scala
  * val samples = IArray(3.0, 1.0, 4.0, 1.0, 5.0, 9.0, 2.0, 6.0)
  *
  * // `quantile` sorts for you, which is what you want once.
  * val median: Double = Quantile.quantile(samples, 0.5)
  * val band: (Double, Double) = (Quantile.quantile(samples, 0.05), Quantile.quantile(samples, 0.95))
  *
  * // `quantileOfSorted` does not, which is what you want when asking for several from one sample.
  * val sorted = IArray.from(samples.toList.sorted)
  * val three: List[Double] = List(0.05, 0.5, 0.95).map(p => Quantile.quantileOfSorted(sorted, p))
  * ```
  */
object Quantile:

  /** Quantile of unsorted values, type 7. `p` outside [0, 1], or no values at all, gives `NaN`.
    *
    * Stan's `quantile`, which is type 7; R offers nine definitions and this is its default too.
    */
  def quantile(xs: IArray[Double], p: Double): Double =
    if xs.length == 0 then Double.NaN else quantileOfSorted(sortedCopy(xs), p)

  /** The same, when the caller already holds sorted values. */
  def quantileOfSorted(sorted: IArray[Double], p: Double): Double =
    val n = sorted.length
    if n == 0 || p.isNaN || p < 0.0 || p > 1.0 then Double.NaN
    else if n == 1 then sorted(0)
    else
      val position = (n - 1) * p
      val below = math.floor(position)
      val index = below.toInt
      val fraction = position - below
      if fraction == 0.0 then sorted(index)
      else sorted(index) + fraction * (sorted(index + 1) - sorted(index))

  @deprecated("renamed to quantile, the Stan name", "0.1")
  def type7(xs: IArray[Double], p: Double): Double = quantile(xs, p)

  @deprecated("renamed to quantileOfSorted", "0.1")
  def type7OfSorted(sorted: IArray[Double], p: Double): Double = quantileOfSorted(sorted, p)

  /** A fresh array, sorted in place. The array is created here and never leaves, so the mutation
    * cannot be observed; `Arrays.sort` on primitives is what makes the summaries of a thousand
    * draws affordable. The copy is a primitive one, so no double is boxed on the way.
    */
  private[bayes4s] def sortedCopy(xs: IArray[Double]): IArray[Double] =
    val copy = new Array[Double](xs.length)
    xs.copyToArray(copy)
    java.util.Arrays.sort(copy)
    IArray.unsafeFromArray(copy)

  /** `xs` in the order `xs.toList.sorted` gives, to the last bit, by a primitive sort.
    *
    * `List.sorted` is stable and orders by `Double.compare`. On numbers a primitive sort gives the
    * same array, since two numbers `compare` calls equal are the same bits. A `NaN` is where the
    * two can part: `compare` calls every `NaN` equal whatever its bits, a stable sort keeps them in
    * their order, and `Arrays.sort` need not. With a `NaN` present the stable sort is kept, which
    * costs what it always cost (docs/design.md, D-174).
    */
  private[bayes4s] def sortedStable(xs: IArray[Double]): IArray[Double] =
    @tailrec def anyNaN(i: Int): Boolean = i < xs.length && (xs(i).isNaN || anyNaN(i + 1))
    if anyNaN(0) then IArray.from(xs.toList.sorted) else sortedCopy(xs)

  /** The permutation `(0 until n).sortBy(i => xs(i))` gives, by a sort of primitive doubles.
    *
    * `sortBy` is stable and orders by `Ordering[Double]`, which is `Double.compare`: `-0.0` before
    * `0.0`, every `NaN` after every number and equal to every other `NaN`. Sorting a primitive copy
    * puts the values in that order; each draw then finds the first place of its value by a binary
    * search with the same `compare`, and draws of one value take the places from there in the
    * order of their indices, which is what stability means. The permutation is the same integers,
    * and it costs a primitive sort instead of a sort of boxed doubles (docs/design.md, D-174).
    */
  private[bayes4s] def stableOrder(xs: IArray[Double]): IArray[Int] =
    val n = xs.length
    val sorted = sortedCopy(xs)
    // The first place of a value in the sorted copy, by `compare`, so that all NaNs share one.
    @tailrec def firstPlace(x: Double, low: Int, high: Int): Int =
      if low >= high then low
      else
        val middle = (low + high) >>> 1
        if java.lang.Double.compare(sorted(middle), x) < 0 then firstPlace(x, middle + 1, high)
        else firstPlace(x, low, middle)
    val taken = new Array[Int](n)
    val order = new Array[Int](n)
    @tailrec def place(i: Int): Unit =
      if i < n then
        val first = firstPlace(xs(i), 0, n)
        order(first + taken(first)) = i
        taken(first) += 1
        place(i + 1)
    place(0)
    IArray.unsafeFromArray(order)
