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

/** What reading a fit costs, once the fit is made.
  *
  * A summary computes, for every parameter, the rank-normalised R-hat, two effective sample sizes
  * and a Monte Carlo error: several sorts and dozens of Fourier transforms each, which for a model
  * of a few hundred parameters is seconds. The four statistics are timed on one parameter of four
  * chains of a thousand draws, `Summary.of` and `PowerScaling.analyse` on four chains of the eight
  * schools fitted in the setup, and Pareto-smoothed leave-one-out on two hundred observations of
  * four thousand draws.
  *
  * Run with `sbt "benchmarks/Jmh/run -i 5 -wi 3 -w 2s -r 2s -f1 -t1 bayes4s.DiagnosticsBenchmark"`;
  * the figures are in docs/validation.md.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(1)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
class DiagnosticsBenchmark:

  /** Four chains of a thousand draws of a stationary AR(1) with a correlation of a half. */
  private val draws: IArray[IArray[Double]] =
    IArray.tabulate(4) { c =>
      val noise = Batch.normal(Seed(20261205L).fold(c.toLong), 1000)
      IArray.from(noise.toList.scanLeft(0.0)((x, z) => 0.5 * x + z).tail)
    }

  private val schools = PosteriordbModels.eightSchoolsNonCentred.toOption.get
  private val fit: List[Chain] =
    Mcmc.runNuts(schools, RunSettings()).runA(Seed(20261205L)).value.toOption.get

  /** Two hundred observations, four thousand draws of each one's log likelihood. */
  private val logLik: IArray[IArray[Double]] =
    IArray.tabulate(200) { i =>
      val z = Batch.normal(Seed(20261206L).fold(i.toLong), 4000)
      IArray.tabulate(4000)(s => -0.5 * z(s) * z(s) - 0.9189385332046727 - 0.01 * i)
    }

  @Benchmark
  def rhatRank: Double = Convergence.rhatRank(draws)

  @Benchmark
  def essBulk: Double = Convergence.essBulk(draws)

  @Benchmark
  def essTail: Double = Convergence.essTail(draws)

  @Benchmark
  def mcseMean: Double = Convergence.mcseMean(draws)

  @Benchmark
  def summaryOfEightSchools: List[Summary] = Summary.of(schools, fit)

  /** The four thousand draws of the fit as rows of named values: what a CSV file is written from. */
  @Benchmark
  def drawsOfEightSchools: Either[BayesError, Draws] = Mcmc.draws(schools, fit)

  @Benchmark
  def powerScalingOfEightSchools: List[Sensitivity] = PowerScaling.analyse(schools, fit)

  @Benchmark
  def looOf200: LooResult = Loo.psis(logLik, 1.0)
