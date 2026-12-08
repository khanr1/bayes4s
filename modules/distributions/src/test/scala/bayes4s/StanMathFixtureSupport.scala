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

import bayes4s.testkit.StanMathFixture

/** The mapping between the Stan Math fixture and this library, written once.
  *
  * Three things here would silently weaken the suites if they were left implicit.
  *
  * First, the fixture names the same parameter differently from one function to the next —
  * `Location` and `Scale` in the cumulative tests against `mu` and `sigma` in the density test —
  * so a rejection suite that compared raw names would pass without asserting anything.
  *
  * Second, and worse, the same name can mean **different things** in two functions of the same
  * law: `bernoulli` calls its parameter `theta` in both `lpdf` and `lpdf_logit`, where it is a
  * probability in the first and a log odds in the second. The mapping is therefore keyed by law,
  * function and name together; keyed by law and name alone it would quietly send a log odds to a
  * constructor expecting a probability.
  *
  * Third, only part of the fixture is in scope, and which part has to be a value the coverage
  * suite can count rather than a comment.
  */
object StanMathFixtureSupport:

  /** The laws of the fixture that this library implements. */
  val lawsInScope: Set[String] = Set(
    "normal",
    "std_normal",
    "lognormal",
    "gamma",
    "beta",
    "logistic",
    "poisson",
    "neg_binomial_2",
    "neg_binomial",
    "binomial",
    "bernoulli",
    "student_t",
    "cauchy",
    "exponential",
    "beta_binomial",
    // the eighteen continuous families of docs/design.md, D-187
    "uniform",
    "double_exponential",
    "skew_double_exponential",
    "gumbel",
    "exp_mod_normal",
    "skew_normal",
    "inv_gamma",
    "chi_square",
    "inv_chi_square",
    "scaled_inv_chi_square",
    "weibull",
    "frechet",
    "rayleigh",
    "loglogistic",
    "pareto",
    "pareto_type_2",
    "beta_proportion",
    "von_mises",
    // the discrete families of docs/design.md, D-188, that Stan Math tests by this fixture
    "discrete_range",
    "hypergeometric",
    "beta_neg_binomial",
    "yule_simon"
  )

  /** The function families this phase implements: the densities and the alternative
    * parameterisations we have laws for, not the cumulatives.
    */
  def densityFamily(law: String, function: String): Boolean = function match
    case "lpdf" => true
    case "lpdf_log_param" => law == "poisson" || law == "neg_binomial_2"
    case "lpdf_logit" => law == "bernoulli" || law == "binomial"
    case _ => false

  /** The fixture parameters this library has no constructor for: none, since D-188 gave
    * `neg_binomial_2_log` its law. Until then its `eta` was listed here, and its cases counted as
    * deferred rather than mapped onto `mu`, which they are not.
    */
  val notYetImplemented: Set[(String, String, String)] = Set.empty

  /** Our constructor's name for a fixture parameter, or `None` when we have no such parameter. */
  def parameterName(law: String, function: String, fixtureName: String): Option[String] =
    if notYetImplemented((law, function, fixtureName)) then None
    else
      (law, function, fixtureName) match
        case ("bernoulli", "lpdf_logit", "theta") => Some("eta")
        case ("binomial", "lpdf_logit", "alpha") => Some("eta")
        case ("logistic", _, "Location") => Some("mu")
        case ("logistic", _, "Scale") => Some("sigma")
        case ("poisson", _, "lambda") => Some("rate")
        case ("poisson", "lpdf_log_param", "alpha") => Some("logRate")
        case ("neg_binomial", _, "Successes") => Some("alpha")
        case ("neg_binomial", _, "logit") => Some("beta")
        // Stan Math's tests name these as its C++ does; the constructors name them as Stan's
        // function reference does.
        case ("skew_double_exponential", _, "skewness") => Some("tau")
        case ("skew_normal", _, "mu") => Some("xi")
        case ("skew_normal", _, "sigma") => Some("omega")
        case ("inv_chi_square", _, "Degrees") => Some("nu")
        case ("scaled_inv_chi_square", _, "s") => Some("sigma")
        case ("loglogistic", _, "Scale") => Some("alpha")
        case ("loglogistic", _, "Shape") => Some("beta")
        case ("pareto", _, "y_min") => Some("yMin")
        // Stan's `N`, `a` and `b`: the items drawn, and those of each kind.
        case ("hypergeometric", _, "N") => Some("draws")
        case ("hypergeometric", _, "a") => Some("successes")
        case ("hypergeometric", _, "b") => Some("failures")
        case (_, _, "Trials" | "N") => Some("trials")
        case (_, _, "Probability" | "theta") => Some("probability")
        case (_, _, other) => Some(other)

  /** The two values Stan Math prints to eight decimals where it prints sixteen digits elsewhere:
    * `frechet_lpdf(2 | 1, 1)`, asserted as -1.88629436, and `frechet_lpdf(0.8 | 2.9, 1.8)`, as
    * -6.86383351. They are held to half a unit of the last decimal printed, 5e-9, which is all
    * they say; `continuous_families.json` holds the same density to roundoff.
    */
  val printedToEightDecimals: Set[(String, String, List[Double])] = Set(
    ("frechet", "lpdf", List(2.0, 1.0, 1.0)),
    ("frechet", "lpdf", List(0.8, 2.9, 1.8))
  )

  /** Half a unit of the eighth decimal. */
  val HalfEighthDecimal: Double = 5e-9

  /** `von_mises_lpdf(pi/3 | pi/6, 1e-8)`: Stan Math's test asserts -1.837877066409345, which is
    * `-log(2 pi)`, the density at no concentration at all. At 1e-8 the density is
    * `1e-8 cos(pi/6)` above it: -1.8378770577490915 by mpmath at 50 digits, and SciPy agrees.
    * Stan's own function returns that too; its test passes because it compares to 1e-8, and the
    * two are 8.7e-9 apart (docs/design.md, D-187).
    */
  val vonMisesAtNoConcentration: ((String, String, List[Double]), (Double, Double)) =
    ("von_mises", "lpdf", List(1.0471975511965979, 0.5235987755982989, 1e-8)) ->
      (-1.8378770577490915, 1e-14)

  /** The parameters each smart constructor takes, used to prove no fixture name went untranslated. */
  val parametersOf: Map[String, Set[String]] = Map(
    "normal" -> Set("mu", "sigma"),
    "std_normal" -> Set.empty,
    "lognormal" -> Set("mu", "sigma"),
    "gamma" -> Set("alpha", "beta"),
    "beta" -> Set("alpha", "beta"),
    "logistic" -> Set("mu", "sigma"),
    "poisson" -> Set("rate", "logRate"),
    "neg_binomial_2" -> Set("mu", "phi", "eta"),
    "neg_binomial" -> Set("alpha", "beta"),
    "binomial" -> Set("trials", "probability", "eta"),
    "bernoulli" -> Set("probability", "eta"),
    "student_t" -> Set("nu", "mu", "sigma"),
    "cauchy" -> Set("mu", "sigma"),
    "exponential" -> Set("beta"),
    "beta_binomial" -> Set("trials", "alpha", "beta"),
    "uniform" -> Set("alpha", "beta"),
    "double_exponential" -> Set("mu", "sigma"),
    "skew_double_exponential" -> Set("mu", "sigma", "tau"),
    "gumbel" -> Set("mu", "beta"),
    "exp_mod_normal" -> Set("mu", "sigma", "lambda"),
    "skew_normal" -> Set("xi", "omega", "alpha"),
    "inv_gamma" -> Set("alpha", "beta"),
    "chi_square" -> Set("nu"),
    "inv_chi_square" -> Set("nu"),
    "scaled_inv_chi_square" -> Set("nu", "sigma"),
    "weibull" -> Set("alpha", "sigma"),
    "frechet" -> Set("alpha", "sigma"),
    "rayleigh" -> Set("sigma"),
    "loglogistic" -> Set("alpha", "beta"),
    "pareto" -> Set("yMin", "alpha"),
    "pareto_type_2" -> Set("mu", "lambda", "alpha"),
    "beta_proportion" -> Set("mu", "kappa"),
    "von_mises" -> Set("mu", "kappa"),
    "discrete_range" -> Set("lower", "upper"),
    "hypergeometric" -> Set("draws", "successes", "failures"),
    "beta_neg_binomial" -> Set("r", "alpha", "beta"),
    "yule_simon" -> Set("alpha")
  )

  /** Stan's name of a family of D-187 as `ContinuousFamilySupport` keys it: the same string. */
  private def family(law: String): Boolean = ContinuousFamilySupport.densities.contains(law)

  /** The density of a covered law at a fixture parameter vector, position 0 being the variate.
    *
    * `bernoulli_lpmf` went through `Binomial(1, theta)` until D-188 gave it its own law.
    */
  def density(law: String, function: String, p: IArray[Double]): Either[String, Double] =
    def of[L](built: Either[BayesError.InvalidArgument, L])(
        f: L => Double
    ): Either[String, Double] =
      built.left.map(_.message).map(f)
    (law, function) match
      case ("normal", "lpdf") => of(Normal.of(p(1), p(2)))(_.logPdf(p(0)))
      case ("std_normal", "lpdf") => Right(Normal.stdNormal.logPdf(p(0)))
      case ("lognormal", "lpdf") => of(LogNormal.of(p(1), p(2)))(_.logPdf(p(0)))
      case ("gamma", "lpdf") => of(Gamma.of(p(1), p(2)))(_.logPdf(p(0)))
      case ("beta", "lpdf") => of(Beta.of(p(1), p(2)))(_.logPdf(p(0)))
      case ("logistic", "lpdf") => of(Logistic.of(p(1), p(2)))(_.logPdf(p(0)))
      case ("poisson", "lpdf") => of(Poisson.of(p(1)))(_.logMass(p(0).toInt))
      case ("poisson", "lpdf_log_param") => of(PoissonLog.of(p(1)))(_.logMass(p(0).toInt))
      case ("neg_binomial_2", "lpdf") => of(NegBinomial2.of(p(1), p(2)))(_.logMass(p(0).toInt))
      case ("neg_binomial_2", "lpdf_log_param") =>
        of(NegBinomial2Log.of(p(1), p(2)))(_.logMass(p(0).toInt))
      case ("neg_binomial", "lpdf") => of(NegBinomial.of(p(1), p(2)))(_.logMass(p(0).toInt))
      case ("binomial", "lpdf") => of(Binomial.of(p(1).toInt, p(2)))(_.logMass(p(0).toInt))
      case ("binomial", "lpdf_logit") =>
        of(BinomialLogit.of(p(1).toInt, p(2)))(_.logMass(p(0).toInt))
      case ("bernoulli", "lpdf") => of(Bernoulli.of(p(1)))(_.logMass(p(0).toInt))
      case ("bernoulli", "lpdf_logit") => of(BernoulliLogit.of(p(1)))(_.logMass(p(0).toInt))
      case ("student_t", "lpdf") => of(StudentT.of(p(1), p(2), p(3)))(_.logPdf(p(0)))
      case ("cauchy", "lpdf") => of(Cauchy.of(p(1), p(2)))(_.logPdf(p(0)))
      case ("exponential", "lpdf") => of(Exponential.of(p(1)))(_.logPdf(p(0)))
      case ("beta_binomial", "lpdf") =>
        of(BetaBinomial.of(p(1).toInt, p(2), p(3)))(_.logMass(p(0).toInt))
      case ("discrete_range", "lpdf") =>
        of(DiscreteRange.of(p(1).toInt, p(2).toInt))(_.logMass(p(0).toInt))
      case ("hypergeometric", "lpdf") =>
        of(Hypergeometric.of(p(1).toInt, p(2).toInt, p(3).toInt))(_.logMass(p(0).toInt))
      case ("beta_neg_binomial", "lpdf") =>
        of(BetaNegBinomial.of(p(1), p(2), p(3)))(_.logMass(p(0).toInt))
      case ("yule_simon", "lpdf") => of(YuleSimon.of(p(1)))(_.logMass(p(0).toInt))
      case (name, "lpdf") if family(name) =>
        ContinuousFamilySupport.logPdf(name, p(0), IArray.from(p.toList.drop(1)))
      case _ => Left(s"no density mapping for $law.$function")

  /** The smart constructor of a covered law, at a fixture parameter vector. */
  def construct(
      law: String,
      function: String,
      p: IArray[Double]
  ): Either[String, Either[BayesError.InvalidArgument, Any]] =
    (law, function) match
      case ("normal", _) => Right(Normal.of(p(1), p(2)))
      case ("lognormal", _) => Right(LogNormal.of(p(1), p(2)))
      case ("gamma", _) => Right(Gamma.of(p(1), p(2)))
      case ("beta", _) => Right(Beta.of(p(1), p(2)))
      case ("logistic", _) => Right(Logistic.of(p(1), p(2)))
      case ("poisson", "lpdf_log_param") => Right(PoissonLog.of(p(1)))
      case ("poisson", _) => Right(Poisson.of(p(1)))
      case ("neg_binomial_2", "lpdf_log_param") => Right(NegBinomial2Log.of(p(1), p(2)))
      case ("neg_binomial_2", _) => Right(NegBinomial2.of(p(1), p(2)))
      case ("neg_binomial", _) => Right(NegBinomial.of(p(1), p(2)))
      case ("binomial", "lpdf_logit") => Right(BinomialLogit.of(p(1).toInt, p(2)))
      case ("binomial", _) => Right(Binomial.of(p(1).toInt, p(2)))
      case ("bernoulli", "lpdf_logit") => Right(BernoulliLogit.of(p(1)))
      case ("bernoulli", _) => Right(Bernoulli.of(p(1)))
      case ("student_t", _) => Right(StudentT.of(p(1), p(2), p(3)))
      case ("cauchy", _) => Right(Cauchy.of(p(1), p(2)))
      case ("exponential", _) => Right(Exponential.of(p(1)))
      case ("beta_binomial", _) => Right(BetaBinomial.of(p(1).toInt, p(2), p(3)))
      case ("discrete_range", _) => Right(DiscreteRange.of(p(1).toInt, p(2).toInt))
      case ("hypergeometric", _) =>
        Right(Hypergeometric.of(p(1).toInt, p(2).toInt, p(3).toInt))
      case ("beta_neg_binomial", _) => Right(BetaNegBinomial.of(p(1), p(2), p(3)))
      case ("yule_simon", _) => Right(YuleSimon.of(p(1)))
      case ("von_mises", _) =>
        Right(ContinuousFamilySupport.vonMises(IArray.from(p.toList.drop(1))))
      case (name, _) if ContinuousFamilySupport.laws.contains(name) =>
        Right(ContinuousFamilySupport.laws(name)(IArray.from(p.toList.drop(1))))
      case other => Left(s"no constructor mapping for $other")

  /** A valid parameter vector for a law and function, taken from the fixture itself. */
  def base(fixture: StanMathFixture, law: String, function: String): Option[IArray[Double]] =
    fixture
      .valid(law, function)
      .headOption
      .map(_.params)
      .orElse(fixture.valid(law, "lpdf").headOption.map(_.params))

  def substituted(p: IArray[Double], index: Int, value: Double): IArray[Double] =
    IArray.from(p.toList.updated(index, value))

  /** One fixture case read by the `Real[A]` layer: the continuous arguments as the inputs of a
    * [[DiffFn]], the integer ones captured.
    *
    * The same value can then be obtained from three interpreters — `Double` for the comparison
    * against Stan Math, the tape and the dual numbers for the gradient — without writing the
    * density three times. The integers are captured rather than passed as inputs because a count
    * is not something to differentiate with respect to.
    */
  final case class RealCase(inputs: IArray[Double], fn: DiffFn)

  /** The density of a covered law, written against `Real[A]`.
    *
    * The two masses of integers alone, `discrete_range` and `hypergeometric`, have no input: they
    * are constants of the scalar, and their gradient is empty.
    */
  def realCase(law: String, function: String, p: IArray[Double]): Either[String, RealCase] =
    def scalar(n: Int)(body: [A] => IArray[A] => Real[A] ?=> A): Either[String, RealCase] =
      Right(
        RealCase(
          IArray.from(p.toList.slice(p.length - n, p.length)),
          new DiffFn:
            def apply[A: Real](x: IArray[A]): A = body[A](x)
        )
      )
    val k = if p.isEmpty then 0 else p(0).toInt
    (law, function) match
      case ("normal", "lpdf") =>
        scalar(3)([A] => (x: IArray[A]) => LogDensity.normal(x(0), x(1), x(2)))
      case ("std_normal", "lpdf") =>
        scalar(1)([A] =>
          (x: IArray[A]) => LogDensity.normal(x(0), Real[A].const(0.0), Real[A].const(1.0))
        )
      case ("lognormal", "lpdf") =>
        scalar(3)([A] => (x: IArray[A]) => LogDensity.logNormal(x(0), x(1), x(2)))
      case ("gamma", "lpdf") =>
        scalar(3)([A] => (x: IArray[A]) => LogDensity.gamma(x(0), x(1), x(2)))
      case ("beta", "lpdf") =>
        scalar(3)([A] => (x: IArray[A]) => LogDensity.beta(x(0), x(1), x(2)))
      case ("logistic", "lpdf") =>
        scalar(3)([A] => (x: IArray[A]) => LogDensity.logistic(x(0), x(1), x(2)))
      case ("student_t", "lpdf") =>
        scalar(4)([A] => (x: IArray[A]) => LogDensity.studentT(x(0), x(1), x(2), x(3)))
      case ("cauchy", "lpdf") =>
        scalar(3)([A] => (x: IArray[A]) => LogDensity.cauchy(x(0), x(1), x(2)))
      case ("exponential", "lpdf") =>
        scalar(2)([A] => (x: IArray[A]) => LogDensity.exponential(x(0), x(1)))
      case ("poisson", "lpdf") =>
        scalar(1)([A] => (x: IArray[A]) => LogMass.poisson(k, x(0)))
      case ("poisson", "lpdf_log_param") =>
        scalar(1)([A] => (x: IArray[A]) => LogMass.poissonLog(k, x(0)))
      case ("neg_binomial_2", "lpdf") =>
        scalar(2)([A] => (x: IArray[A]) => LogMass.negativeBinomial2(k, x(0), x(1)))
      case ("neg_binomial_2", "lpdf_log_param") =>
        scalar(2)([A] => (x: IArray[A]) => LogMass.negativeBinomial2Log(k, x(0), x(1)))
      case ("neg_binomial", "lpdf") =>
        scalar(2)([A] => (x: IArray[A]) => LogMass.negativeBinomial(k, x(0), x(1)))
      case ("binomial", "lpdf") =>
        val n = p(1).toInt
        scalar(1)([A] => (x: IArray[A]) => LogMass.binomial(k, n, x(0)))
      case ("binomial", "lpdf_logit") =>
        val n = p(1).toInt
        scalar(1)([A] => (x: IArray[A]) => LogMass.binomialLogit(k, n, x(0)))
      case ("bernoulli", "lpdf") =>
        scalar(1)([A] => (x: IArray[A]) => LogMass.bernoulli(k, x(0)))
      case ("bernoulli", "lpdf_logit") =>
        scalar(1)([A] => (x: IArray[A]) => LogMass.bernoulliLogit(k, x(0)))
      case ("beta_binomial", "lpdf") =>
        val n = p(1).toInt
        scalar(2)([A] => (x: IArray[A]) => LogMass.betaBinomial(k, n, x(0), x(1)))
      case ("discrete_range", "lpdf") =>
        val (lower, upper) = (p(1).toInt, p(2).toInt)
        scalar(0)([A] => (_: IArray[A]) => Real[A].const(LogMass.discreteRange(k, lower, upper)))
      case ("hypergeometric", "lpdf") =>
        val (draws, successes, failures) = (p(1).toInt, p(2).toInt, p(3).toInt)
        scalar(0)([A] =>
          (_: IArray[A]) => Real[A].const(LogMass.hypergeometric(k, draws, successes, failures))
        )
      case ("beta_neg_binomial", "lpdf") =>
        scalar(3)([A] => (x: IArray[A]) => LogMass.betaNegativeBinomial(k, x(0), x(1), x(2)))
      case ("yule_simon", "lpdf") =>
        scalar(1)([A] => (x: IArray[A]) => LogMass.yuleSimon(k, x(0)))
      // Every argument of a continuous family is continuous, the variate included.
      case (name, "lpdf") if family(name) =>
        Right(RealCase(p, ContinuousFamilySupport.densities(name)))
      case other => Left(s"no Real[A] mapping for $other")
