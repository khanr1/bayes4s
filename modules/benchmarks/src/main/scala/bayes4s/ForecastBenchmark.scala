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

import java.time.YearMonth
import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

/** What simulating futures and scoring them costs.
  *
  * An ensemble of ten thousand futures over sixty periods is what a report reads quantiles from,
  * and a backtest scores one ensemble per date. The figures here are the quantiles of ten keys,
  * the score of one forecast and of a backtest of twenty-four dates, the widening of a forecast by
  * model error and its calibration over a grid, a new group of a hierarchy at every sample, and a
  * nowcast forecast of a thousand futures from the grid `DelayCountSuite` checks.
  *
  * Run with `sbt "benchmarks/Jmh/run -i 5 -wi 3 -w 2s -r 2s -f1 -t1 bayes4s.ForecastBenchmark"`;
  * the figures are in docs/validation.md.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(1)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
class ForecastBenchmark:

  private val draws = 10_000
  private val periods = Periods.monthly(YearMonth.of(2027, 1), 60).toOption.get

  private def sample(seed: Long, n: Int): IArray[Double] =
    Batch.normal(Seed(seed), n).map(z => 100.0 + 15.0 * z)

  private val ensemble: Ensemble[String] =
    Ensemble
      .of(
        draws,
        periods,
        (0 until 10).map { key =>
          s"key$key" -> IArray.tabulate(draws)(s => sample(1000L * key + s, 60))
        }.toMap
      )
      .toOption
      .get

  private val forecast = sample(7L, draws)
  private val cases = List.tabulate(24)(d => (d, sample(100L + d, draws), 95.0 + d))
  private val small = List.tabulate(6)(d => (sample(200L + d, 2000), 98.0 + d))
  private val grid = IArray(0.0, 0.05, 0.1, 0.2, 0.4)
  private val scales = IArray.tabulate(draws)(s => 0.2 + 0.1 * (s % 3))

  private val counts = DelayCountFixtures.model(groups = 1)
  private val horizon = 6
  private val futureT =
    IArray.tabulate(horizon)(h => (counts.data.months + h - (counts.data.months - 1) / 2.0) / 36.0)
  private val futurePeriods =
    Periods.monthly(YearMonth.of(2027, 1), horizon + counts.data.maxLag).toOption.get
  private val parameters = List.fill(1000)(
    DelayCountParams[Ar1TrendParams, OrderedLogitDriftParams, Double](
      DelayCountFixtures.rateTruth(1, counts.data.months),
      DelayCountFixtures.delayTruth(counts.data.maxLag)
    )
  )
  private val pool = TemplatePool.of(IArray("only"), IArray(1.0)).toOption.get
  private val rule: ContributionRule[String, String] =
    (_, scaled) => List(Contribution("count", 0, scaled))

  @Benchmark
  def quantilesOfTenKeys: Map[String, IArray[IArray[Double]]] =
    ensemble.quantiles(List(0.05, 0.5, 0.95))

  @Benchmark
  @OutputTimeUnit(TimeUnit.MICROSECONDS)
  def crpsOfOne: Double = Crps.ensemble(forecast, 101.0)

  @Benchmark
  def backtestOf24: BacktestResult[Int] = Backtest.run(cases, 0.1)

  @Benchmark
  def widen: IArray[Double] = ModelError.widen[Rand](forecast, 0.2).runA(Seed(3L)).value

  @Benchmark
  def newGroup: IArray[Double] = Hierarchy.newGroup[Rand](forecast, scales).runA(Seed(5L)).value

  @Benchmark
  def calibrateOverFive: Either[BayesError, ModelError.Calibration] =
    ModelError.calibrate(small, grid, Crps.ensemble, Seed(4L))

  @Benchmark
  def nowcastOf1000: Ensemble[String] =
    Forecast.run(
      Ar1Trend(),
      OrderedLogitDrift(),
      parameters,
      futureT,
      futurePeriods,
      pool,
      SizeModel.unit,
      rule,
      ForecastSettings(),
      Seed(5L)
    )
