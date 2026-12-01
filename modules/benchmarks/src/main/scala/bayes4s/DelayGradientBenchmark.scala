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

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

/** The two costs of a gradient that are not arithmetic, on the reporting-triangle model.
  *
  * The model is `TestModels.ar1PoissonOrdinal` at twelve delays and at twenty-four, and what is
  * compared is:
  *
  *   - each month's delay distribution asked for **delay by delay** against **at once**, which
  *     checks the cut points once a month instead of once per delay. The checks grow with the
  *     square of the number of delays and the arithmetic only with the number, which is why there
  *     are two sizes;
  *   - the same gradient on a tape that starts small and doubles against a tape **sized in
  *     advance** by `Reverse.presized`.
  *
  * These live apart from [[GradientBenchmark]] on purpose. Sizing a function reads it once, and a
  * benchmark's fields are built in every fork: put there, that one reading on the tape was enough
  * to change what the JIT made of the benchmarks that have nothing to do with it — a quarter
  * slower, on code that had not changed.
  *
  * Run with `sbt "benchmarks/Jmh/run -i 5 -wi 3 -f1 -t1 bayes4s.DelayGradientBenchmark"`; the
  * figures this machine gave are recorded in docs/validation.md.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(1)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
class DelayGradientBenchmark:

  private val byDelay12 = TestModels.ar1PoissonOrdinal()
  private val together12 = TestModels.ar1PoissonOrdinal(delaysAtOnce = true)
  private val at12 = TestModels.ar1At()
  private val byDelay12Sized = Reverse.presized(byDelay12, at12)
  private val together12Sized = Reverse.presized(together12, at12)

  private val byDelay24 = TestModels.ar1PoissonOrdinal(lags = 24)
  private val together24 = TestModels.ar1PoissonOrdinal(lags = 24, delaysAtOnce = true)
  private val at24 = TestModels.ar1At(lags = 24)
  private val together24Sized = Reverse.presized(together24, at24)

  @Benchmark
  def twelveDelayByDelay: ValueAndGradient = Reverse.valueAndGradient(byDelay12, at12)

  @Benchmark
  def twelveDelayByDelaySized: ValueAndGradient = Reverse.valueAndGradient(byDelay12Sized, at12)

  @Benchmark
  def twelveAtOnce: ValueAndGradient = Reverse.valueAndGradient(together12, at12)

  @Benchmark
  def twelveAtOnceSized: ValueAndGradient = Reverse.valueAndGradient(together12Sized, at12)

  @Benchmark
  def twentyFourDelayByDelay: ValueAndGradient = Reverse.valueAndGradient(byDelay24, at24)

  @Benchmark
  def twentyFourAtOnce: ValueAndGradient = Reverse.valueAndGradient(together24, at24)

  @Benchmark
  def twentyFourAtOnceSized: ValueAndGradient = Reverse.valueAndGradient(together24Sized, at24)
