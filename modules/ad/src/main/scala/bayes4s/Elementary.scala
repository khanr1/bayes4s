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

/** The elementary functions `java.lang.Math` does not have, as `Real`'s scalar functions need them
  * (docs/design.md, D-181).
  *
  * Each is written from an identity that keeps its digits where the textbook formula loses them:
  * `asinh(x) = log(x + sqrt(x² + 1))` is 0 for `x = 1e-20` and overflows for `x = 1e200`, so near
  * zero the argument goes through `log1p`, and far from it the square root is factored out.
  */
private[bayes4s] object Elementary:

  private val Ln2: Double = math.log(2.0)

  /** Beyond this, `sqrt(x² ± 1)` is `|x|` to the last bit. */
  private val Large: Double = 268435456.0 // 2^28

  /** `asinh(x) = sign(x) log1p(|x| + x² / (1 + sqrt(1 + x²)))`, or `log(2|x|)` beyond 2^28. */
  def asinh(x: Double): Double =
    if x.isNaN || x.isInfinite || x == 0.0 then x
    else
      val a = math.abs(x)
      val r =
        if a > Large then math.log(a) + Ln2
        else
          val square = a * a
          math.log1p(a + square / (1.0 + math.sqrt(1.0 + square)))
      math.copySign(r, x)

  /** `acosh(x) = log1p(t + sqrt(2t + t²))` with `t = x - 1`, exact, or `log(2x)` beyond 2^28. */
  def acosh(x: Double): Double =
    if x.isNaN || x < 1.0 then Double.NaN
    else if x == Double.PositiveInfinity then x
    else if x > Large then math.log(x) + Ln2
    else
      val t = x - 1.0
      math.log1p(t + math.sqrt(2.0 * t + t * t))

  /** `atanh(x) = sign(x) log1p(2|x| / (1 - |x|)) / 2`, `±Inf` at `±1`, `NaN` beyond. */
  def atanh(x: Double): Double =
    if x.isNaN || math.abs(x) > 1.0 then Double.NaN
    else if x == 0.0 then x
    else
      val a = math.abs(x)
      math.copySign(0.5 * math.log1p(2.0 * a / (1.0 - a)), x)

  /** The nearest integer, halves away from zero, as C's `round`, which Stan's `round` calls.
    * `floor(x + 0.5)` would round 0.49999999999999994 to 1, because the sum rounds to 1; the
    * fraction `x - trunc(x)` is exact for every double, so comparing it with one half is too.
    */
  def round(x: Double): Double =
    val whole = trunc(x)
    if math.abs(x - whole) >= 0.5 then whole + math.copySign(1.0, x) else whole

  /** The integer part, toward zero, keeping the sign of zero. */
  def trunc(x: Double): Double = if x < 0.0 then math.ceil(x) else math.floor(x)
