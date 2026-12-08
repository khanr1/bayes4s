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

/** Arrays of numbers filled from their index, without a box for each: `f(0)`, ..., `f(n - 1)`,
  * computed in that order into a fresh array that is wrapped on the way out.
  */
private[bayes4s] object Unboxed:

  def doubles(n: Int)(f: java.util.function.IntToDoubleFunction): IArray[Double] =
    val out = new Array[Double](n)
    java.util.Arrays.setAll(out, f)
    IArray.unsafeFromArray(out)

  def ints(n: Int)(f: java.util.function.IntUnaryOperator): IArray[Int] =
    val out = new Array[Int](n)
    java.util.Arrays.setAll(out, f)
    IArray.unsafeFromArray(out)
