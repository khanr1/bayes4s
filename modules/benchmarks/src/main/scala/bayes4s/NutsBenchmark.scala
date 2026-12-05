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

/** A short chain, whole: what a fit costs beyond its gradients.
  *
  * A transition is a momentum drawn, a tree of leapfrog steps, a multinomial choice at every
  * merge, and the warmup's bookkeeping; each leapfrog step is one gradient. On a model whose
  * gradient is cheap — the eight schools — what is not the gradient is most of the time, and on
  * the count model it is little of it. Both are here, the eight schools with a diagonal and with a
  * dense metric, each chain one fixed seed so that every iteration does the same work.
  *
  * Run with `sbt "benchmarks/Jmh/run -i 5 -wi 3 -w 2s -r 2s -f1 -t1 bayes4s.NutsBenchmark"`; the
  * figures are in docs/validation.md.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(1)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
class NutsBenchmark:

  private val schools = PosteriordbModels.eightSchoolsNonCentred.toOption.get
  private val schoolsTarget = Model.target(schools)
  private val schoolsStart = BenchmarkPoints.near(schools.params.unconstrainedSize)

  private val counts = DelayCountFixtures.model(groups = 1)
  private val countsTarget = Model.target(counts)
  private val countsStart = DelayCountFixtures.at(counts.params.unconstrainedSize)

  private val unit50 = Metric.unit(50)

  private def chain(
      target: DiffFn,
      start: IArray[Double],
      warmup: Int,
      samples: Int,
      metric: MetricShape
  ): Either[BayesError, Chain] =
    val sized = Reverse.presized(target, start)
    Mcmc
      .run[Rand](
        Nuts.kernel[Rand](sized, NutsSettings()),
        sized,
        start,
        warmup,
        samples,
        AdaptationSettings(metric = metric)
      )
      .runA(Seed(20261205L))
      .value

  @Benchmark
  def eightSchoolsDiagonal: Either[BayesError, Chain] =
    chain(schoolsTarget, schoolsStart, 200, 200, MetricShape.Diagonal)

  @Benchmark
  def eightSchoolsDense: Either[BayesError, Chain] =
    chain(schoolsTarget, schoolsStart, 200, 200, MetricShape.Dense)

  @Benchmark
  def countsOneGroup: Either[BayesError, Chain] =
    chain(countsTarget, countsStart, 100, 50, MetricShape.Diagonal)

  @Benchmark
  @OutputTimeUnit(TimeUnit.MICROSECONDS)
  def momentumOf50: IArray[Double] =
    unit50.sampleMomentum[Rand].runA(Seed(20261205L)).value
