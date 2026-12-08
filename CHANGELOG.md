# Changelog

This project is built one phase at a time. Each phase gets an entry here when it meets its
definition of done: tests green in CI, lint clean, a section in `docs/validation.md`, a section in
`docs/design.md` for every decision taken, and the manual chapters it affects updated.

Versions follow git tags. Nothing is released yet.

## Unreleased

### `lbeta` as Stan takes it, and a difference of digammas at the smallest arguments (8 December 2026)

The two defects the part below reports and leaves are fixed, on the maintainer's decision, after
Stan Math was compiled and asked what it returns at the same points (D-189).

Fixed

- **`negativeBinomial2` and `negativeBinomial` at a dispersion far above the count.** From a
  count of 19 both lost as many digits as the dispersion has above the count, and returned a
  log mass of `+Inf` at 1e20: `negativeBinomial2(19 | 30, 1e17)` was +6.76 where the mass is
  -4.7171. They are now within 64 units of roundoff of what their terms weigh, at 84 points
  each from mpmath, up to a dispersion of 3e20. `Special.lbeta`, which they call, takes the
  logarithm of the smaller argument's share of the sum as `log(small / total)`, as Stan Math's
  `lbeta` does; it took it as `log1p(-large / total)`.
- **`Special.digammaDifference` below 1e-154.** It returned `+Inf` at `(1e-180, 1e-200)`, where
  the difference is 1e160, its recurrence dividing by a product that is not a double. Where the
  product is not a normal double the step is two quotients. It is held to mpmath at 40 pairs.

Changed

- **The numbers of some existing models move, by the error they had.** `lbeta` returns another
  number where both its arguments are 20 or more: a negative binomial of a count of 19 or more
  and a dispersion of 20 or more, a binomial of at least 19 successes and 19 failures, a beta,
  a beta-binomial or a beta proportion of two shapes of 20 or more, an LKJ of a shape of 20 or
  more. The move is at most 5e-17 of the larger argument: 2.3e-13 below 1e3, 1.8e-10 below 1e6.
  A sampler's draws at a given seed are other draws for such a model, and the same law. Where
  an argument is below 20, `lbeta` returns the bits it did; `digammaDifference` returns the bits
  it did wherever the product of its arguments is a normal double (D-189, which amends D-174).

Removed

- `Special.lbetaWide`, private to the library, which was the branch `lbeta` now has.

Left as it is

- **The partials next to a pole** (D-188) are what Stan Math's are, or better: its error at the
  three points is 2.8e-11, 1.7e-8 and 3.2e-8, and this library's 2.3e-11, 4.0e-9 and 8.8e-9.
  Stan Math's tests hold a gradient to 1e-4 of a finite difference.
- **The partial of `negativeBinomial2` in its dispersion, at a large dispersion**, is what is
  left of terms far above it: at `(19 | 30, 1e9)` it is -5.1e-17, this library returns +1.8e-15
  and Stan Math 0. No test holds it. `negativeBinomial2Log` returns -5.0999999e-17 there. Left
  by decision: Stan Math subtracts the same two digammas, and a remedy tried in a copy makes a
  gradient through `lbeta` take about twice the time (D-189).

### Mirroring the rest of Stan, phase 3 part 2: the ten discrete families (8 December 2026)

With this part every univariate family of Stan has a density or a mass on the tape, a law and a
generator, and phase 3 is complete. The distribution functions are phase 4.

Added

- **Ten masses, on the tape like the others**: `LogMass.bernoulli`, `negativeBinomial2Log`,
  `categorical`, `categoricalLogit`, `discreteRange`, `hypergeometric`, `poissonBinomial`,
  `betaNegativeBinomial` and `yuleSimon`, and `LogDensity.orderedProbit` beside
  `orderedLogistic`: Stan's `*_lpmf` of the same names, with Stan's arguments in Stan's order
  (D-188). The two names Stan abbreviates are spelled out, as `negativeBinomial2` already was.
  `discreteRange` and `hypergeometric` take integers alone and return a `Double`.
- **Nine laws**, each with `logMass` and a generator, built by an `of` that names the parameter
  it refuses: `Bernoulli`, `NegBinomial2Log`, `DiscreteRange`, `Hypergeometric`,
  `PoissonBinomial`, `BetaNegBinomial` and `YuleSimon`, which have a mean and a variance, and
  `CategoricalLogit` and `OrderedProbit`, which are laws on categories and have neither. Their
  `sample` is Stan's `*_rng`.
- **Six of the masses are one node of the tape each**, with partial derivatives written by
  hand: the negative binomial of a log mean, the categorical of log odds, the ordered probit,
  the Poisson binomial, the beta negative binomial and the Yule–Simon.
- **`discrete_families.json`**, from mpmath at 50 digits and more: 289 points of the masses
  with every partial derivative, 124 of them drawn by a seeded generator; the moments and the
  cells of 32 laws; 33 values of the logarithm of the beta function. `distributions.json` holds
  four more of Stan Math's test directories: 37 laws.
- `reference/build_discrete_family_fixtures.py` generates the first, and
  `reference/regenerate.sh` runs it.

Changed

- **`Categorical` counts its categories from 1 to K**, as Stan does and as `OrderedLogistic`
  already did: `logMass(k)` takes a category from 1, and `sample` draws one. It counted from 0.
  A caller of either must shift by one. Nothing in this repository called it outside its tests
  (D-188).
- The three laws on categories draw from cumulative probabilities that end at exactly 1. A sum
  that fell a rounding short of 1 sent the draws above it to the last category, whether or not
  it had any mass.
- `Sampling.poisson` and `Batch.poisson` return the largest `Int` at an infinite mean, as they
  do for a finite mean beyond it. No existing law reaches an infinite mean.

Differs from Stan

- A count outside a mass's support has a log mass of `-Inf`. Stan throws for most.
- The log odds of `categoricalLogit` are finite, for data as for parameters. `orderedProbit`
  accepts two equal cut points, and the category between them has no mass; the law
  `OrderedProbit` asks for a strict increase.
- **Five masses are not written as Stan Math writes them** and keep digits its expression loses:
  the negative binomial of a log mean at a large dispersion, the ordered probit where two cut
  points are close or far out, the Poisson binomial in a tail, and the beta negative binomial
  and the Yule–Simon at large parameters. What Stan Math's expression gives was read from its
  source, not run (D-188).
- The hypergeometric generator inverts the distribution function from the mode outwards. Stan
  Math's calls Boost's distribution and is not followed.

Found

- **`Special.lbeta` loses its digits where both arguments are above 20 and one is many times
  the other, and above a ratio of 2^53 it is `-Inf`.** It is under the two existing negative
  binomial masses: `negativeBinomial2(19 | 30, phi)` is 1.6e-6 from its value at a dispersion of
  1e12, 0.016 at 1e15, +6.76 at 1e17 and `+Inf` at 1e20, where the value is -4.717. Below a
  count of 19 it is right at every dispersion. **Reported and not changed**: `lbeta` is not
  touched, and the new masses take a private sibling, `Special.lbetaWide`. The fix is one line
  and moves the numbers of every model with a count of 19 or more: a decision for the
  maintainer (D-188). It was taken the same day: the entry above.
- **Nothing that existed moved but what was decided.** Of the 4699 compiled methods of the
  three modules this part touches, 4693 are the instructions they were at the commit before.
  The six others are `Categorical` and the branch of the two Poisson generators for an infinite
  mean (`docs/validation.md`).
- **Next to a pole the partial derivatives of two masses are right to a rounding of the
  parameter and no better**: the beta negative binomial and the negative binomial of a log
  mean, at parameters far below 1 and on one surface. Three measured points are in D-188 and in
  no suite. Holding them takes an exception to a tolerance or a difference in twice the
  precision: a decision for the maintainer.
- A property test found a `NaN` partial of the beta negative binomial at two parameters below
  the normal doubles. The poles are now taken out of its digammas, and eleven reference points
  written before the change pass with the tolerance they had.
- The reference had two values that were nothing but rounding, where terms of 1e100 cancel at
  fifty digits. Both had passed. The generator now raises its precision by what the terms lose.
- `Special.digammaDifference` returns `+Inf` below 1e-154, where a product underflows. Reported
  and not changed; the new masses do not call it there.
- SciPy's `betanbinom.logpmf(10, 5.5, 2.5, 0.5)` is `nan`, where Stan Math's value is confirmed
  by mpmath: SciPy now disagrees with three of Stan Math's values, and is wrong at each.
- **The first run of the mutations left 11 of 131 standing**, and nine were gaps: a beta
  function the hypergeometric never met, a recurrence too short to overflow, a generator's walk
  that never started from nothing, a bound that does not see a small partial, and five edges
  with no point. Three tests, six cases of tests that existed and four reference points were
  added. Of the 133 mutations of the last run two stand, and neither changes a value that a test
  could hold (`docs/validation.md`).

### Mirroring the rest of Stan, phase 3 part 1: the eighteen continuous families (8 December 2026)

Part 2, the ten discrete families, is the entry above; `Categorical` counts its categories from
1 to K since then (D-188).

Added

- **Eighteen densities in `LogDensity`**, on the tape like the others: `uniform`,
  `doubleExponential`, `skewDoubleExponential`, `gumbel`, `expModNormal`, `skewNormal`,
  `invGamma`, `chiSquare`, `invChiSquare`, `scaledInvChiSquare`, `weibull`, `frechet`,
  `rayleigh`, `logLogistic`, `pareto`, `paretoType2`, `betaProportion` and `vonMises`: Stan's
  `*_lpdf` of the same names, with Stan's arguments in Stan's order (D-187).
- **Eighteen laws**, each with `logPdf`, its moments and a generator, built by an `of` that
  names the parameter it refuses: `Uniform`, `DoubleExponential`, `SkewDoubleExponential`,
  `Gumbel`, `ExpModNormal`, `SkewNormal`, `InvGamma`, `ChiSquare`, `InvChiSquare`,
  `ScaledInvChiSquare`, `Weibull`, `Frechet`, `Rayleigh`, `LogLogistic`, `ParetoType1`,
  `ParetoType2`, `BetaProportion` and `VonMises`. Their `sample` is Stan's `*_rng`. The law of
  `pareto` is `ParetoType1`, because `Pareto` is already the fit behind `Loo.psis`.
- **`VonMises` stands apart from `ContinuousLaw`**: an angle has no mean and no variance, and the
  law gives `centre`, `meanCosine` and `circularVariance`. Its generator follows Stan Math's
  `von_mises_rng.hpp`, which `NOTICE` now lists.
- **`continuous_families.json`**, from mpmath at 50 digits: 243 points of the densities with
  every partial derivative, the moments and quantiles of 41 laws, and seven von Mises laws.
  `distributions.json` holds fifteen more of Stan Math's test directories: 33 laws.
- `reference/build_continuous_family_fixtures.py` generates the first, and
  `reference/regenerate.sh` runs it.
- **`scripts/check-unique-names.py`**, run in CI: no two modules may define the same top-level
  name. The compiler cannot see such a pair, and a program with both on its classpath fails with
  `NoSuchMethodError`.

Differs from Stan

- **Five densities have a value where the expression Stan Math writes has none in a double**:
  `expModNormal` and `skewNormal` far in a tail, where an `erfc` underflows; `logLogistic` and
  `paretoType2` where a power or a quotient overflows; and `vonMises` keeps its digits at a
  high concentration. `expModNormal(1 | 0, 1, 100)`, a Gaussian of scale 1 with an exponential
  of mean 0.01, is -1.409; the expression gives `-Inf`.
- An infinite variate has no density, `-Inf`, for every family. Stan throws for some.
- Every parameter must be finite and every scale positive, as for the earlier laws (D-24).
- The skew double exponential's `tau` is strictly between 0 and 1. Stan accepts both ends,
  where the function is `-Inf` everywhere.

Found

- **Stan Math's test of `von_mises_lpdf(pi/3 | pi/6, 1e-8)` asserts the density at no
  concentration**, 8.7e-9 from the density, inside its own tolerance of 1e-8. mpmath's value is
  asserted instead.
- **The partial derivatives of these densities are held where the square of every argument is
  a double**, between 1e-150 and 1e150. The tape's derivative of a quotient divides by the square
  of the divisor, which leaves the doubles before the divisor does. The values are held
  everywhere. The division is unchanged: that is a decision for the maintainer (D-187).
- **A law named `Pareto` met the object named `Pareto` in the diagnostics.** Each module passed
  its own tests, and the whole suite stopped at `Loo.psis`. The law was renamed before any commit,
  and the check above added.
- **The first run of the mutations left 21 of 122 standing.** The reference weighed two
  densities by terms that cancel, a test helper held nothing against an infinity, and several
  edges had no point. The reference now weighs each density by the way of writing it that
  cancels least, and sixteen points and nine tests were added. Of the 122 mutations of the last
  run four stand, and none changes a value that a test could hold (`docs/validation.md`).

### Continuous integration is green again (7 December 2026)

Fixed

- **A name that a test never used failed CI on five pushes in a row**, from 6 December, at the
  Test step. CI makes compiler warnings fatal and a local build does not, so every local check
  had passed. The name is gone (`PowerScalingSuite`), and nothing else was failing: the steps the
  failure had skipped pass too (D-186).

Changed

- **`GITHUB_ACTIONS=true sbt Test/compile` joins the commands to run before every commit**, in
  CLAUDE.md: the tests compiled with CI's flags.

### Mirroring the rest of Stan, phase 2 part 3: the hypergeometric functions, each with its derivatives (7 December 2026)

Phase 2 is complete with this part.

Added

- **`hypergeometric1F0`, `hypergeometric2F1`, `hypergeometric3F2` and `hypergeometricPFq` on
  `Real[A]`**, Stan's `hypergeometric_1F0`, `hypergeometric_2F1`, `hypergeometric_3F2` and
  `hypergeometric_pFq`, each with its partial derivatives in every parameter and in `z`. They are
  also free functions in `syntax`, and their `Double` values are in `Special` (D-185).
- **Written from DLMF chapters 13, 15 and 16; nothing is ported.** Stan takes the values from
  Boost. Here one series is carried in two doubles, with the derivative in each parameter by one
  more pass of the same recurrence. `2F1` is continued below 0 by Pfaff's transformation and
  summed at 1 by Gauss's formula, with its log-gammas in two doubles; `1F1` has Kummer's
  transformation. Where more than one way is open, the one whose terms cancel least is kept.
- **Each pass carries a bound on what rounding left in it, and an output the bound cannot vouch
  for is `NaN`**, never the digits that are left: in practice, a series whose terms cancel by
  more than about ten digits.
- **`scalar_functions.json`** gains ten entries at 169 points, and
  **`HypergeometricConventionsSuite`** holds the domains, the edges, the closed forms and the
  identities between two ways of computing.

Differs from Stan

- A series that ends is summed at every `z` and for every `p` and `q`. Stan's
  `hypergeometric_pFq` refuses `p > q + 1` away from 0 and `p = q + 1` beyond the unit circle.
- `1F0` is given for every `z < 1`, where Stan stops at `|z| < 1`.
- Outside the domain the result is `NaN`, and at 1 the limit: `2F1` with `c <= a + b` is infinite
  there, with the sign of its growth. Stan throws.
- **`3F2` and `pFq` with `p = q + 1` are `NaN` on the unit circle unless the series ends.** Stan
  gives `3F2` a value at 1 where `b1 + b2 > a1 + a2 + a3`. The sums a beta-binomial distribution
  function needs end, and are given; the beta-negative-binomial's does not end, and phase 4 will
  need a method for it.

Found

- **Gauss's sum from four log-gammas in one double is 2.2 times its bound off** where the function
  is near 1 and a lower parameter is 12: the log-gammas are formed in two doubles.
- **The digamma next to a pole needs the distance to the pole from both doubles of `c - a`**: from
  one, a derivative at 1 was 2.1 times its bound off on the development grid.
- **A transformation known to have only positive terms can still fail**: its series overflows
  before its factor brings it back. The other ways are then tried.
- **A mutation showed that the value could depend on whether the partials were asked for**: where
  the preferred way could not vouch for a partial, the value was taken again from the best of all
  the ways. No point was found where the two differ, and the rule now keeps the first value by
  construction.

### Mirroring the rest of Stan, phase 2 part 2: the Bessel functions, each with its derivative (6 December 2026)

Added

- **`besselFirstKind`, `besselSecondKind`, `modifiedBesselFirstKind`, `modifiedBesselSecondKind`
  and `logModifiedBesselFirstKind` on `Real[A]`**, Stan's `bessel_first_kind`,
  `bessel_second_kind`, `modified_bessel_first_kind`, `modified_bessel_second_kind` and
  `log_modified_bessel_first_kind`. The four of integer order carry their derivative in the
  argument, and the logarithm of `I_v` its derivatives in the order and the argument. They are
  also free functions in `syntax`, and their `Double` values are in `Special` (D-184).
- **Written from DLMF chapter 10; nothing is ported.** Stan takes the four of integer order from
  Boost, and its `log_modified_bessel_first_kind` is derived from Boost. Each function changes
  method where the one before stops being the accurate one: Miller's recurrence, Neumann's
  series, Hankel's expansion with its angle in two doubles, a forward recurrence in two doubles,
  the ascending series, the uniform expansion in the order with its exponent in two doubles, and
  the trapezoidal rule for `K_0` and `K_1`.
- **`scalar_functions.json`** gains the five functions at 288 points, and
  **`BesselConventionsSuite`** holds their domains, edges, symmetries, half-integer orders and
  the Wronskians across every change of method.
- `reference/build_debye_polynomials.py` generates the uniform expansion's polynomials exactly.

Differs from Stan

- At 0, `Y_n` is `-Inf` and `K_n` is `+Inf`, with the derivatives of those limits, where Stan
  throws; below 0 they are `NaN`. `log I_-1(0)` is `-Inf`, since `I_-1 = I_1`, where Stan returns
  `+Inf`.
- The derivative of `log I_v` in the order is computed at every order, 0 and 1 included.

Found

- **The derivative at an extremum of `J_n` or `Y_n` of order above about 13 is beyond D-181's
  bound**, by up to 1.44 times on the development grid and up to 8 in a prototype at orders to
  300: there the bound is a fraction of one unit of roundoff of the amplitude. The values hold
  everywhere. The tolerance was not widened (D-184).

### The gradient again: each exponential once, with no number moved (6 December 2026)

Every value, gradient, draw and node count is the same to the last bit (D-174, D-183). The work
is on the branch `faster-gradients`, fast-forwarded to `main` first.

Changed

- **Neighbouring categories of an ordered logistic share the exponential and the logarithm of
  the cut point between them**, and every category at once reads each cut point once. The
  triangle model's gradient: 149 µs before, 107 after at one group; 585 µs before, 434 after at
  four. Its NUTS chain: 2.09 s before, 1.56 after.
- **A cell of the Bernoulli and binomial logit sums takes one exponential and one logarithm** on
  the tape. The gradient of `dogs`: 76 µs before, 65 after.
- **`LogExp.logSumExp` no longer boxes.** `Loo` on 4 000 × 200: 128 ms before, 118 after, with
  116 MB less allocated.

Added

- `ModelGradientBenchmark.gaussianMixtureGradient`, and bit-for-bit tests of each change against
  the public functions it stands for or its definition written out.

Found

- **The first pass misread its profile.** The "quarter of the samples in boxing" of the triangle
  model's gradient was not boxing: the recording holds no boxed double, and names a frame a
  gradient never runs. `docs/validation.md` and D-174 carry the correction.
- **Three changes kept every bit and were taken out**, because no benchmark gained from them:
  one exponential per logistic node of the tape, the shared cut points written as a recursion,
  and `vectorOf` writing the tape's own array. A node's index boxed once was measured in a copy
  and loses time (D-183).

### Mirroring the rest of Stan, phase 2 part 1: the incomplete gamma and beta, with their derivatives (6 December 2026)

Added

- **`gammaP`, `gammaQ`, `incBeta` and `invIncBeta` on `Real[A]`**, Stan's `gamma_p`, `gamma_q`,
  `inc_beta` and `inv_inc_beta`, each with its partial derivatives in every argument, the shapes
  included. They are also free functions in `syntax`, and their `Double` values are in `Special`
  (D-182).
- **The derivatives in the shapes are written from DLMF chapters 8 and 15**, not ported from Stan
  Math, and hold to a few units of roundoff (maintainer's decision). Stan's hold to 1e-10, and its
  `gamma_p` gives a zero derivative in the shape beyond `z / a = 10`. For the beta, the side and
  the method are chosen by measuring each sum's cancellation: the series, DLMF 8.17.7's series for
  a shape below 1, or the contracted fraction of DLMF 8.17.22. The prefixes carry their exponents in
  two doubles.
- **`scalar_functions.json`** gains the four functions at 203 points, written from each
  tail's own definition at 50 digits. **`IncompleteConventionsSuite`** holds their domains, their
  ends, five closed forms, the identities `P + Q = 1` and `I_x(a, b) + I_(1-x)(b, a) = 1`, and the
  inverse's bracket.

Changed

- **`inc_beta`'s value where a shape is 10 or more** comes from the same evaluation as its
  derivatives, not from Commons Numbers. Commons Numbers, SciPy and Stan all use Boost's `ibeta`,
  which loses up to 1.9e5 units of roundoff near the mean of a small shape and a large one; this
  value holds within the bound at every point tried.
- **Appendix A** maps the four names, and phase 2's planned list loses them.

### Mirroring the rest of Stan, phase 1: the scalar functions, with their derivatives (6 December 2026)

Added

- **Stan's scalar functions on `Real[A]`, each with its derivative**, and as free functions in
  `syntax`: `abs`, `fmin`, `fmax`, `fdim`, `fmod`, `step`, `intStep`, `floor`, `ceil`, `round`,
  `trunc`; `square`, `inv`, `invSqrt`, `invSquare`, `cbrt`, `hypot`, `exp2`, `log2`, `log10`,
  `log1m`, `lmultiply`, `fma`, `ldexp`; the thirteen trigonometric and hyperbolic functions with
  `atan2`; `erf`, `erfc`, `invErfc`, `phi`, `phiApprox`, `invPhi`, `stdNormalLogQf`, `invCloglog`,
  `logInvLogitDiff`, `logMix` (two densities, or two vectors), `binaryLogLoss`, `logit`,
  `log1mExp`, `logDiffExp`; `tgamma`, `digamma`, `trigamma`, `lmgamma`, `beta`, `lchoose`, the
  falling and rising factorials and their logs; `lambertW0`, `lambertWm1`, `owensT`; and on a
  vector `mean`, `variance`, `sd`, `prod`, `min`, `max`, `norm1`, `norm2`, `dotSelf`,
  `squaredDistance`, `distance`, `logSoftmax`, `softmax` (D-181).
- **`Special`** gains the `Double` values behind them: `erf`, `erfc`, `invErfc`, `tgamma`,
  `trigamma`, `lchoose`, `lambertW0`, `lambertWm1`, `owensT`, `stdNormalLogQf`, and
  `choose(n, k): Either[BayesError, Int]`, which returns an error value where Stan stops.
- **`ScalarFunctionsSuite`** holds every function's value and every partial derivative to mpmath at
  50 digits — 76 functions at 385 points, written by
  `reference/build_scalar_function_fixtures.py` from their definitions — on `Double`, on the tape
  and on the dual-number oracle, and to central differences wherever those measure the derivative. **`ScalarConventionsSuite`** holds Stan's conventions at
  every kink, pole and edge of a domain.
- **Chapter 2** shows a model calling them: the eight schools with a contaminated-normal
  likelihood, through `logMix`.

Changed

- **Appendix A** maps the 72 names phase 1 planned, and maps `Phi`, `inv_Phi`, `digamma`, `logit`,
  `log1m_exp`, `log_diff_exp` and `softmax` to `Real`, where a model can call them; their `Double`
  forms stay in `Special` and `LogExp`.
- **Five functions keep digits Stan's formulas lose** — `inv_cloglog`, `log_inv_logit_diff`,
  `log_mix`, `log_falling_factorial`, `log_rising_factorial` — and `norm2` and `distance` are
  scaled so that they do not overflow; the values are Stan's functions', and D-181 says where each
  formula matters.
- **`NOTICE`** names what follows Stan Math: `lchoose` its `binomial_coefficient_log.hpp`, and the
  derivatives at kinks its `rev/fun` files.

Not done, and why

- **`pow(A, A)`**: an overload beside `pow(A, Double)` is ambiguous where `A` is `Double`, so it
  needs a name of its own, which is a naming exception for the maintainer to decide.
- **What Stan does and this phase does not** — element-wise forms on containers, `log_mix` over an
  array of vectors, matrix arguments, complex arguments, exceptions, derivatives beyond the first —
  is listed in appendix A, "Where a name here does less than Stan's", each with what to write
  instead.

### Mirroring the rest of Stan, phase 0: the hook, the notices, the accounting (6 December 2026)

Added

- **A hook for new scalar functions on `Real[A]`**: `primitive1`, `primitive2` and `primitiveN`
  take a function's value and partial derivatives and make one primitive of them in every
  interpreter — the value for `Double`, one node on the tape. `wantsPartials` lets a function whose
  derivative is costly skip it on the value-only path. The roadmap's seventy functions will come in
  this way (D-180).
- **`NOTICE`**, naming every file that follows Stan's or ArviZ's code and what it follows, and the
  Stan trademark. Every published jar — classes, sources, documentation — now carries `LICENSE`,
  `NOTICE` and the BSD-3 texts under `META-INF/`; `sbt checkNotices` fails when one is missing, in
  CI and before every commit (D-179).
- **Appendix A accounts for every function of Stan's**: the 584 names of the Functions Reference
  2.40, each mapped here, planned with its phase, or out of scope with its reason.
  `scripts/check-stan-coverage.py` holds it to the names, which
  `reference/extract_stan_function_index.py` extracts from Stan's documentation sources.

Changed

- **Appendix A's table** gained the rows of what existed without one — `exp`, `log`, `sqrt`,
  `pow`, `sum`, `identity_matrix`, `lkj_corr_lpdf`, the 21 generators, the transforms'
  `_unconstrain` and `_jacobian` — and names the Cholesky-correlation transform by the language's
  name, `cholesky_factor_corr_constrain`.
- **`check-stan-names.py` requires the owner to define the member**: a row naming `Cdf.normal` no
  longer passes because `LogDensity` has a `normal`.
- **The README's licence section** covers ported code, not only copied data. CLAUDE.md states what
  may be ported and what never.

### The globe, worked through, in appendix D (6 December 2026)

- **Appendix D ends with the book's opening experiment**, a tossed globe, on twenty tosses invented
  for the page: estimated on a grid, by `quap` and by `ulam`, then read through `precisText`, `PI`,
  `HPDI` and `dens`, and carried forward with `sim` to the predictive for twenty more tosses. The
  experiment is the book's, by the maintainer's decision; the tosses, the code and the words are
  this library's (D-178).
- **`GlobeTossingSuite`** holds every number the page prints to the exact Beta(15, 7) posterior,
  with the page's own tosses, model, seeds and settings.

### A performance pass that moves no number: forecasting and scoring (6 December 2026)

Every quantile, score, widened ensemble and forecast is the same to the last bit (D-174,
D-177).

Changed

- **`ModelError.widen` and `Hierarchy.newGroup` read their draws as an array**, not by position
  from a list. On ten thousand samples: about 100 ms before, 3.2 after each; `ModelError.calibrate`
  over five scales and six dates, 105 ms before, 16.7 after.
- **`Ensemble.quantiles` sorts each period once** for every probability. Ten keys of 10 000 × 60
  at three probabilities: 808 ms before, 275 after.
- **`Crps.ensemble` sorts primitively, and `Backtest.run` sorts each forecast once** for its
  quantiles and its score. One score of 10 000 samples: 1.00 ms before, 0.41 after; a backtest of
  twenty-four dates, 47 ms before, 11 after.
- **A forecast computes a period's delay distribution once**, not once per event. A nowcast
  forecast of a thousand futures: 347 ms before, 253 after.

Added

- `ForecastBenchmark.newGroup`, and bit-for-bit tests of each change against its definition
  written out or the public functions it stands for.

### A performance pass that moves no number: after the fit (5 December 2026)

Every diagnostic, summary and weight is the same to the last bit (D-174, D-176).

Changed

- **Power scaling reweights each component once**, not once per parameter, and sorts each
  parameter's sample once for its four distances. `PowerScaling.analyse` on a fit of the eight
  schools: 316 ms before, 34 after.
- **A summary row computes its four convergence statistics together**: the chains split, checked,
  ranked and sorted once. `Summary.of` on a fit of the eight schools: 171 ms before, 49 after.
- **The rank normalisation and Pareto smoothing order their draws with a primitive sort**, and
  keep the permutation a stable sort gives. `rhatRank` on 4 × 1 000 draws: 6.6 ms before, 1.7
  after; `Loo` on 4 000 × 200: 425 ms before, 127 after.
- **The FFT computes a stage's twiddle factors once**, from the same angles. `mcseMean` on
  4 × 1 000 draws: 0.92 ms before, 0.46 after.

Added

- Bit-for-bit tests of the FFT against the butterfly written out, of the stable order and sort
  against `sortBy` and `List.sorted`, of every summary row against the public statistics, of
  `analyse` against `sensitivity` per parameter, and of the sensitivity and the smoothed tail
  against their definitions written out in the suites.

### A performance pass that moves no number: the fitting path (5 December 2026)

Every value, gradient, draw and node count is the same to the last bit (D-174, D-175).

Changed

- **The vectorised primitives of the reverse mode no longer box.** `sum`, `logSumExp`, the
  Poisson, normal, Bernoulli and binomial sums, `dot` and `cumulativeSum` add in the same order
  from the same start. An AR(1) gradient: 145 µs before, 122 after.
- **Log-factorials come from a table** of what `lgamma` returns, for every Poisson term.
- **A leapfrog state's velocity is computed once**, for the criterion and the energy alike. A
  NUTS chain on the eight schools: 20.0 ms before, 15.8 after on a dense metric; 12.2 ms before,
  10.2 after on a diagonal one.
- **A Gaussian draw is one step on the seed**, shared by the `State` interpreter and `Batch`. A
  momentum of dimension 50: 25.3 µs before, 14.6 after.
- **`Mcmc.row` writes each block into its place**, without the map of named values, wherever the
  names are unique. `Mcmc.draws` on a fit of the eight schools: 2.41 ms before, 1.53 after.
- **The triangle model finds its visible cells once**, when it is built. Its NUTS chain at one
  group: 2.30 s before, 1.97 after.

Added

- `ReversePrimitivesSuite` and `RowSuite`, and bit-for-bit tests of the log-factorials, the
  polar method, the leapfrog's arithmetic and the triangle model's likelihood written out.
- `DiagnosticsBenchmark.drawsOfEightSchools`.

### A performance pass that moves no number: the measurements (5 December 2026)

Nothing in the library changes here. The pass that follows may not move a value, a gradient, a draw
or a score by one bit (D-174), and this is what it is measured against.

Added

- **Four benchmark classes**: `ModelGradientBenchmark` (the gradients of the eight schools, `dogs`,
  the Gaussian process and a reporting-triangle model at one and four groups), `NutsBenchmark`
  (fixed-seed chains on a diagonal and a dense metric, and a momentum), `DiagnosticsBenchmark`
  (the four convergence statistics, `Summary.of`, power scaling, `Loo`) and `ForecastBenchmark`
  (quantiles of an ensemble, `Crps`, a backtest, `ModelError.widen` and `calibrate`, a nowcast
  forecast). They time only models a suite checks.
- `DelayCountFixtures`, the synthetic grid of `DelayCountSuite`, shared with the benchmarks, and a
  test of its four-group form against the dual-number oracle.
- The baseline of all thirty-six benchmarks, with their allocations and a profile of where the time
  goes, in `docs/validation.md`.

### The rank normalisation in one sort (1 December 2026)

Changed

- **`Convergence.rankTransform` costs a sort, not the square of the sample.** The ranks are the
  same doubles, so `rhatRank`, `essBulk` and every summary are unchanged to the last bit. One call
  on 2 400 draws: 44.9 ms before, 2.8 ms after; on 16 000: 3 956 ms before, 8.8 ms after. A summary
  calls it three times per parameter.

Fixed

- **`Convergence.rankTransform` threw on a draw that was not a number** — `NoSuchElementException`,
  from a file that promises `NaN`. Nothing in the library could reach it, since the statistics
  refuse a sample that is not finite before ranking it; a caller could. Every draw of the
  transform is now `NaN` (D-173).

### Two costs taken out of the gradient (1 December 2026)

Nothing here changes a number: every value, every gradient and every draw of every chain is what it
was, to the last bit, and the suites say so.

Added

- **`Reverse.presized(f, at)`**: `f`, remembering how long its tape was at `at`, so that its next
  tapes start that long instead of doubling from thirty-two edges inside every gradient. Two
  integers in an immutable value; every gradient still writes a tape of its own. The length is a
  start and not a limit.

Changed

- **The library's own chains size their tape where they start**: `Mcmc.runNuts`,
  `Mcmc.runNutsGenerative`, the chain behind `Init.PriorMedian`, `Sampler.chain` and `Sbc`. One
  more reading of the target per chain. A caller who drives `Mcmc.run` on a target of their own
  sizes it with `Reverse.presized`.
- **The delay components check their cut points once a month, not once per delay.**
  `OrderedLogitDrift` and `OrderedLogitDriftByGroup` ask the ordered logistic for every delay at
  once; the checks used to grow with the square of the number of delays and, at twenty-four of
  them, cost more than the distribution. The tape is the same nodes in the same order.
- `LogDensity.orderedLogistic` no longer builds a list of the cut points to check them.

Measured on `ar1PoissonOrdinal` with 24 delays, value and gradient, on one thread: 388.5 µs before,
**239.9 µs** after. Its value alone, at 12 delays: 73.0 µs before, 51.3 µs after
(`docs/validation.md`).

Added to the benchmarks: `DelayGradientBenchmark`, the triangle model delay by delay, at once and
on a sized tape, at 12 and 24 delays.

Found and recorded, not changed here: the rank normalisation of the diagnostics is quadratic in the
number of samples (the entry above), and the reverse mode keeps ten digits rather than twelve
where two cut points are a millionth apart.

### The stress failure, fixed at the cause (13 November 2026)

Added

- **`Init.Uniform(radius, attempts)`**: draw several candidate starting points and keep the one with
  the highest log density. One attempt is the default and is Stan's behaviour — a single draw,
  consuming the same randomness — so every existing fit is unchanged and every Stan conformance case
  is untouched.
- `Mcmc.uniformStart`, the same rule against a `DiffFn` rather than a `Model`, so a caller holding a
  ported target shares one implementation with `startingPoint`.
- `-Dbayes4s.seed=<n>` pins the root seed of the posteriordb suite in stress mode. Diagnosing the
  9 November failure meant reading the seed out of a test's name and hand-editing a suite.

Fixed

- **The scheduled stress run's `arma-arma11` failure.** It was never a sampler fault: the error
  recursion's feedback term carries `theta`, so a uniform start outside `|theta| < 1` sends the log
  density to -1e30 and beyond, the step-size search collapses to 1e-50, and the adapted step reaches
  1e-8 — too small for the chain to escape. Measured over twelve seeds, a single draw lost **16.7 %
  of chains**; four candidates lost none, and the exact seed that failed in CI now passes all nine
  posteriors. The fit also runs ten times faster, because the trapped chains had been spending their
  whole budget at the maximum tree depth.

Three other designs were implemented or measured and discarded, each for a reason recorded in
`docs/design.md`: restarting a chain detected by tree-depth saturation **caught only one of the two
trapped chains**; the adapted step size relative to the initial one does not separate the chains
that fail from the ones that recover; and restarting whatever disagrees with the majority would
delete a genuine minority mode.

### Phase 13 — the optional `rethinking` façade (12 November 2026)

Added

- **Module `rethinking`**, its own artefact: the names McElreath's R package uses, over this
  library's functions. `quap`, `ulam`, `precis`, `extractSamples`, `extractPrior`, `link`, `sim`,
  `ensemble`, `PI`, `HPDI`, `WAIC`, `PSIS`, `compare`, `coeftab`, the helpers, the densities
  `dgampois`, `dbetabinom`, `dordlogit`, `dzipois`, `dstudent`, `dmvnorm2`, `dlkjcorr`, and the
  figures `dens`, `shade`, `postcheck`, `traceplot`, `trankplot` and the `precis` plot.
- **It adds no statistics.** `precis` is asserted *equal* to `Summary.of`, `PSIS` to `Loo.psis`,
  and `compare` to agree with `Loo.compare` about the ranking and the gap. The book's 89 % interval
  default lives in this module only.
- `Optimize.lbfgs` and `Optimize.hessian`: limited-memory BFGS, and the curvature by central
  differences of the gradient, checked against dual numbers applied to an analytic gradient.
- `LogMass.zeroInflatedPoisson` with its sampler, and `LogDensity.lkjCorr` — the LKJ density on a
  correlation matrix, checked against Stan's own `lkj_corr_test.cpp`.
- Manual appendix D, for readers of the book: every name, what it calls, and the two places the
  vocabularies genuinely differ.
- `scripts/check-rethinking-origin.py`: the module is written from the package's **documentation**,
  never from its GPL source, and CI refuses the traces a translation would leave — no R in the
  module, none of the package's dataset names anywhere in the repository, a stated provenance.

Changed

- **`Intervals.hpd` is now `coda::HPDinterval` exactly**, which §5.13 asks for: the interval spans
  `round(n × mass)` gaps, with R's half-to-even rounding. A behaviour change of one order
  statistic; the whole diagnostics suite passes unchanged.

Confirmed with R

- Both values the reference marks `confirm_with_R` are now settled, by running `coda` 0.19.4.1 and
  `loo` 2.10.1 under R 4.6.0 and comparing numbers — `reference/confirm-rethinking-with-r.R`.
  `coda::HPDinterval` reproduces all nine reference intervals **to the last bit**; its index rule is
  `round(n × prob)` with half-to-even rounding, proved by the case where `n × prob` is exactly
  500.5 and coda spans 500 gaps; and its tie-break is the first window, which this library's also
  is. `loo::waic` reproduces the criterion, the penalty and the standard error exactly, and only
  the `n - 1` variance does — which is what this library computes. Both behaviours are now pinned
  by tests rather than assumed.

### Phase 12c — the Scaladoc, with examples that compile (12 November 2026)

Added

- **A worked example on every entry point of the API**: 47 of them, 105 methods, each showing how
  the methods are actually called. The Scaladoc existed and CI built it, but it had two code blocks
  in the whole library and no examples at all.
- **The examples are compiled.** `-snippet-compiler:compile` type-checks every fenced block in a
  doc comment against its own module's classpath, so an example that stops compiling fails
  `sbt doc` exactly as a manual example that stops compiling fails `docs/mdoc`.
- `scripts/check-scaladoc.py`, with `docs/scaladoc-examples.csv`: every entry point has an example,
  and the example names the methods it is supposed to show. It also **refuses `@example`**, where
  the snippet compiler does not look — a block there renders beautifully and is never compiled.
- A doc comment for `RunSettings`, which had none at all and is constructed on every fit.

Fixed

- Six of the 47 examples contained an error that only compiling them caught: a `Monad` never
  imported, `LogDensity` used from a module that does not depend on it, `ValueAndGradient` written
  as a tuple, `Ar1TrendParams` given field names it does not have, and a `DelayCountData.empty`
  that does not exist.

### Phase 12b — the manual made teachable (7 November 2026)

Added

- **[The ideas, in plain words](docs/manual/the-ideas.md)**: a page with no code in it, for a reader
  who does not already know what a posterior is, why a sampler needs warmup, what a divergent
  transition means, why a prior cannot say nothing, what shrinkage is, what a reporting delay does
  to a count series, or why percentiles are computed last.
- **Appendix E, every knob**: every parameter block, constraint, density family, settings field,
  `Init`, rate and delay component, figure, scoring function and effectful entry point — each with
  one line saying what it is for, and **checked against the sources name by name**, so a twelfth
  constraint cannot be added without documenting it.
- Chapter 0 now glosses every unfamiliar token in its first model, and chapter 1 opens with the
  seven words every example uses — `Real[A]` and `.lift[A]` demonstrated on their own before either
  appears inside a model. `.lift[A]` was used 48 times and explained once, in an appendix.
- Glosses where the manual previously assumed the reader: AR(1), ordered-logistic delays, the
  stationary distribution, non-centred parameterisation, Cholesky factors, the LKJ prior, the
  Bayesian bootstrap, and what `Ar1TrendHierarchical`'s argument actually means.
- Every numbered chapter now links the glossary where it first needs it, and CI checks that it does.
- Three reading paths in the manual's index: new to Bayesian modelling, coming from Stan, or here
  for the API.

### Phase 12 — the manual finished, and the site generated (7 November 2026)

Added

- **The manual as a site.** `sbt docs/tlSite` renders all eighteen pages with `sbt-typelevel-site`;
  CI builds it on every run and deploys it nowhere — publishing stays off, by decision.
- **Figures in the manual, drawn when it is compiled.** `Html.scripts` and `Html.embed` put a
  Vega-Lite figure into an mdoc page with required alternative text, so a chapter about a diagnostic
  shows the diagnostic: fourteen figures across eight chapters, all of them opened in Chromium in CI.
- `scripts/check-manual.py`: the mechanisable half of the manual's own checklist — every capability
  the library promises has an example, every `BayesError` is in appendix B, no example reaches for
  `.get`, no line is wider than a hundred columns, every chapter that should draw a figure does, and
  the README's quick start is a subset of chapter 0's compiled code.
- `examples.LibraryHistory`: the invented world arranged as a count model reads it — a censored
  grid, the delay shares, the exposure, the corrected counts, the book returns — with a suite of its
  own. Chapters 7, 8 and 11 are all set in it.
- Chapter 7 rewritten end to end on the invented world, with corrected counts, a forecast, a report
  by quarter and books returned later; chapter 10's pitfalls completed; chapter 11 extended with
  robust scale priors, multilevel logistic regression and empirical against full Bayes; appendix C
  given its Metropolis example; chapter 0 finished with a real summary table and a trace.
- A rewritten README and manual index.

Fixed

- **Ten examples used `.toOption.get`**, which the manual's own rules forbid. They now handle the
  `Either`.
- **A figure that drew and then deleted itself**: Vega replaces its container's contents, so
  removing the fallback text afterwards removed the figure. Found by the browser, nothing else.
- Three claims in the prose that disagreed with the output beside them, including one that
  contradicted the plan's shorthand: with four groups, full Bayes is not always the wider of the
  two, and the manual now says why.
- Three links in chapters 2 and 10 that pointed at the manual's index instead of the chapter they
  named, found by laika's link validation.

### Phase 11b — the plots (7 November 2026)

Added

- Module `plot`: `Plot`, a small algebra of layers with a `Monoid`, compiled to a Vega-Lite
  specification by `VegaLite.spec`. A figure is a **value** — comparable, testable, and rendered by
  nothing in this library.
- `Catalogue`: the fifteen figures a Bayesian workflow needs — trace, trank, autocorrelation,
  energy, pairs, density, interval, model comparison, Pareto shape, posterior predictive, PIT,
  simulation-based calibration, prior sensitivity, fan chart, shrinkage. Finite on purpose: when one
  is nearly right, `VegaLite.raw` hands over the JSON rather than growing an option.
- `VegaLite.concat` for a grid and `Plot.facet` for panels, the latter hoisting its data so that
  Vega-Lite's facet operator can read it — a bug the committed schema caught before a reader saw an
  empty panel.
- `Html.page` and `Html.report`: a page of figures with pinned vega, vega-lite and vega-embed
  versions and an error box a smoke test can read.
- `Density`, `Ranks` and `Ecdf` in `diagnostics`: kernel densities with Silverman, Scott and
  Botev's ISJ bandwidths and reflection at a boundary, ArviZ's ordinal pooled ranks, and the
  **simultaneous** ECDF band of Säilynoja, Bürkner and Vehtari — which covers 95 % of curves where
  the pointwise band covers 83 %.
- `PlotFile` in `effect`: `writeHtml`, `writeReport` and `writeJson`. The only part of drawing a
  figure that is an effect.
- Module `examples` with `FictionalWorld`: an invented lending library in four invented cities whose
  membership applications arrive at an AR(1) rate, are processed after a delay, bring a member who
  borrows books, each returned after a while. Its unit of time is the month, so a history can be
  handed to `nowcast`'s count model unchanged.
- `CatalogueDemo`: the whole catalogue on that world, as a **pure function of its settings** —
  which is why the suite validates all sixteen figures of the real page against Vega-Lite's schema,
  and why CI can build the same page in seconds.
- `scripts/smoke-plots.mjs`: Chromium's opinion of the page, in CI. Sixteen figures drawn, no Vega
  error. Never an image comparison.
- Manual chapter 12, *Plots*.

### Phase 11 — the effectful edge (7 November 2026)

Added

- `RefRng`: the randomness algebra over a `Ref`, running the **same pure programs** the `State`
  interpreter does rather than reimplementing the generators — so the two cannot drift, and the
  suite proves it over interleaved longs, uniforms and normals.
- `Sampler`: chains as `fs2` streams and chains on separate fibres. **A four-chain fit in `IO`
  equals `Mcmc.runNuts` on the same seed, value for value**, because chain `c` is driven by its own
  generator at `seed.fold(c)` and cannot depend on the scheduler. Cancellation lands between
  iterations; a hundred thousand samples cancelled after 100 ms stops in under two seconds.
- `PosteriorCsv`: CmdStan's CSV on and off the disk through `fs2.io.file`, one file per chain as
  CmdStan writes them. Asking to write a whole fit to one file is refused rather than truncated to
  its first chain.
- `BacktestRunner`: the loop phase 8 left out, as a stream — taking two rows costs two refits, not
  twenty, which is the only property that distinguishes it from a list.
- `Mcmc.begin`, `Mcmc.step` and `Progress` in `inference`, with **`run` rewritten as a fold over
  them**: one implementation of the warmup schedule, so a streamed chain and a folded one cannot
  disagree. The whole existing suite passed unchanged, fixed seeds and all.
- `Mcmc.row`, so one place knows how an unconstrained point becomes a named row.
- The `IO` half of chapter 3 and the file half of chapter 9.
- 20 tests, for 540 in all. Eleven mutations, every one detected.

Fixed

- **A CmdStan file with a header and no rows parsed into an empty posterior.** A truncated file or a
  mistyped path that happens to exist looks exactly like that, and every statistic from the result
  came back `NaN` with nothing to say why. `StanCsv.parse` now refuses it; the stan-io suite passed
  unchanged, since a real file always has at least one row.

Found

- **A mutation inside the shared loop is invisible to the test that the two interfaces agree.**
  Since `run` is a fold over `step`, breaking `step` breaks both identically. What caught it was
  phase 4's own assertion that the adapted step size brackets its target — the argument for keeping
  external references and not only internal consistency checks.

### Phase 10 — the group structures (6 November 2026)

Added

- `Ar1TrendHierarchical`: levels and trends drawn around their population's own, with the AR(1)
  wobble shared. One population is the partially pooled case; two is the structure §5.10 asks for,
  where each has its own level and trend and what they share is the spread above them. **Centred and
  non-centred are a flag**, not two models — the suite asserts both that the rates agree and that
  the priors differ.
- `LocalLevel`: a random walk, no trend. Its projection is flat in expectation with a spread that
  grows as the square root of the horizon, asserted over 20 000 seeds at eight horizons.
- `OrderedLogitDriftByGroup`: one reporting speed per group, drawn around a common one.
- `Forecast.byGroup`: every group simulated **inside the same future**, from one sample from the
  posterior, so what the groups share stays shared. The per-group ensemble summed sample by sample
  equals the forecast of the total, exactly.
- `ModelError.calibrate` and `widen`: the error scale chosen by grid search on dates already past,
  with the scoring rule as an argument. On forecasts that are certain and observations that are
  not, it recovers the scale the observations were generated with — because the score is proper.
- All eight combinations of components calibrated.
- The group section of chapter 7 and the worked model comparison of chapter 8.
- 26 tests, for 520 in all. Twelve mutations, every one detected.

Fixed

- **A rate component threw.** `Ar1Trend.logRate` indexed its wobble by month without checking there
  was an innovation for it, so asking for a rate beyond the data raised an exception rather than
  returning a value — in place since phase 9, and found by writing a manual chapter that asked
  exactly that. All three rate components are now total in their time axis and in their group.

Found

- **The predictive score cannot separate a trend from a random walk** on this family of data.
  Measured across three trend strengths and two horizons, the ratio of their mean CRPS ran from
  0.990 to 1.002, and at the longer horizon the walk was marginally ahead twice — on data the trend
  component generated. Chapter 8 reports that, and says what does separate them: the parameter, not
  the forecast.
- **A mutation that cuts a hyperparameter out of the model is invisible to calibration.** Giving the
  group offsets a constant prior scale instead of the fitted one severs the only link between
  `sigmaCut` and the likelihood, so its posterior becomes its prior — and ranks drawn from the prior
  are uniform by construction. Only an exact test of the prior catches it.

### Phase 9 — the nowcasting models (6 November 2026)

Added

- `RateComponent` and `DelayComponent`, the two interchangeable pieces a count model is assembled
  from, with `Ar1Trend` — a level, a trend and an AR(1) wobble started from its **stationary**
  distribution — and `OrderedLogitDrift`, an ordered-categorical delay whose cut points drift with
  time. Trying a different story means passing a different component.
- `DelayCountModel`: `y[m, k] ~ Poisson(lambda[m] p[m](k))` over the **reported cells only**, with
  its generative part, its derived rate, and a gradient checked against the dual-number oracle.
- `Checks.priorPredictive` and `posteriorPredictive` with `PredictiveSample`, whose statistic is the
  number of reports that *arrived* in each period — the diagonal of the grid — because creations in
  the recent months are what nobody has seen.
- `Forecast.run`, assembling the rate's projection, the delay's drift, a Poisson thinning, a
  bootstrap pool, a `SizeModel` and a contribution rule, with a partial first period and `perDraw`.
- `GammaPoissonShrinkage` (empirical Bayes, the dispersion by maximum marginal likelihood) and
  `GammaPoissonHierarchical` (the same model with the dispersion sampled and the rates integrated
  out), plus `LogNormalTrendRegression` for sizes that trend and depend on how late they arrived.
- `Mcmc.draws`, the bridge from a fit's chains to named constrained values — which nothing had,
  meaning `StanCsv.render` had been uncallable on a fit since phase 5.
- A NumPyro reference posterior for the whole assembly, written by
  `reference/build_nowcast_reference.py`: all 34 parameters, the 24 monthly rates included, agree
  within 4 combined MCSE.
- Chapters 5 and 7 of the manual, *Checking a model* and *Nowcasting step by step*.
- 38 tests, for 494 in all. Nineteen mutations, every one detected.

Fixed

- **An unbounded dispersion froze a chain.** `GammaPoissonHierarchical` let `alpha` run to 3e21,
  where the step-size adaptation collapsed to `10^-32` and the acceptance statistic became `NaN`;
  the fit then reported two chains in different universes and the comparison came out as nonsense
  rather than as a failure. `alpha` is now bounded four orders of magnitude above what the data can
  identify and seven below where the arithmetic fails — and the fit went from 1:47 to 1 second.

Found

- **A uniform prior on an AR(1) persistence costs 173 divergent transitions in 32 000**, against one
  with a Beta(2, 2) on `(phi + 1)/2`. The Beta's density is proportional to `1 - phi²`, which
  exactly cancels the stationary scale's blow-up at a unit root. Measured while writing the
  reference, and adopted in both implementations.
- **The negative binomial's gradient degenerates for a huge shape.** The value converges to the
  Poisson limit to the last bit, but the derivative with respect to `log alpha` has the wrong sign
  by `alpha = 1e13` and is a constant `-2.0` beyond it. Reported with the measurement rather than
  fixed: it is phase 2's adjoint, and a wrong constant gradient is worse than a wrong value because
  the sampler follows it.
- **A mutation that removed the whole point of the full Bayesian fit survived the statistical
  tests.** Dropping the uncertainty about the dispersion from `theta` changed nothing the suite
  measured, because the suite asserted agreement where the term is negligible. The fix is an exact
  test — the law of total variance on four hand-chosen values — rather than a better statistic.

### Phase 8 — scoring a forecast (6 November 2026)

Added

- `Crps`: the continuous ranked probability score in both of its forms — `ensemble`, sorted and
  `O(n log n)`, and `energy`, the `O(n²)` definition — matched against properscoring at 1e-12, with
  the tied case exact to the bit. The `1/n²` estimator, which is what the published numbers use;
  the unbiased `1/(n(n-1))` one is a different number and the scaladoc says so. A closed form for
  the Gaussian case, checked against 200 000 draws.
- `Calibration`: the probability integral transform with ties counted as half, `bias` on
  scoringutils' convention, Winkler's interval score, coverage, the transform histogram and its
  chi-squared statistic. The interval score is asserted against the sum of the two pinball losses,
  written independently.
- `Backtest`: scores a sequence of forecasts, one row per date, taking each interval from the
  forecast's own quantiles — and a **moving-block bootstrap** for the uncertainty of a mean score,
  because scores on neighbouring dates are correlated and `sd/sqrt(n)` is too small.
- `Special.phi`, the standard normal cumulative function (Stan's `Phi`, the partner of `invPhi`),
  written through `erfc` so the left tail keeps its digits.
- Chapter 8 of the manual, *Scoring a forecast*.
- 19 tests, for 456 in all. Thirteen mutations, every one detected.

Found

- **The ordinary standard error of a mean score is wrong by a factor of several** when the scores
  are correlated, and the suite measures it: on an AR(1) run with `phi = 0.9`, where the true
  inflation is about 4.4, blocks of 40 recover more than 1.5 times the ordinary error while blocks
  of one — the ordinary bootstrap — see none of it.
- **An infinite sample makes the score `NaN`, not infinite.** Both terms diverge, so their
  difference is indeterminate; found by the totality test rather than reasoned out in advance.
- **The example in chapter 8 diagnoses itself**: coverage 1.0 against a nominal 0.9, a bias of
  essentially zero, and a transform statistic past the 0.1 % point — three readings saying the
  forecasts are centred correctly and far too wide, which the mean score alone would not have said.

Fixed

- **A flaky property test from phase 5**, which this phase's CI run exposed: the independent-draws
  check put all three effective sizes in a ±15 % band, derived from a formula that does not apply
  to a Geyer-truncated estimator, and failed about one run in seven. Enumerating all 400 seeds it
  samples from gives a minimum of 0.837 of the draw count, so the band is now ±20 %, and the six
  extreme seeds — including the 134 CI found — are pinned in a test of their own so they are
  checked every run rather than one run in forty.

### Phase 7 — simulating futures (6 November 2026)

Added

- `Ensemble[K]`: simulated futures aligned by sample from the posterior, with a
  `CommutativeMonoid` that is lawful across shapes, `total`, `regroup`, and `quantiles` —
  **computed at the end, never added.** The 90th percentile of a total is not the sum of its parts'
  90th percentiles, and the suite builds the case where the two cannot coincide.
- `Contribution`, `ContributionRule` and `SimulatedFuture`: what an event contributes, under a key,
  at an offset from the period it closes in. A contribution falling outside the run is dropped
  rather than clamped to the last period, which would bias the end of every horizon upwards.
- `Simulator` and `Simulator.run`: one future per sample, each from `seed.fold(i)`, so the result
  is a function of the seed and not of the order the futures are computed in.
- `Periods` and `Quarter`: a contiguous run of whole months, offsets and month names inverse on the
  run, and quarters taken from the calendar rather than counted in threes from the start.
- `Ar1.project` and `TrendScaling`: an AR(1) state carried forward, checked against the mean and
  variance its recursion implies at every horizon, and a multiplicative trend with its cyclic
  pairing of draws to futures stated and tested.
- `PoissonThinning` and `ReportingTriangle`: counts by creation period and delay, and an
  **arbitrary mask** over them with right censoring and left truncation as constructors. The
  exposure reproduces `F(c - 1 - m)` where that closed form applies, and corrected counts refuse to
  divide by an exposure below a stated visibility threshold.
- `BayesianBootstrap`, `TemplatePool` and `StratifiedPools`: Dirichlet(1, ..., 1) weights drawn once
  per future and held for the whole horizon, the alias method for drawing from them, pools per
  stratum with a minimum size and a fallback, and group-to-global mixing at `n/(n + k0)`.
- `ModelError`: the Gaussian term on the log rate.
- Chapter 6 of the manual, *Predicting*, with the pitfalls in one list.
- 60 tests, for 437 in all. Sixteen mutations, every one detected. No reference fixture: every claim
  is a closed form, a distributional property, a law, or a case worked out by hand.

Found

- **Holding the bootstrap weights over the horizon really does widen the futures**, and by enough to
  measure: the spread of 2000 futures' averages is over 1.5 times what redrawing the weights each
  period gives. Both are unbiased for the pool's mean, which is why this had to be measured rather
  than reasoned about.
- **`Ensemble`'s monoid is associative over the reals and not over `Double`.** The two groupings of
  a three-way sum land one ulp apart — 1.776e-15, exactly `ulp(10.0)` for the cells generated — so
  the published equality stays exact, the law check allows a few ulp, and the gap is asserted
  rather than hidden.
- **A multiplicative error term raises a mean by `exp(sigma²/2)`** while leaving the median alone:
  4.6 % at a sigma of 0.3. Asserted, documented, and deliberately not silently corrected.

### Phase 6b — multilevel models and model criticism (5 November 2026)

Added

- `PointwiseLikelihood`, a trait a model mixes in to offer its log likelihood one observation at a
  time, and `Loo`: Pareto-smoothed importance sampling for leave-one-out cross-validation, the
  shape parameter as its own diagnostic with the sample-size-dependent threshold, and `compare`,
  whose error of a difference comes from the pointwise differences rather than from the two models'
  errors. Matched against `az.loo` at 1e-6.
- `PowerScaling`: how far the posterior moves when the prior or the likelihood is raised to a power
  slightly either side of one, measured as a cumulative Jensen-Shannon distance over the samples
  you already have, with the four readings — neither sensitive, the data deciding, the prior
  deciding, prior-data conflict. Matched against `az.psense` at 1e-6.
- `Pareto`, shared by the two: the tail length, the empirical-Bayes fit of a generalised Pareto
  distribution, its quantile function, and the smoothing of a right tail.
- `Hierarchy.newGroup` and `newGroupCorrelated`, in `predictive`: the effect of a cluster that is
  not in the data, one per sample from the posterior, with each sample's location paired with its
  own scale. Checked against the closed-form `Gaussian(m, sqrt(s² + t²))` and against
  `diag(tau) L Lᵀ diag(tau)`.
- `Real[A].rowTag`, `matrixOf` and `rowsOf`: how a matrix of the interpreter's own scalar is built.
- A reference posterior with correlated varying effects — twelve clusters, an LKJ(2) prior, a
  reference of eight NumPyro chains — because posteriordb has none. All six parameters inside
  posteriordb's own acceptance rule, `rho` and a scale pressed against zero included.
- Simulation-based calibration on two more models: the correlated effects reduced to six clusters,
  and a multilevel logistic regression. Eighteen parameters calibrate at the 0.1 % level.
- Chapter 11 of the manual, *Multilevel models*, and the model-criticism half of chapter 4.
- 23 tests, for 377 in all — 20 fast and 3 slow. Thirteen mutations, one per component and one for
  each defect below.

Fixed

- **A matrix parameter was an array of objects at run time.** `ParamSpec.matrix` and
  `ParamSpec.choleskyCorr` built their rows where the compiler cannot know that a row of `A` is an
  array of doubles, so any model with a matrix parameter crashed with a `ClassCastException` the
  first time it was read at `Double` — in `pointwise`, in `derived`, in predictive simulation —
  while being perfectly correct for gradients. The nine ported posteriors never noticed because
  they are only ever read generically.
- **Simulation-based calibration could not rank a derived quantity.** A quantity named by the
  generative part but computed rather than declared had no column among the posterior samples, so
  its rank was zero in every replication: a correct model reported as the worst failure the test
  can express. A name with no column is now an error that says so.

Found

- **Leave-one-out cannot be made to prefer partial pooling decisively on both sides**, and that is
  a fact about cross-validation rather than about this library. The multilevel fit interpolates
  between the extremes, so it is always close to whichever one the data supports and the difference
  on that side is inside the noise. Twenty datasets measured; the claim the suite and the manual
  make is that partial pooling is the only model rejected on neither side.
- **The eight schools are the worst case for leave-one-out**, and the library says so rather than
  hiding it: three of the eight exceed the shape threshold, because one observation per cluster
  means leaving it out removes most of what identified its parameter.
- **Power scaling puts a number on the eight schools' oldest lesson.** `tau` reads 2.11 against its
  prior and 0.024 against the likelihood: the half-Cauchy is what decides the between-cluster
  spread, and eight clusters of one observation have nothing to say about it.
- Stan's tail effective size reproduces ArviZ's `r_eff` exactly on these arrays, so the library
  still has one effective-size implementation rather than two.
- **The stress suite found a limit of the initialisation, in phase 6's suite and left there.** On a
  fresh seed, one ARMA chain in four started outside the stationary region, where the recursion
  explodes, and warmup took its step size to 3e-5 rather than escaping; R-hat 1.59 and the
  convergence guard reported it correctly. Two seeds in ten do this. Nothing was widened or
  reseeded for it: `Init.Uniform(2.0)` is Stan's own default and the fix belongs to whichever phase
  revisits `Init`.

### Phase 1b — the multilevel laws, the linear algebra, the names (5 November 2026)

Added

- Ten laws as values: `StudentT`, `Cauchy`, `HalfStudentT`, `HalfCauchy`, `Exponential`,
  `BernoulliLogit`, `BinomialLogit`, `BetaBinomial`, `MultiNormalCholesky`, `LkjCorrCholesky`,
  each with a smart constructor, a density and a sampler. The laws on the log-odds scale never
  pass through the probability; the heavy-tailed ones report `NaN` for the moments they do not
  have, and are tested against their whole distribution instead.
- `core.linalg`: `Matrix`, an opaque `Cholesky` carrying its invariant, and the five operations the
  multilevel models need — `matVec`, `cholesky`, `lowerSolve`, `logDetFromCholesky`, `gather`.
- `docs/manual/glossary.md`, `docs/manual/terminology.csv` and
  `scripts/check-terminology.py` in CI: the manual's prose keeps the vocabulary of *Statistical
  Rethinking* while the API keeps the names of Stan.
- 27 tests, for 149 in all. Coverage of the Stan Math fixture rises from 30 valid density cases to
  53, from 46 distinct parameter rejections to 78, and the laws outside the specification fall from
  eight to three.

Changed

- The naming rule is applied: `invLogit`, `logInvLogit`, `invPhi`, `quantile`, `quantileOfSorted`
  and `Normal.stdNormal` replace their former names, which stay as `@deprecated` forwarders until
  v0.1 and are asserted to agree with their replacements.
- `Matrix.identity` and `Linalg.lowerSolve` return `Either`, like every other constructor and
  partial operation in the library.

Found

- The LKJ normalising constant needs no special case at `eta = 1`: the product form of Theorem 5
  reproduces all twenty reference constants, the four uniform ones included, to 1.8e-14. Stan's
  separate branch is an optimisation (`docs/design.md`, D-29).
- Computing a Bernoulli on the log-odds scale through the probability reproduces SciPy's error to
  nine digits, which is what the mutation test showed (`docs/validation.md`).


### Phase 1 — the core and the laws as values (4 November 2026)

Added

- `core`: `Seed` (SplitMix64, checked bit for bit against `java.util.SplittableRandom`), `Rng[F]`
  with its `State` interpreter, `Sampling` (gamma by Marsaglia and Tsang, Poisson by inversion and
  Hormann's PTRS, beta, Dirichlet, categorical, alias), `Batch` and `AliasTable`, `BayesError`,
  `Special` (lgamma, digamma, lbeta, the normal quantile by AS241), `LogExp`, type-7 `Quantile`,
  a radix-2 `Fft`, and `Optimize` (Brent's minimum and Brent-Dekker root).
- `distributions`: fourteen laws as values behind `ContinuousLaw` and `DiscreteLaw` — Normal,
  HalfNormal, LogNormal, Gamma, Beta, Logistic, Poisson, PoissonLog, NegBinomial2, NegBinomial,
  Binomial, Categorical, OrderedLogistic, Dirichlet — each built by a smart constructor that
  returns `Either`, plus the Gamma-Poisson conjugate update and its negative binomial predictive.
- 115 fast tests and 6 slow ones, against mpmath at 50 digits, the Stan Math test suite, the JDK's
  own SplitMix64, Apache Commons cumulative functions, exact integer arithmetic and analytic
  results. `StanMathCoverageSuite` asserts what of the fixture is covered and what is deferred, so
  the record in `docs/validation.md` cannot quietly stop being true.
- `scripts/check-mutation-register.py` and a CI step for it: the sites of encapsulated local
  mutation annotated in the code must match the register they are argued for in `docs/design.md`.
- Manual: chapter 1 on the concepts, appendix B on the error contract, appendix C on the classic
  worked examples, every example compiled and run by mdoc.

Found

- Apache Commons Numbers' `Digamma` is 2e-10 relative away from the truth near x = 1, which misses
  the 1e-13 the reference demands; `digamma` is implemented here instead (`docs/design.md`, D-17).
- Stan Math's asserted value for `neg_binomial_lpmf(10 | 1e6, 1e5)` is wrong by 1.3e-12 relative,
  and SciPy's by 2.0e-10, while this library is within 1.3e-15 of the exactly computable answer.
  The suite asserts the exact value for that case (D-20).


### Phase 0 — skeleton (3 November 2026)

Added

- sbt build on Scala 3.3.9 (the LTS line) with sbt-typelevel 0.8.7: strict compiler options,
  fatal warnings in CI, Apache 2.0 headers on every source, MiMa, and a generated `ci.yml`.
  Fifteen modules wired up according to the architecture, all empty but `testkit`.
- `testkit`, which depends on no other module of this build: `Reference` loads the reference data
  from the test classpath and returns `Either`, accepting Python's `Infinity`, `-Infinity` and
  `NaN` tokens while leaving those words untouched inside JSON strings; `Approx` and `MonteCarlo`
  give tolerance-based and standard-error-based expectations whose failure messages state what was
  compared and against which threshold.
- The reference data of 45 files — Stan Math distribution tests, Stan HMC and diagnostics cases,
  nine posteriordb posteriors, mpmath special functions and extreme densities, properscoring CRPS,
  worked examples — with the Python scripts that regenerate it, and the BSD-3-Clause licences of
  Stan, Stan Math and posteriordb in `LICENSES/`.
- `ReferenceSuite`: nine tests asserting that every reference file is present and parses, that
  non-finite tokens decode to the right IEEE values, that CmdStan CSV columns carry the values
  CmdStan wrote, and that a missing file or column is a value rather than an exception.
- scalafix with `DisableSyntax`: the build fails on `var`, `while`, `throw`, `null`, `return`,
  `asInstanceOf` and `isInstanceOf`.
- A `slow` sbt configuration for the statistical suites, with `stress.yml` running them weekly
  with fresh seeds, outside the blocking build.
- `scripts/check-private-terms.py` and `scripts/hash-private-terms.py`: an HMAC-SHA-256 guard
  against any term that would tie this repository to a real organisation, checking both the tree
  and the commit messages of a pull request, and failing closed when it cannot verify.
- `docs/design.md` and `docs/validation.md`, started; `docs/manual/index.md` as the manual's
  skeleton.

Notes

- Publishing is deliberately off: no release branch, no release tag, no publish job.
- The build needs a JDK 23 or newer, because scalafmt 3.11.5 does; the artefacts target Java 17.
  CI runs on temurin 25 and `ubuntu-latest`.
- Formatting settled at phase 0 so it never has to be redone: 100 columns, no alignment, and
  scaladoc in the Scala style rather than scalafmt's javadoc default (`docs/design.md`, D-14).

### Phase 2 — automatic differentiation (5 November 2026)

Added

- `Real[A]`, the arithmetic a log density is written against, with the three interpreters the plan
  asks for: `Double` for values, a reverse-mode tape for gradients, and dual numbers as an exact
  oracle in the tests. Every vectorised primitive carries a default written in terms of the scalar
  operations, which is what makes the oracle independent of the adjoints it checks.
- `DiffFn`, whose rank-2 signature stops a tape from leaking out of the gradient that owns it;
  `Reverse.value`, `Reverse.valueAndGradient` and `Reverse.nodeCount`; `GradientCheck` for central
  differences; and `bayes4s.syntax`, so that a model reads as a formula.
- Vectorised primitives: `sum`, `cumulativeSum`, `logSumExp`, `poissonSum`, `poissonLogSum`, three
  `normalSum`, `bernoulliLogitSum`, `binomialLogitSum`, `dot`, `matVec`, `lowerSolve` and
  `gather` — each one node of the tape, and `gather` none at all.
- `LogDensity` and `LogMass`: nineteen scalar densities, the ordered logistic, the multivariate
  Gaussian and the LKJ prior on a Cholesky factor, all written against `Real[A]`, with vectorised
  overloads for the five primitives a model would otherwise reach for directly.
- `lbeta` as a primitive of `Real[A]`, the one addition to the trait the plan sketches: written as
  three `lgamma`s it loses 1.0e-9 on a negative binomial at a concentration of 1e6 (design D-38).
- A JMH benchmark of both models, and chapter 10 of the manual, which reports what it measured: a
  gradient costs 2.0 times a value, and a vectorised density is 5.8 times faster than the same
  arithmetic written out, with 89 tape nodes against 30 103.
- Chapter 1 of the manual gains its `Real[A]` section, so the same density is shown evaluated,
  differentiated and checked.
- 41 tests, for 190 in all. The gradient of all 53 Stan Math density cases is checked against the
  oracle, the 72 invalid parameters of those cases give `NaN` on this layer where the law layer
  gives `Left`, and the four densities Stan has no test for — the three half laws and the ordered
  logistic — are checked against mpmath at 50 digits.

Found

- **The ordered logistic needed Stan's identity, not its mirror.** A middle category written as
  `log(expm1(gap)) + ...` is exact and not total: `expm1` overflows above 710, so two cut points
  7e9 apart gave a probability above one. The totality property of §6.9 found it; the fix is
  `log_inv_logit_diff`, where no term can overflow (D-41).
- **Two mutations survived the first time and strengthened a test each.** The zero-count branch of
  `poissonSum` was read through the tape only, which has its own copy, so the default that the
  other two interpreters inherit was never exercised at a rate of zero. And the ordered-logistic
  case meant to catch a naive difference of probabilities — two cut points one rounding apart — is
  a case where the naive difference happens to be exact; a saturated category at a log odds of 30
  is what discriminates, and the naive form is 1.3e-5 away there.
- **The value-only path is slower than the gradient** on a vectorised model with ten thousand
  observations, because `Real[Double]` inherits the boxing defaults while the tape overrides them.
  Measured, understood and deliberately left alone until something needs it (D-46).
- **A continuous predictor is not vectorised yet**: written out per observation it costs three tape
  nodes a row and 5.8 times the time. The fix is a fused linear-predictor primitive, for the phase
  that has a multilevel regression to run (D-47).

### Phase 3 — transforms, named parameters and models (5 November 2026)

Added

- `Constraint` and `Transform`: the eleven constraints the specification lists — unconstrained,
  positive, lower and upper bounds, interval, unit interval, offset-multiplier, ordered,
  sum-to-zero, simplex and the Cholesky factor of a correlation matrix. A transform **returns** its
  log Jacobian instead of adding it to an accumulator, which is what lets a test assert the
  Jacobian on its own; `constrain` is total and `unconstrain` returns `Either`, because a value
  outside its constraint has no antecedent.
- `ParamSpec`, a pure applicative description of a model's parameters: names, sizes, constraints
  and how to read them out of the unconstrained vector, composed with `mapN` and with no registry
  anywhere. Every value carries the name CmdStan would give it, column major for a matrix.
- `Model`, with the prior and the likelihood separate; `Model.target` for the sampler,
  `Model.priorOnly`, `Model.constrain`, `Model.values` and `Model.unconstrain`; and the optional
  generative part, `Generative` and `GenerativeModel`, whose `conditionedOn` is what
  simulation-based calibration will be built on.
- `BayesError.DuplicateParameter`, and appendix B describes it.
- Chapter 2 of the manual, *Writing a model*: the eight schools written centred, then non-centred,
  with the change of variables checked rather than asserted.
- 59 tests, for 249 in all, of which 19 are the applicative laws of `ParamSpec` under discipline.
  The gradient of `Model.target` is checked against the dual-number oracle on a model carrying one
  block of **every** constraint, and ten mutations — one per component — were all detected.

Found

- **The inverse of `sum_to_zero_constrain` is derivable**, and was derived here rather than ported:
  the recursion inverts cleanly, and the result reproduces the fixture's fifteen cases and its
  simplex round trips to 1e-15.
- **A saturating transform comes back only as well as its inverse allows.** `atanh` multiplies the
  last bit of a correlation by `cosh²(y)`, so a round trip at `y = 10` cannot do better than 1e-8.
  The property asserts 1e-12 over the range a model lives in and the conditioning bound beyond it,
  which is tighter than a flat tolerance where it can be and honest where it cannot.
- **`.mapN(Params.apply)` is not available in Scala 3**: a polymorphic method eta-expands with
  `A := Any` before it meets a polymorphic function type. A model writes the lambda, and chapter 2
  explains why the function has to be polymorphic in the first place.
- **An error from `Model.unconstrain` now names the block.** Writing chapter 2 showed what a user
  would actually read — `value = -1.0 violates value > 0.0`, with thirty parameters to choose from
  — so the error is relabelled with the block's name and, where the transform named one, the
  coordinate.

### Phase 4 — Metropolis, static HMC, NUTS and the warmup (5 November 2026)

Added

- `inference`: the leapfrog integrator, `Metric` in its diagonal and dense shapes, static
  `Hmc`, `RandomWalkMetropolis`, and `Nuts` following Stan — multinomial sampling, the generalised
  U-turn criterion, a maximum tree depth, a divergence when the energy error passes its threshold.
  `build_tree` is a function returning a subtree summary rather than eight references the caller
  passes in, and the case `unit_e_nuts_test.cpp` asserts matches Stan's six digits and the
  fixture's independent port's sixteen.
- The warmup as an immutable state machine: dual averaging on the log step size, the windows of
  `windowed_adaptation.hpp` — for a thousand iterations the metric is re-estimated at 99, 149, 249,
  449 and 949 — Welford accumulators for both metric shapes with Stan's regulariser, and the
  initial step-size heuristic.
- `Mcmc.run` and `Mcmc.runNuts`: a fold over values, so a run is a function of its seed and four
  chains computed in parallel are the four computed in sequence, bit for bit. `Init` in its three
  forms, including the prior median from a generative part or from a short run on the prior alone.
- `Generative.named`, without which `Init.PriorMedian` cannot exist, and
  `AdaptationSettings(metric = MetricShape.Dense)` to ask for a dense mass matrix.
- Chapters 0 and 3 of the manual: a quick start that fits a model in a page, and the sampler — what
  the warmup learns, where a chain starts, and what every transition reports.
- 48 tests, for 297 in all. Thirteen mutations, one per component.

Found

- **A dense metric is worth a factor of 43** on a Gaussian correlated at 0.95 in ten dimensions:
  0.0926 effective samples per gradient against 0.0021, and the adapted step size grows from 0.16
  to 0.66. At 0.7 in four dimensions it is worth much less, which is why the manual says to measure
  before reaching for it.
- **The acceptance after warmup is above the target, not at it.** The last fifty warmup iterations
  average 0.77 to 0.79, which is the statistic dual averaging controls; sampling with the step size
  it leaves behind realises 0.84 to 0.93, because `exp(xBar)` over fifty iterations is
  conservative. Stan behaves the same way, so the criterion is tested from both sides instead:
  above the target at one step size, below it at two.
- **Four of the thirteen mutations survived the first run**, and all four were missing tests rather
  than wrong code — every one of them because Stan's own fixtures use a unit metric, where the
  metric, a velocity and a momentum, and both ends of the U-turn criterion all coincide. The tests
  added are in docs/validation.md; the most useful is the equivalence a metric *is*, which pins it
  in the position step and in the energy at once.
- **A random walk wants an acceptance near 0.23.** Driven to Stan's 0.8 it crawls, and reports a
  variance of 0.52 where the truth is 1 while an autocorrelation estimator claims eight hundred
  effective samples. The suites give it its own target and also check the span of its draws.
- **The sampler needed no local mutation.** The specification allows the leapfrog and the tree to
  mutate local arrays; neither did, and the register stays at the 27 sites it had.

### Phase 5 — the diagnostics and CmdStan's CSV (5 November 2026)

Added

- `diagnostics`: the convergence statistics of Vehtari et al. (2021) **as Stan implements them** —
  biased autocovariance by FFT, Geyer's initial positive and monotone sequence, the split at
  `floor((n+1)/2)`, rank normalisation, R-hat basic and rank-normalised, the basic, bulk and tail
  effective numbers of samples, and both Monte Carlo errors. The fourteen values Stan's own tests
  assert are reproduced at Stan's tolerances and at 1e-10 against the repository's line-by-line
  port.
- `Summary` and `Summary.table`, a `stansummary`-shaped report whose rows are named by the model's
  own `ParamSpec`; `SamplerReport` for divergent transitions, saturated tree depths and E-BFMI; and
  `Intervals` for the percentile interval, the shortest interval and an exceedance probability.
- `Draws` in `core`: posterior samples as a rectangle, built only through a smart constructor, with
  access by name, by chain, flattened, and repeated per draw.
- `stan-io`: `StanCsv.parse` and `render` as pure functions of lines, `parseAll` and `renderAll` for
  a fit of several chains, and `PosteriordbSummary` for the reference summaries phase 6 compares
  against. The round trip is exact to the last bit, `NaN` and `±Inf` included.
- Chapters 4 and 9 of the manual — diagnosing a fit, and reading and writing CmdStan's files — and
  an intervals section in appendix C. The chapter-4 example fits the **centred** eight schools on
  purpose: it reports 91 divergent transitions and an E-BFMI of 0.32 and 0.27, which is what the
  chapter is about.
- `reference/check_cmdstan_csv.py`, which asks Stan's own tooling to read what this library writes.
- 33 tests, for 330 in all. Fourteen mutations, one per component.

Found

- **A file CmdStan's reader accepts needs more than well-formed rows.** `cmdstanpy.from_csv`
  refused the first renderer's output twice: once for having no trailing comment block, which is
  how it finds where the sampled rows end, and once for declaring `num_warmup = 0` while the
  adaptation was engaged. Neither would have been found by reading the format. All four of its
  structural rules are now asserted in Scala, so `sbt test` catches a regression without Python.
- **`arviz.from_cmdstan` no longer exists.** ArviZ 1.3 moved the CmdStan reader out to `cmdstanpy`
  and converts through `arviz_base.from_cmdstanpy`, so the check goes through both — which is
  stricter than the original, since the file must satisfy Stan's own parser first. The rendered
  chains come back identical to the originals to the last bit.
- **`f"%.4f"` formats in the default locale**, so the summary table printed `-54,1903` here and
  would print `-54.1903` on CI. A table that differs between machines is not a table;
  `Locale.ROOT` everywhere, and the suite asserts that no comma appears.
- **Two of the fourteen mutations survived**, both because Stan's own chains cannot separate two of
  its conventions: the upper tail's inclusive comparison, which is invisible when the lower tail is
  the smaller of the two, and the floor on `tau`, which binds only for a strongly antithetic
  sample. Without the floor such a sample reports an effective size of **-344 524**; the two tests
  that close the gaps are built to separate the conventions on purpose.

### Phase 6 — the reference posteriors and simulation-based calibration (5 November 2026)

Added

- The nine reference posteriors of posteriordb, each translated by hand from its Stan program and
  compared parameter by parameter against the summary Stan itself produced — 52 parameters, every
  mean and standard deviation within `4 sqrt(mcse_ours² + mcse_ref²)`, every one of our own fits
  converged first. An autoregression, an ARMA error recursion, a GARCH with a bound that depends on
  another parameter, two regressions, a logistic regression, an ordered two-component mixture, a
  multilevel model and a latent Gaussian process whose Cholesky factor is differentiated through.
- `Sbc`: simulation-based calibration on a `GenerativeModel`, with the thinning Talts et al.
  require and a chi-squared of rank uniformity that returns `NaN` rather than a misleading number
  when the bins do not divide the ranks evenly. Three small models calibrate at the 0.1 % level.
- The specification's own test of divergence reporting: the centred eight schools diverge, the
  non-centred form does not, and the contrast is asserted both ways.
- Appendix A of the manual, *Coming from Stan*: 49 Stan names mapped to this library's, the
  structural equivalences, the sampler settings, and `eight_schools_noncentered.stan` translated
  line by line with the four differences explained. `scripts/check-stan-names.py` checks the table
  in CI.
- 24 tests, for 354 in all — 12 fast and 12 slow. Eight mutations, one per component.

Found

- **The whole stack agrees with Stan on nine real models**, first run, including the two that could
  not be translated line by line: a parameter-dependent bound, which is reproduced exactly by
  declaring the raw parameter on the unit interval and adding `log(1 - alpha1)` by hand, and a
  Gaussian process, whose covariance Cholesky is written out of the scalar operations and
  differentiated by the tape — no new primitive and no hand-written adjoint.
- **Calibration has teeth**: a model whose density says `Gamma(3, 4)` while its simulation draws
  `Gamma(3, 1)` is rejected in 48 replications, and the honest version passes. That is what makes
  the three green calibrations worth reading.
- **The convergence guard catches the worst mutation before the comparison does.** Putting a
  mixture's weights on the wrong scale makes the posterior unexplorable, and the suite reports
  R-hat 1.73 and an effective size of 6 rather than a disagreement of 0.3 with Stan.
- **The stress suite is green on a seed nobody chose**, with doubled draws and 512 calibration
  replications.
