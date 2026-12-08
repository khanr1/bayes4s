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

package bayes4s.testkit

import cats.syntax.all.*
import io.circe.Decoder
import io.circe.Json

/** One point of a special-function grid. */
final case class PointCase(x: Double, value: Double)

/** One point of a grid indexed by a probability. */
final case class ProbCase(p: Double, value: Double)

/** One case whose argument is a vector, such as `log_sum_exp`. */
final case class VectorCase(x: IArray[Double], value: Double)

/** One case with two scalar arguments, such as `lbeta`. */
final case class PairCase(a: Double, b: Double, value: Double)

/** One point of a function of `scalar_functions.json`: its arguments, its value, and its partial
  * derivative in each real argument, the value by mpmath at 50 digits and the derivatives by
  * mpmath's numerical differentiation of the same definition. `gradientConditioning` holds, for
  * each partial `g_i`, `sum_j |x_j dg_i/dx_j|` from mpmath's second derivatives: what one rounding
  * of each argument does to that partial.
  */
final case class ScalarCase(
    args: IArray[Double],
    value: Double,
    gradient: Option[IArray[Double]],
    gradientConditioning: Option[IArray[Double]]
)

/** A function of `scalar_functions.json`: the positions of its real arguments — the others are
  * integers, such as `lmgamma`'s dimension; none when every argument is real — and its cases.
  */
final case class ScalarFunction(real: Option[List[Int]], cases: List[ScalarCase]):
  /** The real arguments of a case, in order: what a gradient is taken with respect to. */
  def realArgs(c: ScalarCase): IArray[Double] =
    real.fold(c.args)(positions => IArray.from(positions.map(c.args(_))))

/** One point of a density of `continuous_families.json`: its arguments, the variate first, its
  * value by mpmath at 50 digits, and its partial derivative in every argument by mpmath's numerical
  * differentiation. `scale` is the sum of the magnitudes of the terms the density's definition
  * adds: what they weigh before they cancel, and so what the tolerance on the value is stated in.
  * `gradientScale` is the same for each partial: the sum of the magnitudes of the partials of
  * those terms.
  */
final case class DensityCase(
    args: IArray[Double],
    value: Double,
    scale: Double,
    gradient: IArray[Double],
    gradientScale: IArray[Double]
)

/** One parameter vector of a family of `continuous_families.json`, with what its law and its
  * generator are held to: the mean and the variance, and the nineteen quantiles that cut the line
  * into twenty cells of equal probability.
  */
final case class LawCase(
    params: IArray[Double],
    mean: Double,
    variance: Double,
    probabilities: IArray[Double],
    quantiles: IArray[Double]
)

/** One parameter vector of the von Mises law, which is on a circle: the centre of the interval
  * its draws fall in, the mean of `cos(y - mu)`, and the quantiles of that interval.
  */
final case class CircularCase(
    params: IArray[Double],
    centre: Double,
    meanCosine: Double,
    probabilities: IArray[Double],
    quantiles: IArray[Double]
)

/** One point of a mass of `discrete_families.json`: its integer arguments, the variate first, and
  * its real ones, a vector parameter laid out element by element; its value by mpmath at 50
  * digits, and its partial derivative in every real argument by mpmath's numerical
  * differentiation. `scale` and `gradientScale` are what the terms of the value and of each
  * partial weigh before they cancel, as for [[DensityCase]].
  */
final case class MassCase(
    ints: IArray[Int],
    args: IArray[Double],
    value: Double,
    scale: Double,
    gradient: IArray[Double],
    gradientScale: IArray[Double]
)

/** A range of consecutive integers, with no end where `to` is empty, and its probability. */
final case class Cell(from: Int, to: Option[Int], probability: Double):
  def holds(k: Int): Boolean = k >= from && to.forall(k <= _)

/** One parameter vector of a family of `discrete_families.json`, with what its law and its
  * generator are held to: the mean and the variance of the variate, `Infinity` or `NaN` where
  * they are; whether a sample's moments can be judged, the fourth moment being finite; the cells
  * that hold all the probability, for a chi-squared test of the draws; and the 0.1 % point of
  * the chi-squared law of that test.
  */
final case class DiscreteLawCase(
    ints: IArray[Int],
    params: IArray[Double],
    mean: Double,
    variance: Double,
    sampleMoments: Boolean,
    cells: List[Cell],
    chiSquared: Double
)

/** One density evaluated at an extreme argument. */
final case class ExtremeCase(distribution: String, args: IArray[Double], value: Double)

/** One type-7 quantile asserted by NumPy and R. */
final case class Quantile7Case(data: IArray[Double], p: Double, value: Double)

/** One shrinkage weight from the worked examples: `w = e/(alpha + e)`. */
final case class ShrinkageWeightCase(alpha: Double, exposure: Double, weight: Double)

/** One sample CRPS asserted by properscoring, with both forms it reports. */
final case class CrpsEnsembleCase(
    ensemble: IArray[Double],
    observation: Double,
    crps: Double,
    energyForm: Double
)

/** One Gaussian CRPS asserted by properscoring's closed form. */
final case class CrpsGaussianCase(mu: Double, sigma: Double, observation: Double, crps: Double)

/** A valid case of a Stan Math distribution test: the arguments and the value Stan asserts. */
final case class StanValid(params: IArray[Double], expected: Double)

/** An invalid case: putting `value` at position `index` must be rejected. */
final case class StanInvalid(index: Int, value: Double)

/** One function of one distribution: `lpdf`, `cdf`, `lcdf`, `lccdf` or `lpdf_log_param`. */
final case class StanFunction(
    paramNames: List[String],
    valid: List[StanValid],
    invalid: List[StanInvalid]
)

/** The whole Stan Math fixture: distribution name, then function name. */
final case class StanMathFixture(laws: Map[String, Map[String, StanFunction]]):
  def function(law: String, name: String): Option[StanFunction] = laws.get(law).flatMap(_.get(name))
  def valid(law: String, name: String): List[StanValid] =
    function(law, name).map(_.valid).getOrElse(Nil)
  def invalid(law: String, name: String): List[StanInvalid] =
    function(law, name).map(_.invalid).getOrElse(Nil)

/** One case of `multi_normal_cholesky_lpdf`.
  *
  * One case carries a `source`, the Stan test it was ported from; the other twelve carry a `scipy`
  * value instead, which is the independent confirmation. [[label]] says which, so a failure names
  * what asserted the number.
  */
final case class MultiNormalCase(
    source: Option[String],
    scipy: Option[Double],
    y: IArray[Double],
    mu: IArray[Double],
    l: IArray[IArray[Double]],
    value: Double
):
  def label: String = source.getOrElse(scipy.fold("no source")(v => s"confirmed by SciPy at $v"))

/** One LKJ normalising constant, for a dimension and a concentration. */
final case class LkjConstantCase(k: Int, eta: Double, constant: Double)

/** One LKJ density, evaluated on the Cholesky factor of a correlation matrix. */
final case class LkjCholeskyCase(
    k: Int,
    eta: Double,
    l: IArray[IArray[Double]],
    value: Double
)

/** The four shapes of the linear-algebra cases, one per operation. */
final case class MatVecCase(a: IArray[IArray[Double]], x: IArray[Double], value: IArray[Double])
final case class CholeskyCase(s: IArray[IArray[Double]], value: IArray[IArray[Double]])
final case class LowerSolveCase(
    l: IArray[IArray[Double]],
    b: IArray[Double],
    value: IArray[Double]
)
final case class GatherCase(values: IArray[Double], index: IArray[Int], value: IArray[Double])

/** One case of a scalar constraint transform with a single bound: `lb` and `ub`. */
final case class BoundCase(x: Double, bound: Double, value: Double, logJacobian: Double)

/** One `lub` case. `numerical` is absent where the fixture could not form a finite difference. */
final case class IntervalCase(
    x: Double,
    lower: Double,
    upper: Double,
    value: Double,
    logJacobian: Double,
    numerical: Option[Double]
)

final case class OffsetMultiplierCase(
    x: Double,
    offset: Double,
    multiplier: Double,
    value: Double,
    logJacobian: Double
)

/** One case of a transform on a whole vector: `ordered`, `sum_to_zero`, `simplex`.
  *
  * `sum_to_zero` carries no log Jacobian because it has none to carry — the map is linear and
  * volume preserving, and the fixture states the sum instead. `simplex` carries a round trip
  * because its inverse is the one worth asserting separately.
  */
final case class VectorTransformCase(
    y: IArray[Double],
    value: IArray[Double],
    logJacobian: Option[Double],
    numerical: Option[Double],
    sum: Option[Double],
    roundTrip: Option[IArray[Double]]
)

/** One case Stan's own transform tests assert. The fields differ from one test to the next, so
  * everything but the name is optional and the suite names the case it is reading.
  */
final case class StanAssertedTransform(
    test: String,
    x: Option[Double],
    lower: Option[Double],
    upper: Option[Double],
    y: Option[IArray[Double]],
    free: Option[IArray[Double]],
    xVector: Option[IArray[Double]],
    scalarValue: Option[Double],
    vectorValue: Option[IArray[Double]],
    lpBefore: Option[Double],
    lpAfter: Option[Double]
):
  /** What the transform added to Stan's accumulator, where the case states both ends of it. */
  def logJacobian: Option[Double] = lpBefore.zip(lpAfter).map((before, after) => after - before)

/** One case of `cholesky_corr_constrain`. */
final case class CholeskyCorrCase(
    k: Int,
    y: IArray[Double],
    l: IArray[IArray[Double]],
    logJacobian: Double,
    numerical: Double
)

/** One case of `expl_leapfrog_test.cpp`, in Stan's own variables.
  *
  * Stan integrates the **potential** `V = -log p(q)` and its gradient `g = dV/dq`, which are the
  * negatives of what this library carries in a `Point`. The suite converts, and the conversion is
  * the thing worth being explicit about: a sign error there is a sampler that walks uphill.
  */
final case class LeapfrogCase(
    test: String,
    potential: Double,
    position: Double,
    momentum: Double,
    gradient: Double,
    epsilon: Double,
    operations: List[String],
    repeat: Int,
    expectedPotential: Double,
    expectedPosition: Double,
    expectedMomentum: Double,
    expectedGradient: Double,
    tolerance: Double
)

/** What `build_tree` must return, in Stan's names. */
final case class TreeExpectation(
    validSubtree: Boolean,
    rho: IArray[Double],
    momentumBegin: IArray[Double],
    sharpBegin: IArray[Double],
    momentumEnd: IArray[Double],
    sharpEnd: IArray[Double],
    finalPosition: IArray[Double],
    finalMomentum: IArray[Double],
    leapfrogSteps: Int,
    logSumWeight: Double,
    sumMetropolisProbability: Double
)

/** `unit_e_nuts_test.cpp`'s `build_tree_test`: the setup, what Stan asserts, and what the
  * independent port computed for the same setup.
  *
  * Stan's assertions are `EXPECT_FLOAT_EQ`, so they carry six digits; the port carries sixteen.
  * Both are asserted, at their own precision.
  */
final case class BuildTreeCase(
    position: IArray[Double],
    momentum: IArray[Double],
    stepSize: Double,
    depth: Int,
    initialEnergy: Double,
    sign: Double,
    stan: TreeExpectation,
    port: TreeExpectation
)

/** One case of the generalised U-turn criterion. */
final case class CriterionCase(
    sharpStart: IArray[Double],
    sharpEnd: IArray[Double],
    rho: IArray[Double],
    expected: Boolean
)

/** One warmup length and the window schedule `windowed_adaptation.hpp` gives it. */
final case class WindowCase(
    warmup: Int,
    adapt: Boolean,
    initBuffer: Int,
    termBuffer: Int,
    baseWindow: Int,
    ends: List[Int]
)

/** The dual-averaging trajectory of `stepsize_adaptation.hpp`, step by step. */
final case class DualAveragingCase(
    mu: Double,
    delta: Double,
    gamma: Double,
    kappa: Double,
    t0: Double,
    acceptStats: IArray[Double],
    stepSizes: IArray[Double],
    finalStepSize: Double
)

/** One diagnostic Stan's own tests assert, with what the independent port and ArviZ got.
  *
  * `arviz` is kept because three of these differ there by 0.5 % to 15 %, and the suite asserts the
  * **disagreement**: following Stan rather than ArviZ is a decision, and a decision that no test
  * mentions is one that can be reversed by accident.
  */
final case class DiagnosticCase(
    column: String,
    statistic: String,
    expected: Double,
    tolerance: Double,
    source: String,
    port: Double,
    arviz: Option[Double]
)

/** What `az.loo` reported for the twenty-observation sample of `multilevel.json`. */
final case class PsisLooCase(
    elpd: Double,
    se: Double,
    pLoo: Double,
    pointwiseElpd: IArray[Double],
    paretoK: IArray[Double],
    lpdPointwise: IArray[Double]
)

/** One power-scaling case: the draws, the two components per draw, and the two sensitivities. */
final case class PowerScalingCase(
    label: String,
    priorSd: Double,
    draws: IArray[Double],
    logPrior: IArray[Double],
    logLikelihood: IArray[Double],
    priorSensitivity: Double,
    likelihoodSensitivity: Double
)

/** Typed readers for the reference files, so that the suites read as assertions rather than as
  * JSON navigation, and the decoding itself is written once.
  *
  * Every scalar is read with [[Reference.looseDouble]]: the files carry Python's `Infinity`,
  * `-Infinity` and `NaN`.
  */
object Fixtures:

  private val d: Decoder[Double] = Reference.looseDouble
  private val ds: Decoder[IArray[Double]] = Reference.doubleArray

  private given pointCase: Decoder[PointCase] = Decoder.instance: c =>
    for
      x <- c.get("x")(using d)
      v <- c.get("value")(using d)
    yield PointCase(x, v)

  private given probCase: Decoder[ProbCase] = Decoder.instance: c =>
    for
      p <- c.get("p")(using d)
      v <- c.get("value")(using d)
    yield ProbCase(p, v)

  private given vectorCase: Decoder[VectorCase] = Decoder.instance: c =>
    for
      x <- c.get("x")(using ds)
      v <- c.get("value")(using d)
    yield VectorCase(x, v)

  private given pairCase: Decoder[PairCase] = Decoder.instance: c =>
    for
      a <- c.get("a")(using d)
      b <- c.get("b")(using d)
      v <- c.get("value")(using d)
    yield PairCase(a, b, v)

  private given scalarCase: Decoder[ScalarCase] = Decoder.instance: c =>
    for
      args <- c.get("args")(using ds)
      v <- c.get("value")(using d)
      g <- c.get[Option[IArray[Double]]]("gradient")(using Decoder.decodeOption(using ds))
      k <- c.get[Option[IArray[Double]]]("gradient_conditioning")(using
        Decoder.decodeOption(using ds)
      )
    yield ScalarCase(args, v, g, k)

  private given scalarFunction: Decoder[ScalarFunction] = Decoder.instance: c =>
    for
      real <- c.get[Option[List[Int]]]("real")
      cases <- c.get[List[ScalarCase]]("cases")
    yield ScalarFunction(real, cases)

  private given densityCase: Decoder[DensityCase] = Decoder.instance: c =>
    for
      args <- c.get("args")(using ds)
      v <- c.get("value")(using d)
      scale <- c.get("scale")(using d)
      g <- c.get("gradient")(using ds)
      weights <- c.get("gradient_scale")(using ds)
    yield DensityCase(args, v, scale, g, weights)

  private given lawCase: Decoder[LawCase] = Decoder.instance: c =>
    for
      params <- c.get("params")(using ds)
      mean <- c.get("mean")(using d)
      variance <- c.get("variance")(using d)
      probabilities <- c.get("probabilities")(using ds)
      quantiles <- c.get("quantiles")(using ds)
    yield LawCase(params, mean, variance, probabilities, quantiles)

  private given circularCase: Decoder[CircularCase] = Decoder.instance: c =>
    for
      params <- c.get("params")(using ds)
      centre <- c.get("centre")(using d)
      cosine <- c.get("mean_cosine")(using d)
      probabilities <- c.get("probabilities")(using ds)
      quantiles <- c.get("quantiles")(using ds)
    yield CircularCase(params, centre, cosine, probabilities, quantiles)

  private val ints: Decoder[IArray[Int]] =
    Decoder[List[Int]].map(xs => IArray.unsafeFromArray(xs.toArray))

  private given massCase: Decoder[MassCase] = Decoder.instance: c =>
    for
      integers <- c.get("ints")(using ints)
      args <- c.get("args")(using ds)
      v <- c.get("value")(using d)
      scale <- c.get("scale")(using d)
      g <- c.get("gradient")(using ds)
      weights <- c.get("gradient_scale")(using ds)
    yield MassCase(integers, args, v, scale, g, weights)

  private given cell: Decoder[Cell] = Decoder.instance: c =>
    for
      from <- c.get[Int]("from")
      to <- c.get[Option[Int]]("to")
      probability <- c.get("probability")(using d)
    yield Cell(from, to, probability)

  private given discreteLawCase: Decoder[DiscreteLawCase] = Decoder.instance: c =>
    for
      integers <- c.get("ints")(using ints)
      params <- c.get("params")(using ds)
      mean <- c.get("mean")(using d)
      variance <- c.get("variance")(using d)
      judged <- c.get[Boolean]("sample_moments")
      cells <- c.get[List[Cell]]("cells")
      point <- c.get("chi_squared")(using d)
    yield DiscreteLawCase(integers, params, mean, variance, judged, cells, point)

  private given extremeCase: Decoder[ExtremeCase] = Decoder.instance: c =>
    for
      name <- c.get[String]("distribution")
      args <- c.get("args")(using ds)
      v <- c.get("value")(using d)
    yield ExtremeCase(name, args, v)

  private given shrinkageWeightCase: Decoder[ShrinkageWeightCase] = Decoder.instance: c =>
    for
      alpha <- c.get("alpha")(using d)
      exposure <- c.get("e")(using d)
      weight <- c.get("w")(using d)
    yield ShrinkageWeightCase(alpha, exposure, weight)

  private given crpsEnsembleCase: Decoder[CrpsEnsembleCase] = Decoder.instance: c =>
    for
      ensemble <- c.get("ensemble")(using ds)
      observation <- c.get("observation")(using d)
      crps <- c.get("crps")(using d)
      energy <- c.get("energy_form")(using d)
    yield CrpsEnsembleCase(ensemble, observation, crps, energy)

  private given crpsGaussianCase: Decoder[CrpsGaussianCase] = Decoder.instance: c =>
    for
      mu <- c.get("mu")(using d)
      sigma <- c.get("sigma")(using d)
      observation <- c.get("observation")(using d)
      crps <- c.get("crps")(using d)
    yield CrpsGaussianCase(mu, sigma, observation, crps)

  private given quantile7Case: Decoder[Quantile7Case] = Decoder.instance: c =>
    for
      data <- c.get("data")(using ds)
      p <- c.get("p")(using d)
      v <- c.get("value")(using d)
    yield Quantile7Case(data, p, v)

  private given stanValid: Decoder[StanValid] = Decoder.instance: c =>
    for
      params <- c.get("params")(using ds)
      expected <- c.get("expected")(using d)
    yield StanValid(params, expected)

  private given stanInvalid: Decoder[StanInvalid] = Decoder.instance: c =>
    for
      index <- c.get[Int]("index")
      value <- c.get("value")(using d)
    yield StanInvalid(index, value)

  private given stanFunction: Decoder[StanFunction] = Decoder.instance: c =>
    for
      names <- c.get[List[String]]("param_names")
      valid <- c.getOrElse[List[StanValid]]("valid")(Nil)
      invalid <- c.getOrElse[List[StanInvalid]]("invalid")(Nil)
    yield StanFunction(names, valid, invalid)

  /** A function of `special_functions.json`, read as a grid of scalar points. */
  def specialPoints(name: String): Either[String, List[PointCase]] =
    at[List[PointCase]]("python/special_functions.json", List("functions", name))

  def specialProbs(name: String): Either[String, List[ProbCase]] =
    at[List[ProbCase]]("python/special_functions.json", List("functions", name))

  def specialVectors(name: String): Either[String, List[VectorCase]] =
    at[List[VectorCase]]("python/special_functions.json", List("functions", name))

  def specialPairs(name: String): Either[String, List[PairCase]] =
    at[List[PairCase]]("python/special_functions.json", List("functions", name))

  /** A function of `scalar_functions.json`, by Stan's name: `owens_t`, `log_mix`, … */
  def scalarFunction(name: String): Either[String, ScalarFunction] =
    at[ScalarFunction]("python/scalar_functions.json", List("functions", name))

  /** Every Stan name `scalar_functions.json` holds, so that a suite can check it misses none. */
  def scalarFunctionNames: Either[String, List[String]] =
    at[Json]("python/scalar_functions.json", List("functions")).flatMap(
      _.asObject.map(_.keys.toList).toRight("scalar_functions.json: functions is not an object")
    )

  /** A density of `continuous_families.json`, by Stan's name without its suffix: `gumbel`, … */
  def continuousDensity(name: String): Either[String, List[DensityCase]] =
    at[List[DensityCase]]("python/continuous_families.json", List("densities", name, "cases"))

  /** Every density `continuous_families.json` holds, so that a suite can check it misses none. */
  def continuousDensityNames: Either[String, List[String]] =
    at[Json]("python/continuous_families.json", List("densities")).flatMap(
      _.asObject.map(_.keys.toList).toRight("continuous_families.json: densities is not an object")
    )

  /** The parameter vectors of a family of `continuous_families.json`, by the same name. */
  def continuousLaw(name: String): Either[String, List[LawCase]] =
    at[List[LawCase]]("python/continuous_families.json", List("laws", name))

  /** Every family `continuous_families.json` holds moments and quantiles for. */
  def continuousLawNames: Either[String, List[String]] =
    at[Json]("python/continuous_families.json", List("laws")).flatMap(
      _.asObject.map(_.keys.toList).toRight("continuous_families.json: laws is not an object")
    )

  /** The von Mises law's parameter vectors, which are judged on a circle. */
  def vonMisesCases: Either[String, List[CircularCase]] =
    at[List[CircularCase]]("python/continuous_families.json", List("von_mises"))

  /** A mass of `discrete_families.json`, by Stan's name without its suffix: `yule_simon`, … */
  def discreteMass(name: String): Either[String, List[MassCase]] =
    at[List[MassCase]]("python/discrete_families.json", List("masses", name, "cases"))

  /** Every mass `discrete_families.json` holds, so that a suite can check it misses none. */
  def discreteMassNames: Either[String, List[String]] =
    at[Json]("python/discrete_families.json", List("masses")).flatMap(
      _.asObject.map(_.keys.toList).toRight("discrete_families.json: masses is not an object")
    )

  /** The parameter vectors of a family of `discrete_families.json`, by the same name. */
  def discreteLaw(name: String): Either[String, List[DiscreteLawCase]] =
    at[List[DiscreteLawCase]]("python/discrete_families.json", List("laws", name))

  /** Every family `discrete_families.json` holds moments and cells for. */
  def discreteLawNames: Either[String, List[String]] =
    at[Json]("python/discrete_families.json", List("laws")).flatMap(
      _.asObject.map(_.keys.toList).toRight("discrete_families.json: laws is not an object")
    )

  /** The logarithm of the beta function at the pairs of `discrete_families.json`, of which one
    * argument is up to 1e100 times the other.
    */
  def logBetaPairs: Either[String, List[PairCase]] =
    at[List[PairCase]]("python/discrete_families.json", List("log_beta"))

  /** One of the two negative binomial masses the library had before D-188, `neg_binomial_2` or
    * `neg_binomial`, at a dispersion far above the count (D-189).
    */
  def largeDispersionMass(name: String): Either[String, List[MassCase]] =
    at[List[MassCase]]("python/discrete_families.json", List("large_dispersion", name, "cases"))

  /** `psi(a + b) - psi(a)` at the pairs of `discrete_families.json`, down to arguments whose
    * product is not a double.
    */
  def digammaDifferencePairs: Either[String, List[PairCase]] =
    at[List[PairCase]]("python/discrete_families.json", List("digamma_difference"))

  /** The arguments at which lgamma and digamma must return an infinity rather than throw. */
  def poles(name: String): Either[String, IArray[Double]] =
    at[IArray[Double]]("python/special_functions.json", List("functions", name, "x"))(using ds)

  def extremeCases: Either[String, List[ExtremeCase]] =
    at[List[ExtremeCase]]("python/densities_extreme.json", List("cases"))

  def quantile7: Either[String, List[Quantile7Case]] =
    at[List[Quantile7Case]]("python/scoring.json", List("quantile_type7"))

  def shrinkageWeights: Either[String, List[ShrinkageWeightCase]] =
    at[List[ShrinkageWeightCase]]("python/worked_examples.json", List("shrinkage_weight", "cases"))

  def crpsEnsemble: Either[String, List[CrpsEnsembleCase]] =
    at[List[CrpsEnsembleCase]]("python/scoring.json", List("crps_ensemble"))

  /** The one case with ties, which the sorted form has to get right without a special case. */
  def crpsTied: Either[String, CrpsEnsembleCase] =
    for
      ensemble <- at[IArray[Double]]("python/scoring.json", List("crps_tied", "ensemble"))(using ds)
      observation <- at[Double]("python/scoring.json", List("crps_tied", "observation"))(using d)
      crps <- at[Double]("python/scoring.json", List("crps_tied", "crps"))(using d)
    yield CrpsEnsembleCase(ensemble, observation, crps, crps)

  def crpsGaussian: Either[String, List[CrpsGaussianCase]] =
    at[List[CrpsGaussianCase]]("python/scoring.json", List("crps_gaussian"))

  def stanMath: Either[String, StanMathFixture] =
    at[Map[String, Map[String, StanFunction]]](
      "stan-math/distributions.json",
      List("distributions")
    ).map(StanMathFixture.apply)

  private val ms: Decoder[IArray[IArray[Double]]] = Reference.doubleMatrix

  private given multiNormalCase: Decoder[MultiNormalCase] = Decoder.instance: c =>
    for
      source <- c.get[Option[String]]("source")
      scipy <- c.getOrElse[Option[Double]]("scipy")(None)
      y <- c.get("y")(using ds)
      mu <- c.get("mu")(using ds)
      l <- c.get("L")(using ms)
      v <- c.get("value")(using d)
    yield MultiNormalCase(source, scipy, y, mu, l, v)

  private given lkjConstantCase: Decoder[LkjConstantCase] = Decoder.instance: c =>
    for
      k <- c.get[Int]("K")
      eta <- c.get("eta")(using d)
      constant <- c.get("constant")(using d)
    yield LkjConstantCase(k, eta, constant)

  private given lkjCholeskyCase: Decoder[LkjCholeskyCase] = Decoder.instance: c =>
    for
      k <- c.get[Int]("K")
      eta <- c.get("eta")(using d)
      l <- c.get("L")(using ms)
      v <- c.get("lkj_corr_cholesky")(using d)
    yield LkjCholeskyCase(k, eta, l, v)

  private given matVecCase: Decoder[MatVecCase] = Decoder.instance: c =>
    for
      a <- c.get("A")(using ms)
      x <- c.get("x")(using ds)
      v <- c.get("value")(using ds)
    yield MatVecCase(a, x, v)

  private given choleskyCase: Decoder[CholeskyCase] = Decoder.instance: c =>
    for
      s <- c.get("S")(using ms)
      v <- c.get("value")(using ms)
    yield CholeskyCase(s, v)

  private given lowerSolveCase: Decoder[LowerSolveCase] = Decoder.instance: c =>
    for
      l <- c.get("L")(using ms)
      b <- c.get("b")(using ds)
      v <- c.get("value")(using ds)
    yield LowerSolveCase(l, b, v)

  private given gatherCase: Decoder[GatherCase] = Decoder.instance: c =>
    for
      values <- c.get("values")(using ds)
      index <- c.get[List[Int]]("index")
      v <- c.get("value")(using ds)
    yield GatherCase(values, IArray.unsafeFromArray(index.toArray), v)

  /** The 13 multivariate normal cases of `multilevel.json`. */
  def multiNormalCases: Either[String, List[MultiNormalCase]] =
    at[List[MultiNormalCase]](Multilevel, List("multi_normal_cholesky", "cases"))

  /** The prose descriptions of what `multi_normal_cholesky` must refuse. */
  def multiNormalInvalid: Either[String, List[String]] =
    at[List[String]](Multilevel, List("multi_normal_cholesky", "invalid"))

  /** The 20 LKJ normalising constants. */
  def lkjConstants: Either[String, List[LkjConstantCase]] =
    at[List[LkjConstantCase]](Multilevel, List("lkj", "constant_cases"))

  /** The 9 LKJ densities on a Cholesky factor. */
  def lkjCholesky: Either[String, List[LkjCholeskyCase]] =
    at[List[LkjCholeskyCase]](Multilevel, List("lkj", "cholesky_cases"))

  /** The linear-algebra cases of one operation. */
  def matVecCases: Either[String, List[MatVecCase]] = linalg[MatVecCase]("mat_vec")
  def choleskyCases: Either[String, List[CholeskyCase]] = linalg[CholeskyCase]("cholesky")
  def lowerSolveCases: Either[String, List[LowerSolveCase]] =
    linalg[LowerSolveCase]("lower_triangular_solve")
  def gatherCases: Either[String, List[GatherCase]] = linalg[GatherCase]("gather")

  private val Multilevel = "multilevel/multilevel.json"

  private def linalg[A](operation: String)(using Decoder[A]): Either[String, List[A]] =
    at[List[Json]](Multilevel, List("linear_algebra")).flatMap: cases =>
      cases
        .filter(_.hcursor.get[String]("op").contains(operation))
        .traverse(_.as[A].left.map(f => s"$Multilevel, $operation: ${f.getMessage}"))

  private given boundCase: Decoder[BoundCase] = Decoder.instance: c =>
    for
      x <- c.get("x")(using d)
      bound <- c.get("lower")(using d).orElse(c.get("upper")(using d))
      v <- c.get("value")(using d)
      j <- c.get("log_jacobian")(using d)
    yield BoundCase(x, bound, v, j)

  private given intervalCase: Decoder[IntervalCase] = Decoder.instance: c =>
    for
      x <- c.get("x")(using d)
      lower <- c.get("lower")(using d)
      upper <- c.get("upper")(using d)
      v <- c.get("value")(using d)
      j <- c.get("log_jacobian")(using d)
    yield IntervalCase(x, lower, upper, v, j, present(c.get("numerical_log_jacobian")(using d)))

  private given offsetMultiplierCase: Decoder[OffsetMultiplierCase] = Decoder.instance: c =>
    for
      x <- c.get("x")(using d)
      offset <- c.get("offset")(using d)
      multiplier <- c.get("multiplier")(using d)
      v <- c.get("value")(using d)
      j <- c.get("log_jacobian")(using d)
    yield OffsetMultiplierCase(x, offset, multiplier, v, j)

  private given vectorTransformCase: Decoder[VectorTransformCase] = Decoder.instance: c =>
    for
      y <- c.get("y")(using ds)
      v <- c.get("value")(using ds)
    yield VectorTransformCase(
      y,
      v,
      present(c.get("log_jacobian")(using d)),
      present(
        c.get("numerical_log_jacobian")(using d)
          .orElse(c.get("numerical_log_jacobian_first_n")(using d))
      ),
      present(c.get("sum")(using d)),
      c.get("round_trip")(using ds).toOption
    )

  private given stanAssertedTransform: Decoder[StanAssertedTransform] = Decoder.instance: c =>
    c.get[String]("test").map { name =>
      StanAssertedTransform(
        name,
        present(c.get("x")(using d)),
        present(c.get("lower")(using d)),
        present(c.get("upper")(using d)),
        c.get("y")(using ds).toOption,
        c.get("free")(using ds).toOption,
        c.get("x")(using ds).toOption,
        present(c.get("value")(using d)),
        c.get("value")(using ds).toOption,
        present(c.get("lp_before")(using d)),
        present(c.get("lp_after")(using d))
      )
    }

  private given choleskyCorrCase: Decoder[CholeskyCorrCase] = Decoder.instance: c =>
    for
      k <- c.get[Int]("K")
      y <- c.get("y")(using ds)
      l <- c.get("L")(using ms)
      j <- c.get("log_jacobian")(using d)
      n <- c.get("numerical_log_jacobian")(using d)
    yield CholeskyCorrCase(k, y, l, j, n)

  /** A field the fixture states, as opposed to one it writes `null` for.
    *
    * [[Reference.looseDouble]] reads Python's `null` as a `NaN`, which is right for a reference
    * value that really is `NaN` and wrong for a finite difference the fixture could not form. The
    * transform files use `null` only in the second sense.
    */
  private def present(decoded: Decoder.Result[Double]): Option[Double] =
    decoded.toOption.filterNot(_.isNaN)

  private val Transforms = "stan-math/transforms.json"

  /** The 18 `lb` and 9 `ub` cases of `transforms.json`. */
  def lowerBoundCases: Either[String, List[BoundCase]] =
    at[List[BoundCase]](Transforms, List("cases", "lb"))

  def upperBoundCases: Either[String, List[BoundCase]] =
    at[List[BoundCase]](Transforms, List("cases", "ub"))

  /** The 27 `lub` cases. */
  def intervalCases: Either[String, List[IntervalCase]] =
    at[List[IntervalCase]](Transforms, List("cases", "lub"))

  def offsetMultiplierCases: Either[String, List[OffsetMultiplierCase]] =
    at[List[OffsetMultiplierCase]](Transforms, List("cases", "offset_multiplier"))

  /** The 15 cases of one vector transform: `ordered`, `sum_to_zero` or `simplex`. */
  def vectorTransformCases(name: String): Either[String, List[VectorTransformCase]] =
    at[List[VectorTransformCase]](Transforms, List("cases", name))

  /** The 5 cases Stan's own transform tests assert. */
  def stanAssertedTransforms: Either[String, List[StanAssertedTransform]] =
    at[List[StanAssertedTransform]](Transforms, List("stan_asserted"))

  /** How far the fixture's own numerical Jacobians were from its closed forms. */
  def numericalJacobianError: Either[String, Double] =
    at[Double](Transforms, List("max_abs_numerical_jacobian_error"))(using d)

  /** The 12 `cholesky_corr_constrain` cases of `multilevel.json`. */
  def choleskyCorrCases: Either[String, List[CholeskyCorrCase]] =
    at[List[CholeskyCorrCase]](Multilevel, List("cholesky_corr_transform", "cases"))

  /** The data block of a posteriordb model, left as JSON: every model's has its own shape.
    *
    * `eight_schools` is Rubin (1981), which is public and is the model the manual uses; the
    * suites decode the fields they need.
    */
  def posteriordbData(posterior: String): Either[String, Json] =
    at[Json](s"posteriordb/$posterior/data.json", Nil)

  private val Hmc = "stan/hmc/hmc.json"

  private given leapfrogCase: Decoder[LeapfrogCase] = Decoder.instance: c =>
    def at(field: String, key: String): Decoder.Result[Double] =
      c.downField(field).downField(key).as[Double](using d)
    for
      name <- c.get[String]("test")
      v <- at("initial", "V")
      q <- at("initial", "q(0)")
      p <- at("initial", "p(0)")
      g <- at("initial", "g(0)")
      epsilon <- c.get("epsilon")(using d)
      operations <- c.get[List[String]]("operations")
      repeat <- c.get[Int]("repeat")
      ev <- at("expected", "V")
      eq <- at("expected", "q(0)")
      ep <- at("expected", "p(0)")
      eg <- at("expected", "g(0)")
      tolerance <- c.get("tolerance")(using d)
    yield LeapfrogCase(
      name,
      v,
      q,
      p,
      g,
      epsilon,
      operations,
      repeat,
      ev,
      eq,
      ep,
      eg,
      tolerance
    )

  private given treeExpectation: Decoder[TreeExpectation] = Decoder.instance: c =>
    for
      valid <- c.get[Boolean]("valid_subtree")
      rho <- c.get("rho")(using ds)
      pBegin <- c.get("p_begin")(using ds)
      sBegin <- c.get("p_sharp_begin")(using ds)
      pEnd <- c.get("p_end")(using ds)
      sEnd <- c.get("p_sharp_end")(using ds)
      q <- c.get("final_q")(using ds)
      p <- c.get("final_p")(using ds)
      steps <- c.get[Int]("n_leapfrog")
      weight <- c.get("log_sum_weight")(using d)
      metropolis <- c.get("sum_metro_prob")(using d)
    yield TreeExpectation(valid, rho, pBegin, sBegin, pEnd, sEnd, q, p, steps, weight, metropolis)

  private given criterionCase: Decoder[CriterionCase] = Decoder.instance: c =>
    for
      start <- c.get("p_sharp_start")(using ds)
      end <- c.get("p_sharp_end")(using ds)
      rho <- c.get("rho")(using ds)
      expected <- c.get[Boolean]("expected")
    yield CriterionCase(start, end, rho, expected)

  /** The 11 leapfrog cases of `expl_leapfrog_test.cpp`. */
  def leapfrogCases: Either[String, List[LeapfrogCase]] =
    at[List[LeapfrogCase]](Hmc, List("leapfrog"))

  /** `build_tree_test`, with Stan's assertions and the port's own values. */
  def buildTreeCase: Either[String, BuildTreeCase] =
    for
      setup <- at[Json](Hmc, List("nuts_build_tree_unit_e", "setup"))
      stan <- at[TreeExpectation](Hmc, List("nuts_build_tree_unit_e", "expected"))
      port <- at[TreeExpectation](Hmc, List("nuts_build_tree_unit_e", "numpy_port"))
      cursor = setup.hcursor
      q <- cursor.get("q")(using ds).left.map(_.getMessage)
      p <- cursor.get("p")(using ds).left.map(_.getMessage)
      stepSize <- cursor.get("stepsize")(using d).left.map(_.getMessage)
      depth <- cursor.get[Int]("depth").left.map(_.getMessage)
      energy <- cursor.get("H0")(using d).left.map(_.getMessage)
      sign <- cursor.get("sign")(using d).left.map(_.getMessage)
    yield BuildTreeCase(q, p, stepSize, depth, energy, sign, stan, port)

  /** The 2 cases of the generalised U-turn criterion. */
  def criterionCases: Either[String, List[CriterionCase]] =
    at[List[CriterionCase]](Hmc, List("nuts_criterion"))

  /** The 9 window schedules of `windowed_adaptation.hpp`. */
  def windowCases: Either[String, List[WindowCase]] =
    at[Map[String, Json]](Hmc, List("adaptation", "windows", "cases")).flatMap { cases =>
      cases.toList
        .sortBy((warmup, _) => warmup.toInt)
        .traverse { (warmup, json) =>
          val cursor = json.hcursor
          for
            adapt <- cursor.get[Boolean]("adapt").left.map(_.getMessage)
            ends <- cursor.getOrElse[List[Int]]("ends")(Nil).left.map(_.getMessage)
            initBuffer <- cursor.getOrElse[Int]("init_buffer")(0).left.map(_.getMessage)
            termBuffer <- cursor.getOrElse[Int]("term_buffer")(0).left.map(_.getMessage)
            baseWindow <- cursor.getOrElse[Int]("base_window")(0).left.map(_.getMessage)
          yield WindowCase(warmup.toInt, adapt, initBuffer, termBuffer, baseWindow, ends)
        }
    }

  /** The dual-averaging trajectory the port computed, and Stan's own single assertion. */
  def dualAveragingCase: Either[String, DualAveragingCase] =
    at[Json](Hmc, List("adaptation", "dual_averaging_port_trajectory")).flatMap { json =>
      val cursor = json.hcursor
      for
        mu <- cursor.get("mu")(using d).left.map(_.getMessage)
        delta <- cursor.get("delta")(using d).left.map(_.getMessage)
        gamma <- cursor.get("gamma")(using d).left.map(_.getMessage)
        kappa <- cursor.get("kappa")(using d).left.map(_.getMessage)
        t0 <- cursor.get("t0")(using d).left.map(_.getMessage)
        stats <- cursor.get("accept_stats")(using ds).left.map(_.getMessage)
        steps <- cursor.get("stepsizes")(using ds).left.map(_.getMessage)
        last <- cursor.get("final_stepsize_exp_xbar")(using d).left.map(_.getMessage)
      yield DualAveragingCase(mu, delta, gamma, kappa, t0, stats, steps, last)
    }

  /** The one step size `stepsize_adaptation_test.cpp` asserts: `mu = 0`, `delta = 0.65`, one
    * acceptance statistic equal to `delta`, and the step size must stay at 1.
    */
  def dualAveragingStanCase: Either[String, (Double, Double, Double, Double)] =
    at[Json](Hmc, List("adaptation", "dual_averaging_stan_test")).flatMap { json =>
      val cursor = json.hcursor
      for
        mu <- cursor.get("mu")(using d).left.map(_.getMessage)
        delta <- cursor.get("delta")(using d).left.map(_.getMessage)
        stats <- cursor.get("accept_stats")(using ds).left.map(_.getMessage)
        expected <- cursor.get("expected_stepsize")(using d).left.map(_.getMessage)
      yield (mu, delta, stats(0), expected)
    }

  /** What the variance regulariser must give for ten identical draws in ten dimensions. */
  def varianceRegularization: Either[String, Double] =
    at[Double](
      Hmc,
      List("adaptation", "variance_regularization_stan_test", "expected_each_component")
    )(using
      d
    )

  private val Diagnostics = "stan/diagnostics/expected.json"

  /** The 14 values of `stan/diagnostics/expected.json`: 7 statistics for each of 2 columns. */
  def diagnosticCases: Either[String, List[DiagnosticCase]] =
    at[Map[String, Map[String, Json]]](Diagnostics, List("values")).flatMap { columns =>
      columns.toList
        .sortBy((column, _) => column)
        .flatTraverse { (column, statistics) =>
          statistics.toList.sortBy((name, _) => name).traverse { (name, json) =>
            val cursor = json.hcursor
            for
              expected <- cursor.get("expected")(using d).left.map(_.getMessage)
              tolerance <- cursor.get("tolerance")(using d).left.map(_.getMessage)
              source <- cursor.get[String]("source").left.map(_.getMessage)
              port <- cursor.get("numpy_port")(using d).left.map(_.getMessage)
            yield DiagnosticCase(
              column,
              name,
              expected,
              tolerance,
              source,
              port,
              cursor.get("arviz")(using d).toOption
            )
          }
        }
    }

  /** The prose list of edge cases the fixture states, so a suite can count them. */
  def diagnosticEdgeCases: Either[String, List[String]] =
    at[List[String]](Diagnostics, List("edge_cases"))

  /** The first autocovariances of `ar1.csv` that Stan's own test asserts, and its tolerance. */
  def autocovarianceCase: Either[String, (IArray[Double], Double, IArray[Double])] =
    for
      expected <- at[IArray[Double]](Diagnostics, List("autocovariance_ar1", "expected_first_6"))(
        using ds
      )
      tolerance <- at[Double](Diagnostics, List("autocovariance_ar1", "tolerance"))(using d)
      port <- at[IArray[Double]](
        Diagnostics,
        List("autocovariance_ar1", "numpy_biased_estimator")
      )(using ds)
    yield (expected, tolerance, port)

  /** One column of the four Bernoulli chains, as four chains of a thousand draws.
    *
    * Read by `Reference.csvColumns`, which skips the `#` comments and takes the names from the
    * first remaining line — a reader of its own, so that `stan-io`'s parser is checked against
    * something and not against itself.
    */
  def bernoulliChains(column: String): Either[String, IArray[IArray[Double]]] =
    (1 to 4).toList
      .traverse { c =>
        Reference
          .csvColumns(s"stan/diagnostics/bern$c.csv", List(column))
          .left
          .map(_.message)
          .flatMap(_.get(column).toRight(s"bern$c.csv has no column '$column'"))
      }
      .map(chains => IArray.unsafeFromArray(chains.toArray))

  /** The AR(1) series, one value a line and no header. */
  def ar1Series: Either[String, IArray[Double]] =
    Reference.csvValues("stan/diagnostics/ar1.csv").left.map(_.message)

  /** The raw lines of one Bernoulli chain's file, for the CSV round trip. */
  def bernoulliCsv(chain: Int): Either[String, List[String]] =
    Reference
      .text(s"stan/diagnostics/bern$chain.csv")
      .left
      .map(_.message)
      .map(_.linesIterator.toList)

  /** The four thousand draws by twenty observations of log likelihood, **by draw**. */
  def psisLogLikelihood: Either[String, IArray[IArray[Double]]] =
    at[IArray[IArray[Double]]](Multilevel, List("psis_loo", "log_likelihood", "values"))(using ms)

  /** What ArviZ reported for it. */
  def psisLoo: Either[String, PsisLooCase] =
    at[Json](Multilevel, List("psis_loo")).flatMap { json =>
      val cursor = json.hcursor
      for
        elpd <- cursor.get("elpd_loo")(using d).left.map(_.getMessage)
        se <- cursor.get("se")(using d).left.map(_.getMessage)
        pLoo <- cursor.get("p_loo")(using d).left.map(_.getMessage)
        pointwise <- cursor.get("elpd_loo_pointwise")(using ds).left.map(_.getMessage)
        k <- cursor.get("pareto_k")(using ds).left.map(_.getMessage)
        lpd <- cursor.get("lpd_pointwise")(using ds).left.map(_.getMessage)
      yield PsisLooCase(elpd, se, pLoo, pointwise, k, lpd)
    }

  /** The two power-scaling cases, and the two alphas and the threshold they were computed at. */
  def powerScalingCases: Either[String, (List[PowerScalingCase], Double, Double, Double)] =
    for
      alphas <- at[IArray[Double]](Multilevel, List("power_scaling", "alphas"))(using ds)
      threshold <- at[Double](Multilevel, List("power_scaling", "threshold"))(using d)
      cases <- at[List[Json]](Multilevel, List("power_scaling", "cases")).flatMap { entries =>
        entries.traverse { json =>
          val cursor = json.hcursor
          for
            label <- cursor.get[String]("label").left.map(_.getMessage)
            priorSd <- cursor.get("prior_sd")(using d).left.map(_.getMessage)
            draws <- cursor.get("mu_draws")(using ds).left.map(_.getMessage)
            prior <- cursor.get("log_prior")(using ds).left.map(_.getMessage)
            likelihood <- cursor.get("log_likelihood_sum")(using ds).left.map(_.getMessage)
            priorSensitivity <- cursor.get("prior_sensitivity")(using d).left.map(_.getMessage)
            likelihoodSensitivity <- cursor
              .get("likelihood_sensitivity")(using d)
              .left
              .map(_.getMessage)
          yield PowerScalingCase(
            label,
            priorSd,
            draws,
            prior,
            likelihood,
            priorSensitivity,
            likelihoodSensitivity
          )
        }
      }
    yield (cases, alphas(0), alphas(1), threshold)

  /** The reference posterior of the fictional correlated-effects model, and its data. */
  def correlatedEffects: Either[String, (Json, ReferenceLike)] =
    val name = "posteriordb-like/fictional-varying_intercept_slope_correlated"
    for
      data <- at[Json](s"$name/data.json", Nil)
      summary <- at[Json](s"$name/reference_summary.json", Nil)
    yield (data, ReferenceLike(summary))

  /** The statistics the plots need, with ArviZ's bandwidths and exact kernel sums. */
  def plotStatistics: Either[String, Json] = at[Json]("plot/plot_statistics.json", Nil)

  /** The `rethinking` facade's reference: densities at the package's documented parameterisations,
    * its intervals, its WAIC and its quadratic approximation.
    *
    * Computed with NumPy and SciPy from the **documentation** of the R package, never from its
    * source (docs/design.md): the parameterisations are published, the code is GPL.
    */
  def rethinking: Either[String, Json] = at[Json]("rethinking/rethinking.json", Nil)

  /** The whole of `multilevel.json`, for the cases that have no accessor of their own. */
  def multilevel: Either[String, Json] = at[Json](Multilevel, Nil)

  /** The official Vega-Lite schema every produced specification is validated against. */
  def vegaLiteSchema: Either[String, String] =
    Reference.text("plot/vega-lite-schema.json").left.map(_.message)

  /** The delay-count reference: fictional data, and a NumPyro posterior for the same model. */
  def delayCount: Either[String, (Json, ReferenceLike)] =
    val name = "posteriordb-like/fictional-delay_count_ar1_ordered_logit"
    for
      data <- at[Json](s"$name/data.json", Nil)
      summary <- at[Json](s"$name/reference_summary.json", Nil)
    yield (data, ReferenceLike(summary))

  /** A reference summary left as JSON, for the one posterior that is not posteriordb's. */
  final case class ReferenceLike(json: Json)

  /** One section of `worked_examples.json`, left as JSON: every section has its own shape. */
  def workedExample(section: String): Either[String, Json] =
    at[Json]("python/worked_examples.json", List(section))

  private def at[A](path: String, fields: List[String])(using Decoder[A]): Either[String, A] =
    Reference
      .json(path)
      .left
      .map(_.message)
      .flatMap: json =>
        fields
          .foldLeft(json.hcursor: io.circe.ACursor)((c, f) => c.downField(f))
          .as[A]
          .left
          .map(f => s"$path at ${fields.mkString(".")}: ${f.getMessage}")
