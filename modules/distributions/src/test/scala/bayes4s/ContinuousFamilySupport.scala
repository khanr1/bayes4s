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

/** The eighteen continuous families of docs/design.md, D-187, by Stan's name, written once.
  *
  * Three suites read `continuous_families.json` by these names — the densities against mpmath,
  * the laws against their moments and quantiles, and the conventions at the edges — and a mapping
  * typed three times is a mapping that can send `pareto`'s scale to its shape in one of them.
  */
object ContinuousFamilySupport:

  private type Poly = [A] => (Real[A], IArray[A]) => A

  private def fn(f: Poly): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], x)

  /** Each density on `Real[A]`, its arguments in Stan's order, the variate first. */
  val densities: Map[String, DiffFn] = Map(
    "uniform" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.uniform(x(0), x(1), x(2))(using r)
    ),
    "double_exponential" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.doubleExponential(x(0), x(1), x(2))(using r)
    ),
    "skew_double_exponential" -> fn([A] =>
      (r: Real[A], x: IArray[A]) =>
        LogDensity.skewDoubleExponential(x(0), x(1), x(2), x(3))(using r)
    ),
    "gumbel" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.gumbel(x(0), x(1), x(2))(using r)
    ),
    "exp_mod_normal" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.expModNormal(x(0), x(1), x(2), x(3))(using r)
    ),
    "skew_normal" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.skewNormal(x(0), x(1), x(2), x(3))(using r)
    ),
    "inv_gamma" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.invGamma(x(0), x(1), x(2))(using r)
    ),
    "chi_square" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.chiSquare(x(0), x(1))(using r)
    ),
    "inv_chi_square" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.invChiSquare(x(0), x(1))(using r)
    ),
    "scaled_inv_chi_square" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.scaledInvChiSquare(x(0), x(1), x(2))(using r)
    ),
    "weibull" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.weibull(x(0), x(1), x(2))(using r)
    ),
    "frechet" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.frechet(x(0), x(1), x(2))(using r)
    ),
    "rayleigh" -> fn([A] => (r: Real[A], x: IArray[A]) => LogDensity.rayleigh(x(0), x(1))(using r)),
    "loglogistic" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.logLogistic(x(0), x(1), x(2))(using r)
    ),
    "pareto" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.pareto(x(0), x(1), x(2))(using r)
    ),
    "pareto_type_2" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.paretoType2(x(0), x(1), x(2), x(3))(using r)
    ),
    "beta_proportion" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.betaProportion(x(0), x(1), x(2))(using r)
    ),
    "von_mises" -> fn([A] =>
      (r: Real[A], x: IArray[A]) => LogDensity.vonMises(x(0), x(1), x(2))(using r)
    )
  )

  /** The smart constructor of each family that is a [[ContinuousLaw]], at a parameter vector in
    * Stan's order. The von Mises law is on a circle and is not one: [[vonMises]].
    */
  val laws: Map[String, IArray[Double] => Either[BayesError.InvalidArgument, ContinuousLaw]] = Map(
    "uniform" -> (p => Uniform.of(p(0), p(1))),
    "double_exponential" -> (p => DoubleExponential.of(p(0), p(1))),
    "skew_double_exponential" -> (p => SkewDoubleExponential.of(p(0), p(1), p(2))),
    "gumbel" -> (p => Gumbel.of(p(0), p(1))),
    "exp_mod_normal" -> (p => ExpModNormal.of(p(0), p(1), p(2))),
    "skew_normal" -> (p => SkewNormal.of(p(0), p(1), p(2))),
    "inv_gamma" -> (p => InvGamma.of(p(0), p(1))),
    "chi_square" -> (p => ChiSquare.of(p(0))),
    "inv_chi_square" -> (p => InvChiSquare.of(p(0))),
    "scaled_inv_chi_square" -> (p => ScaledInvChiSquare.of(p(0), p(1))),
    "weibull" -> (p => Weibull.of(p(0), p(1))),
    "frechet" -> (p => Frechet.of(p(0), p(1))),
    "rayleigh" -> (p => Rayleigh.of(p(0))),
    "loglogistic" -> (p => LogLogistic.of(p(0), p(1))),
    "pareto" -> (p => ParetoType1.of(p(0), p(1))),
    "pareto_type_2" -> (p => ParetoType2.of(p(0), p(1), p(2))),
    "beta_proportion" -> (p => BetaProportion.of(p(0), p(1)))
  )

  def vonMises(p: IArray[Double]): Either[BayesError.InvalidArgument, VonMises] =
    VonMises.of(p(0), p(1))

  /** The log density of a family's law at `y`, the law built from the parameters: the second
    * layer, which must say what the first says.
    */
  def logPdf(name: String, y: Double, params: IArray[Double]): Either[String, Double] =
    if name == "von_mises" then vonMises(params).left.map(_.message).map(_.logPdf(y))
    else
      laws.get(name) match
        case None => Left(s"no law mapping for $name")
        case Some(build) => build(params).left.map(_.message).map(_.logPdf(y))
