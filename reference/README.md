<!-- Copied verbatim from bayes-reference.zip. In this repository the data sits under
     modules/testkit/src/main/resources/reference/ and the BSD-3 licence texts were
     moved to LICENSES/ at the root, as docs/design.md D-6 records. -->

# Reference data for `bayes4s`

Real test cases taken from Stan, Stan Math and posteriordb, plus high-precision values from mpmath,
SciPy and properscoring. Copy both folders into the repository as they are; the layout follows
the implementation plan (sections 4 and 7).

```
reference/                                  Python scripts that generate the data (never run by sbt)
testkit/src/main/resources/reference/       the data, on the test classpath of every module via testkit
```

Every value was checked twice before being committed: once by the source that asserts it (a Stan
test, mpmath at 50 digits) and once by an independent implementation (SciPy, or a NumPy port of the
Stan code). `reference/regenerate.sh` rebuilds everything from clones of the three Stan
repositories; a fresh regeneration was compared byte for byte with the committed files.

Sources: stan-dev/math `dc66941` (2026-10-29), stan-dev/stan `a8ec3d1` (2026-10-30),
stan-dev/posteriordb `91027f9` (2026-09-25). All BSD-3-Clause; the licence texts are in `LICENSES/`
and must stay there.

## Contents

| File | Content | Plan phase |
|---|---|---|
| `python/special_functions.json` | lgamma, digamma (72 points over 0.001 to 1e5, negatives, poles), sigmoid, log-sigmoid, softplus at ±800, log1m_exp, logit, normal quantile down to p = 1e-300, log-sum-exp, lbeta; mpmath 50 digits | 1 |
| `stan-math/distributions.json` | Stan Math distribution tests: 401 valid cases, 763 invalid-argument cases, 37 distributions, lpdf/cdf/lcdf/lccdf and logit parameterisations; 187 confirmed by SciPy; 3 disagreements where SciPy is wrong (`bernoulli_logit(0 \| 25)`, `frechet(0.25 \| 3.9, 1.7)` and `beta_neg_binomial(10 \| 5.5, 2.5, 0.5)`, see below) | 1, 1b, 2, D-187, D-188 |
| `python/densities_extreme.json` | 29 densities at extreme arguments, mpmath 50 digits | 1, 2 |
| `stan-math/transforms.json` | lb, ub, lub, offset-multiplier, ordered, sum-to-zero, ILR simplex; log-Jacobians checked numerically; cases asserted by Stan | 3 |
| `stan/hmc/hmc.json` | 11 leapfrog cases, the NUTS `build_tree` case, U-turn criterion, dual averaging, metric regularisation, warmup window schedules | 4 |
| `stan/diagnostics/` | `bern1-4.csv`, `ar1.csv` and the 14 values Stan asserts, NaN edge cases, autocovariance | 5 |
| `posteriordb/` | 9 reference posteriors (Stan model, data, summary of 10 x 1000 draws with MCSE) and centered eight schools for the divergence test | 6 |
| `python/scoring.json` | CRPS of ensembles and Gaussians (properscoring), type-7 quantiles | 8 |
| `multilevel/multilevel.json` | multivariate normal (Cholesky), LKJ constants and densities, Cholesky-correlation transform with numerical Jacobians, linear-algebra primitives (mat-vec, Cholesky, triangular solve, gather), PSIS-LOO (ArviZ), power-scaling sensitivity (ArviZ) | 1b, 2, 3, 6b |
| `posteriordb-like/fictional-varying_intercept_slope_correlated/` | reference posterior of a correlated varying-intercept, varying-slope model on fictional data (NumPyro, 8 x 4000 draws, 0 divergences) | 6b |
| `rethinking/rethinking.json` | references for the optional façade over the `rethinking` R package API: densities in that package's parameterisations (`dgampois`, `dbetabinom`, `dordlogit`, `dzipois`, `dstudent`, `dmvnorm2`), `PI` and `HPDI` (coda algorithm), WAIC on the deviance scale, Laplace (`quap`) cases with analytic answers, `standardize`; values marked `confirm_with_R` should be checked once with R | 13 |
| `python/continuous_families.json` | the eighteen continuous families of `docs/design.md`, D-187: 243 points of their densities with every partial derivative and what the terms of each weigh; means, variances and nineteen quantiles of 41 laws; seven von Mises laws on their circle; mpmath 50 digits, the moments and quantiles checked against the quadrature of the density; SciPy compared | D-187 |
| `python/discrete_families.json` | the ten discrete families of `docs/design.md`, D-188: 289 points of their masses, 124 of them drawn by a seeded generator, with every partial derivative and what the terms of each weigh; the means and variances of 32 laws, with the cells and the 0.1 % point of the chi-squared test of each generator; 33 values of `log B(a, b)` where one argument is many times the other; the two negative binomials that existed, `neg_binomial_2` and `neg_binomial`, at 84 points each of a dispersion far above the count; 40 values of `psi(a + b) - psi(a)`, down to arguments whose product is not a double; mpmath at 50 digits, and at more where a sum's terms cancel (`build_discrete_family_fixtures.py`) | D-188, D-189 |
| `python/worked_examples.json` | classic worked examples with made-up numbers: grid posterior, Gamma-Poisson conjugate (with and without exposure), HPD, negative-binomial predictive, shrinkage weights, Metropolis target | 1, 4, 5, 9, 12 |

## Notes on specific values

- `bernoulli_logit(0 | 25)`: Stan's test asserts `-25.0`; the exact value (mpmath) is
  `-25.000000000013888`; SciPy, which goes through the probability, returns `-24.99999582`. Compare
  with 1e-12 relative, which both Stan's value and the exact value satisfy.
- `frechet(0.25 | 3.9, 1.7)`: Stan's test asserts `-1754.93950342517`, and mpmath gives
  `-1754.9395034251697`; SciPy's `invweibull.logpdf` returns `-inf`, an overflow inside it. Two of
  Stan's Fréchet values are printed to eight decimals, `-1.88629436` and `-6.86383351`: compare
  those at 5e-9 absolute.
- `von_mises(pi/3 | pi/6, 1e-8)`: Stan's test asserts `-1.837877066409345`, which is `-log(2 pi)`,
  the density at no concentration. The density at 1e-8 is `-1.8378770577490915` (mpmath, and
  SciPy agrees); Stan's test compares at 1e-8 and the two are 8.7e-9 apart. Use mpmath's value.
- In `continuous_families.json` SciPy returns no number at fifteen points where the density has
  one: they are listed in the file under `scipy_not_finite_at`. At `weibull(1e-160 | 0.5, 1e155)`
  it is 1.5e-10 away. mpmath wins.
- `beta_neg_binomial(10 | 5.5, 2.5, 0.5)`: Stan's test asserts `-5.166741878823932`, and mpmath
  gives the same; SciPy's `betanbinom.logpmf` returns `nan`.
- In `discrete_families.json` SciPy returns no number at thirty points where the mass has one,
  27 of them of the beta negative binomial: they are listed in the file under
  `scipy_not_finite_at`. Where it returns one it is up to 13 times the value away for the beta
  negative binomial, 5 % for the negative binomial of a log mean, 6e-10 for the hypergeometric
  and 3e-7 for the Yule–Simon. mpmath wins.
- In its section `large_dispersion` SciPy's `nbinom.logpmf` returns no number at 17 of the 84
  points of each of the two negative binomials, and where it returns one it is up to a hundred
  times the value away. mpmath wins; each of its values there is asserted equal to the same
  mass from its three log-gammas.
- The LKJ normalising constant has a separate closed form at `eta = 1`; both branches are covered.
- PSIS-LOO and power-scaling values come from ArviZ, the only available independent
  implementation in Python; use the stated 1e-6 tolerance, and treat a larger gap as something to
  investigate against the papers, not to absorb in the tolerance.

## How the suites read the files

- `testkit.Reference.json(path)` loads from the classpath; the files use Python's `Infinity`,
  `-Infinity` and `NaN` tokens, which the loader must accept.
- One Weaver expectation per case, with the case in the clue, and the tolerance recorded in `docs/validation.md`
  (or the one stored with the value, for diagnostics).
- Leapfrog and `build_tree` cases are deterministic and need no RNG. `z_propose` is not asserted
  because it depends on Stan's RNG.
- `reference/stan_analyze_reference.py` is a line-by-line port of Stan's diagnostics that
  reproduces every value Stan asserts; ArviZ 1.3 does not (plan 5.7). Read it as the executable spec.

## Regenerating

```
pip install -r reference/requirements.txt
git clone --depth 1 https://github.com/stan-dev/math        ext/math
git clone --depth 1 https://github.com/stan-dev/stan        ext/stan
git clone --depth 1 https://github.com/stan-dev/posteriordb ext/posteriordb
reference/regenerate.sh ext
```

Run the scripts with `python -I`. A newer Stan may change expected values; diffing the output
against the committed files shows exactly which cases moved.
