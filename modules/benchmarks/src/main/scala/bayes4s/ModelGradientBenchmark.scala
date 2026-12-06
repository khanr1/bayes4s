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

/** A gradient as a sampler asks for it: through `Model.target`, the parameter spec and the
  * transforms, on a tape sized the way `Mcmc.runNuts` sizes it.
  *
  * [[GradientBenchmark]] times functions written straight onto `Real[A]`, which is the cost of the
  * arithmetic. A model is also its parameter spec — the blocks read, the constraints applied, the
  * log Jacobians added — and this is where that part is seen. The models are ones the suites check:
  * four of the posteriordb ports (`diagnostics`' test sources) and the count model on the grid
  * `DelayCountSuite` checks (`nowcast`'s `DelayCountFixtures`), at one group and at four.
  *
  * Run with `sbt "benchmarks/Jmh/run -i 5 -wi 3 -w 2s -r 2s -f1 -t1 bayes4s.ModelGradientBenchmark"`;
  * the figures are in docs/validation.md.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(1)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
class ModelGradientBenchmark:

  private val schools = PosteriordbModels.eightSchoolsNonCentred.toOption.get
  private val schoolsAt = BenchmarkPoints.near(schools.params.unconstrainedSize)
  private val schoolsTarget = Reverse.presized(Model.target(schools), schoolsAt)

  private val dogs = PosteriordbModels.dogs.toOption.get
  private val dogsAt = BenchmarkPoints.near(dogs.params.unconstrainedSize)
  private val dogsTarget = Reverse.presized(Model.target(dogs), dogsAt)

  private val gp = PosteriordbModels.gaussianProcess.toOption.get
  private val gpAt = BenchmarkPoints.near(gp.params.unconstrainedSize)
  private val gpTarget = Reverse.presized(Model.target(gp), gpAt)

  // A two-component mixture: one `logSumExp` of two terms per observation.
  private val mixture = PosteriordbModels.gaussianMixture.toOption.get
  private val mixtureAt = BenchmarkPoints.near(mixture.params.unconstrainedSize)
  private val mixtureTarget = Reverse.presized(Model.target(mixture), mixtureAt)

  private val counts1 = DelayCountFixtures.model(groups = 1)
  private val counts1At = DelayCountFixtures.at(counts1.params.unconstrainedSize)
  private val counts1Target = Reverse.presized(Model.target(counts1), counts1At)

  private val counts4 = DelayCountFixtures.model(groups = 4)
  private val counts4At = DelayCountFixtures.at(counts4.params.unconstrainedSize)
  private val counts4Target = Reverse.presized(Model.target(counts4), counts4At)

  @Benchmark
  def eightSchools: ValueAndGradient = Reverse.valueAndGradient(schoolsTarget, schoolsAt)

  @Benchmark
  def dogsGradient: ValueAndGradient = Reverse.valueAndGradient(dogsTarget, dogsAt)

  @Benchmark
  def gaussianProcessGradient: ValueAndGradient = Reverse.valueAndGradient(gpTarget, gpAt)

  @Benchmark
  def gaussianMixtureGradient: ValueAndGradient =
    Reverse.valueAndGradient(mixtureTarget, mixtureAt)

  @Benchmark
  def countsOneGroup: ValueAndGradient = Reverse.valueAndGradient(counts1Target, counts1At)

  @Benchmark
  def countsFourGroups: ValueAndGradient = Reverse.valueAndGradient(counts4Target, counts4At)

  @Benchmark
  def countsOneGroupValue: Double = Reverse.value(counts1Target, counts1At)

/** Points for the benchmarks to read models at: away from zero, from each other and from every
  * special value, and the same in every run.
  */
object BenchmarkPoints:
  def near(dimension: Int): IArray[Double] =
    IArray.tabulate(dimension)(i => 0.3 * math.cos(1.3 * i + 0.2))
