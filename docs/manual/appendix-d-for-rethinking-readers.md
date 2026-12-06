# Appendix D. For readers of *Statistical Rethinking*

The optional `rethinking` module gives this library's functions the names McElreath's R package
uses, so that you can work through the book without translating as you read. It adds no statistics:
every function calls a module below it and returns this library's own types.

```
libraryDependencies += "io.github.bayes4s" %% "bayes4s-rethinking" % "<version>"
```

It is a separate artefact, so a user who does not want the book's vocabulary never sees it. Nothing
is published yet, so for now this is read against a local build.

## On the R package

This module is **not connected with the package or its author**, and is not endorsed by either. The
package is distributed under the GPL. Its function **names** and the **parameterisations its
documentation states** are reproduced here; its source code is not, and has not been read —
translating it would make this module a derived work under a licence incompatible with this
library's. None of its text or datasets appears here either: the reference values this module is
tested against were computed independently with NumPy and SciPy. The examples use the invented
world this repository generates itself, with one exception, made by the maintainer's decision:
the book's opening experiment, a tossed globe, worked through at the end of this page on twenty
tosses invented for it.

CI enforces the mechanical floor under that rule — no R in the module, none of the package's
dataset names anywhere in the repository — and `docs/validation.md` records the review.

## The table

```scala mdoc:silent
import bayes4s.*
import bayes4s.rethinking.*
```

| In the book | Here | What it calls |
|---|---|---|
| `quap(flist, data, start)` | `Rethinking.quap(logPosterior, start, names)` | `Optimize.lbfgs` then `Optimize.hessian` |
| `ulam(flist, data, chains)` | `Fits.ulam(model, chains)` | `Mcmc.runNuts`; `Fits.ulamParallel` is the same in `IO` |
| `precis(fit, prob = 0.89)` | `Fits.precis(model, chains)`, `Fits.precisText(…, prob)` | `Summary` |
| `extract.samples(fit)` | `Fits.extractSamples` | `Mcmc.draws`, or the Laplace Gaussian for a `quap` fit |
| `extract.prior(fit)` | `Fits.extractPrior(model)` | `Model.priorOnly` |
| `link(fit, data)` | `Fits.link(model, chains)` | `Model.derived`, one row per sample |
| `sim(fit, data)` | `Fits.sim(generative, chains)` | `Generative.simulateData`, one dataset per sample |
| `ensemble(...)` | `Fits.ensemble(simulations, weights)` | the mixture `compare`'s weights describe |
| `PI(samples, prob = 0.89)` | `Rethinking.PI` | `Intervals.equalTailed` |
| `HPDI(samples, prob = 0.89)` | `Rethinking.HPDI` | `Intervals.hpd`, which is `coda::HPDinterval`'s rule |
| `WAIC(fit)` | `Rethinking.WAIC(logLik)` | the deviance scale, as the book uses it |
| `PSIS(fit)`, `LOO(fit)` | `Rethinking.PSIS(logLik)` | `Loo.psis`, reported as `-2 elpd` |
| `compare(...)` | `Fits.compare(models)` | differences, their errors, and Akaike weights |
| `coeftab(...)` | `Fits.coeftab(summaries)` | a coefficient table across models |
| `standardize`, `inv_logit`, `logit`, `log_sum_exp` | `Rethinking.standardize`, `invLogit`, `logit`, `logSumExp` | `core` |
| `dgampois(x, mu, scale)` | `Rethinking.dgampois` | `LogMass.negativeBinomial2` at `phi = mu / scale` |
| `dbetabinom(x, size, prob, theta)` | `Rethinking.dbetabinom` | `betaBinomial` at `a = prob θ`, `b = (1 - prob) θ` |
| `dordlogit(x, phi, a)` | `Rethinking.dordlogit` | `orderedLogistic`, categories from one |
| `dzipois(x, p, lambda)` | `Rethinking.dzipois` | `LogMass.zeroInflatedPoisson` |
| `dstudent(x, nu, mu, sigma)` | `Rethinking.dstudent` | `studentT` |
| `dmvnorm2(x, Mu, sigma, Rho)` | `Rethinking.dmvnorm2` | `multiNormalCholesky` of `diag(σ) Rho diag(σ)` |
| `dlkjcorr(x, eta)` | `Rethinking.dlkjcorr` | `LogDensity.lkjCorr` |
| `dens`, `shade`, `postcheck`, `traceplot`, `trankplot`, `plot(precis)` | `Figures.dens`, `shade`, `postcheck`, `traceplot`, `trankplot`, `precisPlot` | the `plot` catalogue |

Two things are deliberately absent. The `alist`/`flist` formula language: models are written with
this library's `Model` API, which the compiler checks and which chapter 2 covers. And `drawdag`: a
causal diagram is not a statistical figure, and this library has no graph drawing in it.

## The intervals are 89 %, here only

The book's default interval mass is 89 %, and so is this module's. The rest of the library always
takes the mass explicitly, because a default that differs between two parts of one library is a
trap rather than a convenience.

```scala mdoc
val samples = IArray.tabulate(2000)(i => -2.0 * math.log((i + 0.5) / 2000.0))
(
  "PI at the book's default" -> Rethinking.PI(samples),
  "the same, asked for" -> Rethinking.PI(samples, 0.89),
  "HPDI, which is narrower on a skewed posterior" -> Rethinking.HPDI(samples)
)
```

`HPDI` is `coda::HPDinterval`'s rule exactly, down to the rounding: the interval spans
`round(n × prob)` gaps between order statistics, where `round` is R's — half to even. That last
detail is the difference between reproducing the reference and nearly reproducing it.

## WAIC is a deviance, and smaller is better

This is the sign that catches people moving between the book and the rest of this library.
`Rethinking.WAIC` and `Rethinking.PSIS` are on the **deviance** scale, `-2 × (lppd - penalty)` and
`-2 × elpd`, so a better model has a *smaller* number. `Loo.psis` reports `elpd`, where a better
model has a *larger* one.

```scala mdoc
// Twenty observations, four thousand samples: a log likelihood matrix as any fit produces.
val logLik = IArray.tabulate(20)(i => IArray.tabulate(400)(s => -2.0 - 0.001 * s - 0.1 * i))
val waic = Rethinking.WAIC(logLik)
val (deviance, loo) = Rethinking.PSIS(logLik)
(
  "WAIC" -> (waic.waic * 100).round / 100.0,
  "its penalty" -> (waic.penalty * 1e6).round / 1e6,
  "PSIS as a deviance" -> (deviance * 100).round / 100.0,
  "the same as elpd" -> (loo.elpd * 100).round / 100.0
)
```

`compare` therefore ranks smallest first, and its weights are the Akaike weights:
`exp(-difference/2)`, normalised. The standard error of a difference comes from the pointwise
differences, because two models scored on the same observations have correlated errors — the same
point [chapter 4](04-diagnosing.md) makes about `Loo.compare`, and the same arithmetic.

## `quap` works on the parameters' own scale

The book's `quap` is a quadratic approximation of the log posterior **as written**, not of its
unconstrained reparameterisation, and this follows it. For a positive parameter that matters: the
mode of a Gamma(a, b) kernel is `(a-1)/b` on its own scale, and something else on the log scale.

```scala mdoc
// The Gamma(7.5, 1.6) kernel, whose mode is 6.5/1.6 and whose curvature gives sd sqrt(6.5)/1.6.
val kernel = (p: IArray[Double]) =>
  if p(0) <= 0.0 then Double.NegativeInfinity else 6.5 * math.log(p(0)) - 1.6 * p(0)

Rethinking.quap(kernel, IArray(3.0), List("lambda")).map { fitted =>
  (
    "mode" -> (fitted.mode(0) * 1e6).round / 1e6,
    "sd" -> (fitted.standardDeviation(0) * 1e6).round / 1e6,
    "analytic mode" -> (6.5 / 1.6 * 1e6).round / 1e6,
    "analytic sd" -> (math.sqrt(6.5) / 1.6 * 1e6).round / 1e6
  )
}
```

The mode comes from L-BFGS and the covariance from the inverse of the negative Hessian there. A
flat or runaway posterior has no quadratic approximation, and `quap` returns the reason rather than
a number:

```scala mdoc
(
  // A flat posterior has no mode; an increasing one runs away. Both are refused.
  Rethinking.quap(_ => 0.0, IArray(0.0), List("mu")).isLeft,
  Rethinking.quap(p => p(0), IArray(0.0), List("mu")).isLeft
)
```

`quap`'s gradient is central differences, because a log posterior given as a function carries no
derivative. For anything large enough for that to matter, `ulam` is the path — which is what the
book says too.

## Where the vocabularies differ

The prose of this manual uses the book's words, and the [glossary](glossary.md) is the bridge to
the API's. Two differences are worth naming because they are not in the glossary:

- the book's `n_eff` is this library's **effective number of samples**, reported as `ESS_bulk` and
  `ESS_tail` — two numbers rather than one, because the middle of a distribution and its tails are
  not estimated equally well;
- the book's `sigma` in a `quap` summary is a marginal standard deviation of the Laplace
  Gaussian, which is not the posterior standard deviation unless the posterior really is one.
  [Chapter 4](04-diagnosing.md)'s diagnostics apply to `ulam` fits and not to `quap` ones, because
  a quadratic approximation has no chains to compare.

## The globe, worked through

The book's first model is a globe tossed in the air and caught: each toss records whether the point
under one fixed finger is water or land, and the question is what share `p` of the surface is
water. The experiment is the book's; the twenty tosses below are invented for this page
(`docs/design.md`, D-178), and `GlobeTossingSuite` asserts every number on it against the exact
answer, with the same tosses, model, seeds and settings.

```scala mdoc
val tossed = "WLWWWWLWWLWWWLWWWLWL"
val tosses = tossed.length
val water = tossed.count(_ == 'W')

def rounded(x: Double): Double = math.rint(x * 1e4) / 1e4
```

The exact answer exists because the model is the simplest there is. A uniform prior, which is
Beta(1, 1), and a binomial likelihood give a Beta(1 + 14, 1 + 6) = Beta(15, 7) posterior, whose mean
is 15/22. Every approximation below can be held to it. The order of the tosses does not matter to
it, only the counts: the binomial is the same for every arrangement of fourteen waters.

### On a grid

The book's first method: a grid of candidate shares, prior times likelihood at each, normalised.
In the log domain, as in [appendix C](appendix-c-worked-examples.md):

```scala mdoc:silent
val grid = IArray.tabulate(101)(i => i / 100.0)
// The uniform prior's log density is zero; it is written out so that it can be changed.
val logWeights =
  grid.map(p => LogDensity.beta(p, 1.0, 1.0) + LogMass.binomial(water, tosses, p))
val total = Rethinking.logSumExp(logWeights)
val onGrid = logWeights.map(w => math.exp(w - total))
```

```scala mdoc
(
  "mean on the grid" -> rounded(grid.indices.map(i => grid(i) * onGrid(i)).sum),
  "exact mean, 15/22" -> rounded(15.0 / 22.0),
  "most plausible share on the grid" -> grid(onGrid.indices.maxBy(i => onGrid(i)))
)
```

The most plausible share is 14/20, and the mean is lower: the posterior leans towards the smaller
shares, because after fourteen waters in twenty a share near one is still possible while one near
zero is not.

### By quadratic approximation

`quap` fits a Gaussian at the maximum a posteriori, with the curvature there as its spread. For a
binomial, both are known: the peak is at 14/20, and the spread is `sqrt(p (1 - p) / 20)` there.

```scala mdoc:silent
val logPosterior = (x: IArray[Double]) =>
  if x(0) <= 0.0 || x(0) >= 1.0 then Double.NegativeInfinity
  else LogMass.binomial(water, tosses, x(0))
```

```scala mdoc
Rethinking.quap(logPosterior, IArray(0.5), List("p")).map { fitted =>
  (
    "mode" -> rounded(fitted.mode(0)),
    "sd" -> rounded(fitted.standardDeviation(0)),
    "14/20" -> 0.7,
    "sqrt(p (1 - p) / 20) at 14/20" -> rounded(math.sqrt(0.7 * 0.3 / 20.0))
  )
}
```

The approximation is right about the peak and wrong about the shape: it is symmetric about 14/20,
and the exact posterior is not. With twenty tosses the difference is small but there; it shrinks as
tosses are added, which is the book's own point about when `quap` can be trusted.

### With the sampler

The same model written once against `Real`, which is what lets `ulam` differentiate it:

```scala mdoc:silent
import bayes4s.syntax.{*, given}
import cats.Monad
import cats.syntax.all.*

final case class Share[A](p: A)

def globe(observed: Int): Model[Share] = new Model[Share]:
  def params: ParamSpec[Share] =
    ParamSpec.unitInterval("p").map[Share]([A] => (p: A) => Share(p))
  def logPrior[A: Real](s: Share[A]): A = LogDensity.beta(s.p, 1.0.lift[A], 1.0.lift[A])
  def logLikelihood[A: Real](s: Share[A]): A = LogMass.binomial(observed, tosses, s.p)

val model = globe(water)
val fit = Fits.ulam(model, seed = Seed(9L))
```

`ParamSpec.unitInterval` keeps `p` between zero and one, so the sampler never proposes a share that
is not one. Four chains of a thousand samples after a thousand of warmup, summarised as the book
prints it:

```scala mdoc
fit.map(chains => Fits.precisText(model, chains)).foreach(println)
```

The `lp__` row is the log density the sampler saw, which the table reports without an interval.

### Reading the samples

Everything after the fit is counting. The samples of `p`, one chain after another:

```scala mdoc:silent
val shares = fit.map(chains =>
  IArray.from(chains.flatMap(_.draws).map(q => Model.constrain(model, q).p))
)

// Beta(15, 7)'s distribution function is a binomial tail: at least 15 successes in 21 trials.
def exactCdf(x: Double): Double = (15 to 21).map(k => math.exp(LogMass.binomial(k, 21, x))).sum
def exactQuantile(u: Double): Double =
  (0 until 60)
    .foldLeft((0.0, 1.0)) { case ((low, high), _) =>
      val middle = (low + high) / 2.0
      if exactCdf(middle) < u then (middle, high) else (low, middle)
    }
    ._1
```

```scala mdoc
shares.map { ps =>
  def both(interval: (Double, Double)) = (rounded(interval._1), rounded(interval._2))
  (
    "mean" -> (rounded(ps.sum / ps.length), rounded(15.0 / 22.0)),
    "PI at 89%" -> (both(Rethinking.PI(ps)), both((exactQuantile(0.055), exactQuantile(0.945)))),
    "HPDI at 89%" -> both(Rethinking.HPDI(ps)),
    "less than half water" ->
      (rounded(ps.count(_ < 0.5).toDouble / ps.length), rounded(exactCdf(0.5)))
  )
}
```

Each pair is the samples' answer, then the exact one. The percentile interval is the book's `PI`;
`HPDI` holds the same mass in the narrowest interval, so it sits a little higher, nearer the peak,
because the posterior's long tail is on the side of small shares. The chance that less than half
the globe is water is exactly 82 160 / 2²¹, about 4 %. The share of the Earth's surface that is
water is about 71 %, a public figure, and both intervals hold it.

```scala mdoc:passthrough
fit.foreach { chains =>
  val perChain = IArray.from(
    chains.map(c => IArray.from(c.draws.map(q => Model.constrain(model, q).p)))
  )
  println(Html.scripts)
  println(
    Html.embed(
      "fig-d-globe",
      VegaLite.spec(Figures.dens(perChain, "p")),
      "The posterior density of the share of water, one line per chain: four nearly identical " +
        "curves rising from near zero at 0.35 to a peak near 0.7 and falling to zero near 0.95."
    )
  )
}
```

### Twenty more tosses

`sim` simulates data from each sample of the posterior. It needs the model read as a program that
generates data — twenty tosses, each landing on water with probability `p`:

```scala mdoc:silent
val tossing: Generative[Share, Int] = new Generative[Share, Int]:
  def samplePrior[F[_]: Monad: Rng]: F[Share[Double]] = Rng[F].uniform.map(Share(_))
  def simulateData[F[_]: Monad: Rng](s: Share[Double]): F[Int] =
    Monad[F].replicateA(tosses, Rng[F].uniform).map(_.count(_ < s.p))
  def named(s: Share[Double]): Map[String, IArray[Double]] = Map("p" -> IArray(s.p))

val generative = GenerativeModel(water, globe, tossing)
```

The share of simulations with each number of waters, beside the exact predictive, which is the
beta-binomial with twenty trials and the posterior's (15, 7) — `dbetabinom` at `prob` 15/22 and
`theta` 22, a log mass like every density in this module:

```scala mdoc
fit.map { chains =>
  val simulated = Fits.sim[Rand, Share, Int](generative, chains).runA(Seed(10L)).value
  (0 to tosses).toList.map { k =>
    val share = simulated.count(_ == k).toDouble / simulated.length
    k -> (rounded(share), rounded(math.exp(Rethinking.dbetabinom(k, tosses, 15.0 / 22.0, 22.0))))
  }
}
```

The predictive is wider than twenty tosses at a known share of 14/20 would be. Its variance is
20 × 15 × 7 × 42 / (22² × 23) ≈ 7.92, against 20 × 0.7 × 0.3 = 4.2, because it carries the
uncertainty about `p` as well as the luck of the tosses. A prediction made from the single most
plausible share would be overconfident, and that is the reason the book simulates from the whole
posterior.
