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

/** A count grid of a realistic size, simulated from a stated truth at a fixed seed.
  *
  * The suites mostly use grids of a few months, which are what a hand-written check can follow.
  * The cost of a gradient is decided by grids of a few years, so this is one: by default three
  * years of months, twelve delays, right-censored at the last month. It is shared by
  * `DelayCountSuite`, which checks the model on it, and by the benchmarks, which time it — so that
  * what is timed is something a suite checks.
  *
  * The truth is written out rather than drawn from the prior, because a prior draw can put the
  * rate anywhere from a handful of events a month to millions, and a benchmark whose size depends
  * on a draw measures the draw.
  */
object DelayCountFixtures:

  /** The time axis of `months` months, centred and scaled to unit length. */
  def timeAxis(months: Int): IArray[Double] =
    IArray.tabulate(months)(m => (m - (months - 1) / 2.0) / months)

  /** About forty events a month per group, a gentle upward trend and a wobble. */
  def rateTruth(groups: Int, months: Int): Ar1TrendParams[Double] =
    Ar1TrendParams[Double](
      a = IArray.tabulate(groups)(g => math.log(40.0) + 0.2 * g),
      b = IArray.fill(groups)(0.3),
      phi = 0.5,
      tau = 0.15,
      eps = IArray.tabulate(months)(m => math.sin(m * 0.8))
    )

  /** A delay whose mass spreads over the first months and drifts slightly slower. */
  def delayTruth(maxLag: Int): OrderedLogitDriftParams[Double] =
    OrderedLogitDriftParams[Double](-0.5, IArray.fill(maxLag - 1)(0.4), 0.3)

  /** The simulated grid. */
  def data(groups: Int, months: Int = 36, maxLag: Int = 12): DelayCountData =
    val visible = ReportingTriangle.rightCensored(months, maxLag + 1, current = months)
    val blank = DelayCountData
      .of(
        timeAxis(months),
        IArray.tabulate(groups)(_ => IArray.tabulate(months)(_ => IArray.fill(maxLag + 1)(0))),
        visible
      )
      .toOption
      .get
    val generative = DelayCountModel.generative(Ar1Trend(), OrderedLogitDrift(), blank)
    val truth = DelayCountParams[Ar1TrendParams, OrderedLogitDriftParams, Double](
      rateTruth(groups, months),
      delayTruth(maxLag)
    )
    generative.generative.simulateData[Rand](truth).runA(Seed(20261205L)).value

  /** The count model on that grid: an AR(1) rate with a trend, and a drifting delay. */
  def model(
      groups: Int,
      months: Int = 36,
      maxLag: Int = 12
  ): DelayCountModel[Ar1TrendParams, OrderedLogitDriftParams] =
    DelayCountModel(Ar1Trend(), OrderedLogitDrift(), data(groups, months, maxLag))

  /** A point on the unconstrained space of `model`, away from every special value. */
  def at(dimension: Int): IArray[Double] =
    IArray.tabulate(dimension)(i => 0.25 * math.cos(i * 0.7))
