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

import scala.annotation.tailrec

/** How much a parameter's posterior moves when the prior or the likelihood is given slightly more
  * or less weight, and what that combination means.
  */
final case class Sensitivity(
    name: String,
    prior: Double,
    likelihood: Double,
    diagnosis: String
)

/** Prior and likelihood sensitivity by power scaling (Kallioinen, Paananen, Bürkner and Vehtari
  * 2024).
  *
  * Raise the prior — or the likelihood — to a power slightly above and slightly below one,
  * reweight the posterior samples by importance sampling instead of fitting anything again, and
  * measure how far the posterior moved. The distance is the cumulative Jensen-Shannon one, divided
  * by the change in the exponent, so the answer is a derivative and is comparable between
  * parameters.
  *
  * The reading, which is the point of having both numbers:
  *
  *   - **both** above the threshold: the prior and the data disagree, and the posterior is a
  *     compromise neither of them would recognise;
  *   - **only the likelihood**: the data is doing the work, which is what you want;
  *   - **only the prior**: the prior is doing the work — a scale parameter with four groups,
  *     usually — and the posterior is a restatement of what you already believed.
  *
  * ArviZ's `psense` is the reference and its arithmetic is the specification, down to the
  * asymmetry that the "both tails" setting smooths only the right one.
  * **Example.**
  * Whether your conclusion is the data's or the prior's, without refitting anything:
  *
  * ```scala
  * //{
  * import bayes4s.syntax.{*, given}
  * final case class Mean[A](mu: A, sigma: A)
  * val observed = IArray(4.1, 5.2, 3.8, 4.9, 5.5, 4.4)
  * val model: Model[Mean] & PointwiseLikelihood[Mean] =
  *   new Model[Mean] with PointwiseLikelihood[Mean]:
  *     def params: ParamSpec[Mean] =
  *       (ParamSpec.real("mu"), ParamSpec.positive("sigma"))
  *         .mapN[Mean]([A] => (mu: A, sigma: A) => Mean(mu, sigma))
  *     def logPrior[A: Real](p: Mean[A]): A =
  *       LogDensity.normal(p.mu, 0.0.lift[A], 10.0.lift[A]) +
  *         LogDensity.halfNormal(p.sigma, 5.0.lift[A])
  *     def logLikelihood[A: Real](p: Mean[A]): A =
  *       Real[A].normalSum(observed, Real[A].filled(observed.length)(p.mu), p.sigma)
  *     def pointwise(p: Mean[Double]): IArray[Double] =
  *       IArray.tabulate(observed.length)(i => LogDensity.normal(observed(i), p.mu, p.sigma))
  * val fit = Mcmc.runNuts(model, RunSettings()).runA(Seed(1L)).value
  * //}
  * val sensitivities: Either[BayesError, List[Sensitivity]] =
  *   fit.map(chains => PowerScaling.analyse(model, chains))
  *
  * // Four readings, and `diagnosis` says which one you are in: neither sensitive, the data doing the
  * // work, the prior doing the work, or — both above the threshold — prior-data conflict.
  * val conflicted: Either[BayesError, List[String]] =
  *   sensitivities.map(_.filter(_.diagnosis == "prior-data conflict").map(_.name))
  * ```
  */
object PowerScaling:

  /** The derivative of the cumulative Jensen-Shannon distance at an exponent of one.
    *
    * `component` is the log prior or the log likelihood, summed over its terms, at each posterior
    * draw; `draws` is the parameter being watched. The relative effective sample size sets how much
    * of the weights' tail is smoothed, and defaults to the tail diagnostic of the component
    * itself, which is what ArviZ uses.
    */
  def sensitivity(
      draws: IArray[Double],
      component: IArray[Double],
      lowerAlpha: Double = 0.99,
      upperAlpha: Double = 1.01,
      relativeEss: Option[Double] = None
  ): Double =
    val n = draws.length
    if n < 4 || component.length != n then Double.NaN
    else
      val (lower, upper) = reweighted(component, lowerAlpha, upperAlpha, relativeEss)
      sensitivityOf(
        Sorted.of(draws),
        Sorted.of(IArray.tabulate(n)(i => -draws(i))),
        lower,
        upper,
        lowerAlpha,
        upperAlpha
      )

  /** The two reweightings of the posterior by a power of one component, at `lowerAlpha` and at
    * `upperAlpha`, normalised. They depend on the component and not on the parameter, so
    * [[analyse]] computes them once per component rather than once per parameter (D-174).
    */
  private def reweighted(
      component: IArray[Double],
      lowerAlpha: Double,
      upperAlpha: Double,
      relativeEss: Option[Double]
  ): (IArray[Double], IArray[Double]) =
    val n = component.length
    val reff = relativeEss.getOrElse {
      val tail = Convergence.essTail(IArray(component))
      if tail.isNaN || !(tail > 0.0) then 1.0 else tail / n
    }
    val tailDraws = Pareto.tailLength(n, reff, bothTails = true)
    def weights(alpha: Double): IArray[Double] =
      val logWeights = IArray.tabulate(n)(i => (alpha - 1.0) * component(i))
      val (smoothed, _) = Pareto.smoothRightTail(logWeights, tailDraws)
      val raw = IArray.tabulate(n)(i => math.exp(smoothed(i)))
      @tailrec def total(i: Int, sum: Double): Double =
        if i < n then total(i + 1, sum + raw(i)) else sum
      val sum = total(0, 0.0)
      IArray.tabulate(n)(i => raw(i) / sum)
    (weights(lowerAlpha), weights(upperAlpha))

  /** The sensitivity of one parameter, from its sample and its reflection already sorted. */
  private def sensitivityOf(
      draws: Sorted,
      negated: Sorted,
      lower: IArray[Double],
      upper: IArray[Double],
      lowerAlpha: Double,
      upperAlpha: Double
  ): Double =
    // The larger of the distance and the distance of the reflected sample: the cumulative
    // Jensen-Shannon distance is not symmetric in the direction the sample is sorted, and taking
    // the larger is what makes the answer one.
    val lowerDistance = math.max(draws.distance(lower), negated.distance(lower))
    val upperDistance = math.max(draws.distance(upper), negated.distance(upper))
    val below = -lowerDistance / (math.log(lowerAlpha) / math.log(2.0))
    val above = upperDistance / (math.log(upperAlpha) / math.log(2.0))
    (below + above) / 2.0

  /** The cumulative Jensen-Shannon distance between a sample and the same sample reweighted.
    *
    * Both distributions are read as their empirical cumulative functions, and the divergence is
    * integrated over the sample's own spacing — which is why it needs no bins and no bandwidth.
    */
  private[bayes4s] def jensenShannon(draws: IArray[Double], weights: IArray[Double]): Double =
    if draws.length < 2 then Double.NaN else Sorted.of(draws).distance(weights)

  /** A sample of at least two draws, sorted once, with everything the distance needs from the
    * sample alone: the order, the spacings, the uniform cumulative function and its integral.
    * Four distances are asked of each sample per component, so sorting it once instead of four
    * times is the same order, the same spacings and the same sums (docs/design.md, D-174).
    */
  final private class Sorted private (
      order: IArray[Int],
      widths: IArray[Double],
      cdfP: IArray[Double],
      integralP: Double
  ):
    private val n = order.length

    /** The cumulative Jensen-Shannon distance between the sample and the sample reweighted. */
    def distance(weights: IArray[Double]): Double =
      val ordered = IArray.tabulate(n)(i => weights(order(i)))
      @tailrec def total(i: Int, sum: Double): Double =
        if i < n then total(i + 1, sum + ordered(i)) else sum
      val mass = total(0, 0.0)
      // The running sum of the reweighted mass, in a fresh array filled from the first place on.
      val cdfQ = new Array[Double](n - 1)
      @tailrec def accumulate(i: Int, sum: Double): Unit =
        if i < n - 1 then
          val next = sum + ordered(i) / mass
          cdfQ(i) = next
          accumulate(i + 1, next)
      accumulate(0, 0.0)
      @tailrec def integral(i: Int, sum: Double): Double =
        if i < n - 1 then integral(i + 1, sum + cdfQ(i) * widths(i)) else sum
      val integralQ = integral(0, 0.0)
      def log2(x: Double): Double = if x == 0.0 then 0.0 else math.log(x) / math.log(2.0)
      val halfOverLog2 = 0.5 / math.log(2.0)
      // Both sums divide by the log of the same midpoint: computed once per place.
      val denominators = IArray.tabulate(n - 1)(i => log2(0.5 * (cdfP(i) + cdfQ(i))))
      @tailrec def fromP(i: Int, sum: Double): Double =
        if i < n - 1 then
          fromP(i + 1, sum + widths(i) * cdfP(i) * (log2(cdfP(i)) - denominators(i)))
        else sum
      @tailrec def fromQ(i: Int, sum: Double): Double =
        if i < n - 1 then
          fromQ(i + 1, sum + widths(i) * cdfQ(i) * (log2(cdfQ(i)) - denominators(i)))
        else sum
      val pq = fromP(0, 0.0) + halfOverLog2 * (integralQ - integralP)
      val qp = fromQ(0, 0.0) + halfOverLog2 * (integralP - integralQ)
      val bound = integralP + integralQ
      math.sqrt((math.max(0.0, pq) + math.max(0.0, qp)) / bound)

  private object Sorted:
    def of(draws: IArray[Double]): Sorted =
      val n = draws.length
      val order = Quantile.stableOrder(draws)
      val sorted = IArray.tabulate(n)(i => draws(order(i)))
      val widths = IArray.tabulate(n - 1)(i => sorted(i + 1) - sorted(i))
      val cdfP = IArray.tabulate(n - 1) { i =>
        // `linspace(1/n, 1 - 1/n, n - 1)`.
        val first = 1.0 / n
        val last = 1.0 - 1.0 / n
        if n == 2 then first else first + (last - first) * i / (n - 2.0)
      }
      @tailrec def integral(i: Int, sum: Double): Double =
        if i < n - 1 then integral(i + 1, sum + cdfP(i) * widths(i)) else sum
      new Sorted(order, widths, cdfP, integral(0, 0.0))

  /** The diagnosis the two numbers together give. */
  def diagnose(prior: Double, likelihood: Double, threshold: Double): String =
    (prior > threshold, likelihood > threshold) match
      case (true, true) => "prior-data conflict"
      case (false, true) => "the data is doing the work"
      case (true, false) => "the prior is doing the work"
      case (false, false) => "neither is sensitive"

  /** Every parameter of a model, from its posterior samples.
    *
    * The prior and the likelihood come from the model itself, which is why `Model` keeps them
    * apart (design D-?): nothing here could separate them from a single target.
    */
  def analyse[T[_]](
      model: Model[T],
      chains: List[Chain],
      lowerAlpha: Double = 0.99,
      upperAlpha: Double = 1.01,
      threshold: Double = 0.05
  ): List[Sensitivity] =
    val points = chains.flatMap(_.draws)
    if points.isEmpty then Nil
    else
      val parameters = points.map(q => Model.constrain(model, q))
      val logPrior = IArray.from(parameters.map(p => model.logPrior(p)))
      val logLikelihood = IArray.from(parameters.map(p => model.logLikelihood(p)))
      val named = points.map(q => Model.values(model, q))
      val n = points.length
      // The reweightings depend on the component alone: once each, for every parameter. Below
      // four draws `sensitivity` is `NaN` and computes none.
      val weights =
        if n < 4 then None
        else
          Some(
            (
              reweighted(logPrior, lowerAlpha, upperAlpha, None),
              reweighted(logLikelihood, lowerAlpha, upperAlpha, None)
            )
          )
      model.params.layout.flatMap { block =>
        (0 until block.size).map { index =>
          val name = if block.size == 1 then block.name else s"${block.name}.${index + 1}"
          val column = IArray.from(named.map(values => values(block.name)(index)))
          val (prior, likelihood) = weights match
            case None => (Double.NaN, Double.NaN)
            case Some(((priorLower, priorUpper), (likelihoodLower, likelihoodUpper))) =>
              val draws = Sorted.of(column)
              val negated = Sorted.of(IArray.tabulate(n)(i => -column(i)))
              (
                sensitivityOf(draws, negated, priorLower, priorUpper, lowerAlpha, upperAlpha),
                sensitivityOf(
                  draws,
                  negated,
                  likelihoodLower,
                  likelihoodUpper,
                  lowerAlpha,
                  upperAlpha
                )
              )
          Sensitivity(name, prior, likelihood, diagnose(prior, likelihood, threshold))
        }
      }
