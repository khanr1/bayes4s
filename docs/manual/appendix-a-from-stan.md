# Appendix A. Coming from Stan

Every name here is Stan's, and every name in the right column is this library's. The naming rule is
that there is no naming rule beyond Stan's: a function that exists in Stan keeps its name in
camel case, and where this library has something Stan does not, the name says what it is.

The table is checked by `scripts/check-stan-names.py` in CI, which looks each Scala name up in the
sources. A function that is renamed and a row that is not breaks the build.

## Densities and masses

<!-- stan-names:begin -->

| Stan | bayes4s |
|---|---|
| `normal_lpdf` | `LogDensity.normal` |
| `std_normal_lpdf` | `LogDensity.normal` |
| `lognormal_lpdf` | `LogDensity.logNormal` |
| `gamma_lpdf` | `LogDensity.gamma` |
| `beta_lpdf` | `LogDensity.beta` |
| `logistic_lpdf` | `LogDensity.logistic` |
| `student_t_lpdf` | `LogDensity.studentT` |
| `cauchy_lpdf` | `LogDensity.cauchy` |
| `exponential_lpdf` | `LogDensity.exponential` |
| `uniform_lpdf` | `LogDensity.uniform` |
| `double_exponential_lpdf` | `LogDensity.doubleExponential` |
| `skew_double_exponential_lpdf` | `LogDensity.skewDoubleExponential` |
| `gumbel_lpdf` | `LogDensity.gumbel` |
| `exp_mod_normal_lpdf` | `LogDensity.expModNormal` |
| `skew_normal_lpdf` | `LogDensity.skewNormal` |
| `inv_gamma_lpdf` | `LogDensity.invGamma` |
| `chi_square_lpdf` | `LogDensity.chiSquare` |
| `inv_chi_square_lpdf` | `LogDensity.invChiSquare` |
| `scaled_inv_chi_square_lpdf` | `LogDensity.scaledInvChiSquare` |
| `weibull_lpdf` | `LogDensity.weibull` |
| `frechet_lpdf` | `LogDensity.frechet` |
| `rayleigh_lpdf` | `LogDensity.rayleigh` |
| `loglogistic_lpdf` | `LogDensity.logLogistic` |
| `pareto_lpdf` | `LogDensity.pareto` |
| `pareto_type_2_lpdf` | `LogDensity.paretoType2` |
| `beta_proportion_lpdf` | `LogDensity.betaProportion` |
| `von_mises_lpdf` | `LogDensity.vonMises` |
| `ordered_logistic_lpmf` | `LogDensity.orderedLogistic` |
| `ordered_probit_lpmf` | `LogDensity.orderedProbit` |
| `multi_normal_cholesky_lpdf` | `LogDensity.multiNormalCholesky` |
| `lkj_corr_cholesky_lpdf` | `LogDensity.lkjCorrCholesky` |
| `poisson_lpmf` | `LogMass.poisson` |
| `poisson_log_lpmf` | `LogMass.poissonLog` |
| `neg_binomial_2_lpmf` | `LogMass.negativeBinomial2` |
| `neg_binomial_lpmf` | `LogMass.negativeBinomial` |
| `binomial_lpmf` | `LogMass.binomial` |
| `bernoulli_logit_lpmf` | `LogMass.bernoulliLogit` |
| `binomial_logit_lpmf` | `LogMass.binomialLogit` |
| `beta_binomial_lpmf` | `LogMass.betaBinomial` |
| `bernoulli_lpmf` | `LogMass.bernoulli` |
| `neg_binomial_2_log_lpmf` | `LogMass.negativeBinomial2Log` |
| `categorical_lpmf` | `LogMass.categorical` |
| `categorical_logit_lpmf` | `LogMass.categoricalLogit` |
| `discrete_range_lpmf` | `LogMass.discreteRange` |
| `hypergeometric_lpmf` | `LogMass.hypergeometric` |
| `poisson_binomial_lpmf` | `LogMass.poissonBinomial` |
| `beta_neg_binomial_lpmf` | `LogMass.betaNegativeBinomial` |
| `yule_simon_lpmf` | `LogMass.yuleSimon` |
| `inv_logit` | `LogExp.invLogit` |
| `log_inv_logit` | `LogExp.logInvLogit` |
| `log1m_inv_logit` | `LogExp.log1mInvLogit` |
| `log1p_exp` | `LogExp.log1pExp` |
| `log_sum_exp` | `LogExp.logSumExp` |
| `lgamma` | `Special.lgamma` |
| `lbeta` | `Special.lbeta` |
| `quantile` | `Quantile.quantile` |
| `cumulative_sum` | `Real.cumulativeSum` |
| `dot_product` | `Real.dot` |
| `cholesky_decompose` | `Linalg.cholesky` |
| `mdivide_left_tri_low` | `Linalg.lowerSolve` |
| `sum_to_zero_constrain` | `Constraint.SumToZero` |
| `simplex_constrain` | `Constraint.Simplex` |
| `ordered_constrain` | `Constraint.Ordered` |
| `offset_multiplier_constrain` | `Constraint.OffsetMultiplier` |
| `cholesky_factor_corr_constrain` | `Constraint.CholeskyFactorCorr` |
| `rhat` | `Convergence.rhatRank` |
| `ess_bulk` | `Convergence.essBulk` |
| `ess_tail` | `Convergence.essTail` |
| `mcse_mean` | `Convergence.mcseMean` |
| `mcse_sd` | `Convergence.mcseSd` |
| `autocovariance` | `Convergence.autocovariance` |
| `lower_bound_constrain` | `Constraint.LowerBound` |
| `upper_bound_constrain` | `Constraint.UpperBound` |
| `lower_upper_bound_constrain` | `Constraint.Interval` |
| `lower_bound_unconstrain`, `upper_bound_unconstrain`, `lower_upper_bound_unconstrain`, `offset_multiplier_unconstrain`, `ordered_unconstrain`, `simplex_unconstrain`, `sum_to_zero_unconstrain`, `cholesky_factor_corr_unconstrain` | `Transform.unconstrain` |
| `lower_bound_jacobian`, `upper_bound_jacobian`, `lower_upper_bound_jacobian`, `offset_multiplier_jacobian`, `ordered_jacobian`, `simplex_jacobian`, `sum_to_zero_jacobian`, `cholesky_factor_corr_jacobian` | `Transform.constrain` |
| `exp` | `Real.exp` |
| `expm1` | `Real.expm1` |
| `log` | `Real.log` |
| `log1p` | `Real.log1p` |
| `sqrt` | `Real.sqrt` |
| `pow` | `Real.pow` |
| `sum` | `Real.sum` |
| `abs` | `Real.abs` |
| `int_step` | `Real.intStep` |
| `step` | `Real.step` |
| `fmin` | `Real.fmin` |
| `fmax` | `Real.fmax` |
| `fdim` | `Real.fdim` |
| `fmod` | `Real.fmod` |
| `floor` | `Real.floor` |
| `ceil` | `Real.ceil` |
| `round` | `Real.round` |
| `trunc` | `Real.trunc` |
| `square` | `Real.square` |
| `inv` | `Real.inv` |
| `inv_sqrt` | `Real.invSqrt` |
| `inv_square` | `Real.invSquare` |
| `cbrt` | `Real.cbrt` |
| `hypot` | `Real.hypot` |
| `exp2` | `Real.exp2` |
| `log2` | `Real.log2` |
| `log10` | `Real.log10` |
| `log1m` | `Real.log1m` |
| `lmultiply` | `Real.lmultiply` |
| `fma` | `Real.fma` |
| `ldexp` | `Real.ldexp` |
| `sin` | `Real.sin` |
| `cos` | `Real.cos` |
| `tan` | `Real.tan` |
| `asin` | `Real.asin` |
| `acos` | `Real.acos` |
| `atan` | `Real.atan` |
| `atan2` | `Real.atan2` |
| `sinh` | `Real.sinh` |
| `cosh` | `Real.cosh` |
| `tanh` | `Real.tanh` |
| `asinh` | `Real.asinh` |
| `acosh` | `Real.acosh` |
| `atanh` | `Real.atanh` |
| `erf` | `Real.erf` |
| `erfc` | `Real.erfc` |
| `inv_erfc` | `Real.invErfc` |
| `Phi` | `Real.phi` |
| `Phi_approx` | `Real.phiApprox` |
| `inv_Phi`, `std_normal_qf` | `Real.invPhi` |
| `std_normal_log_qf` | `Real.stdNormalLogQf` |
| `inv_cloglog` | `Real.invCloglog` |
| `logit` | `Real.logit` |
| `log1m_exp` | `Real.log1mExp` |
| `log_diff_exp` | `Real.logDiffExp` |
| `log_inv_logit_diff` | `Real.logInvLogitDiff` |
| `log_mix` | `Real.logMix` |
| `binary_log_loss` | `Real.binaryLogLoss` |
| `tgamma` | `Real.tgamma` |
| `digamma` | `Real.digamma` |
| `trigamma` | `Real.trigamma` |
| `lmgamma` | `Real.lmgamma` |
| `beta` | `Real.beta` |
| `choose` | `Special.choose` |
| `lchoose` | `Real.lchoose` |
| `falling_factorial` | `Real.fallingFactorial` |
| `log_falling_factorial` | `Real.logFallingFactorial` |
| `rising_factorial` | `Real.risingFactorial` |
| `log_rising_factorial` | `Real.logRisingFactorial` |
| `lambert_w0` | `Real.lambertW0` |
| `lambert_wm1` | `Real.lambertWm1` |
| `owens_t` | `Real.owensT` |
| `gamma_p` | `Real.gammaP` |
| `gamma_q` | `Real.gammaQ` |
| `inc_beta` | `Real.incBeta` |
| `inv_inc_beta` | `Real.invIncBeta` |
| `bessel_first_kind` | `Real.besselFirstKind` |
| `bessel_second_kind` | `Real.besselSecondKind` |
| `modified_bessel_first_kind` | `Real.modifiedBesselFirstKind` |
| `modified_bessel_second_kind` | `Real.modifiedBesselSecondKind` |
| `log_modified_bessel_first_kind` | `Real.logModifiedBesselFirstKind` |
| `hypergeometric_1F0` | `Real.hypergeometric1F0` |
| `hypergeometric_2F1` | `Real.hypergeometric2F1` |
| `hypergeometric_3F2` | `Real.hypergeometric3F2` |
| `hypergeometric_pFq` | `Real.hypergeometricPFq` |
| `softmax` | `Real.softmax` |
| `log_softmax` | `Real.logSoftmax` |
| `mean` | `Real.mean` |
| `variance` | `Real.variance` |
| `sd` | `Real.sd` |
| `prod` | `Real.prod` |
| `min` | `Real.min` |
| `max` | `Real.max` |
| `norm1` | `Real.norm1` |
| `norm2` | `Real.norm2` |
| `distance` | `Real.distance` |
| `squared_distance` | `Real.squaredDistance` |
| `dot_self` | `Real.dotSelf` |
| `identity_matrix` | `Matrix.identity` |
| `lkj_corr_lpdf` | `LogDensity.lkjCorr` |
| `std_normal_rng` | `Rng.normal` |
| `normal_rng` | `Normal.sample` |
| `lognormal_rng` | `LogNormal.sample` |
| `gamma_rng` | `Gamma.sample` |
| `beta_rng` | `Beta.sample` |
| `logistic_rng` | `Logistic.sample` |
| `student_t_rng` | `StudentT.sample` |
| `cauchy_rng` | `Cauchy.sample` |
| `exponential_rng` | `Exponential.sample` |
| `uniform_rng` | `Uniform.sample` |
| `double_exponential_rng` | `DoubleExponential.sample` |
| `skew_double_exponential_rng` | `SkewDoubleExponential.sample` |
| `gumbel_rng` | `Gumbel.sample` |
| `exp_mod_normal_rng` | `ExpModNormal.sample` |
| `skew_normal_rng` | `SkewNormal.sample` |
| `inv_gamma_rng` | `InvGamma.sample` |
| `chi_square_rng` | `ChiSquare.sample` |
| `inv_chi_square_rng` | `InvChiSquare.sample` |
| `scaled_inv_chi_square_rng` | `ScaledInvChiSquare.sample` |
| `weibull_rng` | `Weibull.sample` |
| `frechet_rng` | `Frechet.sample` |
| `rayleigh_rng` | `Rayleigh.sample` |
| `loglogistic_rng` | `LogLogistic.sample` |
| `pareto_rng` | `ParetoType1.sample` |
| `pareto_type_2_rng` | `ParetoType2.sample` |
| `beta_proportion_rng` | `BetaProportion.sample` |
| `von_mises_rng` | `VonMises.sample` |
| `ordered_logistic_rng` | `OrderedLogistic.sample` |
| `ordered_probit_rng` | `OrderedProbit.sample` |
| `multi_normal_cholesky_rng` | `MultiNormalCholesky.sample` |
| `lkj_corr_cholesky_rng` | `LkjCorrCholesky.sample` |
| `poisson_rng` | `Poisson.sample` |
| `poisson_log_rng` | `PoissonLog.sample` |
| `neg_binomial_2_rng` | `NegBinomial2.sample` |
| `neg_binomial_rng` | `NegBinomial.sample` |
| `binomial_rng` | `Binomial.sample` |
| `bernoulli_logit_rng` | `BernoulliLogit.sample` |
| `beta_binomial_rng` | `BetaBinomial.sample` |
| `bernoulli_rng` | `Bernoulli.sample` |
| `neg_binomial_2_log_rng` | `NegBinomial2Log.sample` |
| `discrete_range_rng` | `DiscreteRange.sample` |
| `hypergeometric_rng` | `Hypergeometric.sample` |
| `poisson_binomial_rng` | `PoissonBinomial.sample` |
| `beta_neg_binomial_rng` | `BetaNegBinomial.sample` |
| `yule_simon_rng` | `YuleSimon.sample` |
| `categorical_rng` | `Categorical.sample` |
| `categorical_logit_rng` | `CategoricalLogit.sample` |
| `dirichlet_rng` | `Dirichlet.sample` |

<!-- stan-names:end -->

A few rows need a word. `std_normal_lpdf` is `LogDensity.normal` with a mean of zero and a scale
of one, because a second name for the same formula is a second thing to keep right, and for the
same reason `std_normal_qf`, which Stan gives the same values as `inv_Phi`, is `Real.invPhi`.
`softmax` is a function of a vector here, as in Stan; a model whose parameter is a simplex still
declares one with `Constraint.Simplex` rather than calling it.

`choose` counts, so it takes integers and returns one: `Special.choose` gives an error value,
`Left`, where Stan stops the program — a negative argument, or a count beyond the largest `Int`.
`Phi_approx` is Stan's logistic approximation of `Phi`, with Stan's constants, and no more accurate
than Stan's; where a model wants `Phi`, `Real.phi` is exact to a few units of roundoff, tails
included. Five functions give the same values as Stan's by another formula, which keeps digits
Stan's loses: `inv_cloglog`, `log_inv_logit_diff`, `log_mix`, `log_falling_factorial` and
`log_rising_factorial`; and `norm2` and `distance` are scaled, so that `(3e200, 4e200)` has the norm
5e200 rather than an overflow. `docs/design.md`, D-181, gives the arguments where each matters.
Where Stan stops the program on an argument outside a function's domain, the function here
returns `NaN`, as every numeric function of this library does.

The densities take their arguments in Stan's order, under the names of Stan's reference: the
skew normal's are `xi`, `omega` and `alpha`, the Pareto's lower bound is `yMin`. `loglogistic` is
`logLogistic`, as `lognormal` is `logNormal`. Five of them are written otherwise than Stan Math
writes them, to keep a value where that form has none in a double: `expModNormal` and `skewNormal`
far in a tail, where an `erfc` underflows to 0 and its logarithm to `-∞`; `logLogistic` and
`paretoType2` where a power or a quotient overflows; and `vonMises` at a high concentration,
where `kappa cos(mu - y)` and `log I0(kappa)` are two numbers of `kappa` whose difference is a
few units. `docs/design.md`, D-187, gives the points.

One law is not named for its density: the law of `pareto` is `ParetoType1`, beside
`ParetoType2`, because `Pareto` is already the fit of a generalised Pareto to a tail, which `Loo`
uses.

The ten discrete families of phase 3 take Stan's arguments in Stan's order too, the count first.
Two masses spell out what Stan abbreviates, as `negativeBinomial2` already did:
`neg_binomial_2_log` is `LogMass.negativeBinomial2Log` and `beta_neg_binomial` is
`LogMass.betaNegativeBinomial`; their laws are `NegBinomial2Log` and `BetaNegBinomial`, as
`NegBinomial2` is. `ordered_probit` is in `LogDensity`, beside `orderedLogistic`. A category is
counted from 1 to K, as in Stan: `Categorical`, `CategoricalLogit`, `OrderedLogistic` and
`OrderedProbit` take and draw such a category. The masses of `discrete_range` and
`hypergeometric` have integers for arguments and nothing to differentiate, and return a
`Double`, which a model adds to its target with `Real[A].const`. `docs/design.md`, D-188, gives
the forms and their limits.

A `_rng` is the `sample` of the law of the same name, a program in `Rng` that nothing runs until it
is given a seed. A transform's `_unconstrain` and `_jacobian` are one method each of the `Transform`
its constraint gives: `Transform.of(Constraint.Ordered).constrain(u)` returns the constrained values
**and** their log Jacobian, which Stan adds to the target and this library hands back.

Every function of the table on `Real` reads the model's scalar, so a model calls it and its gradient
comes with it; `Phi`, `inv_Phi`, `digamma`, `logit`, `log1m_exp` and `log_diff_exp` also keep their
`Double` forms in `Special` and `LogExp`, for the code around a model, and `gamma_p`, `gamma_q`,
`inc_beta`, `inv_inc_beta`, the five Bessel functions and the four hypergeometric ones have theirs
in `Special`.
`cholesky_decompose` takes a `Double` today; on the tape it is planned with the rest, below.

## Structure

| Stan | bayes4s |
|---|---|
| `data { ... }` | whatever the model closes over: a case class, or arguments to the function that builds it |
| `transformed data { ... }` | computed once where the model is built |
| `parameters { ... }` | a `ParamSpec`, combined with `mapN` |
| `real<lower=0> sigma` | `ParamSpec.positive("sigma")` |
| `real<lower=0, upper=1> theta` | `ParamSpec.unitInterval("theta")` |
| `real<lower=a, upper=b> x` | `ParamSpec.bounded("x", a, b)` |
| `vector[n] v` | `ParamSpec.vector("v", n)` |
| `ordered[n] c` | `ParamSpec.vector("c", n, Constraint.Ordered)` |
| `simplex[n] p` | `ParamSpec.vector("p", n, Constraint.Simplex)` |
| `cholesky_factor_corr[k] L` | `ParamSpec.choleskyCorr("L", k)` |
| `transformed parameters { ... }` | a `def` on the model, or `derived` when it is only to be reported |
| `model { x ~ d(...); }` | `logPrior` or `logLikelihood`, whichever it is |
| `target += ...` | the value `logLikelihood` returns |
| `generated quantities { ... }` | `derived`, or the `predictive` module |

The one difference that is not a renaming: Stan's `~` statements and `target +=` all add to one
accumulator, and here the prior and the likelihood are **separate methods**. That is what makes
`Model.priorOnly` possible, and `Model.priorOnly` is what a prior predictive simulation and
simulation-based calibration need.

## Sampler settings

| CmdStan | bayes4s |
|---|---|
| `num_samples` | `RunSettings(samples = ...)` |
| `num_warmup` | `RunSettings(warmup = ...)` |
| `num_chains` | `RunSettings(chains = ...)` |
| `adapt delta` | `AdaptationSettings(targetAccept = ...)` |
| `adapt gamma`, `kappa`, `t0` | the same names on `AdaptationSettings` |
| `adapt init_buffer`, `term_buffer`, `window` | `initBuffer`, `termBuffer`, `baseWindow` |
| `max_depth` | `NutsSettings(maxTreeDepth = ...)` |
| `metric = diag_e` | `AdaptationSettings(metric = MetricShape.Diagonal)`, the default |
| `metric = dense_e` | `AdaptationSettings(metric = MetricShape.Dense)` |
| `init = 2` | `Init.Uniform(2.0)`, the default |
| `init = <file>` | `Init.Given(values)` |
| `seed` | `Seed(...)`, passed to `runA` |
| `lp__`, `accept_stat__`, … | the fields of `Transition`, and the columns `StanCsv` writes |

## A model, line by line

posteriordb's `eight_schools_noncentered.stan`:

```stan
data {
  int<lower=0> J;
  array[J] real y;
  array[J] real<lower=0> sigma;
}
parameters {
  vector[J] theta_trans;
  real mu;
  real<lower=0> tau;
}
transformed parameters {
  vector[J] theta;
  theta = theta_trans * tau + mu;
}
model {
  theta_trans ~ normal(0, 1);
  y ~ normal(theta, sigma);
  mu ~ normal(0, 5);
  tau ~ cauchy(0, 5);
}
```

and the same model here:

```scala mdoc:silent
import bayes4s.*
import bayes4s.syntax.*

val y = IArray(28.0, 8.0, -3.0, 7.0, -1.0, 1.0, 18.0, 12.0)
val sigma = IArray(15.0, 10.0, 16.0, 11.0, 9.0, 11.0, 10.0, 18.0)
val schools = y.length

final case class Params[A](thetaTrans: IArray[A], mu: A, tau: A)

def effects[A: Real](p: Params[A]): IArray[A] =
  Real[A].vectorOf(p.thetaTrans.length)(j => p.thetaTrans(j) * p.tau + p.mu)

val model: Model[Params] = new Model[Params]:
  def params: ParamSpec[Params] =
    (
      ParamSpec.vector("theta_trans", schools),
      ParamSpec.real("mu"),
      ParamSpec.positive("tau")
    ).mapN[Params]([A] => (t: IArray[A], mu: A, tau: A) => Params(t, mu, tau))

  def logPrior[A: Real](p: Params[A]): A =
    LogDensity.normal(p.thetaTrans, 0.0.lift[A], 1.0.lift[A]) +
      LogDensity.normal(p.mu, 0.0.lift[A], 5.0.lift[A]) +
      LogDensity.halfCauchy(p.tau, 5.0.lift[A])

  def logLikelihood[A: Real](p: Params[A]): A =
    Real[A].normalSum(y, effects(p), Real[A].vectorOf(schools)(j => sigma(j).lift[A]))

  override def derived(p: Params[Double]): Map[String, IArray[Double]] =
    Map("theta" -> effects[Double](p))
```

```scala mdoc
Mcmc
  .runNuts(model, RunSettings())
  .runA(Seed(20261105L))
  .value
  .map(chains => Summary.of(model, chains).map(r => (r.name, r.rhat)).take(4))
```

Four differences from the Stan program, and each is a decision rather than an accident.

`tau ~ cauchy(0, 5)` becomes `halfCauchy`. Stan's `~` on a positively constrained parameter
evaluates the *untruncated* density and does not add the normalising constant, so its target differs
from this one by `log 2` — which moves `lp__` and leaves the posterior alone.

`theta` is `derived` rather than a parameter, because that is what it is: Stan's
`transformed parameters` block computes it from the parameters and reports it, and `derived` does
both.

`sigma` is lifted into the model's scalar with `.lift[A]`. Stan's data is always `double`; here a
density is read by three interpreters, so a constant has to become whichever scalar is reading it.

The `[A] => ...` in `mapN` is the one piece of ceremony Scala needs and Stan does not; chapter 2
explains why the function has to work for every scalar.

## Where a name here does less than Stan's

A row of the table above says that a function exists here under that name; it does not always say
that every form of it does. These are the differences, each with what to write instead.

- **`pow` of two reals.** `Real.pow` takes the model's scalar and a `Double`. Stan's `pow(x, y)`
  with both on the tape has no member yet: an overload `pow(A, A)` beside `pow(A, Double)` is
  ambiguous where the scalar is `Double`, so it needs a name of its own, which is the maintainer's
  to choose (D-181). Meanwhile `exp(y * log(x))` is the same function for `x > 0`.
- **Whole containers at once.** Stan applies a scalar function to a vector, an array or a matrix
  element by element — `sin(v)`, `lchoose(n, k)` on two arrays. Here each takes one scalar, and a
  container is mapped: `Real[A].vectorOf(v.length)(i => sin(v(i)))`. The values and the gradients
  are the same; the tape holds one node per element.
- **`log_mix` of many observations.** Stan's `log_mix(theta, lps)` also takes an array of vectors,
  one mixture per observation, and sums them. Here `logMix` takes one vector of log densities;
  the sum over observations is written out, as `sum` of a `logMix` for each.
- **Matrices and row vectors.** `mean`, `variance`, `sd`, `prod`, `min`, `max`, `norm1`, `norm2`,
  `log_softmax` and the rest take an `IArray`. Stan's forms on a `matrix` or a `row_vector` come
  with the linear algebra of the roadmap's phase 5; until then, flatten the matrix.
- **Complex numbers.** Stan's trigonometric, hyperbolic, `pow`, `exp` and `log` also take a
  `complex`. Complex numbers are out of scope (D-179).
- **Integers.** Stan's `abs`, `min`, `max` and `int_step` of an `int` are Scala's own `math.abs`,
  `math.min` and `math.max` and a comparison; `choose` is `Special.choose`, which returns `Left`
  where Stan stops the program.
- **An argument outside a function's domain.** Stan throws, and the sampler rejects the proposal.
  Here the function returns `NaN`, the sampler counts a `NaN` density as an infinite energy, and
  the proposal is rejected all the same; what differs is that nothing is thrown, and a model read
  outside a sampler sees the `NaN`.
- **A family's other signatures.** Stan's densities take containers and sum over them; each of
  the twenty-eight families of phase 3 takes scalars, and the sum over observations is written
  out. `ordered_probit` takes one vector of cut points, not one for each observation. Their
  distribution functions, `_cdf`, `_lcdf` and `_lccdf`, are planned for phase 4.
- **A count outside a mass's support.** Stan throws for most: a `bernoulli` outcome of 2, a
  category of 0, more successes than a `hypergeometric` draw can hold. Here the mass is `-∞`
  there, as it is for every other law of this library, and `NaN` only for an invalid parameter.
- **Log odds that are infinite, and cut points that are equal.** `categorical_logit` takes finite
  log odds only, which is what Stan asks of a parameter; Stan also takes infinite ones that are
  data, and gives the categories at `+∞` all the mass. `LogDensity.orderedProbit` accepts two
  equal cut points, as `orderedLogistic` does, and the category between them has no mass; Stan
  asks for them to increase strictly, and so does the law `OrderedProbit`.
- **An infinite variate, and an infinite parameter.** No law here puts mass at an infinity, so a
  density at `±∞` is `-∞`; Stan throws for some families and returns a number for others. Every
  parameter must be finite, and a scale strictly positive, where Stan accepts an infinite scale for
  a few. The skew double exponential's `tau` is strictly between 0 and 1: at either end, which
  Stan accepts, the density is `-∞` everywhere.
- **Partial derivatives at the far ends of the doubles.** A density's value is given wherever a
  double can hold it. Its partial derivatives are held where the square of every argument is a
  double, between 1e-150 and 1e150 in magnitude: the derivative of a quotient divides by the
  square of its divisor.
- **Derivatives beyond the first.** Stan Math also differentiates these functions in forward mode
  and nests the two for Hessians. Here every function has its first derivative only, as every
  primitive of the tape does (D-180).

## What Stan has and this library does not, yet

The two lists below and the table at the top account for **every** function of the Stan Functions
Reference 2.40: its 584 names, extracted from Stan's documentation sources by
`reference/extract_stan_function_index.py` into `reference/stan/functions-index-2.40.txt`.
`scripts/check-stan-coverage.py` fails in CI when a name is in no list, or in two. A row may hold
several names; `stem_*` stands for a family's `_lpdf` or `_lpmf`, `_cdf`, `_lcdf`, `_lccdf` and
`_rng`, and `*_cdf` for every name that ends that way.

A phase is a step of the roadmap that `docs/design.md`, D-179, sets out: 1 the scalar functions, 2
the special functions with derivatives in every argument, 3 the univariate families, 4 the
distribution functions, 5 linear algebra on the tape and the multivariate families, 6 the solvers.

<!-- stan-planned:begin -->

| Stan | Planned |
|---|---|
| `*_cdf`, `*_lcdf`, `*_lccdf` | phase 4 |
| `inverse`, `inverse_spd`, `chol2inv`, `generalized_inverse`, `determinant`, `log_determinant` | phase 5 |
| `mdivide_left_spd`, `mdivide_right_spd`, `mdivide_right_tri_low`, `multiply_lower_tri_self_transpose`, `crossprod`, `tcrossprod` | phase 5 |
| `quad_form`, `quad_form_diag`, `quad_form_sym`, `trace`, `trace_quad_form`, `trace_gen_quad_form`, `trace_dot` | phase 5 |
| `diagonal`, `diag_matrix`, `diag_pre_multiply`, `diag_post_multiply`, `add_diag`, `symmetrize_from_lower_tri` | phase 5 |
| `columns_dot_product`, `rows_dot_product`, `columns_dot_self`, `rows_dot_self` | phase 5 |
| `eigendecompose_sym`, `eigenvalues_sym`, `eigenvectors_sym`, `singular_values`, `svd`, `svd_U`, `svd_V` | phase 5 |
| `qr`, `qr_Q`, `qr_R`, `qr_thin`, `qr_thin_Q`, `qr_thin_R`, `matrix_power`, `matrix_exp`, `matrix_exp_multiply`, `scale_matrix_exp_multiply` | phase 5 |
| `gp_exp_quad_cov`, `gp_exponential_cov`, `gp_matern23_cov`, `gp_matern52_cov`, `gp_periodic_cov`, `gp_dot_prod_cov` | phase 5 |
| `csr_extract`, `csr_extract_w`, `csr_extract_v`, `csr_extract_u`, `csr_matrix_times_vector`, `csr_to_dense_matrix` | phase 5 |
| `multi_normal_*`, `multi_normal_prec_*`, `multi_student_t_*`, `multi_student_t_cholesky_*`, `multi_student_cholesky_t_rng`, `multi_gp_*`, `multi_gp_cholesky_*` | phase 5 |
| `wishart_*`, `wishart_cholesky_*`, `inv_wishart_*`, `inv_wishart_cholesky_*` | phase 5 |
| `dirichlet_*`, `multinomial_*`, `multinomial_logit_*`, `dirichlet_multinomial_*`, `lkj_corr_rng` | phase 5 |
| `normal_id_glm_*`, `bernoulli_logit_glm_*`, `poisson_log_glm_*`, `neg_binomial_2_log_glm_*`, `binomial_logit_glm_*`, `ordered_logistic_glm_*`, `categorical_logit_glm_*` | phase 5 |
| `positive_ordered_constrain`, `positive_ordered_unconstrain`, `positive_ordered_jacobian`, `unit_vectors_constrain`, `unit_vectors_unconstrain`, `unit_vectors_jacobian` | phase 5 |
| `cholesky_factor_cov_constrain`, `cholesky_factor_cov_unconstrain`, `cholesky_factor_cov_jacobian`, `cov_matrix_constrain`, `cov_matrix_unconstrain`, `cov_matrix_jacobian` | phase 5 |
| `corr_matrix_constrain`, `corr_matrix_unconstrain`, `corr_matrix_jacobian` | phase 5 |
| `stochastic_row_constrain`, `stochastic_row_unconstrain`, `stochastic_row_jacobian`, `stochastic_column_constrain`, `stochastic_column_unconstrain`, `stochastic_column_jacobian` | phase 5 |
| `hmm_marginal`, `hmm_hidden_state_prob`, `hmm_latent_rng` | phase 6 |
| `integrate_1d_gauss_kronrod`, `integrate_1d_gauss_kronrod_tol`, `integrate_1d_double_exponential`, `integrate_1d_double_exponential_tol` | phase 6 |
| `solve_newton`, `solve_newton_tol`, `solve_powell`, `solve_powell_tol` | phase 6 |
| `ode_rk45`, `ode_rk45_tol`, `ode_ckrk`, `ode_ckrk_tol`, `ode_adams`, `ode_adams_tol`, `ode_bdf`, `ode_bdf_tol`, `ode_adjoint_tol_ctl`, `dae`, `dae_tol` | phase 6 |

<!-- stan-planned:end -->

<!-- stan-out-of-scope:begin -->

| Stan | Why not |
|---|---|
| `to_complex`, `get_real`, `get_imag`, `arg`, `conj`, `norm`, `polar`, `proj` | no complex numbers: nothing a model here needs is complex-valued |
| `fft`, `inv_fft`, `fft2`, `inv_fft2`, `complex_schur_decompose`, `complex_schur_decompose_t`, `complex_schur_decompose_u` | complex-valued results |
| `eigendecompose`, `eigenvalues`, `eigenvectors` | complex-valued results for a matrix that is not symmetric; the symmetric forms are planned |
| `laplace_marginal`, `laplace_marginal_tol`, `laplace_latent_solve`, `laplace_latent_solve_tol`, `generate_laplace_options` | the embedded Laplace approximation is not part of the roadmap |
| `laplace_marginal_bernoulli_logit_*`, `laplace_marginal_tol_bernoulli_logit_*`, `laplace_marginal_poisson_log_*`, `laplace_marginal_tol_poisson_log_*`, `laplace_marginal_neg_binomial_2_log_*`, `laplace_marginal_tol_neg_binomial_2_log_*` | the same |
| `laplace_latent_rng`, `laplace_latent_tol_rng`, `laplace_latent_bernoulli_logit_rng`, `laplace_latent_tol_bernoulli_logit_rng`, `laplace_latent_poisson_log_rng`, `laplace_latent_tol_poisson_log_rng`, `laplace_latent_neg_binomial_2_log_rng`, `laplace_latent_tol_neg_binomial_2_log_rng` | the same |
| `map_rect`, `reduce_sum`, `reduce_sum_static` | parallelism is not a function of the model here: independent gradients already run in parallel, and a model's sums are single nodes of the tape |
| `wiener_lpdf`, `wiener_lcdf_unnorm`, `wiener_lccdf_unnorm` | a first-passage time law with its own numerical literature, not part of the roadmap |
| `gaussian_dlm_obs_lpdf` | a Kalman filter, better written as a model than as one density |
| `print`, `reject`, `fatal_error` | errors are values (`BayesError`) and output belongs to the `effect` module |
| `target` | the target is `logPrior` plus `logLikelihood`, which a model returns rather than reads |
| `e`, `pi`, `sqrt2`, `not_a_number`, `positive_infinity`, `negative_infinity`, `machine_precision`, `is_nan`, `is_inf`, `to_int` | Scala's own: `math.E`, `math.Pi`, `Double.NaN`, `Double.PositiveInfinity`, `Math.ulp(1.0)`, `isNaN`, `toInt` |
| `size`, `num_elements`, `dims`, `rows`, `cols`, `row`, `col`, `head`, `tail`, `segment`, `block`, `sub_row`, `sub_col`, `reverse` | Scala's collections, on an `IArray` of any scalar the tape included: `length`, `take`, `drop`, `slice`, `reverse` |
| `rep_array`, `rep_vector`, `rep_row_vector`, `rep_matrix`, `ones_array`, `ones_int_array`, `ones_vector`, `ones_row_vector`, `zeros_array`, `zeros_int_array`, `zeros_vector`, `zeros_row_vector` | Scala's collections: `IArray.fill`, or `Real.vectorOf` for the tape's scalar |
| `linspaced_array`, `linspaced_int_array`, `linspaced_vector`, `linspaced_row_vector`, `one_hot_array`, `one_hot_int_array`, `one_hot_vector`, `one_hot_row_vector`, `uniform_simplex` | Scala's collections: `IArray.tabulate` |
| `append_array`, `append_row`, `append_col`, `to_vector`, `to_row_vector`, `to_matrix`, `to_array_1d`, `to_array_2d`, `to_vector_array`, `to_row_vector_array` | Scala's collections: `++`, `flatten`, `grouped`; a vector and an array are both an `IArray` here |
| `sort_asc`, `sort_desc`, `sort_indices_asc`, `sort_indices_desc`, `rank` | Scala's collections: `sortBy` on the values, which leaves the tape untouched as Stan's sorting does |

<!-- stan-out-of-scope:end -->

Beyond the functions, one thing in the language has no counterpart yet: a parameter bound that
depends on another parameter — `real<lower=0, upper=1-alpha1>`. Declare the raw parameter on the
unit interval, multiply, and add `log(1 - alpha1)` to the target; that is exactly what Stan's own
transform does, and appendix B of the validation notes records it. Until phase 5 makes
`cholesky_decompose` a primitive of the tape, a model that needs a differentiable Cholesky factor
writes the recursion out of the scalar operations; the Gaussian process of posteriordb is fitted
that way, at eleven dimensions.
