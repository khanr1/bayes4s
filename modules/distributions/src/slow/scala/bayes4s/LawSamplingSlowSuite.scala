package bayes4s

import bayes4s.testkit.Approx
import bayes4s.testkit.MonteCarlo
import weaver.SimpleIOSuite

/** Every law's sampler against its own moments, at a million draws. Run by `sbt slow:test`.
  *
  * With `-Dbayes4s.stress=true` the seed comes from the clock and is printed, so that a failure
  * found by the weekly run can be replayed as a fixed seed.
  */
object LawSamplingSlowSuite extends SimpleIOSuite with Approx with MonteCarlo:

  private val stress: Boolean = sys.props.get("bayes4s.stress").contains("true")
  private val root: Long = if stress then System.currentTimeMillis() else 20261104L
  private val n = 1_000_000


  /** The draws, as a primitive array, by threading the seed through the program one step at a
    * time. `replicateA` would build a chain and a boxed list of a million elements; this builds
    * neither, and stays exactly as pure.
    */
  private def drawArray(program: Rand[Double], from: Seed, count: Int): Array[Double] =
    Iterator
      .iterate((from, 0.0))((s, _) => program.run(s).value)
      .drop(1)
      .take(count)
      .map(_._2)
      .toArray

  private def average(xs: Array[Double]): Double = xs.sum / xs.length


  /** The standard error of a sample variance, from the sample's own fourth moment:
    * sqrt((m4 - s^4) / n). No assumption about the law, which matters here because a gamma of
    * shape 0.05 and a Poisson of mean 0.0025 have fourth moments that the normal formula
    * sigma^2 sqrt(2/n) underestimates by factors of three and five.
    */
  private def varianceStandardError(xs: Array[Double]): Double =
    val m = xs.sum / xs.length
    val squares = xs.map(x => (x - m) * (x - m))
    val second = squares.sum / xs.length
    val fourth = squares.map(s2 => s2 * s2).sum / xs.length
    math.sqrt(math.max(0.0, fourth - second * second) / xs.length)

  private def spread(xs: Array[Double]): Double =
    val m = average(xs)
    xs.map(x => (x - m) * (x - m)).sum / (xs.length - 1)

  private def moments(
      name: String,
      sampler: Rand[Double],
      mean: Double,
      variance: Double,
      index: Long
  ) =
    val xs = drawArray(sampler, Seed(root).fold(index), n)
    withinStandardErrors(
      average(xs),
      mean,
      math.sqrt(variance / n),
      4.0,
      s"the mean of $name (seed $root, n = $n)"
    ).and(
      withinStandardErrors(
        spread(xs),
        variance,
        varianceStandardError(xs),
        4.0,
        s"the variance of $name (seed $root, n = $n)"
      )
    )

  private def continuous(name: String, built: Either[BayesError.InvalidArgument, ContinuousLaw], i: Long) =
    built match
      case Left(error) => failure(error.message)
      case Right(law) => moments(name, law.sample[Rand], law.mean, law.variance, i)

  private def discrete(name: String, built: Either[BayesError.InvalidArgument, DiscreteLaw], i: Long) =
    built match
      case Left(error) => failure(error.message)
      case Right(law) => moments(name, law.sample[Rand].map(_.toDouble), law.mean, law.variance, i)

  pureTest("the continuous laws, at a million draws each") {
    continuous("Normal(1.5, 2)", Normal.of(1.5, 2.0), 1L)
      .and(continuous("HalfNormal(0.25)", HalfNormal.of(0.25), 2L))
      .and(continuous("LogNormal(0, 0.5)", LogNormal.of(0.0, 0.5), 3L))
      .and(continuous("Gamma(0.05, 1)", Gamma.of(0.05, 1.0), 4L))
      .and(continuous("Gamma(0.999, 7)", Gamma.of(0.999, 7.0), 5L))
      .and(continuous("Gamma(400, 3)", Gamma.of(400.0, 3.0), 6L))
      .and(continuous("Beta(0.2, 0.3)", Beta.of(0.2, 0.3), 7L))
      .and(continuous("Beta(80, 20)", Beta.of(80.0, 20.0), 8L))
      .and(continuous("Logistic(-1, 3)", Logistic.of(-1.0, 3.0), 9L))
  }

  // The families of docs/design.md, D-187. A variance is judged by the sample's own fourth
  // moment, so every law here has one: the heavy tails are taken at a shape of 9, where the
  // eighth moment exists too and the standard error is itself estimated to a few per cent.
  pureTest("the continuous families of D-187, at a million draws each") {
    continuous("Uniform(-3, 5)", Uniform.of(-3.0, 5.0), 21L)
      .and(continuous("BetaProportion(0.2, 15)", BetaProportion.of(0.2, 15.0), 22L))
      .and(continuous("DoubleExponential(1, 2.5)", DoubleExponential.of(1.0, 2.5), 23L))
      .and(
        continuous(
          "SkewDoubleExponential(0.5, 2, 0.2)",
          SkewDoubleExponential.of(0.5, 2.0, 0.2),
          24L
        )
      )
      .and(continuous("Gumbel(-1, 3)", Gumbel.of(-1.0, 3.0), 25L))
      .and(continuous("ExpModNormal(1, 0.5, 2)", ExpModNormal.of(1.0, 0.5, 2.0), 26L))
      .and(continuous("SkewNormal(0, 2, -4)", SkewNormal.of(0.0, 2.0, -4.0), 27L))
      .and(continuous("InvGamma(9, 4)", InvGamma.of(9.0, 4.0), 28L))
      .and(continuous("ChiSquare(0.7)", ChiSquare.of(0.7), 29L))
      .and(continuous("InvChiSquare(20)", InvChiSquare.of(20.0), 30L))
      .and(continuous("ScaledInvChiSquare(20, 1.5)", ScaledInvChiSquare.of(20.0, 1.5), 31L))
      .and(continuous("Weibull(0.8, 2)", Weibull.of(0.8, 2.0), 32L))
      .and(continuous("Frechet(9, 2)", Frechet.of(9.0, 2.0), 33L))
      .and(continuous("Rayleigh(1.7)", Rayleigh.of(1.7), 34L))
      .and(continuous("LogLogistic(2, 9)", LogLogistic.of(2.0, 9.0), 35L))
      .and(continuous("ParetoType1(1.5, 9)", ParetoType1.of(1.5, 9.0), 36L))
      .and(continuous("ParetoType2(-1, 2, 9)", ParetoType2.of(-1.0, 2.0, 9.0), 37L))
      // Shapes of 0.45 and 0.05: a quarter of the mass is within 1e-12 of 1, and twenty cells of
      // equal probability cannot be told apart in doubles, so this law is judged by its moments.
      .and(continuous("BetaProportion(0.9, 0.5)", BetaProportion.of(0.9, 0.5), 38L))
  }

  /** A von Mises generator by the two means an angle has: `cos(x - mu)`, whose mean is the law's
    * `meanCosine`, and `sin(x - mu)`, whose mean is 0 by symmetry. Each is held to four of its
    * own standard errors, from the sample's spread.
    */
  private def circular(mu: Double, kappa: Double, index: Long) =
    VonMises.of(mu, kappa) match
      case Left(error) => failure(error.message)
      case Right(law) =>
        val name = s"VonMises($mu, $kappa) (seed $root, n = $n)"
        val xs = drawArray(law.sample[Rand], Seed(root).fold(index), n)
        val cosines = xs.map(x => math.cos(x - mu))
        val sines = xs.map(x => math.sin(x - mu))
        withinStandardErrors(
          average(cosines),
          law.meanCosine,
          math.sqrt(spread(cosines) / n),
          4.0,
          s"the mean of cos(x - mu) for $name"
        ).and(
          withinStandardErrors(
            average(sines),
            0.0,
            math.sqrt(spread(sines) / n),
            4.0,
            s"the mean of sin(x - mu) for $name"
          )
        ).and(
          check(
            xs.forall(x => math.abs(x - law.centre) <= math.Pi),
            s"$name: a draw further than pi from the centre ${law.centre}"
          )
        )

  // From the uniform branch to a concentration where the envelope is all but the law itself.
  pureTest("the von Mises generator, at a million draws for each concentration") {
    circular(2.0, 0.0, 41L)
      .and(circular(-1.0, 1e-3, 42L))
      .and(circular(0.5, 0.7, 43L))
      .and(circular(7.0, 12.0, 44L))
      .and(circular(-4.0, 900.0, 45L))
  }

  pureTest("the discrete laws, at a million draws each") {
    discrete("Poisson(0.01)", Poisson.of(0.01), 11L)
      .and(discrete("Poisson(9.999)", Poisson.of(9.999), 12L))
      .and(discrete("Poisson(10.001)", Poisson.of(10.001), 13L))
      .and(discrete("Poisson(1e5)", Poisson.of(1e5), 14L))
      .and(discrete("PoissonLog(-6)", PoissonLog.of(-6.0), 15L))
      .and(discrete("NegBinomial2(4, 0.5)", NegBinomial2.of(4.0, 0.5), 16L))
      .and(discrete("NegBinomial2(100, 50)", NegBinomial2.of(100.0, 50.0), 17L))
      .and(discrete("NegBinomial(8.5, 1.2)", NegBinomial.of(8.5, 1.2), 18L))
      .and(discrete("Binomial(1000, 0.001)", Binomial.of(1000, 0.001), 19L))
      .and(discrete("Binomial(50, 0.5)", Binomial.of(50, 0.5), 20L))
  }

  // The families of docs/design.md, D-188. A variance is judged by the sample's own fourth
  // moment, as the continuous families': the two laws of heavy tails are taken where the eighth
  // moment exists, `alpha` above 8. Gamma shapes on either side of 1 take both branches of the
  // generators that mix a Poisson count, and the hypergeometric law is taken with its mode at an
  // end of its support and in the middle of it.
  pureTest("the discrete families of D-188, at a million draws each") {
    discrete("Bernoulli(0.37)", Bernoulli.of(0.37), 46L)
      .and(discrete("NegBinomial2Log(1.5, 0.3)", NegBinomial2Log.of(1.5, 0.3), 47L))
      .and(discrete("NegBinomial2Log(-4, 80)", NegBinomial2Log.of(-4.0, 80.0), 48L))
      .and(discrete("NegBinomial2Log(6, 2.5)", NegBinomial2Log.of(6.0, 2.5), 49L))
      .and(discrete("DiscreteRange(-7, 12)", DiscreteRange.of(-7, 12), 50L))
      .and(discrete("Hypergeometric(30, 45, 80)", Hypergeometric.of(30, 45, 80), 51L))
      .and(
        discrete("Hypergeometric(500, 100000, 300)", Hypergeometric.of(500, 100000, 300), 52L)
      )
      .and(
        discrete(
          "PoissonBinomial of twelve",
          PoissonBinomial.of(
            IArray(0.02, 0.5, 0.97, 0.3, 0.3, 0.001, 0.75, 0.64, 0.11, 1.0, 0.0, 0.45)
          ),
          53L
        )
      )
      .and(discrete("BetaNegBinomial(3, 12, 2)", BetaNegBinomial.of(3.0, 12.0, 2.0), 54L))
      .and(discrete("BetaNegBinomial(0.4, 12, 0.3)", BetaNegBinomial.of(0.4, 12.0, 0.3), 55L))
      .and(discrete("YuleSimon(9)", YuleSimon.of(9.0), 56L))
      .and(discrete("YuleSimon(25)", YuleSimon.of(25.0), 57L))
  }

  /** A law on categories, by the share of the draws each category takes.
    *
    * Each share is held to four standard errors of a proportion, `sqrt(p (1 - p) / n)`, around
    * the law's own mass, which `DiscreteFamiliesSuite` holds to mpmath. A category of no mass
    * takes no draw, and no draw falls outside 1 to `count`.
    */
  private def shares(
      name: String,
      sampler: Rand[Int],
      logMass: Int => Double,
      count: Int,
      index: Long
  ) =
    val xs = drawArray(sampler.map(_.toDouble), Seed(root).fold(index), n)
    forEach((1 to count).toList) { k =>
      val mass = math.exp(logMass(k))
      val share = xs.count(_ == k.toDouble).toDouble / n
      if mass == 0.0 then
        check(share == 0.0, s"$name: category $k has no mass and took a share $share of the draws")
      else
        withinStandardErrors(
          share,
          mass,
          math.sqrt(mass * (1.0 - mass) / n),
          4.0,
          s"the share of category $k of $name (seed $root, n = $n)"
        )
    }.and(
      check(
        xs.forall(x => x >= 1.0 && x <= count.toDouble),
        s"$name: a draw outside 1 to $count"
      )
    )

  // Categories count from 1 (D-188). The first law has a category of no mass in the middle and
  // one at the end, which a cumulative sum that fell short of 1 would give draws to.
  pureTest("the three laws on categories, at a million draws each") {
    val first = Categorical.of(IArray(0.2, 0.0, 0.05, 0.45, 0.3, 0.0)) match
      case Left(error) => failure(error.message)
      case Right(law) =>
        shares("Categorical of six", law.sample[Rand], law.logMass, 6, 58L)
    val second = CategoricalLogit.of(IArray(-1.5, 2.0, 0.0, -30.0, 0.7)) match
      case Left(error) => failure(error.message)
      case Right(law) =>
        shares("CategoricalLogit of five", law.sample[Rand], law.logMass, 5, 59L)
    val third = OrderedProbit.of(0.4, IArray(-1.2, 0.1, 0.9, 2.5)) match
      case Left(error) => failure(error.message)
      case Right(law) =>
        shares("OrderedProbit(0.4) of five", law.sample[Rand], law.logMass, 5, 60L)
    first.and(second).and(third)
  }
