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

/** The ten discrete families of docs/design.md, D-188, by Stan's name, written once.
  *
  * Three suites read `discrete_families.json` by these names — the masses against mpmath, the
  * laws against their moments and cells, and the conventions at the edges — and a mapping typed
  * three times is a mapping that can send a count to a shape in one of them.
  */
object DiscreteFamilySupport:

  private type Poly = [A] => (Real[A], IArray[A]) => A

  private def fn(f: Poly): DiffFn = new DiffFn:
    def apply[A: Real](x: IArray[A]): A = f[A](Real[A], x)

  /** Each mass on `Real[A]`: the integer arguments are captured, the variate first, and the real
    * ones are the inputs, in Stan's order, a vector parameter element by element. The two masses
    * that have no real argument are constants of the scalar.
    */
  val masses: Map[String, IArray[Int] => DiffFn] = Map(
    "bernoulli" -> (i =>
      fn([A] => (r: Real[A], x: IArray[A]) => LogMass.bernoulli(i(0), x(0))(using r))
    ),
    "neg_binomial_2_log" -> (i =>
      fn([A] =>
        (r: Real[A], x: IArray[A]) => LogMass.negativeBinomial2Log(i(0), x(0), x(1))(using r)
      )
    ),
    "categorical" -> (i =>
      fn([A] => (r: Real[A], x: IArray[A]) => LogMass.categorical(i(0), x)(using r))
    ),
    "categorical_logit" -> (i =>
      fn([A] => (r: Real[A], x: IArray[A]) => LogMass.categoricalLogit(i(0), x)(using r))
    ),
    "discrete_range" -> (i =>
      fn([A] => (r: Real[A], _: IArray[A]) => r.const(LogMass.discreteRange(i(0), i(1), i(2))))
    ),
    "hypergeometric" -> (i =>
      fn([A] =>
        (r: Real[A], _: IArray[A]) => r.const(LogMass.hypergeometric(i(0), i(1), i(2), i(3)))
      )
    ),
    "ordered_probit" -> (i =>
      fn([A] =>
        (r: Real[A], x: IArray[A]) =>
          LogDensity.orderedProbit(i(0), x(0), r.vectorOf(x.length - 1)(j => x(j + 1)))(using r)
      )
    ),
    "poisson_binomial" -> (i =>
      fn([A] => (r: Real[A], x: IArray[A]) => LogMass.poissonBinomial(i(0), x)(using r))
    ),
    "beta_neg_binomial" -> (i =>
      fn([A] =>
        (r: Real[A], x: IArray[A]) => LogMass.betaNegativeBinomial(i(0), x(0), x(1), x(2))(using r)
      )
    ),
    "yule_simon" -> (i =>
      fn([A] => (r: Real[A], x: IArray[A]) => LogMass.yuleSimon(i(0), x(0))(using r))
    )
  )

  /** The masses whose every argument is an integer: nothing in them is differentiated. */
  val withoutRealArguments: Set[String] = Set("discrete_range", "hypergeometric")

  /** What a law of D-188 says, whatever its type: its mass, its generator and, where it is a
    * [[DiscreteLaw]], its mean and variance. Three of the ten are laws on categories, which have
    * no mean in that sense (docs/design.md, D-23), and say nothing there.
    */
  final case class View(
      logMass: Int => Double,
      sample: Rand[Int],
      moments: Option[(Double, Double)]
  )

  private def counted(law: DiscreteLaw): View =
    View(law.logMass, law.sample[Rand], Some((law.mean, law.variance)))

  /** The smart constructor of each family, at its integer parameters and its real ones, each in
    * Stan's order.
    */
  val laws: Map[String, (IArray[Int], IArray[Double]) => Either[BayesError, View]] = Map(
    "bernoulli" -> ((_, p) => Bernoulli.of(p(0)).map(counted)),
    "neg_binomial_2_log" -> ((_, p) => NegBinomial2Log.of(p(0), p(1)).map(counted)),
    "categorical" -> ((_, p) =>
      Categorical.of(p).map(law => View(law.logMass, law.sample[Rand], None))
    ),
    "categorical_logit" -> ((_, p) =>
      CategoricalLogit.of(p).map(law => View(law.logMass, law.sample[Rand], None))
    ),
    "discrete_range" -> ((i, _) => DiscreteRange.of(i(0), i(1)).map(counted)),
    "hypergeometric" -> ((i, _) => Hypergeometric.of(i(0), i(1), i(2)).map(counted)),
    "ordered_probit" -> ((_, p) =>
      OrderedProbit.of(p(0), p.drop(1)).map(law => View(law.logMass, law.sample[Rand], None))
    ),
    "poisson_binomial" -> ((_, p) => PoissonBinomial.of(p).map(counted)),
    "beta_neg_binomial" -> ((_, p) => BetaNegBinomial.of(p(0), p(1), p(2)).map(counted)),
    "yule_simon" -> ((_, p) => YuleSimon.of(p(0)).map(counted))
  )

  /** The families whose law is a [[DiscreteLaw]], with a mean and a variance. */
  val withMoments: Set[String] = Set(
    "bernoulli",
    "neg_binomial_2_log",
    "discrete_range",
    "hypergeometric",
    "poisson_binomial",
    "beta_neg_binomial",
    "yule_simon"
  )

  /** A family's law at the parameters of a point of its mass: `ints` holds the variate first. */
  def view(name: String, ints: IArray[Int], params: IArray[Double]): Either[String, View] =
    laws.get(name) match
      case None => Left(s"no law mapping for $name")
      case Some(build) => build(ints.drop(1), params).left.map(_.message)
