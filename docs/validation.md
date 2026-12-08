# Validation

One section per phase: what was compared against what, with which tolerance, what the result was,
and which deliberate mutations were caught by which test. A number in this file always carries its
provenance, and no number is ever compared against an earlier output of this library.

---

## Phase 0 — skeleton

Phase 0 delivers no numerics, so there is nothing yet to compare against mpmath or Stan. What is
verified here is that the reference data is present and readable, that the lint gate really fails,
and that the private-term guard really fires.

### What was checked

| Check | Against | Result |
|---|---|---|
| The build loads and every module compiles | — | 15 modules, Scala 3.3.9, `Test/compile` green |
| 45 reference files present on the test classpath | the inventory in `Reference.allFiles`, written from the reference package's own manifest | green |
| 28 JSON reference files parse | the files themselves | green |
| 6 CSV reference files parse | the files themselves | green |
| `poisson_lpmf(5 \| 0)` reads as `-Inf` | `python/densities_extreme.json`, case 9 (mpmath, 50 digits) | exact |
| `normal_lpdf` first invalid case reads as `+Inf` | `stan-math/distributions.json`, from Stan Math `test/prob` | exact |
| A `NaN` inside a JSON string survives parsing | `stan/diagnostics/expected.json`, key `columns.constant` | exact string |
| First draw of `bern1.csv`: `lp__` and `theta` | CmdStan 2.35.0 output committed with the reference data | exact (tolerance 0) |
| `ar1.csv` is 1000 values, first value exact | the committed series | exact (tolerance 0) |
| A missing file and a missing column are `Left`, not exceptions | — | green |
| `sbt "scalafixAll --check"` | — | green on the tree |
| `sbt scalafmtCheckAll` and `sbt scalafmtSbtCheck` | scalafmt 3.11.5, `.scalafmt.conf` | green after one reformatting pass (JDK 25, see D-3) |
| `sbt slow:test` | — | green (no slow suite yet) |
| `sbt headerCreateAll` / Apache headers | sbt-typelevel from `licenses` and `startYear` | every source carries the ALv2 header |
| `scripts/check-private-terms.py` with no digest file | — | passes, says nothing is configured |
| `scripts/check-private-terms.py` with digests but no key | — | **exit 2**, refuses to pass |

Tolerances are 0 wherever a value is read back from a file rather than computed: parsing must be
exact, and a tolerance there would only hide a bug.

### The reference data was refreshed on 5 November 2026

The reference package was replaced wholesale. Of the 50 data files, 44 are byte-identical to what
phase 1 was validated against, one changed and five are new; of the 12 scripts, six are identical,
three changed and three are new.

The one changed file is `stan-math/distributions.json`, which grew from 196 valid and 361 invalid
cases to 205 and 366 by adding two function families: `bernoulli_logit` (7 valid, 2 invalid) and
`binomial_logit` (2 valid, 3 invalid). **What this library covers did not change** — 30 valid
density cases, 46 distinct parameter rejections, 7 variates outside the support — because both
families are logit parameterisations of laws whose logit form is not implemented yet. Only the
deferred counts grew, and the two suites that assert them were updated: no tolerance was touched.

The new parameter `binomial.alpha` is listed in `StanMathFixtureSupport.notYetImplemented` beside
`neg_binomial_2.eta`, rather than being allowed to fall through onto our `probability`. Without
that list the rejection suite would have gone on passing while asserting one case fewer than it
reported.

The five new data files — `multilevel/multilevel.json`, the three files of a fictional
correlated varying-effects posterior, and `rethinking/rethinking.json` — are read by no test yet.
They are loaded and parsed by `ReferenceSuite`, which is what makes the inventory of 50 files and
their syntax a live claim rather than a promise.

### Mutations tried

Each mutation was introduced by hand, the intended test was confirmed to fail with a message that
names the cause, and the mutation was then reverted and the suite re-run green.

| Component | Mutation | Test that failed | Message |
|---|---|---|---|
| scalafix gate | a `private object` in `core` with `var n = 0` and a `while` loop | `sbt "scalafixAll --check"` | `[DisableSyntax.var] mutable state should be avoided` and `[DisableSyntax.while] while loops should be avoided`, each with file, line and column |
| `Reference` token quoting | `quoteNonFinite` made to rewrite the whole file instead of only what lies outside string literals | `the word NaN inside a JSON string is left untouched` **and** `every JSON reference file parses` | 2 of 9 tests failed, 7 passed |
| private-term guard | a line containing a test term planted in a tracked file | `scripts/check-private-terms.py` | `docs/probe-mutation.md:1: private term (digest 8ad4449c3595...)`, exit 1 — the term itself is never printed |

The test term and its HMAC key were created outside the repository, used, and the digest file was
not committed.

### Known gaps at the end of phase 0

1. **`.private-terms.sha256` is absent**, so the guard passes without checking anything, and the
   `BAYES4S_PRIVATE_TERMS_KEY` secret is unset on the repository. Only the maintainer can produce
   them, with `scripts/hash-private-terms.py` and a key that stays out of the repository. Until
   then the rule rests on human review.
2. **`stress.yml` has never run.** It is registered and scheduled weekly, but there is no slow
   suite to run until phase 6, so nothing has exercised it yet.
3. **The register of local mutation sites is empty and its CI cross-check is not written**
   (docs/design.md, D-13). Owed with the first annotated site, in phase 2.

### Closed on 4 November 2026

- `sbt scalafmtCheckAll` runs, on JDK 25.0.5. The four sources it reformatted carry no semantic
  change — split lines, and `case` arrows no longer aligned, as `align.preset = none` asks.
- **The first CI run went green end to end**, on `ubuntu-latest` with temurin 25, in 4m07s:
  headers and formatting, scalafix lints, the 9 tests (`Passed: Total 9, Failed 0, Errors 0`),
  binary compatibility, the API documentation and the manual. The reference data loads from the
  test classpath on a clean runner, not only from a warm local checkout. The private-term step
  ran and reported that nothing is configured, which is what it must do while no digest exists.

---

## Phase 1 — the core and the laws as values

115 fast tests and 6 slow ones, against mpmath at 50 significant digits, the Stan Math test suite,
`java.util.SplittableRandom`, exact integer arithmetic, and analytic results. Every number below
has a source; none comes from an earlier run of this library.

### Special functions and numerics

| Check | Against | Tolerance | Result |
|---|---|---|---|
| `lgamma` on 72 points, 0.001 to 1e5, negatives and poles | mpmath, 50 digits | 1e-13 relative above 1, absolute below | green, Apache Commons Numbers plus the reflection formula |
| `digamma` on 72 points | mpmath, 50 digits | 1e-13 | green **after replacing Commons Numbers**, which is 2e-10 relative away near x = 1 (design D-17) |
| `lbeta` on 6 pairs, including (300, 0.25) and (1e5, 1e5) | mpmath, 50 digits | 1e-13 | green after the Stirling-difference form (D-19); the textbook form reaches 2.3e-13 on (300, 0.25) and cannot do better |
| normal quantile on 16 points down to p = 1e-300 | mpmath, 50 digits | 1e-13 | green, Wichura's AS241 |
| `logistic`, `logInvLogit`, `log1pExp` at ±800, `log1mExp`, `logit` to p = 1e-300, `logSumExp` | mpmath, 50 digits | 1e-13 | green, 85 points |
| `lgamma(x+1) - lgamma(x) = log x` and `digamma(x+1) - digamma(x) = 1/x` | analytic | `4e-13 * max(1, \|f(x)\|)` | green on 11 points each |
| type-7 quantiles | NumPy and R, 8 cases | 1e-12 | green, plus the closed form on 1..101 |
| radix-2 FFT, lengths 1 to 64 | a naive O(n²) discrete Fourier transform written in the test | `1e-13 * magnitude` | green, plus Parseval, the impulse, the constant signal and the inverse round trip |
| Brent's minimum on three objectives | analytic minima | 1e-7 argument, 1e-12 value | green (D-21 explains the argument) |
| Brent's root on x² - 2 and cos x - x | analytic roots | 1e-12 | green; non-bracketing, exhausted budgets and unevaluable functions all return `Left` |
| totality of every numeric function | ScalaCheck over `NaN`, `±Inf`, `-0.0`, subnormals, ±800, ±1e300 | — | green, no exception and every documented range respected |

The error budget of the two recurrences is stated rather than assumed: each `lgamma` carries about
1e-13 of its own magnitude, and the difference cancels that magnitude down to `log x`, so the bound
has to be absolute and scaled by what was cancelled. A relative bound on the difference is
unachievable at x = 1e5 and would mean nothing.

### Randomness

| Check | Against | Threshold | Result |
|---|---|---|---|
| 1000 draws from 7 seeds | `java.util.SplittableRandom`, an independent implementation of SplitMix64 by its own authors | bit for bit | green |
| `uniform` strictly inside (0, 1) | — | 1e5 draws, none at either end | green; `log(u)` is always finite |
| uniform, normal and gamma (4 shapes) distributions | Kolmogorov-Smirnov against `Erfc` and `RegularizedGamma` of Apache Commons, called in the test | 1.95/√n, the 0.1 % point | green |
| moments of normal, gamma, Poisson (λ from 0.1 to 1e4), Dirichlet, categorical | analytic moments | 4 standard errors | green, on both sides of the shape = 1 boost and the inversion/PTRS boundary at λ = 10 |
| Poisson counts in 10 bins | a mass function computed in the test by its own recurrence | chi-squared 27.877, 9 degrees of freedom, 0.1 % | green |
| categorical frequencies | its own probabilities | chi-squared 18.467, 4 degrees of freedom | green |
| two split streams | sample correlation | \|r\| ≤ 4/√n | green; 16 streams pairwise in the slow suite |
| `Batch` against the `State` program, for normal, Poisson and the alias table | each other | exact, element by element | green |
| every pure function with local mutation | itself, twice, in sequence and through `parTraverse` | identical, and inputs unchanged | green for `Fft` and `Batch` |

The slow suite repeats all of it at a million draws, over nine gamma shapes and eleven Poisson
means, and is run weekly by `stress.yml` with a seed taken from the clock and printed in every
message so that a failure can be replayed as a fixed seed.

### The laws

| Check | Against | Tolerance | Result |
|---|---|---|---|
| 30 density cases of the 10 laws in the fixture | Stan Math `test/prob` | 1e-12 relative | green, with one exact value substituted (see below) |
| 46 distinct invalid parameters | Stan Math | exact | green: each is a `Left(InvalidArgument)` naming that parameter |
| 7 variates outside the support | Stan Math, read under our own contract | exact | green: `-Inf`, where Stan throws (D-24) |
| 29 densities at extreme arguments | mpmath, 50 digits | 1e-12 relative | green, including `half_normal`, `poisson_log` at a log rate of -700, and `neg_binomial_2` at a dispersion of 1e8 |
| the mass of each count law summed over its support | analytic | 1e-12 | green |
| moments of all 14 laws against their own `mean` and `variance` | their closed forms | 4 standard errors | green, at 1e5 draws and again at 1e6 |
| the Gamma-Poisson conjugate update, with and without an exposure | `worked_examples.json` | 1e-12 | green |
| the negative binomial predictive and the Poisson that plugs in its mean | `worked_examples.json` | 1e-12 on the moments, exact on both 90 % intervals | green; the intervals are obtained by summing the mass function, which exercises `logMass` across its range |
| the grid posterior, and the posterior after a second observation | `worked_examples.json` | 1e-12 | green |

### Where the reference is wrong

For `neg_binomial_lpmf(10 | 1e6, 1e5)` the binomial coefficient is an integer, so the answer is
computable exactly: `-2.07856664311089194671129470824235`, by exact integer arithmetic and 40-digit
decimal logarithms. This library returns it to **1.3e-15**. Stan Math asserts a value 1.3e-12 away
and SciPy one 2.0e-10 away; the fixture recorded them as agreeing because their errors share a sign
and its threshold was looser than both. The suite asserts the exact value for this one case and
names the reason in place (design D-20).

This is the first time in the project that Stan has been overruled, and it is overruled on
demonstrated numerics rather than on preference, which is the only ground the plan allows.

### Coverage of the Stan Math fixture, and what is deferred

`StanMathCoverageSuite` partitions all 196 valid and 361 invalid cases and asserts the size of each
part, so these numbers cannot quietly stop being true: implementing one more law or one cumulative
function changes a count and the suite says which row to update.

| Part | Count |
|---|---|
| valid density cases covered | 30 |
| distinct parameter rejections covered | 46 |
| variates outside the support covered | 7 |
| valid cases deferred: the `cdf`, `lcdf` and `lccdf` families, and the `neg_binomial_2`, `bernoulli` and `binomial` logit parameterisations | 175 |
| distinct parameter rejections deferred | 49 |
| variates outside the support deferred, in the cumulative and logit families | 37 |
| laws outside the specification: bernoulli, beta_binomial, cauchy, chi_square, double_exponential, exponential, inv_gamma, student_t | 8 |

Four fields of `worked_examples.json` are also deferred, all of which need the inverse incomplete
gamma: `equal_tailed_90`, `hpd_90`, `p_gt_10` and `p_gt_6` of the conjugate example. The empirical
intervals of phase 5 may make the analytic ones unnecessary; the decision belongs to that phase.

### Mutations tried

| Component | Mutation | Test that failed | Message |
|---|---|---|---|
| `lgamma` | the call to Commons Numbers replaced by a bare Stirling approximation, which is what truncating the asymptotic series amounts to here | `lgamma on 72 points`, and in passing `lbeta` and the recurrence | 3 of 8 tests failed, 5 passed |
| `Rng`, the `State` interpreter | returns the seed it was given instead of the next one | `two successive draws differ, because the seed advanced` | `two consecutive uniforms were both 0.3624326349800531` |
| the register of local mutation | one site removed from the register in `docs/design.md` | `scripts/check-mutation-register.py` | `Batch.scala [var]: 6 annotated in the code, 5 listed in the register` |

The second mutation is worth one more sentence. Besides failing its targeted assertion, it makes
every rejection sampler loop forever — gamma, Poisson above mean 10, and the polar normal all
retry on an input that never changes — so the suite does not merely fail, it hangs. A generator
that does not advance is not a wrong generator, it is a deadlock, and that is a reason for the
`Batch`-against-`State` equality to exist.

### Known limits at the end of phase 1

1. **`split` and `fold` have no external oracle.** `java.util.SplittableRandom` carries a gamma per
   instance while a `Seed` here is one `Long`, so only `next` is checked against the JDK bit for
   bit. The other two are held to determinism, distinctness over a thousand indices, and the
   absence of pairwise correlation over sixteen streams. If a better reference appears, this is the
   claim to strengthen.
2. **The polar normal truncates the far tail.** Its smallest uniform is about 2e-16, which caps a
   draw near 8.6 standard deviations. That is beyond anything a momentum draw needs and well past
   where the Kolmogorov-Smirnov statistic could see it, but it is not an exact normal.
3. **Poisson inversion stops at 2000.** Below a mean of 10 the walk cannot plausibly get there, and
   the cap exists so that a corrupted rate cannot produce an unbounded loop.
4. **No cumulative distribution functions**, by the scope decision of this phase. The 166 deferred
   values are the measure of it.

---

## Phase 1b — the multilevel laws, the linear algebra, the names and the vocabulary

149 tests, 143 fast and 6 slow, up from 122. The 81 tests of phases 0 and 1 are untouched in
substance: not one assertion or tolerance changed, only the names they call (design D-26).

### The ten laws

| Check | Against | Tolerance | Result |
|---|---|---|---|
| 53 valid density cases, up from 30 | Stan Math `test/prob`, with the exact value substituted for the one case Stan gets wrong (D-20) | 1e-12 relative | green |
| 78 distinct invalid parameters, up from 46 | Stan Math | exact | green: each a `Left(InvalidArgument)` naming that parameter |
| 14 variates outside the support, up from 7 | Stan Math, read under our own contract | exact | green: `-Inf` for the thirteen finite ones, `NaN` for the `NaN` of `exponential` (D-33) |
| `bernoulliLogit(0 \| 25)` | mpmath, 50 digits: -25.000000000013888 | 1e-12 relative | green, and asserted **not** to agree with SciPy's -24.99999582 |
| 13 multivariate Gaussian densities | ports of `multi_normal_cholesky_lpdf` | 1e-12 relative | green |
| what the multivariate Gaussian must refuse | the four prose descriptions of the fixture, built as inputs in the test | exact | green |
| 20 LKJ normalising constants, across four dimensions and four concentrations | `multilevel.json` | 1e-12 relative | green, with no special case at `eta = 1` (D-29) |
| 9 LKJ densities on a Cholesky factor | `multilevel.json` | 1e-12 relative | green |
| the onion sampler's marginal correlations | the theorem: Beta(eta - 1 + K/2) on (-1, 1), as `lkj_corr_test.cpp` checks | chi-squared 27.877, 9 degrees of freedom, 0.1 % | green at three combinations of dimension and concentration |
| moments of the eight new scalar laws | their own `mean` and `variance`, standard error from the sample's fourth moment (D-22) | 4 standard errors | green |
| Cauchy, half Cauchy and Student-t with three degrees of freedom | Kolmogorov-Smirnov against closed-form cumulatives | 1.95/sqrt(n), the 0.1 % point | green — these laws have no moments to test (D-30) |
| the multivariate sampler | `mu` and `L L'` | 4 standard errors | green, on both variances and the covariance |

### The linear algebra

| Check | Against | Tolerance | Result |
|---|---|---|---|
| 4 matrix-vector products, 3 Cholesky factors, 3 triangular solves, 1 group indexing | `multilevel.json` | 1e-12 relative | green |
| `L L' = S` and `logDetFromCholesky` against the sum of the logs of the diagonal | the input itself | 1e-12 relative | green |
| a matrix that is not positive definite | — | exact | green, and the message **names the pivot** |
| asymmetry, ragged rows, an upper triangle, a negative diagonal, a rectangular factor, a wrong length, an index out of range, a size below one | — | exact | green: all `Left` |

### The names and the vocabulary

| Check | Result |
|---|---|
| the five deprecated aliases return exactly what their replacements return, `NaN` and the far tails included | green |
| `scripts/check-terminology.py` over the manual | green: 5 pages, 25 terms, none to replace |
| the three chapters of phase 1 brought into line | three terms rewritten — "the same samples" for "the same draws", "the Gaussian quantile" for "the normal quantile", "a stream of samples" for "a stream of draws" — and the escape hatch used nowhere |

### Mutations tried

| Component | Mutation | Test that failed | What it said |
|---|---|---|---|
| `Linalg.cholesky` | the pivot no longer checked | `a matrix that is not positive definite is refused, and the pivot is named` | see below |
| `BernoulliLogit` | through the probability instead of `log1mInvLogit` | the exact value at a log odds of 25 | `obtained -24.99999582410784, expected -25.000000000013888` |
| `LkjCorrCholesky` | the Jacobian half of the diagonal weight dropped | the 9 densities | `obtained -2.248185272379627, expected -2.479271433218281` |
| `MultiNormalCholesky` | the log determinant dropped | the 13 cases | `obtained -9.286445229243647, expected -11.739082618462863` |
| a deprecated alias | `logSigmoid` forwarding to `logInvLogit(-x)` | `DeprecatedNamesSuite`, at -800 | the alias and its replacement disagree |
| `check-terminology.py` | "a vague prior and a credible interval" planted in chapter 1 | the script | both terms reported with their replacements; adding `<!-- term-ok -->` to the line made it green again, which is the only test the escape hatch gets |

Two of these are worth more than a line.

**The first mutation survived, and that was the finding.** Removing the pivot check left all nine
linear-algebra tests green: `sqrt` of a negative gives `NaN`, and `Cholesky.ofLower` caught the
`NaN` diagonal one layer down, so the function still returned a `Left`. The test accepted the right
outcome for the wrong reason. It now asserts the **diagnosis** — that the message names the pivot
and says what positive definite means — and the mutation is caught. The redundancy between the two
guards is kept; what changed is that the useful one is the one that speaks.

**The second mutation reproduced SciPy's error to nine digits.** Going through the probability
returns -24.99999582410784, against SciPy's documented -24.99999582. That is not a coincidence and
it is the whole argument for `logInvLogit` and `log1mInvLogit`: the error is not in SciPy's
arithmetic, it is in the order of its operations, and any implementation that repeats the order
repeats the error.

### Coverage of the Stan Math fixture, after phase 1b

| Part | Was | Is |
|---|---|---|
| valid density cases covered | 30 | **53** |
| distinct parameter rejections covered | 46 | **78** |
| variates outside the support covered | 7 | **14** |
| valid cases deferred (the cumulative families, and `neg_binomial_2_log`) | 175 | 152 |
| distinct parameter rejections deferred | 49 | 17 |
| variates outside the support deferred | 37 | 30 |
| laws outside the specification | 8 | **3**: `chi_square`, `double_exponential`, `inv_gamma` |

### Known limits at the end of phase 1b

1. **No cumulative distribution functions still**, which is what the 152 deferred values measure.
2. **`lkj_corr` on a correlation matrix** — the three `corr_cases` of `multilevel.json` — is not
   covered: the specification asks for the Cholesky form only, and the matrix form belongs to the
   optional `rethinking` module of phase 13.
3. **`cholesky_corr_transform`, `psis_loo` and `power_scaling`** of `multilevel.json` are read by
   no test yet: they belong to phases 3 and 6b.
4. **The glossary is a starting point**, as the plan says. It will grow as the manual does, and the
   check is only worth the rows the table lists.


## Phase 2 — automatic differentiation

190 tests, 184 fast and 6 slow, up from 149 — 41 added by this phase. The 143 fast tests of
phases 0, 1 and 1b are untouched except for one that was **strengthened** by a surviving mutation
(below); no tolerance, seed or assertion was weakened anywhere.

The phase's claim is narrow and worth stating precisely: a log density is written once, and the
value, the gradient and the oracle are three readings of that one text. What follows is what each
reading was checked against.

### The primitives, against the oracle and against finite differences

The dual-number oracle implements the scalar operations and **inherits** every vectorised primitive
from the defaults of `Real[A]`, which are written in terms of those scalar operations. The
reverse-mode interpreter overrides them with hand-written adjoints that push a single node.
Comparing the two is comparing a hand-written derivative against the derivative of the composition
it claims to equal (design D-36).

| Check | Against | Tolerance | Result |
|---|---|---|---|
| every scalar operation of `Real[A]` in one function, at an ordinary point | the oracle | 1e-12 relative | green |
| a variable read by four paths | the oracle | 1e-12 relative | green: the adjoint accumulates all four |
| an input never read | — | exact | green: a gradient of exactly 0.0, not merely small |
| `sum`, `cumulativeSum`, `logSumExp`, `dot` | the oracle | 1e-12 relative | green |
| `gather` with a repeated index (three observations in one cluster) and an empty cluster | the oracle | 1e-12 relative | green |
| the three `normalSum`, `poissonSum`, `poissonLogSum`, `bernoulliLogitSum`, `binomialLogitSum` | the oracle | 1e-12 relative | green |
| `lowerSolve` and `matVec` on a 3 by 3 factor | the oracle | 1e-12 relative | green |
| the same eight functions | central differences, `h = 1e-6 max(1, \|x\|)` | 1e-6 | green |
| a planted sign error in a gradient | central differences | — | green: detected, which is what makes the check above worth running |
| `poissonSum` at a rate of 0, 1e-300 and 1e-9 | the closed form, and the oracle | value 1e-15, gradient exact | green: value exactly 0 and gradient exactly -1 at a rate of zero, through all three interpreters |
| a tape of 200 000 operations | the closed form of 100 000 additions | 1e-9 relative | green |
| 16 gradients computed with `parTraverse` | the same 16 computed in sequence | bit for bit | green |
| two calls with the same arguments | each other, and the input array afterwards | bit for bit | green |

### The densities of `LogDensity` and `LogMass`

Three kinds of reference, and the difference between them is the point. Stan Math and mpmath are
independent; the law layer is not, and is used only for what it can say.

| Check | Against | Tolerance | Result |
|---|---|---|---|
| the 53 valid density cases, evaluated through `Real[Double]` | Stan Math `test/prob`, with the exact value for the one case Stan gets wrong (D-20) | 1e-12 relative, 1e-14 for the corrected case | green |
| the 72 invalid parameters of the density families | Stan Math, read under our contract | exact | green: `NaN` on this layer, where the law layer gives `Left` — the two halves the plan asks for |
| the 14 variates outside the support | Stan Math, read under our contract | exact | green: `-Inf`, and `NaN` for the `NaN` |
| 9 half-law densities — `halfNormal`, `halfStudentT`, `halfCauchy` | **mpmath at 50 digits**, computed for this phase; Stan has no half law to port | 1e-12 relative | green |
| 14 ordered-logistic masses, including four saturated, two with cut points a rounding apart and two with a gap of 7e9 between them | **mpmath at 50 digits** | 1e-12 relative | green |
| the five categories of an ordered logistic sum to one, at five log odds from -40 to 40 | exact arithmetic | 1e-13 | green |
| the 19 scalar laws, each at an ordinary point | the law layer's own `logPdf`/`logMass` | 1e-14 relative | green: the two layers evaluate the same formula, which is what carries the phase 1 and 1b validation onto this one |
| 13 multivariate Gaussian densities | `multilevel.json` | 1e-12 relative | green |
| 9 LKJ densities, and the 20 normalising constants read through the density of the identity factor | `multilevel.json` | 1e-12 relative | green |
| a factor that is not a factor — an upper entry, a zero pivot, a negative pivot, a wrong length, a `NaN` | — | exact | green: `NaN` in every case |
| an infinite or `NaN` parameter where Stan's fixture is silent | the uniform rule of D-24 | exact | green: `NaN` |
| the vectorised `normal` | the sum of its scalar terms, in value and in gradient | 1e-14 and 1e-13 | green |

Gradients, over the same cases:

| Check | Against | Tolerance | Result |
|---|---|---|---|
| the gradient of all **53** Stan Math cases | the oracle | 1e-12 relative | green; all 53 turn out to be differentiable at the arguments Stan asserts, and the count is asserted so that a silently dropped case fails |
| the gradient of each of the 20 densities | central differences, `h = 1e-5` | 1e-8 | green |
| the gradient of the multivariate Gaussian, in the variate, the mean and the six entries of the factor | the oracle, and central differences | 1e-12, 1e-8 | green |
| the gradient of the LKJ density in the concentration and the six entries | the oracle | 1e-12 relative | green |
| the three off-diagonal entries of the LKJ factor | — | exact | green: exactly 0.0, because the density does not read them |

### Totality, the §6.9 property for this phase

ScalaCheck over arbitrary doubles — `NaN`, `±Inf`, `-0.0`, subnormals, `1e-320`, `Double.MaxValue`
— with the domain rule **restated in the test** rather than read from the code, because a test that
asked the implementation what its rule was would agree with any rule at all.

| Property | Result |
|---|---|
| the four location-scale densities return a value and are `NaN` exactly where the rule says | green |
| the five positive-support densities likewise, and `-Inf` below zero | green |
| the beta density likewise, and `-Inf` outside the unit interval | green |
| the eight masses likewise, and `-Inf` for a negative count | green |
| the ordered logistic likewise, and its categories never hold more than all the mass | **found a bug, see below** |
| the tape returns a value and a gradient of the right length at any point, and agrees with the `Double` interpreter to 1e-12 wherever both are numbers | green |

**The totality property found a real overflow.** The first implementation of a middle ordered-logit
category used the identity `log(expm1(a - b)) + log1mInvLogit(a) + logInvLogit(b)`, which is exact
and, as written, not total: `expm1` overflows above 710, so two cut points 7.07e9 apart gave
`log(+Inf) = +Inf` for the category's log mass — a probability above one, which is the assertion
that failed. The implementation now uses Stan's `log_inv_logit_diff` identity instead,
`logInvLogit(a) + log(1 - exp(b - a)) + log1mInvLogit(b)`, where no term can overflow; both
forms were checked against mpmath over fourteen cases and agree to 2e-16 everywhere the first one
does not overflow (design D-41). The two cases the property produced are now asserted as values,
with mpmath references, so the regression does not depend on a random seed.

### The two models

`ar1PoissonOrdinal` is a reporting triangle: a non-centred AR(1) log rate over 36 months, an
ordered-logit delay over 12 lags whose cut points drift with calendar time, and Poisson counts on
the 234 visible cells. 52 parameters. `varyingIntercepts` is ten thousand observations in fifty
clusters. Both are fictional by construction — the data is a deterministic function of the row
number (2.8).

| Check | Against | Tolerance | Result |
|---|---|---|---|
| the gradient of `ar1PoissonOrdinal`, all 52 coordinates | the oracle | 1e-12 relative | green |
| the same | central differences, `h = 1e-6` | 1e-6 | green |
| its value | the `Double` interpreter and the oracle | 1e-14 relative | green, and **not** bit for bit: see D-43 |
| 16 gradients of it computed concurrently | the same 16 in sequence | bit for bit | green |
| the gradient of `varyingIntercepts` at 1 000 and at 10 000 observations | the oracle | 1e-12 relative | green |
| its tape at 100, 10 000 and 100 000 observations | each other | exact | green: **89 nodes in all three cases**, of which 53 are the parameters themselves |
| the tape of the same model with a scalar predictor written out per observation | the count at 100 observations | exact | green: exactly 3 more nodes per observation — the constant `predictor(i)` is itself a leaf |

### The benchmark

JMH, 3 warmup and 5 measurement iterations, one fork, one thread, on an Apple M2 Pro with 16 GB and
OpenJDK 25. Average time per call, with the 99.9 % interval JMH reports:

| Benchmark | Time |
|---|---|
| `ar1PoissonOrdinal`, value only | 73.9 ± 0.2 µs |
| `ar1PoissonOrdinal`, value and gradient | **148.9 ± 0.5 µs** |
| `varyingIntercepts`, 10 000 observations, value and gradient | **79.0 ± 1.6 µs** |
| `varyingIntercepts`, 100 observations, value and gradient | 2.5 ± 0.0 µs |
| `varyingIntercepts`, 10 000 observations, value only | 83.1 ± 0.3 µs |
| the same 10 000 observations with the slope written out per observation | 458.4 ± 0.6 µs |

Three readings, all recorded in chapter 10 of the manual:

1. **A gradient costs 2.01 times a value** on a 52-parameter model. That is the claim reverse-mode
   differentiation is made for, and it holds; forward differences would have cost 52 values.
2. **A vectorised density is 5.8 times faster** than the same arithmetic written out, on the same
   model and for the same answer, with 89 tape nodes against 30 103.
3. **The value-only path is slower than the gradient** on the vectorised model — 83.1 against
   79.0 µs — because `Real[Double]` inherits the boxing defaults while the tape overrides them.
   That is surprising, it is understood, and it is left alone on purpose (D-46).

### Mutations tried

| Component | Mutation | Test that failed | What it said |
|---|---|---|---|
| `Tape.gradient` | adjoints assigned instead of accumulated | 4 of the 9 `ReverseSuite` tests | `the gradient after 100 000 additions: obtained 1.0E-5, expected 1.0` |
| `RevReal.normalSum` | the sign of the adjoint of the scale flipped | 3 tests, including the model at 10 000 observations | `d/dx(52): obtained 54270.25, expected 36088.43` |
| `RevReal.normalSum` | the override removed, so the primitive falls back to the default | `varyingIntercepts: the tape does not grow with the data` | the three node counts stop being equal |
| `Real[Double].lbeta` | `Special.lbeta` replaced by the definition, three `lgamma`s | the 53 density cases | `neg_binomial.lpdf(10, 1e6, 1e5): obtained -2.0785666421134295, expected -2.078566643110892` — 1.0e-9 away, which is design D-38's whole argument |
| `LogDensity.normal` | the check on the scale removed | 2 tests | `normal sigma: got -Infinity, expected NaN` |
| `Real.poissonSum` | the zero-count branch removed, so `0 log 0` is formed | `poissonSum is exact at a rate of 0, 1e-300 and 1e-9` | see below — **it survived first** |
| `LogDensity.orderedLogistic` | the stable difference replaced by the difference of two probabilities | the mpmath cases | see below — **it survived first** |

**Two mutations survived, and fixing that is the only change made to an existing test.**

The `poissonSum` mutation survived because the suite read the zero-rate case through
`Reverse.valueAndGradient` only, and the reverse-mode interpreter has its **own** `poissonSum`: the
mutation was in the default that `Real[Double]` and the oracle inherit, and no assertion reached
it. The test now also reads the rate of zero through the `Double` interpreter and through the
oracle, in value and in derivative — four assertions where there were none — and the mutation is
caught. The gap was not in the code but in which interpreter the test happened to use, which is
exactly the kind of thing only a mutation finds.

The `orderedLogistic` mutation survived because of an accident of binary arithmetic. The case meant
to catch it was two cut points one rounding apart — 1.0 and 1.0 + 1e-15 — and there the naive
difference is *exact*: the gap is five units in the last place of 1, and five units in the last
place of a half is exactly representable too, so the subtraction near a half loses nothing. The
discriminating case is a **saturated** category instead: for the second of four categories at a log
odds of 30 both probabilities are within 1e-13 of one, their difference keeps three digits of
sixteen, and the naive form is 1.3e-5 relative away from mpmath. Four such cases were added, at log
odds 15 and 30, and the tiny-gap cases were kept with a comment saying what they do *not* test.

### No statistical test in this phase

The definition of done asks every statistical test to state its standard error and its threshold.
This phase has none to state: differentiation is deterministic, so every comparison here is against
an analytic value, an independent implementation or a 50-digit reference, at a stated tolerance. The
one randomised test is a ScalaCheck property over arbitrary doubles, whose assertion is a contract
rather than an estimate.

### Known limits at the end of phase 2

1. **No `LogDensityUnnormalized`** (D-45): the variant without the normalising constants waits for
   the sampler that benefits from it, in phase 4.
2. **`Real[Double]` is not optimised** (D-46): the value-only path inherits the boxing defaults and
   is measurably slower than the taped path on a vectorised model.
3. **A continuous predictor is not vectorised** (D-47): a multilevel regression with a covariate has
   a tape linear in the number of observations. The measurement is recorded; the fix is a fused
   linear-predictor primitive, for the phase that has such a model.
4. **The oracle's `lbeta` derivative is the same formula typed twice** (D-38), not an independent
   derivation; the independent check for it is central differences.
5. **The gradient at an invalid parameter is zeros, not `NaN`** (D-40). Harmless because the value
   is `NaN` and the proposal is rejected on the value, but it is a thing to know before reading a
   gradient without looking at the log density first.
6. **No cumulative distribution functions** still, as at the end of phase 1b: the 152 deferred
   values of the Stan Math fixture are unchanged by this phase, which adds no new law.

## Phase 3 — transforms, named parameters and models

249 tests, 243 fast and 6 slow, up from 190 — 59 added by this phase, of which 19 are the
applicative laws. The 184 fast tests of phases 0 to 2 are untouched; no tolerance, seed or
assertion was weakened anywhere.

### The constraint transforms

Against ports of `stan/math/prim/constraint` and against Stan's own test files. Two things are
asserted for every family, and they are not the same thing: the **value** is what the model sees,
and the **log Jacobian** is what makes the density on the unconstrained space the right density —
get it wrong and the posterior moves while every value stays plausible.

| Check | Against | Tolerance | Result |
|---|---|---|---|
| 18 lower-bound and 9 upper-bound cases | `transforms.json` | 1e-12 relative | green |
| 27 interval cases | `transforms.json` | 1e-12 relative | green |
| the 9 of those that carry one, against the fixture's own finite difference | `transforms.json` | 2.6e-8, the error the fixture reports for itself | green |
| 9 offset-multiplier cases | `transforms.json` | 1e-12 relative | green |
| 15 ordered cases, their Jacobians, their finite differences and their inverse | `transforms.json` | 1e-12 relative | green |
| 15 sum-to-zero cases, and the inverse **derived here** | `transforms.json` | 1e-12 relative | green, and the values sum to zero to 1e-12 |
| 15 simplex cases, their Jacobians, their finite differences and the round trip the fixture states | `transforms.json` | 1e-12 relative | green |
| 12 Cholesky correlation factors, their Jacobians and their inverse | `multilevel.json` | 1e-12 relative | green; rows of norm one to 1e-12 |
| the same 12 against the fixture's numerical determinant | `multilevel.json` | no further from it than the fixture's own closed form, which at K = 5 is 1.9e-6 away | green |
| the 5 cases Stan's own transform tests assert, each read by name | `lub_transform_test.cpp`, `ordered_transform_test.cpp`, `simplex_transform_test.cpp` | 1e-12 relative | green |
| `Interval(0, 1)` at `x = -1000` | Stan's `underflow` case | exact | green: **exactly 0**, and a log Jacobian of -1000 rather than `NaN` |
| the simplex of the empty vector | Stan's `simplex_0` case | exact | green: one component, equal to 1 |
| every transform's round trip, on random points | itself | 1e-12 relative | green, on `\|y\| <= 4` (design D-59) |
| the round trip of a saturated correlation | the conditioning of `atanh` | `1e-14 cosh²(y)` out to `\|y\| = 10` | green |
| the log Jacobian of the seven square families | a finite difference per coordinate, computed in the test | 1e-6 | green |
| the unconstrained sizes of all seven shapes | — | exact | green |
| 14 values outside their constraint | — | exact | green: all `Left`, each naming what it refused |
| `constrain` on arbitrary doubles, `NaN` and `±Inf` included | — | — | green: a value every time, never an exception |

The finite differences deserve a word. Three of them are the fixture's own, computed when it was
built, and the fixture states its own worst error — 2.6e-8 on `transforms.json`. For the Cholesky
factor the fixture's two numbers differ by 1.9e-6 at K = 5, because a 10 by 10 numerical
determinant is the noisy quantity; the test therefore asserts that our closed form is no further
from the finite difference than the fixture's own closed form is, and asserts the closed form
itself to 1e-12 separately. The seven square families get a finite difference computed here, which
shares nothing with either.

### `ParamSpec`

| Check | Result |
|---|---|
| the layout of an eight-block spec: names, sizes, constraints, order, total size | green |
| every value's CmdStan name, for a scalar, a vector, a matrix and a Cholesky factor | green, column major (D-50) |
| the reading, against the transforms applied by hand to the slices the layout implies | green to 1e-15 on the values, 1e-14 on the summed Jacobian |
| a spec with no constrained block adds **exactly** zero | green |
| two blocks of one name | green: `Left(DuplicateParameter)`, naming the name |
| the reading is the same function in `Double`, on the tape and in the oracle | green, gradient to 1e-12 |
| the 19 applicative laws, with discipline | green (D-51) |
| `mapN` reads the blocks in the order they were written, at two arities | green |

### `Model`

| Check | Against | Tolerance | Result |
|---|---|---|---|
| the target is the prior, the likelihood and the Jacobians, and nothing else | the three computed separately | 1e-14 relative | green |
| the gradient of the target, on eight schools centred, non-centred, and a model with one block of **every** constraint | the dual-number oracle | 1e-12 relative | green |
| the same | central differences | 1e-6 | green |
| a point becomes named values and comes back | itself | 1e-12 relative | green |
| the named values are the constrained values, under the layout's names, column major | `Model.constrain` | exact | green |
| a missing name, a vector of the wrong length, a value outside its constraint | — | exact | green: `UnknownParameter`, `DimensionMismatch`, `InvalidArgument` naming the block (D-60) |
| a model whose two blocks share a name | — | exact | green: refused before anything is read |
| `priorOnly` | the prior computed alone | exact and 1e-14 | green: the likelihood is **exactly** zero and the prior is unchanged |
| a derived quantity, `theta = mu + tau z` | the formula | 1e-15 relative | green |
| specs composing beyond the arities `mapN` covers | the ninth block's value and Jacobian | 1e-13 | green |

### The two readings of the eight schools

The data is Rubin (1981), as posteriordb carries it: the only data in this repository that is not
invented, and public.

| Check | Against | Tolerance | Result |
|---|---|---|---|
| `logPrior` term by term, over random points including `tau` down to 0.01 | the three law values of phase 1b | 1e-13 relative | green |
| `samplePrior`'s three streams | the same law values' `sample`, same seed | **bit for bit** | green |
| `simulateData` | a Gaussian per school, same seed | **bit for bit** | green |
| 100 000 prior draws of `mu` | Gaussian(0, 5), Kolmogorov-Smirnov | 1.95/sqrt(n), the 0.1 % point | green |
| 100 000 prior draws of `tau` | half Cauchy(5), Kolmogorov-Smirnov | 1.95/sqrt(n) | green — a half Cauchy has no moment to test, so only `mu` gets one |
| the mean of `mu` | 0 | 4 standard errors | green |
| the centred and non-centred models | each other, through `theta = mu + tau z` and its Jacobian `8 log tau` | 1e-12 relative | green |
| `conditionedOn(simulated)` | the model on the observed data | exact | green: the likelihood changes, the prior and the parameters do not |

The last one is the test worth keeping. The two parameterisations describe the same posterior in
different coordinates, and the identity

```
centred.logDensity(mu, tau, theta) + 8 log(tau) = nonCentred.logDensity(mu, tau, z)
```

holds to 1e-12 over random points. If it failed, one of the two models would be fitting something
else — which is the mistake the non-centred form exists to avoid.

### Mutations tried

Ten, one per component of the phase, every one detected on the first run.

| Component | Mutation | Test that failed | What it said |
|---|---|---|---|
| `Interval` | the log Jacobian through the probability, `log(p) + log(1 - p)` | Stan's `underflow` case | `obtained -Infinity, expected -1000.0` |
| `Ordered` | the Jacobian sums every unconstrained value, not the gaps | 3 tests, Stan's `ordered_j` among them | `obtained -6.0, expected -7.0` |
| `Simplex` | the `0.5 log(N + 1)` offset dropped | the 15 simplex cases | `obtained -4.308800583443201, expected -3.9622269931632284`, and the finite difference too |
| `SumToZero` | the orthogonal weights replaced by `1/n` | the 15 sum-to-zero cases **and** the 15 simplex cases | `obtained 3.02736577944728, expected 2.1406708717792697` |
| `CholeskyFactorCorr` | the `0.5 log1m(sum of squares)` half of the Jacobian dropped | the 12 factor cases | `obtained -0.6379479500547498, expected -0.7768126735637668` |
| `ParamSpec.product` | the second block read from the first one's offset | 2 tests | `tau: obtained 1.4918246976412703, expected 0.6065306597126334` |
| `Block.names` | a matrix named row by row | the CmdStan names | the names are in the wrong order |
| `Model.target` | the log Jacobians not added | 2 tests | `obtained -43.703407531220634, expected -44.40340753122064` |
| `Model.unconstrain` | the names no longer checked first | the clashing model | `a duplicate name gave Right(...)` |
| `EightSchools.nonCentred` | `theta = mu + z`, the scale dropped | the two parameterisations | `obtained -59.46195669335476, expected -68.53524913323237` |

### Known limits at the end of phase 3

1. **The prior consistency test is two thirds of what §5.5 asks for.** The identity and the streams
   are asserted; the comparison against MCMC samples from `priorOnly` needs a sampler and arrives
   with phase 4.
2. **No `Ordered` prior on the gaps.** `c0 + cumulativeSum(inc)` with a log-normal prior on the
   increments is the other way to build cut points, and the plan keeps both; the models that need
   it arrive with the nowcasting components.
3. **`cholesky_corr_transform`'s 12 cases are used, `psis_loo` and `power_scaling` still are not**:
   they belong to phase 6b.
4. **`.mapN(Params.apply)` is not available** (D-52): a model writes a one-line polymorphic lambda
   instead. This is a language limit, not a design choice, and it is documented in chapter 2.
5. **No `OffsetMultiplier` on a vector with per-element offsets.** Stan allows a vector of offsets
   and multipliers; the constraint here takes two scalars, which is what the specification lists.

## Phase 4 — Metropolis, static HMC, NUTS and the warmup

297 tests, 291 fast and 6 slow, up from 249 — 48 added by this phase. The 243 fast tests of phases
0 to 3 are untouched; no tolerance, seed or assertion was weakened anywhere, and the register of
encapsulated local mutation stays at 27 sites because the sampler needed none (design D-75).

Every Monte Carlo threshold below is `sd / sqrt(ESS)` with the effective sample size estimated from
the chains themselves, and four standard errors is the budget. A threshold built on the number of
draws rather than the effective number would fail a correct sampler.

### The integrator

| Check | Against | Tolerance | Result |
|---|---|---|---|
| the 11 cases of `expl_leapfrog_test.cpp`, in Stan's own `V`, `q`, `p`, `g` | Stan's own assertions | the fixture's own, 5e-14 for ten of them and 5e-13 for the largest step | green |
| a step forwards then backwards | the starting point | 1e-14 relative | green: the integrator is reversible, which is what makes the Metropolis correction valid |
| the energy error of a trajectory of fixed length, as the step size halves four times | the `epsilon²` law | each ratio in (3, 5); the whole span in (40, 100) | green |
| a metric as a change of variables: a step with `diag(m)` against a unit-metric step on the rescaled target | each other | 1e-12 relative | green |
| a momentum drawn from a diagonal and from a dense metric | a chi-squared of as many degrees of freedom as dimensions | 4 standard errors | green |
| the energy of a `NaN` point | — | exact | green: `+Inf`, which is what makes the proposal divergent |

### The tree

| Check | Against | Tolerance | Result |
|---|---|---|---|
| `build_tree` at depth 3 on `gauss3D`: `rho`, both `p`, both `p_sharp`, the final state, 8 leapfrog steps, `log_sum_weight`, `sum_metro_prob` | `unit_e_nuts_test.cpp`, Stan's own `EXPECT_FLOAT_EQ` | 1e-6 relative | green |
| the same eleven numbers | the NumPy port the fixture ships | 1e-12 relative | green |
| the subtree summary under two different seeds | itself | exact | green: only the proposal uses the generator |
| the generalised U-turn criterion | the 2 cases Stan asserts | exact | green |
| the same, on 6 asymmetric cases **the fixture cannot show** | the definition | exact | green (see the mutations) |
| the summed Metropolis probability on a trajectory that gains energy | at most one per step | exact | green (see the mutations) |
| a trajectory whose energy error passes 1000 | — | exact | green: divergent, and therefore invalid |

### The warmup

| Check | Against | Tolerance | Result |
|---|---|---|---|
| the 9 window schedules, including the rescaling below 150 iterations and the absence of adaptation below 20 | `windowed_adaptation.hpp`, ported | exact | green: for 1000 iterations the metric is re-estimated at 99, 149, 249, 449, 949 |
| one acceptance statistic equal to the target leaves the step size at 1 | `stepsize_adaptation_test.cpp` | 1e-14 relative | green |
| the dual-averaging trajectory, all ten steps and the completed `exp(xBar)` | the port's trajectory | 1e-12 relative | green |
| a statistic above one, and a `NaN` | Stan's cap, and the rejection convention | exact | green |
| the variance regulariser on ten identical draws in ten dimensions | `var_adaptation_test.cpp`: 3.333e-4 | 1e-14 relative | green |
| the diagonal and dense accumulators on 2000 known draws | the sample variance and covariance computed directly | 1e-12 and 1e-10 | green, and the dense estimate is symmetric and positive definite |
| the initial step-size heuristic on a Gaussian and on one 100 times narrower | Stan's `init_stepsize` | the two must differ by more than 20 times | green: about 1 and below 0.05 |
| the whole state machine over 1000 warmup iterations | the schedule | exact | green: the metric changes at exactly those five iterations |

### The samplers

| Check | Against | Tolerance | Result |
|---|---|---|---|
| a standard Gaussian in 5 dimensions, 4 chains: means, variances, the 5th and 95th percentiles | the closed forms | 4 MCSE | green, with an effective sample size above 400 per coordinate |
| a Gaussian correlated at 0.8 in 10 dimensions, 4 chains: means and variances | the closed forms | 4 MCSE | green |
| its 15 pairwise correlations | 0.8 | 4 standard errors | green |
| static HMC on a Gaussian correlated at 0.5 in **100 dimensions**: the slowest direction's mean, and the hundred variances pooled | the closed forms | 4 MCSE | green, accepting 0.87 of the time |
| a random walk on the Gamma(33.5, 4.2) of `worked_examples.json`: the mean and the standard deviation | 7.976190476190475 and 1.378075821760741 | 4 MCSE | green |
| the three kernels on one target | each other and the closed form | 4 MCSE, plus a span of 5 | green |
| Gamma-Poisson, Normal-Normal and Beta-Binomial, each through its own constraint | the conjugate closed forms | 4 MCSE | green |
| the eight schools, non-centred, 4 chains through `runNuts` | posteriordb's reference summary: `mu` near 4.4 and `tau` near 3.6 | 0.6 and 0.8, the reference being itself Monte Carlo | green |
| 4 chains computed in parallel | the same 4 in sequence | **bit for bit** | green (section 2.4's obligatory test) |
| two calls of one transition, and the arrays it was handed | each other, and themselves | exact | green |
| the same seed twice, and two seeds | each other | exact | green |

### What the sampler says about its own work

| Check | Result |
|---|---|
| mean tree depth on a standard Gaussian | green: between 1 and 4, where a criterion that never fired would saturate at 10 |
| a step size of 1e-4 with a maximum depth of 6 | green: depth exactly 6 and 63 leapfrog steps every time, and no divergence |
| the centred funnel against a Gaussian | green: divergent transitions on the funnel, none on the Gaussian |
| the adapted diagonal metric on scales spanning 1e-2 to 1e2 | green: every variance within a factor 0.4 to 2.5 of the truth |
| a starting point where the density is not a number | green: refused, and the error says so |

### The measurements

**A dense metric against a diagonal one**, on a Gaussian correlated at 0.95 in 10 dimensions,
1000 warmup and 1000 samples, Apple M2 Pro with OpenJDK 25. The cost is counted in gradients
because that is the unit of work of a Hamiltonian method, and the direction measured is the slowest
one — the average of the coordinates.

| Metric | Effective samples | Gradients | Per gradient | Adapted step size |
|---|---|---|---|---|
| diagonal | 21 | 9 764 | 0.0021 | 0.16 |
| dense | 600 | 6 472 | **0.0926** | 0.66 |

A factor of **43**, and it comes from both halves: the dense metric earns four times the step size
*and* twenty-eight times the effective samples. The suite asserts a factor above 5, which leaves
room for the seed and still fails if most of the gain is lost. The adapted covariance's
off-diagonal entries come out between 0.6 and 1.2 against a true 0.95.

**The acceptance after warmup**, on a Gaussian correlated at 0.5 in 8 dimensions:

| | value |
|---|---|
| mean acceptance over the last 50 warmup iterations | 0.768 to 0.781 |
| `exp(x)` at the end of warmup | 0.23 to 0.51 |
| `exp(xBar)`, the completed step size | 0.46 to 0.54 |
| mean acceptance while sampling | 0.84 to 0.93 |

The statistic dual averaging controls lands on its target; the step size it leaves behind is
conservative, so the realised acceptance is above the target. That is Stan's behaviour too, and the
criterion is tested as what it is about — above the target at one step size, below it at two
(design D-71).

### Mutations tried

Thirteen, one per component and three more that the first round showed were needed. **Four survived
the first run**, and each one was a missing test rather than a wrong implementation.

| Component | Mutation | Test that failed | What it said |
|---|---|---|---|
| `Leapfrog.evolve` | a full step of momentum instead of a half | 3 of 6 `LeapfrogSuite` tests | `evolve_1: V: obtained 1.6584988776097886, expected 1.67676034808195` |
| `Leapfrog.updatePosition` | the metric dropped from the position step | the change-of-variables property | `position 0: obtained -1.289108540184802, expected -1.112912742986` — **after the test was added** |
| `Metric.sampleMomentum` | `sqrt(inverse)` instead of its reciprocal, in the diagonal branch | the momentum's covariance | `diagonal: the mean of p' M^-1 p is 20.2, expected 3` — **after the diagonal case was added** |
| `Nuts.criterion` | one end checked instead of both | the asymmetric cases | `the start has turned: criterion gave true, expected false` — **after they were added** |
| `Nuts.buildTree` | the base case stops accumulating `rho` | the fixture | `Stan rho(0): obtained -1.0, expected -11.401228` |
| `Nuts.buildTree` | the Metropolis contribution no longer capped at one | the gaining trajectory | `11.58 over 8 steps, which is more than one per step` — **after the test was added** |
| `Nuts.transition` | the top-level criterion never stops the doubling | the variance of a standard Gaussian | `estimate 0.634092159803493, truth 1.0, \|z\| = 8.3` |
| `DualAveraging.learn` | the statistic no longer capped at one | the port's trajectory | `the step size after 6 statistics: obtained 8.945867791034907, expected 4.849226902267655` |
| `DualAveraging.completed` | `exp(x)` instead of `exp(xBar)` | the port's final value | `obtained 0.5640943957812794, expected 1.1411619037506946` |
| `WindowSchedule` | the lookahead that stretches the last window dropped | the 9 schedules | `warmup 1000: re-estimated at List(99, 149, 249, 449, 849), expected (..., 949)` |
| `DiagonalMoments.regularised` | the ridge dropped | `var_adaptation_test.cpp`'s case | `obtained 0.0, expected 3.333333333333333E-4` |
| `Mcmc.run` | the sampling phase uses the unit metric, not the adapted one | the badly scaled Gaussian | `estimated the variance of coordinate 0 as 1.0, 10000 times the true 1.0E-4` |

**The four survivors are the phase's most useful result**, and they share a cause: the fixture pins
the *unit-metric* case, where several distinctions collapse.

- Stan's eleven leapfrog cases are all one-dimensional with a unit metric, so **nothing in them
  mentions the metric at all**. Dropping it from the position update changed no asserted number.
  The test added is the equivalence a metric is: a step with `diag(m)` on a target equals a
  unit-metric step on the target rescaled by `sqrt(m)`, under `q = S x` and `p = S^-1 p~`. It
  pins the metric in the position step and in the energy at once.
- The momentum test used a dense metric only, so the diagonal branch — the default — was never
  exercised. One `forEach` over both shapes, with variances of 2, 0.5 and 4 so that a square root
  and its reciprocal are nowhere near each other.
- Both of Stan's criterion cases are symmetric: `(1, 1, 2)` and `(1, -1, 0)`. The second is false
  either way, because `(-1) · 0` is not positive. Six asymmetric cases were added, read off the
  definition, where one end separates and the other has turned.
- The fixture's trajectory starts at an energy far above `H0`, so every one of its eight steps
  contributes less than one and the cap is never reached. A trajectory started at `q = (6, 6, 6)`
  moving towards the mode gains at every step, and there the cap is the difference between an
  acceptance statistic of 1.45 and one of 1.

### Known limits at the end of phase 4

1. **The doubling loop is pinned by no fixture** (D-65). Stan ships no test for it; what stands
   behind it is the tree-depth behaviour, the funnel, and every statistical test in the suite. If
   phase 6's posteriordb comparison disagrees with Stan anywhere, this is the first place to look.
2. **`testkit.Ess` is not the validated estimator** (D-74). It sizes thresholds and nothing else,
   and it overstates the effective sample size for a chain that has barely moved — which is why the
   random-walk tests also assert the span of the draws. Phase 5 replaces it.
3. **No `LogDensityUnnormalized` still** (design D-45). The sampler is here, so the variant without
   the normalising constants now has a caller to justify it; it was not needed to make this phase
   work, and adding it means a second copy of nineteen densities to keep right. Deferred again,
   deliberately, with the benefit now measurable.
4. **The dense accumulator allocates a `d * d` array per draw.** Immutable, as the rest is, and not
   measured: the dense metric is not the default and a thousand warmup draws in ten dimensions is a
   hundred thousand doubles in total. If a model needs a dense metric in fifty dimensions this is
   the first thing to measure.
5. **E-BFMI is not computed.** The energy of every transition is reported, which is what phase 5
   needs to compute it; the diagnostic itself belongs there.
6. **`Init.PriorMedian` without a generative part runs the sampler on the prior**, which costs a
   short warmup of its own. That is what the specification asks for, and the generative route is
   much cheaper when a model has one.

## Phase 5 — the diagnostics and CmdStan's CSV

330 tests, 324 fast and 6 slow, up from 297 — 33 added by this phase. The 291 fast tests of phases
0 to 4 are untouched; no tolerance, seed or assertion was weakened, and the register of
encapsulated local mutation stays at 27 sites.

### The fourteen values

Seven statistics on each of two columns of the four Bernoulli chains Stan's own tests use, each
asserted **twice**: against Stan's assertion at Stan's own tolerance, and against the repository's
line-by-line port at 1e-10, which is the sharper comparison wherever Stan's tolerance is loose.

| Statistic | `lp__` | `theta` | Stan's tolerance | Result |
|---|---|---|---|---|
| `rhat_basic_split` | 1.00035489482 | 1.00721797217 | 1e-10 | green |
| `ess_basic` | 1335.41366787 | 1377.5030282 | 1e-8 | green |
| `rhat_rank` | 1.00073 | — | 1e-5 | green |
| `ess_bulk` | 1512.7684 | — | 1e-4 | green |
| `ess_tail` | 1591.9707 | — | 1e-4 | green |
| `mcse_mean` | 0.02016 | — | 1e-4 | green |
| `mcse_sd` | 0.03553 | — | 1e-4 | green |

| Other check | Against | Tolerance | Result |
|---|---|---|---|
| the autocovariance of `ar1.csv`, first six lags and its length | `autocovariance_test.cpp`, and the port | 0.01, and 1e-12 against the port | green: 1000 values |
| the five statistics where ArviZ 1.x differs | **ArviZ**, as a disagreement | more than ten tolerances away from ArviZ and within one of Stan | green (D-76) |
| a constant column, one infinite value, three draws | the contract | exact | green: `NaN` everywhere, and `NaN` from `rhat_basic` too |
| the rank transform's three structural properties | the fixture's own list | 1e-12 | green |
| the split: five draws become two halves of two, the middle one dropped | Stan's `floor((n+1)/2)` | exact | green |
| independent draws, ten seeds | R-hat below 1.01 and three effective sizes within 15 % of 4000 | 15 % | green |
| an AR(1) series at `phi = 0.8` | the formula `n (1 - phi) / (1 + phi)` | a factor of 2.5 either way | green |
| the upper tail on a sample with ties at the 95th percentile | the inclusive convention | exact | green (D-83) |
| the floor on `tau`, on an antithetic chain | `total * log10(total)` | exact | green |

### The summary and the intervals

| Check | Against | Tolerance | Result |
|---|---|---|---|
| the percentile interval of a Gamma(33.5, 4.2), both ends | `worked_examples.json` | 4 Monte Carlo standard errors, `sqrt(p(1-p)/n)` over the density | green |
| the shortest interval, both ends | `worked_examples.json` | the same | green |
| and that it is narrower than the percentile one | the shape of a skewed law | — | green |
| the probability of exceeding 10 and of exceeding 6 | `worked_examples.json` | 4 standard errors, `sqrt(p(1-p)/n)` | green |
| the shortest interval of a two-humped sample | — | — | green: it covers the gap, and its width says so |
| an empty sample, a single draw, a mass of 0 or 1.5 | the contract | exact | green |
| a summary's row names | the model's own `ParamSpec`, plus `lp__` first | exact | green: `lp__, mu, tau, z.1 … z.8` |
| a summary's moments on a Gamma(2, 0.5) posterior | the closed form | 4 MCSE | green |
| the table's formatting | the root locale | exact | green: no comma anywhere (D-82) |
| E-BFMI of independent energies | the closed form, 2 | 0.1 | green |
| E-BFMI on a centred funnel against a Gaussian | Betancourt's threshold of 0.3 | — | green: 0.11 and 0.09 against 1.05 and 1.12, with 7 divergences against 0 |
| the counts of divergences and saturated depths | a run made to saturate | exact | green |

### CmdStan's CSV

| Check | Against | Tolerance | Result |
|---|---|---|---|
| a real CmdStan file, comments before **and** after the header | `bern1.csv` | 1e-12 on the first draw | green: 8 columns, 1000 draws |
| the four chains as one fit | the fixture's own independent reader | **bit for bit** | green |
| a round trip of arbitrary doubles, `NaN` and `±Inf` included | itself | **bit for bit** | green |
| a fit of four chains as four files and back | itself | exact | green |
| the four structural rules CmdStan's reader applies | `cmdstanpy`'s own parser, read from its source | exact | green (D-80) |
| seven malformed files | the contract | exact | green: each a `Left` naming the source |
| `nan`, `inf`, `-inf`, `NaN`, `Infinity` | CmdStan's spellings | exact | green |
| a posteriordb reference summary, its rows and its per-chain diagnostics | the file | exact | green: 10 chains of 10 000, every R-hat below 1.01 |
| `Draws` as a rectangle: ragged chains, a narrow draw, a repeated name | the contract | exact | green, each naming what was wrong |
| `Draws` read three ways, and each draw repeated | the rectangle it came from | exact | green |

**The ArviZ check, run rather than asserted.** `reference/check_cmdstan_csv.py` renders the four
real Bernoulli chains back out through this library's renderer and asks Stan's own tooling to read
them:

```
cmdstanpy read: 4 chains, 1000 draws, 8 columns
arviz groups: ['/', '/posterior', '/sample_stats']
  theta: ess 1407.5, rhat 1.006790
  theta: identical to the original to the last bit: True
```

It took three attempts, and the two failures are the useful part:

1. **No trailing comment block** — `cmdstanpy` raised "Unable to count warmup and sampling draws".
   Its reader locates four blocks in order and the last is the timing footer CmdStan always writes;
   without it the file is refused outright, however well-formed the rows are.
2. **`num_warmup = 0` with the adaptation engaged** — "Must specify iter_warmup > 0 when
   adapt_engaged=True". The reader validates the configuration it parsed, not only the shape.

Neither would have been caught by any amount of reading the format, and neither affects our own
parser, which reads its own output happily. `StanCsvSuite` now asserts all four rules so that
`sbt test` catches a regression without Python in the loop.

### Mutations tried

Fourteen, one per component. **Two survived**, for the same reason as in phase 4: the fixture's own
chains cannot separate two of Stan's conventions.

| Component | Mutation | Test that failed | What it said |
|---|---|---|---|
| `autocovariance` | unbiased, divided by `n - t` | 3 of 8, `ess_basic` among them | `obtained 1333.402201889681, expected 1335.41366787` |
| `splitChains` | the second half from `n/2` | the five-draw split, and the rank statistics | `the second half is List(3.0, 4.0)` |
| `rankTransform` | the offset `1/2` instead of `3/8` | `ess_bulk` | `obtained 1512.6716751814292, expected 1512.7684` |
| `essBasic` | the chains split, as ArviZ does | `ess_basic`, and the ArviZ gap | `obtained 1341.6851277442772, expected 1335.41366787` — **exactly ArviZ's number** |
| `mcseSd` | the unsplit effective size of `\|x - mean\|` | `mcse_sd` against the port | `obtained 0.035597364762789255, expected 0.035530465913680566` |
| `ess` | the monotone step dropped | 2 tests | `theta.ess_basic: obtained 1219.41, expected 1377.50` |
| `Intervals.hpd` | the middle window instead of the narrowest | the shortest interval | it stopped being narrower than the percentile one |
| `Summary.of` | `lp__` dropped | the row names | `the rows are List(rate)` |
| `SamplerReport.lowEnergyChains` | the comparison reversed | 2 tests | a tiny step size was flagged and the funnel was not |
| `StanCsv.parse` | comments skipped only before the header | 4 of 8 | `row 1 has 1 values, the header has 8` |
| `StanCsv.render` | the timing block dropped | the four rules | `the trailing block is not the timing block` |
| `Draws.of` | raggedness no longer checked | the rectangle | `a chain of a different length was accepted` |
| `essTailParts` | `>` for the upper tail | the tied sample | `the upper tail is 1133.50, … rather than the inclusive 533.06` — **after the test was added** |
| `ess` | the floor on `tau` dropped | the antithetic chain | `the effective size is -344523.74 where the floor puts it at exactly 3000.0` — **after the test was added** |

**The two survivors, and what closed them.**

The **upper tail's inclusive comparison** is invisible on Stan's own chains, because the tail
diagnostic is the smaller of two effective sizes and there the *lower* tail is the smaller one.
`essTailParts` is now public and the suite asserts the upper half on a sample built to separate the
conventions: four chains of the integers 0 to 19, whose 95th percentile is exactly 18 — reached by
96 draws and exceeded by only 48. The inclusive convention gives 533 effective samples there and
the exclusive one 1133.

The **floor on `tau`** binds only for a sample whose autocorrelations are strongly negative, which
no posterior sample is. An antithetic chain is: alternating values with a little wobble, where the
unfloored estimate of the integrated time goes negative and the effective size comes out at
**-344 524**. The floor puts it at exactly `1000 log10(1000) = 3000`, and that equality is what the
test asserts.

### Known limits at the end of phase 5

1. **`testkit.Ess` is still there and still not the reference.** It sized the thresholds of phase 4
   and is now redundant: `Convergence.ess` is the validated one. Phase 6 should point the sampler
   suites at `diagnostics` and delete it; doing it here would have meant `inference`'s tests
   depending on `diagnostics`, which is backwards in the module graph. The two agree to a few per
   cent on the chains both see, which is all `testkit.Ess` was ever used for.
2. **No LOO, no power scaling** (plan §5.7's "model criticism"): §8.2 assigns them to phase 6b with
   the multilevel models, and they need `PointwiseLikelihood` on a model, which no model has yet.
3. **`Summary` has no `ess_tail`-based MCSE and no `mcse_sd` column.** Both are computed and tested
   in `Convergence`; the row carries the four columns the specification lists, and widening it is a
   change to a published case class that should wait for a reason.
4. **`LogDensityUnnormalized` is deferred a third time** (D-84), now with the arithmetic written
   down: of the order of ten tape nodes saved against the 89 a multilevel model costs.
5. **`StanCsv.render` writes placeholders** for the step size, the mass matrix and the elapsed
   time, because a `Draws` holds none of them. A file this library writes is therefore readable but
   not a faithful record of the run that produced it; carrying the tuning would mean `stan-io`
   depending on `inference` (D-80).
6. **No `Draws` from a `Chain` yet.** `Summary.of` takes chains and `StanCsv` takes `Draws`, and the
   bridge between them — which needs the sampler's seven columns — is written by hand in the
   manual's chapter 9 and in `check_cmdstan_csv.py`. It belongs in `effect`, with the writer.

## Phase 6 — the reference posteriors and simulation-based calibration

354 tests, 336 fast and 18 slow, up from 330 — 24 added by this phase, half of them slow. The 324
fast tests of phases 0 to 5 are untouched; no tolerance, seed or assertion was weakened, and the
register of encapsulated local mutation stays at 27 sites.

This is the phase where the library is compared against **Stan itself**, on nine models, rather
than against Stan's unit tests. Everything before it checked a piece; this checks the composition.

### The nine reference posteriors

Each Stan program was translated by hand into the Scala API, fitted with four chains of a thousand
warmup and a thousand kept samples, and compared parameter by parameter against the reference
summary posteriordb ships — ten chains of a thousand thinned draws of a long Stan run. The rule is
the collection's own: `|mean_ours - mean_ref| <= 4 sqrt(mcse_ours² + mcse_ref²)`, and the same for
the standard deviation.

| Posterior | What it exercises | Parameters compared | Result |
|---|---|---|---|
| `eight_schools-eight_schools_noncentered` | a multilevel model, a positive scale, a derived quantity | 10 | green |
| `arK-arK` | an autoregression of order 5 over 195 rows | 7 | green |
| `arma-arma11` | an error recursion over 200 steps | 4 | green |
| `garch-garch11` | a bound that depends on another parameter, a recursive likelihood | 4 | green |
| `kidiq-kidscore_momiq` | a plain regression, 434 rows | 3 | green |
| `earnings-logearn_height` | a regression on a log scale, 1192 rows, no prior at all | 3 | green |
| `dogs-dogs` | a logistic regression over 750 Bernoulli cells | 3 | green |
| `low_dim_gauss_mix-low_dim_gauss_mix` | ordered means, a two-component mixture over 1000 rows | 5 | green |
| `gp_pois_regr-gp_pois_regr` | a latent Gaussian process, Poisson counts, a **differentiated Cholesky** | 13 | green |

**52 parameters, every mean and every standard deviation inside the budget, and every one of our
own fits converged first** (R-hat below 1.01 and a bulk effective size above 100, asserted
separately so that a comparison against a chain that had not mixed would say so rather than report
a gap). The suite takes 3 minutes 15 and lives in `src/slow/scala`.

Before any of them is fitted, a fast suite checks the ports themselves: all nine load, every target
is finite at two points, **every gradient agrees with the dual-number oracle to 1e-12** — the
Gaussian process's Cholesky included — and central differences agree to 1e-5. And every name the
reference summaries report is produced by its port, as a parameter or as a derived quantity, so a
comparison cannot silently skip one.

Three of the references report a quantity the model does not carry as a parameter, and each is a
`derived`: `theta` of the non-centred eight schools, `beta1` of the GARCH, and `f` of the Gaussian
process.

### The two parameterisations of the eight schools

| Check | Result |
|---|---|
| the centred form produces divergent transitions | green: more than half a per cent of its transitions |
| the non-centred form produces almost none | green: under two in a thousand |
| and the first has more than ten times the second | green |
| `tau`'s bulk effective size more than doubles | green |
| the energy diagnostic improves | green |
| the two still agree on `tau`'s posterior mean | green |

The contrast is the point. A sampler that reported divergences everywhere would pass the first
check and fail the second, and one that reported none would fail the first.

### Simulation-based calibration

Three small generative models, 256 replications each, samples thinned to 63 per fit, ranks binned
into 16 of 4 possible values, against the 0.1 % point of chi-squared with 15 degrees of freedom —
37.697. Nine parameters in all, so the announced failure rate is about 1 run in 100.

| Model | Parameters | Result |
|---|---|---|
| a Gaussian location and scale, 12 observations | `mu`, `sigma` | green |
| a Gamma-Poisson rate, 20 counts | `rate` | green |
| four varying levels, non-centred | `mu`, `tau`, `z.1` … `z.4` | green |

And the machinery itself, in the fast suite: ranks in range and one per replication, a vector
parameter ranked value by value under CmdStan's names, the statistic exactly 0 on perfectly uniform
ranks and above 1000 on ranks piled in one bin, and `NaN` when the bins do not divide the ranks
evenly.

**The test that gives the rest their meaning**: a model whose density says `Gamma(3, 4)` while its
simulation draws from `Gamma(3, 1)` — a prior written twice and differently, which is the mistake
calibration exists to find — is rejected at the 0.1 % level in 48 replications, while the honest
version passes. Without that, a calibration suite that always passed would prove nothing.

### The stress suite

`sbt -Dbayes4s.stress=true slow:test`, which takes fresh seeds from the clock, doubles the warmup
and the samples of every posteriordb fit and raises the calibration to 512 replications:

```
18 tests, 0 failed, seed 1793910010875
  three calibrations                 16s, 10s, 34s
  nine reference posteriors          51s to 1:54min each
```

Green on a seed nobody chose, which is what the weekly workflow is for.

### Mutations tried

Eight, one per component of the phase, every one detected.

| Component | Mutation | Test that failed | What it said |
|---|---|---|---|
| `garch11` | the Jacobian of the dependent bound dropped | the GARCH comparison | `alpha1: mean 0.614213 against 0.567284, gap 0.046929 over a budget of 0.012738` |
| `arma11` | the first prediction is `mu` instead of `mu + phi mu` | the ARMA comparison | `mu: mean 0.004038 against 0.006915, gap 0.002877 over a budget of 0.000820` |
| `gaussianMixture` | the mixture weights not on the log scale | the mixture comparison | caught by the convergence guard: `Rhat 1.7320 and a bulk effective size of 6` |
| `dogs` | the two counts of past outcomes swapped | the dogs comparison | `beta.2: mean -0.209233 against -0.358265, gap 0.149032 over a budget of 0.004204` |
| `lowerFactor` | the factor transposed | the Gaussian process comparison | `alpha: sd 0.712680 against 0.792822, gap 0.080142 over a budget of 0.073788` |
| `Sbc.once` | the fit conditioned on the observed data, not the simulated | all three calibrations | `mu: chi-squared 1824.00 over 16 bins` |
| `Sbc.once` | the samples no longer thinned | the multilevel calibration | `z.1: chi-squared 40.13`, and the two easy models still passed |
| `uniformityChiSquared` | the expected count per bin off by one bin | the known-ranks test | `perfectly uniform ranks gave 0.941, expected exactly 0` |

Two are worth a line. The **mixture** mutation never reached the comparison: putting the weights on
the wrong scale makes the posterior bimodal in a way the sampler cannot explore, and the
convergence guard caught it with R-hat 1.73. That is the failure one wants to see — "your fit is
broken" rather than "your fit disagrees with Stan by 0.3".

The **thinning** mutation failed on one of the three models and not the other two, which is where
it should bite: autocorrelation is highest in the multilevel model, and `z.1` came out at 40.13
against a critical value of 37.697. A single easy model would have let it through, which is why
there are three.

### Known limits at the end of phase 6

1. **`testkit.Ess` is still there.** Phase 5 noted it is redundant now that `Convergence.ess` is
   validated; pointing `inference`'s suites at `diagnostics` would invert the module graph, so it
   waits for a module that sits above both — `effect`, in phase 11.
2. **A differentiable Cholesky is written in a model, not in the library** (D-85). Fine at eleven
   dimensions and the wrong approach at a hundred. If a later phase needs a Gaussian process of any
   size, a fused primitive with its own adjoint is the answer, and the phase-2 benchmark is the
   instrument.
3. **A parameter-dependent bound has no `Constraint`** (D-85). The workaround is exact and is two
   lines in a model, and appendix A of the manual documents it; a `Constraint` case that closed
   over another parameter would be a different design.
4. **No LOO, no power scaling, no correlated-effects posterior**: §8.2 assigns all three to phase
   6b, with `PointwiseLikelihood` and the multilevel test models.
5. **256 replications is a modest calibration.** Talts et al. use a thousand or more. At 256 with
   16 bins the expected count is 16 a bin, which catches a gross miscalibration — as the deliberate
   one shows — and would miss a subtle one. The stress run doubles it; a sharper check belongs with
   the models it would be about.
6. **The posteriordb comparison uses one seed per run.** Nine fits of four chains is 3 minutes, so
   a sweep over seeds is not something to put in a suite; the weekly stress run is the sweep, one
   fresh seed at a time.

## Phase 6b — multilevel models and model criticism

377 tests, 356 fast and 21 slow, up from 354 — 23 added by this phase. The 336 fast tests of
phases 0 to 6 are untouched; no tolerance, seed or assertion was weakened, and the register of
encapsulated local mutation stays at 27 sites.

Two defects in earlier phases' code were found by this phase and fixed, both of them silent: a
matrix parameter was an array of objects at run time (D-95) and simulation-based calibration could
not rank a derived quantity (D-96). Both are described below with the test that now pins them.

### Pareto-smoothed importance sampling, against ArviZ at 1e-6

`reference/multilevel.json` carries `az.loo` on 20 observations by 4000 samples from the posterior
— an invented regression with one deliberate outlier — and `az.psense` on two power-scaling cases.
There is no port to read as a specification for either, so the installed ArviZ source was read
instead (D-89).

| Check | Reference | Result |
|---|---|---|
| `elpd`, its standard error and `p_loo` | `az.loo` | green at 1e-6 relative |
| the 20 pointwise `elpd` values | `az.loo` | green at 1e-6 |
| the 20 Pareto shape parameters | `az.loo` | green at 1e-6 |
| `lpd` per observation, the log mean likelihood | computed by hand from the same array | green at 1e-12 |
| the outlier is the **only** flagged observation | `k > 0.7` | green; and at 100 samples the threshold moves to 0.5 |
| `compare` orders by `elpd` and gives the error of a difference | a model against itself shifted by a constant | green: the error is exactly 0 |
| the two sensitivities of both power-scaling cases | `az.psense` | green at 1e-6 |
| the cumulative Jensen-Shannon distance | computed by hand on known inputs | green at 1e-12 |
| the four readings of the two numbers | the rule of Kallioinen et al. | green |

The relative effective number of samples PSIS needs for its tail length is Stan's tail estimate,
which reproduces ArviZ's `r_eff` to every digit that matters on these arrays — 0.870602 and
1.013745, giving tail lengths of 203, 203, 203 and 188 (D-90). No second effective-size
implementation exists in the library.

### The correlated varying effects, against an independent posterior

posteriordb has no model with correlated varying effects, so the reference was simulated and
fitted elsewhere: twelve clusters, 138 observations, an LKJ(2) prior on the Cholesky factor, and a
reference of eight NumPyro chains of 4000 samples with no divergent transitions. This library fits
the same `model.stan` and is held to posteriordb's own rule —
`|mean_ours - mean_ref| <= 4 sqrt(mcse_ours² + mcse_ref²)`, and the same for the standard
deviation.

| Parameter | Reference mean, sd | Result |
|---|---|---|
| `mu[1]` | 1.3174, 0.1877 | green |
| `mu[2]` | -0.4953, 0.0899 | green |
| `tau[1]` | 0.5871, 0.1638 | green |
| `tau[2]` | 0.1475, 0.1052 | green |
| `rho` | -0.1367, 0.4077 | green |
| `sigma` | 0.6715, 0.0435 | green |

The two hard ones are the point of the exercise. `tau[2]` is pressed against zero — a posterior
mean of 0.1475 against a standard deviation of 0.1052 — and a scale near zero leaves the
correlation it multiplies barely identified, which is why `rho` has a standard deviation of 0.41 on
a parameter confined to (-1, 1). Both means and both standard deviations are inside the budget, and
our own fit's R-hat and bulk effective number of samples are asserted first so that a comparison
against a chain that had not mixed would say so.

### Simulation-based calibration on the two multilevel models

Added to phase 6's three, at the same thresholds: 256 replications, samples thinned to 63, ranks
binned into 16 of 4 possible values, against the 0.1 % point of chi-squared with 15 degrees of
freedom — 37.697. Eighteen parameters in all now, so the announced failure rate is about 1 run in
55.

| Model | Parameters | Result |
|---|---|---|
| correlated varying intercepts and slopes, six clusters | `mu.1`, `mu.2`, `tau.1`, `tau.2`, `sigma`, `rho` | green |
| a multilevel logistic regression, six clusters of ten | `mu`, `tau`, `beta` | green |

The first is the only model in the library whose generative part names a quantity the model
**derives** rather than declares, and ranking `rho` is a stronger test than ranking a parameter:
the LKJ prior, the factor's transform and that transform's Jacobian all have to agree at once. It
is also what exposed the defect in `Sbc` below.

### The sum of the pointwise log likelihood

The obligatory identity, asserted for six models — varying intercepts centred and non-centred,
complete pooling, no pooling, correlated effects, multilevel logistic — at an arbitrary point in
the unconstrained space rather than at the posterior, because it is arithmetic and holds
everywhere. Green at 1e-12 relative.

### Where leave-one-out prefers partial pooling

Two datasets of invented data, each simulated from a level above its clusters, and three models
fitted to each: complete pooling, no pooling, partial pooling.

| Dataset | Rejected extreme | Difference | Partial pooling |
|---|---|---|---|
| 20 clusters of 3, between-cluster spread 2.0, within 1.0 | complete pooling | -28.3 against an error of 4.5 (6.3 errors) | first; no pooling -1.8 ± 2.1 |
| 40 clusters of 2, spread 0.6, within 1.0 | no pooling | -11.7 against an error of 4.4 (2.7 errors) | first; complete pooling -3.6 ± 2.7 |

Twenty datasets were measured before these two were chosen, and the result is a fact about
cross-validation rather than about this library: a difference larger than its own error on **both**
sides does not happen, because the multilevel fit interpolates between the extremes and is
therefore always close to whichever one the data supports (D-98). One configuration — a spread of
half the within-cluster one over thirty clusters of three — rejects partial pooling by 2.3 errors,
because the data says the spread is zero and the hierarchical model still pays for estimating it.
The suite therefore asserts what is true of both datasets: partial pooling ranks first, and the
extreme that is wrong for the data is rejected. Chapter 11 says exactly that and no more.

Power scaling on a fitted model, on the same invented data under three priors on `mu`, with the
data averaging 2.155:

| Prior on `mu` | Prior sensitivity | Likelihood sensitivity | Reading |
|---|---|---|---|
| `Gaussian(0, 5)` | 0.0022 | 0.1066 | the data is doing the work |
| `Gaussian(10, 0.2)` | 0.4495 | 0.3490 | prior-data conflict |
| `Gaussian(2, 0.2)` | 0.0605 | 0.0978 | prior-data conflict |

The third row is the diagnostic's own limit, asserted deliberately so that nobody reads more into
the label than it says: a narrow prior is sensitive whether or not it conflicts, so one placed
where the data already is reads as a conflict too, and what separates the two is the size of the
number — 0.4495 against 0.0605 — rather than the label.

### Predicting a cluster that is not in the data

| Check | Reference | Result |
|---|---|---|
| the spread of a new cluster's effect | the closed form `Gaussian(m, sqrt(s² + t²))` | green, 40 000 samples, within 4 standard errors |
| the location and the scale stay paired, sample by sample | a posterior of a tight half and a wide half, whose crossed version has a different spread | green |
| a correlated new cluster's covariance | `diag(tau) L Lᵀ diag(tau)` | green within 4 standard errors |
| mismatched lengths | nothing rather than a wrong answer | green: an empty array |

The pairing test is the one worth having. A location drawn from one sample with a scale from
another produces plausible-looking numbers from a posterior nobody has, and only a posterior built
of two visibly different halves can tell the two apart.

### Two defects found in earlier phases

**A matrix parameter was an array of objects** (D-95). `ParamSpec.matrix` and
`ParamSpec.choleskyCorr` built their rows with `IArray.tabulate` inside a generic method, where the
compiler cannot know that a row of `A` is a `double[]`. Any model with a matrix parameter therefore
crashed with a `ClassCastException` the first time it was read at `Double` — in `pointwise`, in
`derived`, in predictive simulation — while being perfectly fine for gradients, which is why the
nine ported posteriors never noticed. Fixed by `Real[A].rowTag`, `matrixOf` and `rowsOf`; pinned by
a test that asserts the runtime class and then calls `matVec`, whose signature is the cast.

**Calibration could not rank a derived quantity** (D-96). `Sbc` read `Model.values`, which carries
the declared blocks only, so `rho` had no column, no sample counted as below the truth, and the
rank was zero in every replication: chi-squared 48 on four bins where uniformity gives about 3 — a
correct model reported as the worst failure the test can express, with nothing saying why. Fixed by
including `derived`, and a named quantity with no column is now a `BayesError.UnknownParameter`
rather than a rank.

### Mutations tried

Thirteen, every one detected. One per component, plus one for each defect above.

| Component | Mutation | Test that failed |
|---|---|---|
| `Pareto.fit` | the prior on the shape dropped, so `k` is the profile maximum | the 20 Pareto shapes, and the `elpd` with them |
| `Pareto.tailLength` | always `n/5`, dropping the `n r_eff > 225` branch | the `elpd` at 1e-6 **and** both power-scaling cases |
| `Pareto.smoothRightTail` | the cap at the largest observed weight removed | the 20 pointwise `elpd` values |
| `Loo.psis` | the plain `lpd` used as the `elpd`, i.e. no reweighting at all | the `elpd`, its error and `p_loo` |
| `Loo.compare` | the two errors added in quadrature instead of the pointwise differences | the constant-difference case, whose error must be exactly 0 |
| `Loo.kThreshold` | a fixed 0.7 instead of `min(1 - 1/log10(S), 0.7)` | the flagged-observation test at 100 samples |
| `PowerScaling.sensitivity` | one direction only, dropping the reflected sample | both cases at 1e-6 |
| `PowerScaling.diagnose` | the two one-sided readings swapped | the four readings, and the fitted-model suite with them |
| `Hierarchy.newGroup` | the first sample's scale used for every sample | the pairing test |
| `Hierarchy.newGroupCorrelated` | the scales dropped from `levels + scales ⊙ (L z)` | the covariance test |
| `MultilevelModels.pointwise` | the slope dropped from the correlated model's pointwise form | the sum against `logLikelihood` |
| `ParamSpec.matrix` | the rows built by `IArray.tabulate`, as before the fix | the runtime-class test |
| `Sbc` | the derived quantities left out of the posterior values | the correlated calibration, in one second, naming `rho` |

The last one is worth a line: with the guard added alongside the fix, the mutation no longer
produces a chi-squared of 48 after two and a half minutes of sampling — it produces
`UnknownParameter(rho)` in one second. A silent wrong answer became a named error, which is the
library's rule everywhere else.

### The stress suite

`sbt -Dbayes4s.stress=true slow:test`, fresh seed from the clock, doubled warmup and samples for
every reference posterior and 512 calibration replications: **21 tests, 2 failed, seed
1793914607957, 23 minutes 53**.

Phase 6b's own three are green on a seed nobody chose:

```
+ correlated varying effects, against its reference summary        1:55min
+ correlated varying intercepts and slopes, six clusters           23:33min  (512 replications)
+ a multilevel logistic regression                                 1:31min
```

The two failures are **phase 6's** posteriordb suite, and both are the convergence guard refusing
to compare rather than a disagreement with Stan. Neither is a regression: phase 6b changes nothing
on the path either model takes, the same code is green at the fixed seed, and the behaviour is
reproducible from the failing seed alone.

**`arma-arma11`, R-hat 1.59 with a bulk effective number of samples of 7.** Diagnosed: three of the
four chains agree with each other and with the reference — `phi` 0.957, `sigma` 0.166 — and the
fourth sits at `phi` -1.28, `theta` +1.08, outside the stationary region, with a step size of
0.00003 and the maximum tree depth hit on 1858 of its 2000 transitions. A uniform(-2, 2) starting
point — Stan's own default, and this library's `Init.Uniform(2.0)` — landed it where the ARMA
recursion explodes and the likelihood is nearly flat; warmup then adapted the step size down by
four orders of magnitude instead of escaping, and the chain never left.

Measured over ten seeds at the ordinary settings: **two of ten runs have exactly one stuck chain of
four**, so roughly one chain in twenty. The other eight runs put all four chains at `phi` 0.957
with R-hat below 1.002. The suite reports this correctly and loudly, which is the behaviour one
wants from the guard; what it reveals is a limit of the initialisation, not of the sampler, and the
fix belongs to whichever phase revisits `Init` rather than to a tolerance here.

**`gp_pois_regr`, R-hat 1.025 on `alpha` and 1.015 on `rho`**, with 155 and 412 effective samples.
A different and milder thing: the latent Gaussian process mixes slowly along the ridge where a
larger `alpha` trades against a longer `rho`, and at this seed four chains of 4000 did not quite
reach 1.01. No chain is stuck and the means are in the right place; the honest reading is that this
posterior needs more samples than the stress settings give it.

### Known limits at the end of phase 6b

1. **Leave-one-out with one observation per cluster is the worst case for the smoothing**, and the
   eight schools of chapter 4 show it: three of the eight come out above the 0.7 threshold, because
   leaving an observation out removes most of what identified its own parameter. The library reports
   this correctly and the chapter says what to do — refit, or cross-validate a whole cluster at a
   time. Leaving out a cluster at a time is not implemented.
2. **No moment matching and no mixture estimators.** When `k` is above the threshold the answer is
   to refit, not to patch the weights. `loo` in R offers both; this library offers the diagnostic
   and the honest advice.
3. **`PowerScaling.analyse` scales the whole prior**, not one component of it. Scaling a single
   prior would need the model to decompose `logPrior` by parameter, which `Model` does not do;
   the reading for a parameter is therefore the sensitivity of its marginal to the whole prior.
4. **`Loo.psis` asks the caller for the relative effective number of samples.** It cannot compute
   it itself without being handed the samples by chain, and the shape it takes — observations by
   samples — has lost that structure. The two suites and chapter 11 show the four lines that
   compute it; a helper that takes chains would be a better interface and is deferred.
5. **`Init.Uniform(2.0)` leaves about one ARMA chain in twenty outside the stationary region**, and
   it does not come back. Found by this phase's stress run and quantified above; it is phase 6's
   suite and Stan's own default, so nothing here was changed for it, and it is reported to the
   maintainer as the one thing phase 6b found that it did not fix. Accepted on 6 November 2026: the
   weekly stress workflow will therefore fail roughly one Monday in five, the seed stays random
   because a pinned one would defeat the job, and the fix waits for the phase that next revisits
   `Init`. A red stress run is to be read, not rerun.
6. **The correlated calibration is the slowest test in the repository**: 2 minutes 24 at 256
   replications and 23 minutes 33 at 512. Six clusters is already the reduced model; the cost is
   256 separate fits of an 18-parameter posterior, and the only real lever is the number of
   replications, which is what sets the test's power.

## Phase 7 — simulating futures

437 tests, 416 fast and 21 slow, up from 377 — 60 added by this phase, all fast. The 356 fast tests
of phases 0 to 6b are untouched; no tolerance, seed or assertion was weakened, and the register of
encapsulated local mutation stays at 27 sites.

This phase has **no reference fixture**, and that is a property of what it delivers rather than a
gap: every claim here is a closed form, a distributional property, a law, or a case small enough to
work out by hand. Where a number comes from a simulation it is compared against its own analytic
mean and variance at four standard errors.

### The ensemble and its monoid

| Check | Reference | Result |
|---|---|---|
| the shape is validated once, at construction | ragged, short and over-long matrices | green |
| `total` sums over keys, sample by sample | a 2-by-3-by-2 case by hand | green |
| `total` after `regroup` equals `total` | three regroupings: collapsing, renaming, partitioning | green |
| keys mapped together are summed, not overwritten | the collapsing case | green |
| the commutative monoid's laws | `CommutativeMonoidTests`, 19 properties | green |
| ensembles of different horizons sum over the covering run | January-to-April by hand | green |
| the two groupings of a sum agree to a few ulp, and not exactly | measured against `ulp` | green |

The monoid is lawful for ensembles of **different shapes**, which it has to be to be a monoid at
all (D-99), and the law check uses an equality that allows a few ulp while the published `Eq` stays
exact. The reason is arithmetic: the instance is associative over the reals, and `Double` addition
is not. The gap was measured at 1.776e-15 — exactly `ulp(10.0)` for cells drawn from (-5, 5) — and
the suite now asserts that it is bounded by a few ulp rather than claiming it is zero.

### Why quantiles are computed last

The criterion asks for the sum per sample against the sum of quantiles. The case is built so the
two cannot coincide: two keys perfectly anti-correlated across 100 samples, so their total is
constant.

| Quantity | Value |
|---|---|
| the 90th percentile of the total | 99 (the constant itself) |
| the sum of the two keys' own 90th percentiles | 178 |

A library that added quantiles would report 178 for a quantity that never leaves 99. The manual's
chapter 6 shows the same contrast on a four-sample case: 60.5 against 40.0.

### One simulated future, and a run of them

| Check | Result |
|---|---|
| a rule with an offset places each contribution at close plus offset | green, by hand |
| a contribution falling outside the run is dropped, not clamped or wrapped | green |
| an event closing outside the run contributes nothing | green |
| two events in one future add, period by period | green |
| the amount and its parts come from the same template in the same future | green, exactly |
| a run of futures equals the monoid sum of the futures, each in its own row | green, cell for cell |
| the same seed gives the same futures, a different one does not | green |
| a future computed alone equals the same future computed in a run | green |

The correlation test is the one that would be hard to notice failing. In every future the parts sum
to exactly three quarters of the size, because they are shares of the same drawn number; had the
simulator drawn the size in one future and the parts in another, the identity would break while
every mean stayed plausible and every interval came out too narrow.

### The AR(1) projection and the trend

| Check | Reference | Result |
|---|---|---|
| the mean at each of six horizons | `phi^h z_last` | green, 4 standard errors, 20 000 futures |
| the variance at each of six horizons | `tau² (1 - phi^2h)/(1 - phi²)` | green, 4 standard errors |
| the variance at horizon 40 | the stationary `tau²/(1 - phi²)` | green, 4 standard errors |
| a projection with no noise | `z_last phi^h`, exactly | green at 1e-15 |
| totality | `NaN` in gives `NaN`; `abs(phi) > 1` explodes as documented | green |
| the trend | `amount exp(kappa years)`, and two years is one year squared | green at 1e-14 |
| whole months as years, forwards and backwards | `months/12` | green at 1e-15 |
| draws paired with futures cyclically | `index mod draws` by hand | green |

### Thinning, the triangle and the exposure

| Check | Reference | Result |
|---|---|---|
| every cell's mean | `rate × share`, 20 cells, 4000 replications | green, 4 standard errors |
| a cell's variance equals its mean | the Poisson property, 20 000 replications | green, 4 standard errors |
| the first period's factor applies to the first delay only | by hand | green |
| right censoring keeps `m + k <= c - 1` | all 20 cells enumerated | green |
| censoring intersected with left truncation | the band `1 <= m + k <= 2`, by hand | green |
| an arbitrary mask with a hole in it | summed visible shares | green |
| the censored triangle's exposure | **`F(c - 1 - m)` per period, and the sum over periods** | green at 1e-14 |
| corrected counts | `observed / exposure` | green at 1e-14 |
| a period below the visibility threshold | `NaN`, not a number and not the raw count | green |

### The Bayesian bootstrap

| Check | Reference | Result |
|---|---|---|
| the weights are positive and sum to one | exactly, over 20 000 sets | green within 1e-12 |
| each weight's mean | `1/n` | green, 4 standard errors |
| each weight's variance | `(1/n)(1 - 1/n)/(n + 1)` | green, 4 standard errors |
| a pool draws in proportion to its weights | the multinomial standard error | green, 4 standard errors |
| **weights held over the horizon give wider futures than weights redrawn per period** | the spread of 2000 futures' own averages | green, the held spread over 1.5 times the redrawn one |
| a stratum below the minimum size falls back on the whole pool | the global share of the rare item | green, 4 standard errors |
| a stratum above it mixes at `n/(n + k0)` | `0.2 × 2/42` | green, 4 standard errors |
| the mixing weight | `n/(n + k0)`, and its three edges | green |

The fifth row is the one §5.8 is emphatic about and the only one that could not be checked by
reading the code. Both ways of drawing the weights give the same mean; what differs is the spread,
and holding one opinion per future gives the wider — which is the whole reason for the rule.

### The model's error term

| Check | Reference | Result |
|---|---|---|
| `eta` has mean 0 and variance `sigma²` | 40 000 draws | green, 4 standard errors |
| the perturbed rate's mean | `rate exp(sigma²/2)` | green, 4 standard errors |
| its median | `rate`, unchanged | green, 4 standard errors |
| the inflation at `sigma = 0.3` | 1.0460279 | green at 1e-6 |
| two error terms applied in turn | one term of their sum | green at 1e-14 |

The mean and the median are asserted separately on purpose. A multiplicative error leaves the
median where it was and raises the mean by 4.6 % at this sigma, which is a bias nobody meets on
purpose; the documentation says so because the library does not silently centre it (D-103).

### Mutations tried

Sixteen, one or two per component, every one detected.

| Component | Mutation | Test that failed |
|---|---|---|
| `Periods.cover` | the later start kept instead of the earlier | the covering-run test |
| `Ensemble.combine` | the period shift ignored, so a run is placed at offset 0 | the different-horizons test |
| `Ensemble.quantiles` | the quantile taken across periods instead of samples | the sum-against-quantiles test |
| `Ensemble.regroup` | keys mapped together overwrite instead of adding | the total and the regroup tests |
| `SimulatedFuture.add` | the close offset dropped | the close-plus-offset test |
| `SimulatedFuture.add` | a late contribution clamped to the last period | the dropped-not-clamped test |
| `Simulator.run` | every future given the same seed | the determinism and monoid-equality tests |
| `Ar1.project` | the decay towards zero dropped | the mean and variance at six horizons |
| `TrendScaling.at` | clamped to the last draw instead of cycling | the cyclic-pairing test |
| `PoissonThinning.means` | the first-period factor applied to every delay | the means test |
| `ReportingTriangle.rightCensored` | off by one: `m + k <= current` | the censoring and intersection tests |
| `ReportingTriangle.correctedCounts` | the visibility threshold ignored | the corrected-counts test |
| `BayesianBootstrap.weights` | equal weights instead of Dirichlet | the weight moments **and** the held-over-horizon test |
| `BayesianBootstrap.mixingWeight` | the prior and the size swapped | the mixing tests |
| `StratifiedPools.draw` | the stratum's own pool always used, never the global | the fallback test |
| `ModelError.applied` | the error added instead of multiplying | the median-and-mean test |

Two are worth a line. Replacing the Dirichlet weights by equal ones failed the moment test, as it
should, **and** the held-over-horizon test — because equal weights carry no opinion at all, so
holding them costs nothing and the two spreads coincide. And clamping a late contribution into the
last period failed the placement test rather than only the dropping test, which is the right
failure: clamping moves a contribution that belongs nowhere into a period that is reported.

### Known limits at the end of phase 7

1. **Aggregating an ensemble's months into quarters is not here.** `Periods.quarterOf` says which
   quarter a period belongs to and §5.8 gives the summing to `forecast` in phase 9; adding a second
   aggregation API now would mean guessing its shape before its only caller exists (D-104).
2. **`ModelError`'s `sigma_err` is not calibrated.** The grid over past dates needs a scoring rule
   and a backtest, which arrive in phase 8 (D-103). The term itself is here and tested.
3. **No mean-preserving variant of the error term.** `exp(eta - sigma²/2)` is one line for a caller
   who wants it; which of the two a forecast should use depends on the forecast, so the library
   documents the 4.6 % rather than choosing.
4. **`Ensemble` is dense.** A key with a value in one period of sixty still carries sixty doubles
   per sample. Nothing in this phase's use needs sparsity, and a sparse representation would make
   the monoid harder to get right, which is the part that must not be wrong.

## Phase 8 — scoring a forecast

456 tests, 435 fast and 21 slow, up from 437 — 19 added by this phase, all fast. The 416 fast tests
of phases 0 to 7 are untouched; no tolerance, seed or assertion was weakened, and the register of
encapsulated local mutation stays at 27 sites.

### The score, against properscoring at 1e-12

`python/scoring.json` carries properscoring 0.1's own values: six sample CRPS cases from one
sample to a thousand, one case with ties, and four Gaussian closed forms. The fixture gives both
the sample form and the energy form for each case, so the phase's own criterion — that the two are
one function — has a reference on both sides.

| Check | Reference | Result |
|---|---|---|
| the sample CRPS, six cases from n = 1 to n = 1000 | `properscoring.crps_ensemble` | green at 1e-12 relative |
| the tied case, three equal samples and one apart | properscoring, 0.1875 | green **exactly**, to the bit |
| the Gaussian CRPS, four cases | `properscoring.crps_gaussian` | green at 1e-12 relative |
| the sorted form against the energy form | each other, over 100 generated cases with ties forced | green at 1e-12 |
| a point forecast | the distance `abs(x - y)` | green at 1e-15 |
| spread costs, and being wrong costs more | three forecasts ordered by hand | green |
| scale equivariance and order independence | the score doubled with the scale | green at 1e-13 |
| the sample score against the closed form | 200 000 Gaussian draws | green, 4 standard errors |
| totality | empty, `NaN`, negative scale, infinite sample | green |

The tied case is the one worth singling out. The sorted form weights each sample by its position,
so ties are exactly where an implementation that deduplicated or used a strict inequality would
drift — and the arithmetic there is exact, so the assertion is bit equality rather than a
tolerance.

`Special.phi` was added to `core` for the Gaussian closed form (D-107), written as
`0.5 erfc(-x/sqrt 2)`: at `x = -10` the value is 7.6e-24 and the `erf` form loses every digit of
it. The four Gaussian cases agree with properscoring to the last bit.

### Calibration

| Check | Reference | Result |
|---|---|---|
| the transform, above, below, in the middle, on a sample | by hand | green at 1e-15 |
| a tie counts as half a sample | the randomised transform's expectation | green |
| the bias at both ends and in the middle | scoringutils' `1 - 2 pit` convention | green at 1e-15 |
| the interval score, inside, below, above | Winkler's definition, by hand | green at 1e-15 |
| **the interval score against the two pinball losses** | `2/alpha (rho_{alpha/2} + rho_{1-alpha/2})`, written independently, 21 cases | green at 1e-13 |
| coverage, boundaries included | by hand | green |
| a calibrated forecast's transform histogram | chi-squared over 10 bins against the 0.1 % point of 27.877, 9 degrees of freedom | green |
| a forecast shifted by one standard deviation | the same test, which must reject it | green |

The pinball identity is the strongest check here because the two sides share no code: Winkler's
interval score is `2/alpha` times the sum of the pinball losses at the interval's own quantile
levels, and the test writes the pinball loss out from its definition.

### The backtest and the standard error that is wrong

| Check | Reference | Result |
|---|---|---|
| each date's row | the pieces called directly | green at 1e-15 |
| the interval comes from the forecast's own type-7 quantiles | `Quantile.quantile` at 0.05 and 0.95 | green |
| the aggregates, and an empty backtest | `NaN` rather than zero | green |
| **the block bootstrap on independent dates** | the ordinary `sd/sqrt(n)` | green, within a quarter either way |
| **the block bootstrap on AR(1) dates, phi = 0.9** | more than 1.5 times the ordinary error | green |
| blocks of one reproduce the ordinary error's blindness | under 1.25 times it | green |
| determinism by seed, and the degenerate cases | | green |

The two bootstrap rows are the point of the component. On a run of 400 scores with an AR(1)
correlation of 0.9 the true standard error of the mean is inflated by about 4.4 over the
independent one; resampling single dates sees none of that, and blocks of 40 see most of it. Both
directions are asserted, so neither a bootstrap that always inflates nor one that never does would
pass.

### Mutations tried

Thirteen, one or more per component, every one detected.

| Component | Mutation | Test that failed |
|---|---|---|
| `Crps.ensemble` | the sorted coefficient off by one | the fixture and the tied case |
| `Crps.ensemble` | the unbiased `1/(n(n-1))` estimator instead of `1/n²` | the fixture at 1e-12 |
| `Crps.energy` | the half dropped from the pairwise term | the form-equality property |
| `Crps.gaussian` | the `1/sqrt(pi)` constant dropped | the Gaussian fixture and the sample convergence |
| `Special.phi` | the sign of the argument flipped | the Gaussian fixture |
| `Calibration.pit` | a tie counted in full instead of half | the transform test |
| `Calibration.bias` | the sign flipped | the bias test |
| `Calibration.intervalScore` | `1/alpha` instead of `2/alpha` | the hand cases **and** the pinball identity |
| `Calibration.coverage` | the boundary excluded | the coverage test |
| `Calibration.pitHistogram` | a transform of exactly 1 falls past the last bin | the histogram test |
| `Backtest.run` | the interval taken from the extremes instead of the quantiles | the per-date test |
| `Scored.covered` | the boundary excluded | the aggregates test |
| `blockBootstrap` | single dates resampled whatever the block size | the correlated-dates test |

The estimator mutation is the one that justifies D-108: swapping `1/n²` for `1/(n(n-1))` is a
defensible choice in the abstract and a disagreement with every published score in practice, and
the fixture catches it at the first case.

### A flaky test from phase 5, found by this phase's CI run and corrected

Phase 8's push turned CI red on a test phase 8 does not touch:
`ConvergenceSuite`, "independent draws give R-hat near 1 and an effective size near the count",
with `the tail effective size is 3397.3159941619515 for 4000.0 independent draws` at seed 134.

Nothing was wrong with the diagnostics. 3397 of 4000 is an honest draw from that estimator's own
sampling distribution; what was wrong was the test's band. Its comment derived ±15 % from
`sqrt(2/total)` — 2.2 % here — which is the asymptotic standard error of an effective size when the
autocorrelation structure is known. This estimator truncates by Geyer's rule on four chains of a
thousand, and the tail version works on quantile-indicator series with about two hundred draws per
tail, so both are noisier than that formula allows.

The whole seed population the property samples from was enumerated — all 400 seeds, four chains of
a thousand independent standard Gaussians each:

| Statistic | min | 1st percentile | 5th | median | max | outside ±15 % |
|---|---|---|---|---|---|---|
| basic | 0.837 | 0.874 | 0.911 | 0.983 | 1.090 | 3 of 400 |
| bulk | 0.845 | 0.885 | 0.917 | 0.987 | 1.092 | 2 of 400 |
| tail | 0.838 | 0.866 | 0.887 | 0.971 | 1.048 | 3 of 400 |

Six seeds fail on at least one statistic — 31, 134, 203, 249, 371, 386 — so a run of ten seeds
failed about **one time in seven**. Every earlier CI run passed by luck.

Two changes, and the second matters more than the first:

1. The band is now **±20 %**, which contains all 400 seeds for all three statistics with margin and
   is still far from the factor of two that would make the check vacuous. The comment in the test
   cites this measurement rather than the formula that did not apply.
2. The six extreme seeds are **pinned in a test of their own**. The property samples ten of four
   hundred, so the cases it exists to cover were visited about one run in forty; they are now
   checked every run. Reverting the pinned test's band to ±15 % fails it immediately — on seed 31,
   whose basic effective size is 0.840 — which is how the fix was verified to have teeth.

No seed was changed and nothing was skipped. The band was corrected because the test asserted
something false 14 % of the time, and the correction is recorded here with the numbers that justify
it.

### Known limits at the end of phase 8

1. **The backtest does not refit.** Producing one forecast per origin, with no fit having seen its
   own target, needs a model and a sampler that `scoring` deliberately does not depend on (D-111).
   What is here is the scoring half; the protocol belongs to the caller, and the worked example
   arrives with the nowcasting model in phase 10.
2. **`sigma_err` is still uncalibrated.** Phase 7 deferred the grid over past dates to the phase
   that has a backtest. The backtest is now here, but the model whose error it would calibrate is
   not, so the pairing happens in phase 9 or 10.
3. **No weighted or threshold-weighted CRPS.** Scoring the tail harder than the body is a real
   need for a forecast used for capacity, and the weighted variants are a different estimator
   rather than a weight applied afterwards; nothing in the plan asks for them yet.
4. **The transform is the non-randomised one.** For a heavily discrete forecast the mid-rank
   convention is an approximation to the randomised transform rather than a draw from it, so a
   histogram over very few distinct values will still look lumpy. Said here rather than discovered.

## Phase 9 — the nowcasting models

494 tests, 470 fast and 24 slow, up from 456 — 38 added by this phase, 34 fast and 4 slow. The 435
fast tests of phases 0 to 8 are untouched; no tolerance, seed or assertion was weakened, and the
register of encapsulated local mutation stays at 27 sites.

This is the phase where everything built so far is used at once: a model written against `Real[A]`,
differentiated by the tape, sampled by NUTS, summarised by the diagnostics, simulated forward with
phase 7's ensemble machinery, scored by phase 8's rules, and checked three ways.

### The components, on their own

| Check | Reference | Result |
|---|---|---|
| the rate is level plus trend plus wobble | written out by hand | green at 1e-14 |
| the wobble starts from the **stationary** distribution | the first and last month's variances agree, 20 000 draws | green within 6 % |
| a projection continues the recursion at the times it is given | the trend line, no noise | green at 1e-14 |
| a projection carries the last wobble forward | the decay from a planted final innovation | green |
| the delay probabilities sum to one, at five drifts | exactly one | green at 1e-14 |
| the delay probabilities are the differences of the cumulative logistic | written out by hand from §5.10 | green at 1e-13 |
| a positive drift makes reporting slower | the sign convention | green |
| decreasing cut points give `NaN` | not an ordering | green |
| both components name their parameters as CmdStan would | the layout | green |

### The count model

| Check | Reference | Result |
|---|---|---|
| the data refuses a shape it cannot hold | four malformed cases | green |
| the visible cells are the reported triangle | enumerated by hand, 18 of 24 cells | green |
| the log likelihood is the Poisson sum over the visible cells | written out by hand | green at 1e-13 |
| **an unreported cell cannot change the answer** | a thousand planted in an invisible cell | green, bit for bit |
| a reported cell must change it | fifty added to a visible one | green |
| the gradient against the dual-number oracle | `Dual.gradient` | green at 1e-11 |
| the gradient against central differences | `GradientCheck` | green at 1e-5 |
| the derived rate is the component's | `exp(logRate)` | green at 1e-14 |
| the generative part's cell means | `lambda[m] p[m](k)`, 24 cells, 3000 replications | green, 4 standard errors |

The unreported-cell test is the one that matters most. A nowcast exists because the recent periods
are incomplete, so a likelihood that treated an unseen cell as a zero would be confidently wrong
about exactly the months anyone cares about. The fixture carries zeros in those cells — as such
data usually arrives — which is why the test plants a thousand in one of them instead of trusting
the zeros.

### Against NumPyro, on the whole assembly

`reference/build_nowcast_reference.py` simulates eighteen months of fictional data from known
parameters and fits the same model in NumPyro: 8 chains, 3000 warmup, 4000 draws, target acceptance
0.99. One divergent transition in 32 000, worst R-hat 1.0005, smallest bulk effective size 8 076 —
and the count is recorded in the fixture rather than reseeded away (D-123).

**All 34 parameters agree within 4 combined MCSE**, first run: `a`, `b`, `phi`, `tau`, `cut0`,
`beta`, the four cut-point increments, and all 24 monthly rates. Including the rates is what makes
it a test of the whole assembly rather than of six scalars: a model that got the average level
right and the shape wrong would pass on the scalars and fail on `lambda[1..24]`.

Writing that reference produced the phase's sharpest finding. With a **uniform** prior on `phi` the
same run reported **173 divergent transitions**; with a Beta(2, 2) on `(phi + 1)/2` it reported
**one**. The Beta's density is proportional to `1 - phi²`, which exactly cancels the stationary
scale's `1/sqrt(1 - phi²)` blow-up at a unit root (D-117). Both the Scala component and the script
carry it, because the comparison is only meaningful if the two are the same model.

### Recovery, calibration and the predictive checks

| Check | Threshold | Result |
|---|---|---|
| 90 % intervals cover about 90 % of the time | 240 intervals, 4 standard errors of `sqrt(.9·.1/240)` | green |
| no single parameter covers far less often | above 70 % over 40 replications | green |
| the reduced model is calibrated | 40 replications, 4 bins, the 0.1 % point of chi-squared with 3 df, 16.266 | green on all six parameters |
| the posterior predictive covers its band | at most 2 of 11 periods outside the 90 % band | green |
| a series shifted far away is rejected | at least 9 of 11 outside | green |

The two slow checks look similar and fail for different reasons. Coverage asks whether one interval
is honest; calibration asks whether the whole rank distribution is, which is what catches a prior
written twice and differently, a wrong Jacobian, or a sampler that cannot explore the model.

### The shrinkage pair

| Check | Reference | Result |
|---|---|---|
| the shrinkage weight | `worked_examples.json`, 8 cases | green at 1e-15 |
| the fitted dispersion | the maximum of the marginal likelihood on a 40 001-point grid | green: the fit's likelihood is at least the grid's best, and `alpha` agrees to 2e-3 |
| a group's posterior | the conjugate `Gamma(alpha + n, alpha + e)` | green at 1e-14 |
| a small group borrows more than a large one | the weights' order | green |
| **the mixture over the dispersion** | the law of total variance, by hand | green at 1e-14 |
| at 200 groups the two methods agree | widths within 5 %, means within 5 % | green: 0.1 % and 1.6 % |
| at 4 groups the dispersion is barely identified | relative spread above 2, and 10× the 200-group one | green: 4.3 against 0.13 |
| at 4 groups the two methods part | worst group differs by over 10 % | green: 12 % to 58 % |

Measured over six seeds at each size before the thresholds were written:

| groups | width ratio | worst mean gap | `alpha`'s relative spread | `alphaHat` |
|---|---|---|---|---|
| 200 | 0.999 to 1.000 | 0.9 % to 1.6 % | 0.125 to 0.139 | 3.3 to 4.6 |
| 20 | 1.001 to 1.004 | 4.2 % to 9.9 % | 0.396 to 1.954 | 3.1 to 5.8 |
| 4 | 0.852 to 1.148 | 12 % to 58 % | 4.261 to 12.577 | 1.3 to 10.8 |

The suite deliberately does **not** assert that the full fit is wider at four groups: it is not,
in two of six seeds, and the reason is that the shortcut's width is set by wherever its point
estimate landed (D-126). "More uncertain" is a claim about the dispersion, and that is what is
asserted.

### The forecast and the sizes

| Check | Reference | Result |
|---|---|---|
| one future per sample, times `perDraw` | 5 and 15 | green |
| the expected total | the rate times the mean size, 2000 futures | green, 4 standard errors |
| the partial first period | 70 instead of 80 at a factor of 0.5 | green, 4 standard errors |
| a delay moves contributions later | the first two periods stay empty | green |
| log-normal sizes' mean | `exp(mu + s²/2)`, 40 000 draws | green, 4 standard errors |
| the cap truncates and leaves the median | the median is `exp(mu)` | green within 2 % |
| the same seed forecasts the same futures | | green |
| the regression recovers its parameters | 400 rows, four posterior standard deviations | green |
| the mean amount exceeds the median | `exp(s²/2)`, 8.3 % at `s = 0.4` | green at 1e-14 |

### Two defects found, one fixed and one reported

**Fixed, in this phase's own model.** `GammaPoissonHierarchical` left `alpha` unbounded, and a
chain wandered to `alpha = 3e21`, where the step-size adaptation froze it at `10^-32` with an
acceptance statistic of `NaN`: the fit reported one chain at 3e21 and another, correct, at 3.9, and
the comparison came out as nonsense rather than as a failure. `alpha` is now bounded at `10^6` —
four orders of magnitude above anything the data can identify and seven below the breakdown below
— and the fit went from 1 minute 47 to 1 second (D-118).

**Reported, not fixed.** The reason that region is fatal is that the negative binomial's gradient
degenerates there. Measured on `LogMass.negativeBinomial(1, alpha, alpha/10)` differentiated with
respect to `log alpha`:

| `log alpha` | value | gradient | what it should be |
|---|---|---|---|
| 10 | -7.6955994936 | -1.8e-3 | correct |
| 20 | -7.6974148246 | -6.6e-7 | correct |
| 30 | -7.6974149070 | **+1.2e-2** | wrong sign, about 1e-13 |
| 38, 41, 50 | -7.6974149070 | **-2.0 exactly** | about 0 |

The value is right to the last bit everywhere — it converges to `Poisson(1 | 10)` exactly, which is
what `Real[A].lbeta` exists for. It is the derivative that collapses, and a wrong constant gradient
is worse than a wrong value because the sampler follows it. That is phase 2's component and fixing
it means reworking the adjoint of a cancelling expression, so phase 9 keeps its models away from
the region and records the measurement (D-119).

### Mutations tried

Nineteen, one or more per component, every one detected — but one needed a new test first.

| Component | Mutation | Test that failed |
|---|---|---|
| `Ar1Trend.wobbleOf` | the first value starts at zero, not stationary | the rate and the stationary-variance tests |
| `Ar1Trend.wobbleOf` | the persistence dropped from the recursion | the same two |
| `Ar1Trend.project` | the wobble restarted at zero | the carry-forward test |
| `Ar1Trend.logPrior` | the Beta persistence prior dropped | **the NumPyro comparison** |
| `OrderedLogitDrift.cutsOf` | the first cut dropped from the later ones | the cumulative-logistic test |
| `OrderedLogitDrift.logPmf` | the delay used as the category, off by one | the sum-to-one and difference tests |
| `OrderedLogitDrift.logPmf` | the drift's sign flipped | the drift-direction test |
| `DelayCountModel.logLikelihood` | every cell read, not only the visible ones | the hand sum and the unreported-cell test |
| `DelayCountModel.logLikelihood` | the delay probability dropped from the rate | the hand sum |
| `DelayCountModel.generative` | a flat delay distribution when simulating | the cell-means test |
| `Checks.arrivals` | reports counted in the creation period | the diagonal test |
| `PredictiveSample.band` | the wrong tail probabilities | the band test |
| `GammaPoissonShrinkage.fit` | the likelihood maximised by minimising it | the grid test |
| `GammaPoissonShrinkage.weight` | the prior and the exposure swapped | the fixture and the borrowing test |
| `GammaPoissonHierarchical.theta` | the uncertainty about the dispersion dropped | **survived at first** |
| `Forecast.run` | the partial first period ignored | the expected-total test |
| `Forecast.run` | the reporting delay not added to the close | the delay test |
| `SizeModel.logNormal` | the cap ignored | the cap test |
| `LogNormalTrendRegression.meanAmount` | the lognormal correction dropped | the mean-against-median test |

The survivor is the instructive one. Dropping the between-draw variance from `theta` removes
exactly what distinguishes the full fit from the shortcut — and it survived, because the suite
asserted the two **agree** at 200 groups (where the term is negligible) and deliberately did not
assert a width ordering at 4 (D-126). The fix was a new test that is exact rather than statistical:
the law of total variance on four hand-chosen dispersion values, asserted at 1e-14. It now fails
the mutation immediately.

### Known limits at the end of phase 9

1. **One group only.** §5.10 describes partially pooled groups, group-varying cut points, and two
   populations sharing a level; the phase's own criterion is the one-group model, and that is what
   is here. The component traits take `groups` throughout, so the structure is in place.
2. **`sigma_err` is still uncalibrated.** Phase 7 deferred it to the phase with a backtest and
   phase 8 delivered the backtest; the grid over past dates now has everything it needs and is a
   phase-10 job, since it belongs with the worked example rather than with the model.
3. **The negative binomial's gradient above `10^13`** (D-119). Reported, measured, worked around.
4. **`LocalLevel` and the tightened-trend variant are not written.** §5.10 lists them as
   `RateComponent` alternatives; one component satisfies the phase, and a second would be tested
   against nothing the first does not already cover until there is a model comparison to run.

## Phase 10 — the group structures

520 tests, 486 fast and 34 slow, up from 494 — 26 added by this phase, 16 fast and 10 slow. The 470
fast tests of phases 0 to 9 are untouched; no tolerance, seed or assertion was weakened, and the
register of encapsulated local mutation stays at 27 sites.

Phase 9 delivered the one-group count model. This phase answers the question a second group asks:
what does a quiet group fall back on?

### The components

| Check | Reference | Result |
|---|---|---|
| a hierarchical rate is the group's own level and trend plus the shared wobble | written out by hand | green at 1e-14 |
| centred and non-centred describe the same rate | each other, four groups | green at 1e-14 |
| the two parameterisations have **different priors** | a flag that changed nothing would do nothing | green |
| two populations have their own levels and share the spread | by hand, four groups in two populations | green at 1e-14 |
| a population index out of range is refused | `Ar1TrendHierarchical.of` | green |
| a local level is a random walk | one innovation, then none | green at 1e-14 |
| a local level's projection does not drift | the last level, 8 horizons, 20 000 seeds | green, 4 standard errors |
| its spread grows with the horizon | more than doubling over 8 periods | green |
| a per-group delay shifts every cut point together | the common delay plus an offset | green at 1e-14 |
| the offsets are drawn around their **own fitted spread** | the Gaussian written out by hand | green at 1e-13 |
| every component is total in its time axis and its group | `NaN` past the innovations | green |

The offsets' prior scale deserves its row. `delta[g] ~ Gaussian(0, sigmaCut)` with `sigmaCut` a
parameter is what lets the data say how much the groups' reporting speeds differ, and replacing it
with a constant is invisible to calibration — a parameter whose posterior equals its prior still
has uniform ranks. That mutation survived the whole suite until this test was written (below).

### The three criteria that need fits

| Criterion | Threshold | Result |
|---|---|---|
| recovery on fictional data | four posterior standard deviations, on `muA`, `muB`, `cut0`, `beta` | green |
| **R-hat below 1.01** | on the same four | green |
| per-group forecast summed sample by sample equals the total | exactly, by `Ensemble.eq` | green |
| the sum of the groups' percentiles exceeds the total's | the contrast of chapter 6 | green |
| a trend fitted to walk-generated data contains zero | its 90 % interval | green |
| the walk, on the same data, finds the wandering | its step size above 0.01 at the 5th percentile | green |

### Every combination, calibrated

The point of interchangeable components is that a variant costs a component rather than a rewrite;
the price is that each combination is a model nobody has checked. All eight are now checked — four
stories about the rate against two about the delay, 32 replications each on a reduced model (8
months, maximum delay 3, two groups).

| Combination | Result |
|---|---|
| independent groups, one delay | green |
| independent groups, a delay per group | green |
| pooled groups, non-centred, one delay | green |
| pooled groups, non-centred, a delay per group | green |
| pooled groups, centred, one delay | green |
| two populations, one delay | green |
| a local level, one delay | green |
| a local level, a delay per group | green |

The threshold is the **0.01 %** point of chi-squared with three degrees of freedom, 21.108, rather
than the 0.1 % point the other calibration suites use. Eight combinations ranking six to nine
parameters each is about fifty-six checks; at 0.1 % that fails by chance about one run in eighteen,
and phase 8 spent a round fixing exactly that kind of flake. At 0.01 % the announced rate is near
one run in a hundred and eighty. The power lost is the point of the division of labour: this suite
catches a combination that is **broken**, and phase 9's single-combination suite checks one deeply.

### The model's error, calibrated at last

Phase 7 deferred `sigma_err`'s calibration to the phase with a backtest; phase 8 delivered the
backtest; here it is. Each candidate scale widens every past forecast, the widened ensembles are
scored, and the best candidate wins.

| Check | Reference | Result |
|---|---|---|
| the scale the observations were generated with | 0.3, on a grid of 0.05 steps, 400 dates | green within two grid steps |
| the score is worse at both ends than at the optimum | a minimum, not a slope | green |
| an already-calibrated forecast is not widened | the honest answer is nothing | green, at most 0.10 |
| widening is per sample | 4000 distinct values | green |
| the widened mean rises by `exp(sigma²/2)` and the median does not | the lognormal | green within 3 % |
| the search is a function of its seed | the same seed, the same scores | green |
| it refuses no dates and an empty grid | | green |

The first row works because the score is **proper**: forecasts that are certain and observations
that are not give a known right answer, and the scale that minimises the CRPS is the one the
observations were really generated with. That is a property of the scoring rule, which is exactly
what makes it a test of this code.

### Mutations tried

Twelve, every one detected — two only after a new test was written for them.

| Component | Mutation | Test that failed |
|---|---|---|
| `Ar1TrendHierarchical` | the spread dropped from the non-centred effect | the hierarchical rate and the agreement tests |
| `Ar1TrendHierarchical` | the centred flag ignored when reading the effects | the agreement test |
| `Ar1TrendHierarchical` | every group read as population zero | the two-populations test |
| `Ar1TrendHierarchical` | the centred prior used for both parameterisations | the agreement test |
| `LocalLevel.logRate` | the innovations not accumulated, so not a walk | the walk test |
| `LocalLevel.project` | mean-reverting instead of a walk | the no-drift test |
| `OrderedLogitDriftByGroup` | the group's offset ignored | the offset test |
| `OrderedLogitDriftByGroup` | the offsets given a fixed spread, not the fitted one | **survived at first** |
| `ModelError.widen` | one error for the whole ensemble, not one per sample | the per-sample and recovery tests |
| `ModelError.calibrate` | the worst candidate chosen | the recovery test |
| `ModelError.calibrate` | every candidate scored on its own noise | **survived at first** |
| `Forecast.byGroup` | only the first group forecast | the per-group total test |

The two survivors are both instructive. Giving the group offsets a **constant** prior scale instead
of the fitted one cannot be seen by calibration, for a reason worth remembering: it severs the only
link between `sigmaCut` and the likelihood, so `sigmaCut`'s posterior becomes its prior — and ranks
drawn from the prior are uniform by construction. The fix is an exact test of the prior itself, with
the Gaussian written out by hand.

Scoring each candidate on **its own** noise instead of shared noise is not wrong at 400 dates, which
is why it survived: common random numbers reduce the variance of a comparison but do not bias it.
What it breaks is reproducibility, so the test that catches it is the one every seeded thing in this
library should have had — the same seed gives the same scores.

### Two defects found, both in earlier phases' code

**A rate component threw.** `Ar1Trend.logRate` indexed the wobble by month without checking that an
innovation existed for it, so asking for the rate at a time beyond the data raised an
`ArrayIndexOutOfBoundsException` — against 2.1's rule that a public function returns a value. It had
been there since phase 9 and was found by writing chapter 8, which asked exactly that question. All
three components are now total in their time axis and in their group (D-133).

**A dead type parameter.** `ModelError.calibrate` was declared `[F[_]: Monad: Rng]` and interpreted
`State` internally, so `F` was never used. Caught by the compiler under CI's fatal-warning settings
— the second time in two phases that those settings found something a plain local build does not
(D-132), which is why the verification command now carries them.

### Known limits at the end of phase 10

1. **A group that is quick at first and slow in the tail is not expressible.**
   `OrderedLogitDriftByGroup` shifts all of a group's cut points together, so only the position of
   its delay distribution varies and not its shape. Per-group increments would be the fix and
   nothing in the plan asks for them.
2. **The predictive score does not separate the rate variants** (D-134). Measured, reported in
   chapter 8, and sharper as a question about the parameter than about the forecast.
3. **`Ar1Trend` with a tightened trend prior** is listed in §5.10 as a variant and is not written:
   it is `Ar1Trend(trendPrior = (0.0, 0.1))`, a constructor argument rather than a component, so
   there is nothing to add.
4. **The fictional world has no named generator yet.** §9.2 puts `examples.FictionalWorld` in the
   `examples` module as whole programs (`IOApp.Simple`), which needs the `effect` module of phase
   11; the manual's chapters generate their invented data in place, as they have since phase 9.

## Phase 11 — the effectful edge

540 tests, 506 fast and 34 slow, up from 520 — 20 added by this phase, all of them fast: an
effectful edge is checked by asserting it equals the pure core, which is quick, rather than by
sampling for minutes. The 486 fast tests of phases 0 to 10 are untouched; no tolerance, seed or assertion was weakened, and the
register of encapsulated local mutation stays at 27 sites.

The only module with effects. It interprets the core's algebras in `F` and contains no statistical
logic: the warmup schedule, the transitions and the scoring all come from the modules below it, and
this one decides only when they run, on which fibre, and what happens to an error.

### One loop, two interfaces

`Mcmc.run` folds a whole chain; a stream wants one iteration and the chance to stop in between.
Those are now the same loop — `Progress` carries the state, `step` does one iteration, and `run` is
a fold over `step` (D-135).

| Check | Result |
|---|---|
| the stepped chain is the folded chain, draw for draw | green, **bit for bit**, transitions and adapted step size included |
| the progress says which phase it is in and stops when done | green: 5 warmup then 3 sampling, then nothing |
| a starting point the target cannot read is an error | green, and so is one with no usable step size |
| **the whole existing suite, unchanged** | green: 11 leapfrog fixtures, 9 posteriordb posteriors, every SBC suite |

That last row is the evidence that rewriting phase 4's loop changed nothing observable. Every one of
those tests runs on a fixed seed, so a single different random draw anywhere would have shown.

### The randomness algebra at the edge

| Check | Reference | Result |
|---|---|---|
| every method against the `State` interpreter | interleaved longs, uniforms and normals | green, **bit for bit** |
| a split seed gives independent chains | `State` on the same split | green |
| a `Ref` read twice carries on rather than restarting | one long pure program | green |
| concurrent use is serialised and consumes each value once | the pure interpreter's multiset | green, 200 distinct values |

The interleaving matters: a generator that drew the right numbers in the wrong order would pass a
test of each method alone. It cannot drift, because `RefRng` runs the **same pure programs** rather
than reimplementing the generators (D-136).

### The sampler

| Criterion | Result |
|---|---|
| **parallel equals sequential, bit for bit** | green: a four-chain `IO` fit equals `Mcmc.runNuts` on the same seed, value for value, 400 rows |
| a streamed chain is the same chain | green, and it says which of its 50 iterations were warmup |
| **cancellation lands quickly** | green: 100 000 samples cancelled after 100 ms stopped in under 2 s |
| **no core error is lost** | green: an unreadable start raises the `BayesError` itself, in both `run` and `chain` |

Bit-for-bit parallelism is not a property of the model used: chain `c` is driven by its own
generator at `seed.fold(c)`, so what it draws cannot depend on the scheduler (D-137). A shared
generator would have been easier and would have made the fit depend on timing.

### Files

| Check | Result |
|---|---|
| a chain written and read back | green, value for value |
| a fit of three chains to one file each, and back as one fit | green, named `fit-1.csv` to `fit-3.csv` |
| writing a fit to **one** file is refused | green, and the error says to use `writeAll` |
| a malformed file is an error of `F` | green, and so is a file that does not exist |
| sampler to disk and back, end to end | green: a two-chain fit survives the round trip exactly |

### The backtest loop

| Check | Result |
|---|---|
| one row per origin, in order, scored as phase 8 scores it | green, every field identical |
| **taking two rows costs two refits, not six** | green |
| an error in a refit stops the stream and is not swallowed | green, and the rows before it are still obtainable |
| no origins is an empty stream, not an error | green |

The second row is the only property that distinguishes a stream from a list, and it is the reason
this is a stream: a backtest refits once per origin, which is the most expensive thing the library
does.

### Mutations tried

Eleven, every one detected.

| Component | Mutation | Test that failed |
|---|---|---|
| `RefRng.run` | the seed read but never advanced | the agreement and split-seed tests |
| `RefRng.make` | a generator reimplemented instead of the pure program | the agreement test |
| `Sampler.chain` | every chain given the same seed | the bit-for-bit and streamed tests |
| `Sampler.run` | the warmup draws kept | the bit-for-bit test |
| `Sampler.chain` | a failing start becomes an empty stream | the error test |
| `Mcmc.step` | the tuning never frozen, so the sampler keeps adapting | **phase 4's step-size bracket test** |
| `Mcmc.step` | every iteration reported as sampling | the bit-for-bit and phase tests |
| `PosteriorCsv.write` | a fit silently truncated to its first chain | the refusal test |
| `PosteriorCsv.writeAll` | the chains numbered from zero | the naming test |
| `BacktestRunner.run` | every origin refitted before the first row | the laziness test |
| `StanCsv.parse` | a header with no rows accepted again | the malformed-file test |

The sixth is worth a line. Because `run` is now a fold over `step`, a mutation inside `step` changes
**both** interfaces identically — so the test that they agree cannot see it. What caught it was
phase 4's own assertion that the adapted step size brackets its target, which is the argument for
keeping external references rather than only internal consistency checks.

### A defect found in phase 5's codec

`StanCsv.parse` accepted a file whose only line was a header, returning a posterior of zero draws
(D-140). A truncated file and a mistyped path that happens to exist both look exactly like that, and
every statistic computed from the result comes back `NaN` with nothing to say why. It now returns
`Malformed`; the stan-io suite passed unchanged, since a real CmdStan file always has at least one
row.

### Known limits at the end of phase 11

1. **`Sampler.run` holds every chain in memory.** It compiles each stream to a vector before
   building `Draws`, because `Draws` is a rectangle. A fit too large for memory wants the streaming
   interface and `PosteriorCsv` written draw by draw, which the module supports and `run` does not
   do for you.
2. **Cancellation is between iterations, not inside one.** A single NUTS transition at maximum tree
   depth is a thousand leapfrog steps and will run to completion. That is the specification's
   intention — never half a transition — and it means the worst-case cancellation latency is one
   iteration, not one step.
3. **`BacktestRunner` cannot enforce that no fit sees its own target** (D-141), since the forecast
   function is opaque to it. The contract is the caller's and chapter 8 states it.
4. **No `examples` module yet.** §9.2 puts the long programs there as `IOApp.Simple`, which this
   phase makes possible; writing them, and the named `FictionalWorld` generator, belongs with the
   manual's completion.

## Phase 11b — the plots

593 tests, 559 fast and 34 slow, up from 540 — 53 added by this phase, all of them fast: a figure
is a value, so checking one costs no sampling. The 506 fast tests of phases 0 to 11 are untouched;
no tolerance, seed or assertion was weakened, and the register of encapsulated local mutation stays
at 27 sites.

A plot here is a pure value compiled to a Vega-Lite specification, and that is what makes this
phase testable at all. Three different kinds of claim are checked against three different
references, and no image is ever compared.

### The statistics, against ArviZ

`reference/build_plot_fixtures.py` writes `plot/plot_statistics.json` from ArviZ 0.23 and numpy:
the three bandwidth rules on three shapes of sample (a Gaussian one, a skewed one and a bimodal
one, n = 200 under a fixed seed), the exact Gaussian-sum density on a grid, a case reflected at
zero, `compute_ranks` on a matrix that deliberately holds three ties, and the empirical cumulative
function with its exact binomial pointwise band from SciPy.

| Check | Reference | Tolerance | Result |
|---|---|---|---|
| `bw_silverman`, `bw_scott` on three samples | ArviZ's formulas, population standard deviation | 1e-12 relative | green |
| `bw_isj` on the same three | ArviZ's Botev diffusion estimator, 256 bins, DCT, fixed point at `l = 7` | 1e-10 relative | green |
| the density on a grid | **exact** sum of Gaussians in numpy, not ArviZ's binned estimate | 1e-12 relative | green |
| the density reflected at zero | the same sum with the mirrored sample added | 1e-12 relative | green |
| pooled ranks of a 3 × 5 matrix with three ties | ArviZ `compute_ranks`, which is **ordinal** (D-146) | exact | green |
| the rank histogram | every sample in exactly one bin, summing to the sample count | exact | green |
| the empirical cumulative function and its pointwise band | SciPy's binomial quantiles | 1e-12 / exact | green |
| the simultaneous band's coverage | 2000 simulated curves at n = 100: the whole curve inside | 93 % to 97 % for a nominal 95 % | green, and the pointwise band covers 83 % |

That last row is two claims in one. The simultaneous band covers what it says; the pointwise band
covers 83 % of **curves** while being a perfectly correct 95 % interval at each point, which is
why the catalogue draws the simultaneous one and why the pointwise one stays public for the test to
contrast with.

### The specifications, against Vega-Lite's own schema

Vega-Lite v6's schema is committed under `testkit` (D-143). Every figure the catalogue can draw is
validated against it, and so is every figure of the demonstration page — the real one, built from
real fits, not hand-built data that resembles it.

| Check | Result |
|---|---|
| the 15 catalogue figures, each a valid specification | green |
| a grid, an empty plot and a faceted plot | green — **after** the schema rejected the first faceted one |
| every catalogue figure names both of its axes and has a title | green (§5.14 makes this mandatory) |
| the 16 figures of the demonstration page | green |
| none of the 16 is a figure with no data in it | green |

The faceted row is the reason for committing a 1.9 MB schema. `VegaLite.spec` inlines each layer's
data, and Vega-Lite's facet operator reads its data at the top level: the specification was
rejected with "`facet` is not defined in the schema", and the fix is to hoist the rows and have
each layer filter itself back out (D-144). Nothing else in this phase would have caught it before
a reader saw an empty panel.

### The contents, on cases built by hand

Validity says a browser will render something. It does not say the figure draws the right numbers.

| Check | Result |
|---|---|
| a line layer carries exactly the numbers it was given | green |
| divergent transitions are marked on exactly the right points, and nowhere else | green |
| the Pareto figure marks the observations above the threshold and draws both lines | green |
| the fan chart draws its bands widest first, so the narrow one stays visible | green |
| an interval layer carries the axis titles on every mark it is made of | green |
| superposition keeps the layers of both plots and the left one's identity | green |
| `Monoid[Plot]`, by `cats-laws` | green |
| the escape hatch edits the specification and changes nothing else | green |
| a page pins vega, vega-lite and vega-embed, and escapes its titles | green |

### A browser's opinion

`scripts/smoke-plots.mjs` opens the demonstration page in Chromium through playwright, waits for
every figure to draw, and fails on anything written to the console, thrown, failed to load, or
reported into the page's error box (D-150). On the full page: **16 figures drawn, no Vega error**.
It never compares images.

### The invented world

`examples.FictionalWorld` is checked against the laws of the distributions it claims to draw from,
which is the only independent reference a simulator has. Monte Carlo thresholds are four standard
errors, and the ones about the arrival path carry the AR(1) inflation `sqrt((1 + phi) / (1 - phi))`
— without it the bound would be three times too tight and the test would fail on a seed that is
perfectly good.

| Check | Reference | Threshold | Result |
|---|---|---|---|
| the lag-one correlation of the log rate | `phi` | `4 / sqrt(months)` | green |
| the spread of the log rate | `tau^2 / (1 - phi^2)` | four standard errors of a sample variance of an AR(1) | green |
| the mean count in a city | `exp(level + offset) * exp(sigma^2 / 2)` | four standard errors, AR(1) inflated | green |
| the mean size, processing delay and months kept | the settings themselves | four standard errors | green |
| the cities rank as their offsets do, and a shelf takes its share | the settings themselves | exact / four standard errors | green |
| every application is well formed, every city and shelf appears | exact | exact | green |
| the views agree with the applications they are made of | exact | exact | green |
| what is visible as of a month is what was processed by then | exact | exact | green |
| the same seed gives the same world, a different seed a different one | exact | exact | green |

### The demonstration page's own models

The figures would still be drawn if the models behind them were wrong, so two claims are asserted
directly: `pointwise` sums to `logLikelihood` for both models, to 1e-12 relative, and a draw from
the prior survives the round trip through the unconstrained space that calibration puts it through,
to 1e-12. The page is also built twice and asserted identical, which is what "a pure function of
its settings" means in practice (D-149).

### Mutations (6.6)

One per component, each applied, run, and reverted.

| Component | Mutation | Test that failed |
|---|---|---|
| `Density.bandwidth` | the sample standard deviation instead of the population one | the three bandwidth rules against ArviZ |
| `Density.gaussian` | the reflected term dropped | reflecting at a bound keeps the mass |
| `Ranks.pooled` | ties ordered backwards | the pooled ranks against ArviZ |
| `Ecdf.simultaneousBand` | the nominal level used unadjusted, which is the pointwise band | the simultaneous band's coverage |
| `Plot.empty` | a layer in the identity | superposition keeps the layers |
| `Monoid[Plot]` | the right plot's layers dropped | superposition keeps the layers |
| `VegaLite.spec` | the faceted specification's hoisted data removed | the faceted plot's validity |
| `VegaLite.withTitles` | the titles not pushed inside an `Interval`'s marks | an interval layer carries the axis titles — **and** the schema |
| `Catalogue.tracePlot` | the divergent transitions negated | divergent transitions are marked on exactly the right points |
| `Html.report` | escaping removed | the report's headings and captions |
| `PlotFile.writeJson` | written without indentation | the readable-JSON test |
| `FictionalWorld` | the AR(1) memory halved | the lag-one correlation of the path |
| `CatalogueDemo` | one row left out of `pointwise` | the parts sum to the whole |
| `scripts/smoke-plots.mjs` | a mark renamed to one Vega-Lite's schema still accepts | the smoke test, with `TypeError: Cannot read properties of undefined` |

Two of these are worth a line. The `Monoid[Plot]` identity mutation is **not** caught by the
`cats-laws` monoid laws: `combine` short-circuits on `Plot.empty`, so a mutated identity
short-circuits too and the laws still hold. That is what the content test about superposition is
for, and it was added because the mutation went through. And the `withTitles` mutation was caught
twice over — by the content test and by the schema — because a layer array with an untitled mark
is also not a thing Vega-Lite accepts in that position.

### Known limits at the end of phase 11b

1. **The page is built by a command, not published with a site.** §8.2 asks for it to be published
   with the site; publishing is off (D-1), so there is no site to publish it to. CI builds the page
   and renders it on every run, and chapter 12 gives the command (D-151).
2. **The demonstration page's models have no month-to-month memory**, while the world it is drawn
   on does. The posterior predictive check and the fan chart show exactly that, which is what those
   figures are for, and the captions say so. A page whose model fitted perfectly would be a worse
   demonstration and a dishonest one.
3. **The full page takes about nine minutes to build**, almost all of it in the two fits and the
   calibration run: a gamma-Poisson log mass costs a `lgamma` per observation per leapfrog step.
   CI uses `CatalogueDemo.quick`, which is the same code in about seven seconds.
4. **Chapters 7 and 11 still generate their data in place.** The fictional world now exists and
   they do not use it yet; rewriting them onto it belongs with the manual's completion.
5. **`Bandwidth.Isj` falls back to Silverman when the fixed point has no root in (0, 0.01)**, as
   ArviZ does. The three reference samples all have one; a sample that does not would be silently
   estimated by a different rule, and nothing reports that.

## Phase 12 — the manual finished, and the site generated

600 tests, 566 fast and 34 slow, up from 593 — 7 added by this phase, all of them fast. The 559
fast tests of phases 0 to 11b are untouched; no tolerance, seed or assertion was weakened, and the
register of encapsulated local mutation stays at 27 sites.

This phase adds almost no library code. What it adds is **enforcement**: the promises the plan
makes about the manual are now checked by a script on every run, and the figures the manual shows
are opened in a browser. Both found real defects, which is the only reason to write them.

### The checklist, as a script

`scripts/check-manual.py` checks the five mechanisable lines of §9.5.

| Check | Result |
|---|---|
| every capability of §1.4 has an example, through `docs/manual/capabilities.csv` | green: **25 capabilities, 25 examples** |
| every `BayesError` appears in appendix B | green: 6 of 6 |
| no example uses `throw`, `var`, `while`, `asInstanceOf` or `.get` on an `Either` | green, **after ten violations were fixed** |
| no line of the manual is wider than a hundred columns | green, after 18 were wrapped |
| every chapter whose subject is a diagnostic, a check or a forecast draws a figure | green: 8 chapters, 14 figures |
| the README points at the manual, and every line of its quick start is in chapter 0 | green |

The third row is the one worth reading twice. §9.2 forbids `.toOption.get` in the manual's examples
in so many words, and ten of them used it — in chapters 5, 6, 7 and 8, across four different
constructions. They are now `getOrElse` with a neutral value where one exists, and `map` over the
`Either` where none does.

The eight capabilities that had no example at all when the check was first run — gamma-Poisson
shrinkage, the hierarchical version of it, multilevel logistic regression, robust scale priors,
corrected counts, aggregation by quarter, the local-level variant and the calibrated model-error
term — now have one each.

### A browser's opinion of the manual

`scripts/smoke-plots.mjs` opens each generated page in Chromium, waits for every figure to draw,
and fails on anything written to the console, thrown, failed to load, or reported into a figure's
own container.

| Page | Figures | Result |
|---|---|---|
| 0. Quick start | 1 | drawn, no Vega error |
| 4. Diagnosing | 4 | drawn, no Vega error |
| 5. Checking a model | 2 | drawn, no Vega error |
| 6. Predicting | 1 | drawn, no Vega error |
| 7. Nowcasting step by step | 3 | drawn, no Vega error |
| 8. Scoring a forecast | 1 | drawn, no Vega error |
| 11. Multilevel models | 1 | drawn, no Vega error |
| 12. Plots | 1 | drawn, no Vega error |
| the demonstration page | 16 | drawn, no Vega error |

Two defects found here, neither visible any other way:

1. **A figure that drew and then deleted itself.** `Html.embed` removed its own fallback text once
   Vega reported success — but Vega *replaces* the container's contents when it draws, so the first
   child by then was the figure. The specification was valid, the page was right, and the figure
   appeared and vanished (D-153).
2. **Chapter 11's figure never drew at all**: the chapter emitted `Html.embed` without
   `Html.scripts`, so `vegaEmbed` was not defined. The page looked complete in the markdown and the
   container stayed empty in the browser. `check-manual.py` now checks for that pair without
   needing a browser, which is where it belongs.

### The invented world, arranged for the models

`examples.LibraryHistory` is checked against the world it rearranges, exactly and statistically.

| Check | Reference | Threshold | Result |
|---|---|---|---|
| every application in the window is in exactly one cell | the world's own applications | exact | green |
| the mask hides exactly what had not been processed | the world's own processing months | exact | green |
| the delay shares are a Poisson truncated to the window | `Poisson(delayMean)` renormalised, analytically | four standard errors of a proportion | green |
| the exposure falls towards the present, and the newest month is under half | the mask and the shares | exact | green |
| the corrected counts refuse the months below the visibility threshold | the exposure | exact | green |
| a loan's return lands in the month it came back in | the world's own loans | exact | green |

### The site

`sbt docs/tlSite` renders 18 pages and 692 KB under `docs/target/docs/site`. CI builds it on every
run and deploys it nowhere (D-152). Laika validates every internal link while it renders, which
found three links in chapters 2 and 10 that pointed at the manual's index instead of the chapter
they named.

### Three claims corrected against their own output

The manual's outputs are produced by mdoc, so the prose beside them can be checked. Three claims
were wrong and the prose was changed to match the measurement (D-156).

| Claim | What the output says |
|---|---|
| a half-Student-t on the between-cluster spread widens its upper end | on twelve clusters the two priors agree to two decimals: 1.41 against 1.42 |
| full Bayes is the wider of the two with four groups | over 36 months the spreads are equal to two decimals; over one month the **full** version is narrower, 0.43 against 0.91 |
| the sum of two anti-correlated parts' 90th percentiles exceeds the total's by about a third | 60.5 against 40.0, which is half again as large |

The second contradicts the plan's own shorthand for this comparison, and the chapter now says why:
with one month of four cities the data is consistent with the cities being identical, the posterior
of the dispersion has most of its mass far above its maximum-likelihood estimate, and rates drawn
under a large dispersion are shrunk hard and come out tight. Empirical Bayes replaces a
distribution by one point; when that distribution is wide and skewed, the error can go either way.

### Mutations (6.6)

| Component | Mutation | Check that failed |
|---|---|---|
| the capabilities map | a capability's example renamed out of its chapter | `check-manual.py`, naming the capability and the chapter |
| appendix B's coverage | one error's entry removed | `check-manual.py`, naming `NumericalOverflow` |
| the functional rules in examples | `getOrElse` turned back into `.toOption.get` | `check-manual.py`, naming the file and the line |
| the figure requirement | a chapter's figure block deleted | `check-manual.py`: "06-predicting.md draws no figure" |
| the scripts requirement | `Html.scripts` removed from a chapter that draws | `check-manual.py`: "draws a figure but never emits Html.scripts" |
| the README's quick start | one line changed so it is no longer chapter 0's | `check-manual.py`, quoting the line |
| the width rule | one line stretched past a hundred columns | `check-manual.py`, with the column count |
| `Html.embed` | the attribute escaping removed | the embedded-figure test, on a hostile identifier and caption |
| `LibraryHistory` | the visible window moved one month forward | the mask test, exactly |
| `LibraryHistory` | a return placed at the month the application arrived rather than was processed | the returns test, exactly |
| the site's raw content | `laikaConfig ... withRawContent` removed | `docs/tlSite`, with 120 errors |

### Known limits at the end of phase 12

1. **The site is generated and not published**, and the snapshot is not published either. Both were
   the maintainer's decision for this phase (D-152, D-1); the switch is one setting and a
   regeneration.
2. **Five lines of §9.5 are still a person's job**: that the prose is readable, that a figure says
   what the reader needs, that an example is the clearest one available, that the outputs shown are
   worth showing, and that a glossary term is linked at its first occurrence. A script can check
   that a figure exists and that it draws; it cannot check that it helps.
3. **Chapters 7, 8 and 11 fit models when the manual is compiled**, which is what keeps their
   outputs honest and costs about two minutes of CI. A manual that grew many more fits would want
   the long ones moved into `examples` and included by extract.
4. **The three appendices are not set in the invented world.** Appendix C's numbers come from
   `worked_examples.json` and are deliberately the textbook ones; appendix A's model is
   posteriordb's eight schools. Both are references rather than examples, and inventing a world for
   them would make them harder to check against their sources.

## Phase 12b — the manual made teachable

No library code and no new tests: 600 tests, 566 fast and 34 slow, unchanged. What changed is the
manual, and what is recorded here is the enforcement added with it — because "the manual explains
things" is not a claim a test can make, while "the manual names everything that exists" is.

### What the diagnosis found

The complaint was that the manual assumes both the API and the theory. Measured rather than
assumed:

| Claim | Measurement |
|---|---|
| `.lift[A]` is used without being explained | used **48 times** across 9 pages, explained once — in appendix A, line 196 |
| `Real[A]` appears before it is introduced | in chapter 0's model, with no gloss at all |
| the reference surface is not covered | `ParamSpec.scalar`, `ParamSpec.pure`, `Constraint.Unconstrained`, `UnitInterval`, `LowerBound`, `UpperBound` and `Interval` appeared **nowhere** in the manual |
| chapters never point at the glossary | **0 of 13** numbered chapters linked it |
| opaque constructor arguments | `Ar1TrendHierarchical(IArray(0, 0, 0, 0))` was used three times with no word about what the argument means |

### What is now checked

`scripts/check-manual.py` grew three checks, each mutated and caught.

| Check | Mutation | What failed |
|---|---|---|
| every constraint, block, settings field, component and figure is in appendix E | a constraint's row deleted | `Constraint.SumToZero is in no row of the reference appendix` |
| the same, for the count-model components | `LocalLevel` renamed in the page | `component.LocalLevel is in no row…` |
| the same, for a settings field | `termBuffer` renamed in the page | `AdaptationSettings.termBuffer is in no row…` |
| every numbered chapter links the glossary | one chapter's link removed | `06-predicting.md never points at the glossary` |

The name extraction was wrong twice before it was right, and both are recorded in D-158: a
substring match accepted `ParamSpec.pureX` for `ParamSpec.pure`, and a regex for the components
matched the wrong class because a component's parameter list contains parentheses of its own. Both
were found by mutating the check rather than by reading it.

### The vocabulary check, on the new prose

`check-terminology.py` flagged nine terms in the pages written here. Six were genuine slips and were
reworded; three were the deliberate kind — a sentence that names the term the glossary replaces, so
that a reader coming from another tradition recognises it — and carry `<!-- term-ok -->` with the
reason, which is what the glossary page itself does.

### Still green

| Check | Result |
|---|---|
| `docs/mdoc` with fatal warnings | 0 errors, 19 pages |
| `docs/tlSite` | 19 pages rendered, every internal link resolved |
| Chromium, every page of the site | 14 figures across 8 chapters drawn, no Vega error |
| `check-manual.py` | 19 chapters, 25 capabilities, every one with an example |
| `check-terminology.py` | 19 pages against 25 terms, none to replace |
| the fast and slow suites | 566 and 34, untouched |

### Known limits

1. **Whether an explanation explains is still a person's job.** The checks assert that every name is
   listed, that every chapter links the glossary, and that every figure draws. None of them can tell
   whether the ideas page helps a reader who was lost.
2. **The manual now takes about two minutes to compile and two more to render.** Chapters 4, 5, 7, 8
   and 11 fit models while mdoc runs, which is what keeps their outputs honest.
3. **Appendix E lists the public surface a model-writer touches, not every public member.** The
   Scaladoc is the complete reference; the appendix is the part a reader needs and is checked
   against the sources for exactly the categories it claims.

## Phase 12c — the Scaladoc, with examples that compile

No library code and no new tests: 600 tests, 566 fast and 34 slow, unchanged. What changed is the
API reference, and what is recorded here is how its examples are kept true.

### What was there

| Claim | Measurement |
|---|---|
| the Scaladoc exists and CI builds it | yes — `sbt doc`, a CI step since phase 0 |
| it shows how a method is called | **2** code blocks in the entire library, **0** `@example` tags |
| its entry points are covered | 47 of 47 had no example |
| `RunSettings` is documented | it had **no doc comment at all**, and a user constructs one on every fit |

### What is there now

47 entry points and 105 methods, each with a worked example in the body of its doc comment. They
are compiled by Scala 3's snippet compiler on every `sbt doc`, so they cannot rot, and
`scripts/check-scaladoc.py` checks that each one exists and shows the methods it is supposed to.

| Check | What it asserts | Result |
|---|---|---|
| `sbt doc` with `-snippet-compiler:compile` | every example type-checks against its own module's classpath | green, 15 modules |
| `scripts/check-scaladoc.py` | every entry point has an example naming its methods | green, 47 of 47 |
| the same | no snippet hides under `@example`, where nothing compiles it | green |

### The trap, and how it was found

**Every example written during this work was first placed under an `@example` tag, and all of them
"passed".** The snippet compiler does not look inside `@example`: a call to a method that does not
exist renders perfectly and never fails a build. It was found by deliberately breaking one —
`Simulator.runXX` — and watching `sbt doc` succeed.

Moving the same snippet into the comment body made the build fail on the planted error **and** on a
real one in the same snippet: a `Monad` that was never imported. Four more real errors surfaced the
moment the examples were genuinely compiled — `LogDensity` used from `ad`, which does not depend on
it; `ValueAndGradient` written as a tuple; `Ar1TrendParams` given field names it does not have; a
`DelayCountData.empty` that does not exist.

That is the whole argument for compiling examples, measured rather than asserted: of 47 examples,
**six contained an error that type-checking caught and no reader would have**.

### Mutations (6.6)

| Component | Mutation | Check that failed |
|---|---|---|
| a compiled example | a call to a method that does not exist | `sbt doc`: "value ensembleX is not a member of object bayes4s.Crps" |
| a compiled example | a result bound to the wrong type | `sbt doc`: "Found: Double, Required: String" |
| the coverage map | an entry point's fenced block deleted | `check-scaladoc.py`: "Calibration: its doc comment carries no example" |
| the coverage map | an example that stops calling one of its methods | `check-scaladoc.py`: "Convergence: the example never uses `essTail`" |
| the `@example` guard | a snippet moved under `@example` | `check-scaladoc.py`: "a snippet under `@example` is never compiled" |

A sixth mutation found a defect in the check rather than in the code, and is recorded as such
(D-161): the comment parser scanned backwards for the nearest `/**`, which lands **inside** an
example that documents its own `def`, because Scala's block comments nest. Six freshly written
examples were reported as missing. The parser now counts depth forwards.

### Known limits

1. **Snippets are type-checked, never run.** An example can show what a call looks like and not
   what it returns. Numbers live in the manual, where mdoc evaluates them.
2. **The Scaladoc is generated and not published**, like the site and for the same reason (D-152,
   D-1). `sbt doc` writes it to `modules/*/target/scala-3.3.9/api`; laika 1.x no longer has the
   `laikaIncludeAPI` setting that used to fold it into the site, so joining the two is work for
   whenever publishing is turned on.
3. **The covered surface is the one appendix E claims**, not every public member. An example of
   every case class's `copy` would be noise, and the Scaladoc already shows every signature.
4. **Whether an example is a good one is still a person's job.** The checks assert that it exists,
   that it compiles, and that it calls what it claims to.

## Phase 13 — the optional `rethinking` façade

624 tests, 590 fast and 34 slow, up from 600 — 24 added by this phase, all of them fast. The 566
fast tests of phases 0 to 12c are untouched **except one function whose rule changed on purpose**,
recorded below; no tolerance or seed was weakened, and the register of encapsulated local mutation
stays at 27 sites.

### Where the numbers come from

`rethinking/rethinking.json` was computed with NumPy and SciPy from the **documentation** of the R
package — its published parameterisations — and never from its source, which is GPL. What the
suites assert is therefore that this library's own laws, called with the package's arguments in the
package's order, give the package's numbers.

| Check | Reference | Tolerance | Result |
|---|---|---|---|
| `dgampois`, 4 cases | the documented `size = mu/scale`, `prob = 1/(1+scale)` | 1e-12 relative | green |
| `dbetabinom`, 3 cases | `a = prob θ`, `b = (1-prob) θ` | 1e-12 relative | green |
| `dordlogit`, 3 cases | the ordered categorical, categories from one | 1e-12 relative | green |
| `dzipois`, 3 cases | the zero-inflated mixture | 1e-12 relative | green |
| `dstudent`, 2 cases | `studentT` | 1e-12 relative | green |
| `dmvnorm2`, 3 cases | `diag(σ) Rho diag(σ)` through its Cholesky factor | 1e-12 relative | green |
| `dlkjcorr` | Stan's `lkj_corr_test.cpp`, through `multilevel.json` | 1e-12 relative | green |
| `standardize`, `inv_logit`, `log_sum_exp` | the reference's own helper cases | 1e-12 relative | green |
| `PI`, 9 cases | R's type-7 quantile at `(1±prob)/2` | 1e-12 relative | green |
| `HPDI`, 9 cases | `coda::HPDinterval`'s rule | 1e-12 relative | green |
| `WAIC` — the criterion, `lppd`, the penalty and the standard error | the deviance scale, 4000 × 20 log likelihoods | 1e-12 relative | green |
| `quap` on a Gaussian posterior | exact: the quadratic approximation of a quadratic | 1e-8 on the mode | green |
| `quap` on a Gamma kernel | analytic: mode `(a-1)/b`, sd `sqrt(a-1)/b` | 1e-6 on the mode, 1e-5 on the spread | green |
| `lbfgs` on Rosenbrock | the minimum at (1, 1) | 1e-6 on the argument | green |
| `lbfgs` on a quadratic conditioned at 1e4 | the minimum at the origin, in under 60 iterations | 1e-6 | green |
| `hessian` against dual numbers | `Dual` applied to an **analytic gradient** | 1e-6 relative | green |
| `precis` against `Summary` | equality | exact | green |
| `compare` against `Loo.compare` | the same ranking, and the gap within its own error | exact / 2 standard errors | green |
| `PSIS` against `Loo.psis` | `-2 elpd`, and the same shape diagnostics | 1e-12 / exact | green |

### A rule that changed, deliberately

**`Intervals.hpd` is now `coda::HPDinterval` exactly** (D-164). §5.13 asks for that algorithm, so
the core's function became it rather than the façade carrying a second one. The rounding is the
detail: R's `round` is half **to even**, and brute-forcing the four plausible rules against the
nine reference cases settled it — floor 5 of 9, ceil 7 of 9, half-up 7 of 9, half-to-even 9 of 9.

This is a behaviour change to a published function, by one order statistic. The whole diagnostics
suite passes unchanged, including the `worked_examples.json` comparison `hpd` was originally
written against: both rules are consistent estimators and that test's tolerance is a Monte Carlo
standard error.

### The stress failure, diagnosed and fixed at the cause

The scheduled stress run kept failing on `arma-arma11`. Phase 6b recorded it as a limit of the
initialisation and deferred the fix; this is the fix, and the diagnosis turned out to be both
sharper and worse than the record.

**The mechanism.** The log likelihood is an error recursion, `err[i] = y[i] - mu - phi y[i-1] -
theta err[i-1]`, whose feedback term carries **`theta`** and not `phi`. Over the two hundred steps
of this data, `|theta| > 1` therefore grows geometrically. Measured at a sane `phi` and `sigma`:

| `theta` | log density | ‖gradient‖ |
|---|---|---|
| 0.90 | -201 | 1.8e2 |
| 0.99 | -212 | 8.5e2 |
| 1.01 | -782 | 1.9e5 |
| 1.05 | -9.4e8 | 3.4e11 |
| 1.08 | -4.8e13 | 1.7e16 |
| 1.50 | -6.3e69 | 1.7e72 |

`phi` and `theta` are unconstrained, as posteriordb's own Stan program declares them, so a uniform
draw on (-2, 2) lands in the explosive half of `theta` about half the time. The start that failed in
CI had a log density of **-9.6e111**. The initial step-size search then collapses to 1e-50, dual
averaging drives the adapted step to 1e-8, and a chain with a step that small can no longer travel
far enough to escape.

**Reproduced exactly**, from the root seed the failing run printed, 1794229236580:

| chain | step | tree depth saturated | divergent | mean `phi` | mean lp |
|---|---|---|---|---|---|
| 0 | 7.4e-01 | 0.0 % | 0 % | 0.958 | +64 |
| 1 | **2.5e-08** | 90.3 % | 0 % | 0.248 | -3.1e4 |
| 2 | **1.2e-06** | 0.7 % | 0 % | 1.921 | -3.3e5 |
| 3 | 6.2e-01 | 0.0 % | 0 % | 0.955 | +64 |

Three things in that table are worth more than the fix itself.

**Two chains were lost, not one.** The phase 6b record says one. At this seed it is two.

**Divergences see none of it.** Every chain, healthy and trapped, diverged on 0 % of its
transitions — because a step of 1e-8 integrates *accurately*. Any detector built on divergence
rates would have reported this fit as clean.

**Tree-depth saturation catches only one of the two.** 90.3 % against 0.7 %. That is why the
detector built on it was discarded (D-169): a signal that catches half the cases would be trusted.

**The longer the warmup, the likelier the failure.** At warmup 300 the trap develops; at 200 it does
not, because the adaptation has not had time to collapse and the chain escapes on its own. That is
the opposite of the usual intuition, and it is why no short smoke test ever saw this.

**The fix is the start.** `Init.Uniform(radius, attempts)` keeps the best of `attempts` candidate
draws by log density. Re-measured over twelve seeds at warmup 300, four chains each:

| attempts | runs losing a chain | chains lost |
|---|---|---|
| **1** (the default, and Stan's) | **6 of 12** | 8 of 48 — **16.7 %** |
| 2 | 1 of 12 | 1 of 48 — 2.1 % |
| **4** | **0 of 12** | **0 of 48** |

Twelve seeds is a small sample: 0 of 48 chains bounds the per-chain rate below about 6 % at 95 %
confidence, not at zero. What is not a sample of one is the end-to-end result — **the exact seed
that failed in CI now passes all nine posteriors**, `gp_pois_regr` included, which was the other
failure in the phase 6b record.

**What was *not* changed**, and this is the part that matters for conformance: `runNuts`' default is
still one uniform draw, consuming the same randomness, so every existing fit is unchanged and every
Stan conformance case — the eleven leapfrog and `build_tree` cases, the window schedules, the
acceptance target — is untouched by construction. 594 fast tests pass.

| Mutation | Check that failed |
|---|---|
| the best candidate chosen by the *worst* log density | the highest-log-density test |
| a `NaN` candidate allowed to win the comparison | the not-finite test, on a target that is `NaN` on half its domain |
| a nonsensical attempt count accepted | the refusal test |
| the posteriordb suite's start back to a single draw | `arma-arma11`, at the failing seed |

A fifth mutation — removing the `attempts == 1` short circuit — changed **nothing**, and that is
recorded rather than hidden: `replicateA(1, …)` draws the same uniforms and `maxBy` of one element
is that element, so the branch only avoids a density evaluation nobody asked for. It is not what
makes the default exact.

### Confirmed with R: both values marked `confirm_with_R`

Run on 13 November 2026 with **R 4.6.0**, `coda` 0.19.4.1 and `loo` 2.10.1, all from CRAN. The
script is `reference/confirm-rethinking-with-r.R`. Note what this does and does not do: it **runs**
those packages and compares numbers, which is the same relationship the reference data has with
NumPy and SciPy. No package's source was read (D-162).

The nine HPDI cases are written out of the reference with

```
python3 -c "import json, csv, sys; d=json.load(open('modules/testkit/src/main/resources/reference/rethinking/rethinking.json'));
w=csv.writer(sys.stdout); w.writerow(['case','prob','ref_low','ref_high','samples']);
[w.writerow([c['samples_name'], c['prob'], repr(c['HPDI'][0]), repr(c['HPDI'][1]),
';'.join(repr(v) for v in c['samples'])]) for c in d['intervals']['cases']]" > hpdi_cases.csv
```

**1. `HPDI` is `coda::HPDinterval`, exactly.** On the reference's nine cases the two agree to the
last bit — worst gap over the nine, measured as the larger of the two endpoint differences:

| | |
|---|---|
| worst gap, nine cases | **0.000e+00** |

Three things follow, and the first two were inferences before this run:

- **The index rule is `round(n × prob)` gaps**, recovered from coda's own answers rather than from
  its source: for each case, the `npoints` that reproduces the interval coda returned. It matches
  `round` in nine of nine, and separates from `floor` in four of them and from `ceiling` in two.
- **The rounding is half to even.** The `gamma` case at prob 0.50 has `n × prob` exactly 500.5, and
  coda spans **500** gaps, not 501. Half-up would give 501. That is `Math.rint`, which is what
  `Intervals.hpd` uses, and it is now a measurement rather than a deduction.
- **The tie-break is the first window.** On `0..9`, where every window of a given length is equally
  wide, coda returns `[0, 5]` at prob 0.50 and `[0, 9]` at 0.89. `Intervals.hpd` returns the same,
  because `minBy` keeps the earliest minimum. Both are now asserted by a test rather than assumed.

**2. `WAIC`'s standard error uses the sample variance.** `loo::waic` is an independent
implementation of the same published formula, and on the reference's 4000 × 20 log-likelihood
matrix it reproduces every part:

| | this library | `loo::waic` | reference |
|---|---|---|---|
| WAIC | 243.8013439725 | 243.8013439725 | 243.8013439725 |
| penalty (`p_waic`) | 10.1734748330 | 10.1734748330 | 10.1734748330 |
| standard error | 176.3034863379 | 176.3034863379 | 176.3034863379 |

And the convention is settled rather than assumed: `sqrt(n × var(pointwise))` with R's `var`, which
divides by `n - 1`, gives **176.3034863379**; with the population variance it gives 171.8393823608.
Only the first matches `loo`. That is what this library computes.

Both lines of the reference may now be read as settled, and this phase's definition of done is
complete.

### The licence review

The phase requires that no line of code came from the R package, reviewed. The review: the module
was written from the package's documented function list and parameterisations, which the plan's
§5.13 reproduces, and from the papers the documentation cites; its source was not opened. The
reference values were computed independently in Python. No text, example or dataset of the package
appears anywhere in this repository.

`scripts/check-rethinking-origin.py` is the mechanical floor under that, in CI: no R syntax and no
R files in the module, none of the package's fifteen dataset names anywhere in the repository, and
a stated provenance in the façade's own documentation. Both halves were mutated — an R function
definition planted in the module, and a dataset name planted in a comment — and both were caught.

### Mutations (6.6)

| Component | Mutation | Test that failed |
|---|---|---|
| `Optimize.lbfgs` | the remembered curvature thrown away, leaving steepest descent | the ill-conditioned quadratic, on its iteration count |
| `Optimize.hessian` | one-sided rather than central differences | the dual-number oracle |
| `LogMass.zeroInflatedPoisson` | the mixture's weight left off the Poisson branch | the package's parameterisation |
| `LogDensity.lkjCorr` | the determinant's exponent off by one | Stan's `lkj_corr_test.cpp` cases |
| `Intervals.hpd` | R's half-to-even rounding replaced by half-up | the nine PI/HPDI cases |
| `Rethinking.dgampois` | the scale read as a dispersion | the four `dgampois` cases |
| `Rethinking.WAIC` | the deviance's sign | the deviance-scale assertion |
| `Rethinking.quap` | the curvature not inverted | the Gaussian posterior's spread |
| `Fits.precis` | a number of its own instead of the core's | `precis` equals `Summary.of` |
| `Fits.compare` | the weights left unnormalised | the Akaike weights summing to one |
| `check-rethinking-origin.py` | an R function definition planted in the module | the provenance check |
| `check-rethinking-origin.py` | a dataset name planted in a comment | the provenance check |

### Three defects the tests found in this phase's own work

1. **`dmvnorm2` was `NaN` for every reference case** (D-168). `diag(σ) Rho diag(σ)` written the
   obvious way is not bit-symmetric — the entry below the diagonal multiplies the same three
   numbers in a different order — and `Linalg.cholesky` rightly refuses an asymmetric matrix. The
   covariance is now built from the upper triangle and mirrored.
2. **The `Real[A]` Cholesky indexed past the end of its own row.** The diagonal's inner sum is over
   the row *being built*, not over a row that does not exist yet.
3. **The Hessian oracle's test function was not a gradient field.** Its "Hessian" was asymmetric,
   so the symmetrised differencing and the exact oracle disagreed for the test's own reason. A true
   Hessian is symmetric, and the function was corrected to be the gradient of something.

A fourth was in this phase's new code and found by the suite rather than by a reader: `precisText`
formatted its columns with an interpolator, which follows the machine's locale, so the header came
out `5,5%` on a French machine. It now formats under `Locale.ROOT`, as the core's own table always
has.

### A verification gap the scheduled stress run exposed

The stress workflow of 9 November, on `74a39e0`, failed — and the more interesting half of the
failure was not a statistic.

**Three unused imports in `nowcast`'s slow sources** — `cats.syntax.all.*` twice and
`java.time.YearMonth` once — are warnings locally and **errors in any workflow**, because
`tlFatalWarnings := githubIsWorkflowBuild`. So `modules/nowcast/src/slow` had failed to compile in
every scheduled stress run since those files were written, and its thirteen suites had never run
with fresh seeds. Nothing was wrong with them: with the imports removed they pass, thirteen of
thirteen, under fatal warnings.

What let it hide for several phases is the verification recipe. Every phase ran `sbt slow:test`
**without** fatal warnings, where those imports are warnings and the suites compile. The recipe is
now `sbt "set ThisBuild/tlFatalWarnings := true" slow:test`, which is what the workflow actually
does.

The second half of that failure was `arma-arma11`'s convergence guard refusing to compare — Rhat
1.58 with a bulk effective size of 6.8. That is the limitation already diagnosed and measured at
the end of phase 6b, reproduced at a fresh seed: `Init.Uniform(2.0)` occasionally starts a chain
outside the ARMA stationary region, warmup adapts the step size down by four orders of magnitude
instead of escaping, and the chain never leaves. Two runs in ten, one chain in twenty. It is the
guard working, it is not a regression, and nothing here was changed to make it pass.

### Known limits at the end of phase 13

1. **Nothing is pending against R.** Both `confirm_with_R` values are confirmed above, with the
   script kept in `reference/`. What remains unverified against the R package itself is the
   behaviour of functions it has and this façade does not reproduce, which is by design.
2. **`quap` differentiates numerically** (D-165), because there is no automatic-differentiation
   path to a constrained-scale density: `Transform.unconstrain` is `Double`-only. For the handful
   of parameters a quadratic approximation is honest for this costs nothing; `ulam` is the path for
   anything larger, which is what the book says too.
3. **`lbfgs`'s line search satisfies Armijo and not the curvature condition.** That is why a pair
   with no positive curvature is skipped. A strong-Wolfe search would remember more and is the
   obvious improvement if a real model ever needs it.
4. **`ulam` does not accept the book's `cores` argument** as a number. `Fits.ulamParallel` runs the
   chains on fibres and lets the runtime decide, which is what cats-effect is for.
5. **`Fits.ensemble` mixes by taking each model's share of its own simulations**, in order, rather
   than by resampling. For equal weights that is exactly the mixture; for very unequal ones a
   resample would be smoother.

## After phase 13 — two costs taken out of the gradient

A profile of a long fit of a reporting-triangle model showed two costs in every gradient that are
not arithmetic: the cut points of the delay distribution were checked once per delay instead of
once, and the tape was grown from thirty-two edges every time it was written. Both are gone, and
the claim of this section is narrower than "faster": **no number moved**. Not a value, not a
gradient, not a draw.

### What is asserted

| Check | Against | Tolerance | Result |
|---|---|---|---|
| every category of an ordered logistic at once, at `eta = 0.3` | mpmath at 50 digits, the four values `LogDensitySuite` already quotes | 1e-12 relative | green |
| every category at once, fifteen cases: ordinary, saturated, two equal cut points, a gap of 7e9, one cut point, twenty-four, and seven refused ones | `orderedLogistic`, category by category | bit for bit | green |
| the seven refused cases: cut points that decrease, are not a number or are infinite at either end, a log odds that is, and no cut point | `NaN` in every category, in both forms | exact | green |
| the same at arbitrary doubles, `NaN` and infinities included | `orderedLogistic`, category by category | bit for bit | green, 80 cases |
| the tape of every category at once | the tape of each category in turn: the gradient and the node count | bit for bit, exact | green at four points, one of them with two cut points 1e-6 apart |
| its gradient | the oracle | 1e-12 relative | green at the three well-conditioned points (see the limit below) |
| `OrderedLogitDrift.logPmf` and `OrderedLogitDriftByGroup.logPmf` on the tape | the ordered logistic delay by delay, written out in the suite | bit for bit, and the node count | green |
| `ar1PoissonOrdinal` with its delays at once, at 12 and at 24 delays | the same model delay by delay | bit for bit: value, gradient, node count | green |
| a function sized by `Reverse.presized`, where it was sized and at three other points | the function | bit for bit: value, gradient, node count | green |
| the eight functions of `ReverseSuite`, sized | the oracle | 1e-12 relative | green |
| a tape sized for a function | does not grow where it was sized, nor at another point of that length, nor where the function is shorter; does grow where it is longer | exact | green |
| one sized function read by 64 concurrent gradients | the 64 in sequence, unsized | bit for bit | green |
| three chains of `runNuts` on the eight schools | the same chains run by hand on a target never sized | bit for bit: every position, and the step size | green |

### What it buys

JMH as in phase 2 — 3 warmup and 5 measurement iterations, one fork, one thread, an Apple M2 Pro
with 16 GB, OpenJDK 25 — value and gradient of `ar1PoissonOrdinal`, 36 months
(`DelayGradientBenchmark`). The first column is the code before this change, measured the same
day from a copy of the repository:

| Delays | Before | Delay by delay, now | At once | At once, on a sized tape |
|---|---|---|---|---|
| 12 | 156.0 ± 0.6 µs | 146.0 ± 0.3 µs | 112.0 ± 0.5 µs | **103.5 ± 1.0 µs** |
| 24 | 388.5 ± 4.7 µs | 345.9 ± 0.6 µs | 254.7 ± 1.3 µs | **239.9 ± 1.5 µs** |

Three steps, read along a row. The check that no longer builds a list is worth 6 % at twelve
delays and 11 % at twenty-four. Asking for a month's delays at once takes a further 23 % and
26 %: the checks it removes grow with the square of the number of delays, and the arithmetic it
keeps only with the number. Sizing the tape takes 6 to 8 % of what is left. Together a gradient
costs 66 % of what it did at twelve delays and **62 % at twenty-four**.

Sizing alone, on the model still written delay by delay at twelve delays: 135.2 ± 1.5 µs against
146.0.

The last of the three looks small here, and here it is: one thread, nothing else allocating, and
a collector with nothing to do. What a sized tape saves is allocation and copying, and several
chains running at once pay for those elsewhere. No benchmark in this repository measures that, so
no figure is given for it.

The six benchmarks of phase 2 were measured again, before and after, in the same two sessions:

| Benchmark | Phase 2 | Before, today | After |
|---|---|---|---|
| `ar1PoissonOrdinal`, value only | 73.9 µs | 73.0 µs | **51.3 µs** |
| `ar1PoissonOrdinal`, value and gradient | 148.9 µs | 154.3 µs | 146.9 µs |
| `varyingIntercepts`, 10 000 observations, value and gradient | 79.0 µs | 79.5 µs | 79.0 µs |
| `varyingIntercepts`, 100 observations, value and gradient | 2.5 µs | 2.5 µs | 2.5 µs |
| `varyingIntercepts`, 10 000 observations, value only | 83.1 µs | 84.0 µs | 84.2 µs |
| the same 10 000 observations with the slope written out per observation | 458.4 µs | 449.2 µs | 442.2 µs |

What this change does not touch is where it was. What it does touch moved once more than
expected: the **value** of the triangle model fell by three tenths. Read by the `Double`
interpreter, the list that `increasing` built for every category was a larger share of the work
than it is on the tape. A consequence for chapter 10 of the manual, which is corrected: a gradient
of this model now costs 2.9 values and not two — the gradient is no dearer, the value is cheaper.

### A trap in the benchmark, sprung and then removed

The first version of these benchmarks added their cases to `GradientBenchmark`. Its figures for
the three benchmarks of `varyingIntercepts` then came out 22 to 34 % slower than phase 2 recorded
— 112.6 µs against 83.1 for the value alone, which never touches a tape and goes through nothing
this change touches.

The cause was the benchmark and not the library. JMH builds a benchmark's fields in every fork,
and the new fields called `Reverse.presized`, which reads a model once on the tape. That one
reading was enough to change what the JIT made of code that is shared between the interpreters
and between the vectorised primitives: the benchmark that followed was no longer the only thing
that code had ever run. Measured from a copy of the unchanged repository the same evening, the
three benchmarks gave their phase 2 figures; with the new cases in a class of their own
(`DelayGradientBenchmark`) they give them again, as the table above shows.

Two things follow. The figures of `GradientBenchmark` are for a model read one way in a fresh
JVM, which is the kindest case there is; a program that reads several models, or one model both
ways, may see the dearer figure. And a benchmark added to that class must not read anything in a
field initialiser.

### Mutations (6.6)

| Component | Mutation | Test that failed |
|---|---|---|
| `Rev.Tape` | a sized tape given room for the nodes counted, and not the one more a reservation needs | a tape sized for a function does not grow |
| `Reverse.presized` | the function returned with no length remembered | the same |
| `Rev.tapeFor` | the length a function carries ignored | the same |
| `Rev.Tape` | the room for edges left at thirty-two | the same |
| `Rev.Sized` | the function read with its inputs in reverse order | a sized function is the function; the 64 concurrent gradients; and, run on its own, the chains of `runNuts` against the chains never sized |
| `orderedLogisticAll` | each category answered with the next one | each category in turn, the mpmath values, the tape, `ar1PoissonOrdinal` |
| `orderedLogisticAll` | the cut points not checked to increase | the refused cases |
| `orderedLogisticAll` | the categories recorded last to first: the same values and the same derivative, in another order on the tape | the tape against the tape, and `ar1PoissonOrdinal` at 12 and 24 delays; run on their own, both delay components' suites |
| `orderedLogisticAll` | refused arguments answered with one `NaN` instead of one per category | the number of categories |
| `LogDensity.increasing` | the last cut point not checked to be finite | the refused case with an infinite last cut point, and the totality property |

The eighth is the one this section stands on. Recording the categories in the other order changes
no value and no derivative, and the suites still fail: the order of the nodes reaches the last bit
of a gradient. "The same tape" is therefore a claim with content, and not a stronger way of saying
"the same answer".

### Still green

`sbt test`: 604 of 604, under fatal warnings as the workflow has them, with the headers, the
formatting, the lints, the binary-compatibility report, the Scaladoc and the manual. The slow
statistical suites, `sbt "set ThisBuild/tlFatalWarnings := true" slow:test`: 37 of 37 at the fixed
seeds, which is the calibration of the delay models and the posteriordb comparisons run on chains
whose tapes are now sized — and, since no draw moved, run on the same chains as before.

### A limit the new suite found in the reverse mode, and did not create

The first version of the tape-against-tape test also compared the tape with the oracle at a point
where two cut points are 1e-6 apart, and failed: three components of the gradient differed by
4e-11 relative, where the suite asserts 1e-12. The two forms of the function agree there to the
last bit, so it is not this change. It is the reverse mode at such a gap: the adjoints of the two
cut points are plus and minus the reciprocal of the gap, about 3e5 each after the weights, and the
sweep adds both into every earlier input. What is left of that sum is good to 1e-10. The oracle,
working forwards, never forms the two terms and keeps sixteen digits.

The tolerance was not widened. The point is kept for the comparison it is right for — the two
forms against each other — and the comparison with the oracle is made at the three
well-conditioned points. Nothing in the library changed for it, and nothing needs to: a sampler
reads the gradient to far fewer digits than ten. It is recorded because it is the first measured
case of the tape and the oracle parting company, and a model whose cut points collapse onto each
other is where to look if they ever part further.

### Known limits

1. **Every gradient still allocates its tape.** Sized, a tape is allocated once per gradient
   instead of ten times, and never copied; it is still allocated. Keeping one between gradients
   would save that as well and is what D-171 discards, for the reason given there.
2. **The shorter tape is not taken.** Two neighbouring categories each compute `eta - cut`; sharing
   it would shorten the delay distribution's tape by about a fifth and move the last bit of every
   gradient (D-172).
3. **`Convergence.averageRanks` is quadratic in the number of samples.** It indexes a `List` by
   position inside a fold and appends to another, so the rank normalisation behind `rhatRank`
   and `essBulk` costs the square of the sample size, per parameter. Found while measuring this
   change — after the gradient, it is the largest cost of a fit with a few hundred parameters —
   and not changed in it: it is a different component with its own references. **It is the next
   section.**
4. **`orderedLogisticAll` is private.** A model-writer with a delay component of their own that
   does not go through `OrderedLogitDrift` still pays the checks per category (D-172).

## After phase 13 — the rank normalisation in one sort

The limit the last section ended on. `Convergence.averageRanks` gave the right ranks and took the
square of the sample to do it; it is now one sort (D-173). As with the gradient, the claim is that
nothing moved: the ranks are the same doubles, so `rhatRank`, `essBulk` and every summary built on
them are the same to the last bit.

### What is asserted

| Check | Against | Tolerance | Result |
|---|---|---|---|
| the fourteen values of `stan/diagnostics/expected.json` | Stan's own assertions | Stan's own | green, as before |
| eight draws in two chains of unequal length, with three runs of ties and the two zeros | the average ranks written out by hand: 7, 3.5, 7 and 5, 3.5, 7, 1.5, 1.5 | bit for bit, through the Gaussian quantile | green |
| eighty samples of up to five chains and forty draws each, mostly tied, with infinities and both zeros | the rank by its definition: one more than the draws below, plus half the other draws equal | bit for bit | green |
| a sample with a draw that is not a number | `NaN` in every draw, chain lengths kept | exact | green; **the code before threw** `NoSuchElementException` |
| no chain; an empty chain beside a chain of one draw | nothing; nothing and rank one | exact | green |
| two hundred thousand increasing draws | ranks one to two hundred thousand, in order | bit for bit | green in half a second |
| the antisymmetry and order properties of the fixture's list | themselves | 1e-12 | green, as before |

### What it buys

One call of `rankTransform` on four chains, the median of several after warming up, on an Apple
M2 Pro with OpenJDK 25. The first column is the code before, from a copy of the repository:

| Draws in all | Before | After |
|---|---|---|
| 2 400 | 44.9 ms | 2.8 ms |
| 4 000 | 115.3 ms | 3.3 ms |
| 8 000 | 687.9 ms | 5.3 ms |
| 16 000 | 3 955.6 ms | 8.8 ms |

Before, doubling the sample cost six times as much, which is worse than its square: a list of
tuples walked by position misses the cache as well. After, it costs what a sort costs. A summary
calls the transform three times per parameter, so at 2 400 draws a parameter's rank statistics
went from about 135 ms to about 8.

The two-hundred-thousand-draw test has no clock in it. On the code before it does not fail: at
the rate of the table it takes the better part of an hour.

### Mutations (6.6)

| Component | Mutation | Test that failed |
|---|---|---|
| `averageRanks` | tied draws given their lowest rank instead of their average | the ranks by hand, the ranks by definition, the antisymmetry — and Stan's fourteen values |
| `averageRanks` | the ranks left in sorted order instead of given back to their draws | the same four, and the two properties of independent draws |
| `averageRanks` | a run of equal values ended at its first place | the ranks by hand, by definition, the antisymmetry, Stan's fourteen values |
| `averageRanks` | a draw that is not a number ranked like any other | `NaN` in every draw |
| `rankTransform` | every chain read from the start of the first | the ranks by hand, by definition, the antisymmetry, the two hundred thousand, Stan's fourteen values |
| `averageRanks` | the draws sorted downwards | the ranks by hand, by definition, the antisymmetry, the two hundred thousand |

Four of the six are caught by the values Stan's own tests assert, which is the reference this
file has always stood on; the new tests are what say *where* the ranks went wrong.

### A test of this section that was wrong, and how

The first version of the large test asserted that the transform of an increasing sample is
mirrored about its middle to 1e-12, as the fixture's small case is. It failed, on a correct
transform. At two hundred thousand draws the extreme ranks are probabilities of 3e-6, where the
Gaussian quantile's slope is seventy thousand: the last bit of `1 - p` near one is worth 8e-12 in
the quantile. The mirror is exact in the ranks and only approximate after the quantile, and the
tolerance of a sixteen-draw case does not carry to the tails of a large one. The test now asserts
what is exact — every draw's transform is the quantile of its own rank, bit for bit — and no
tolerance was involved in the correction.

### Still green

`sbt test` under fatal warnings: 608 of 608. The slow suites, which summarise every fit they
make through these statistics: 37 of 37.


## After phase 13 — a performance pass that moves no number

The maintainer asked for a faster library at no cost to anything agreed, with the strict reading:
no value, gradient, draw, diagnostic, score or node count may move, not even in its last bit
(D-174). The pass is four commits: this one measures, and the next three change fitting, the
diagnostics after a fit, and forecasting and scoring, in that order. Each change is kept only if
the comparison below is empty and a benchmark gains more than its error bars.

### How "nothing moved" is checked across the library

The suites compare each change with the formula or public function that defines it. Across the
whole library, a harness that is never committed prints the raw bits of what the library computes,
and the output of the code being changed is compared with the output of a copy of commit
`feb596d`, made for the purpose and kept for all four commits:

- the value and gradient of every benchmarked model and every posteriordb model at five points,
  and of the reporting-triangle model at one, three and four groups with its rows and derived
  rates;
- every vectorised primitive of the tape; `lgamma` and both Poisson laws for every count below
  1 200;
- the samplers of `Rng` and `Batch`, momenta, velocities and kinetic terms on both metrics;
- chains of `runNuts` — the eight schools on a diagonal and on a dense metric, a start from the
  prior median, a uniform start with four attempts, the triangle model — and of
  `runNutsGenerative`, with `Mcmc.draws` and `Sbc.run`;
- `Summary.of` and its table, power scaling, the four convergence statistics on six awkward
  samples, intervals, the empirical CDF and its band, `Loo`, the FFT;
- an ensemble's quantiles, totals and regrouping, `Crps`, the PIT, the bias, a backtest,
  `ModelError.widen` and `calibrate`, `Hierarchy`, a nowcast forecast and `SimulatedFuture.add`.

That is 10 059 lines and about 145 000 numbers. Run twice on the copy, the two outputs are the same
file; run on this commit, which changes no library code, it is the same file again.

### The baseline

JMH, 3 warmup and 5 measurement iterations of 2 s, one fork, one thread, an Apple M2 Pro with
16 GB, OpenJDK 25, measured on 5 December 2026 from the copy of `feb596d`. The allocation column
is JMH's `-prof gc` figure per operation, which does not depend on the clock. The four classes
added here time only models a suite checks: the eight schools, `dogs` and the Gaussian process of
the posteriordb suite (public data), and the triangle model of `DelayCountFixtures` — 36 months, 12
delays, one or four groups — whose four-group grid `DelayCountSuite` now checks against the
dual-number oracle. A NUTS benchmark is one fixed-seed chain: 200 warmup and 200 sampling
iterations for the eight schools, 100 and 50 for the triangle model.

| Benchmark | Time per operation | Allocated per operation |
|---|---|---|
| `DelayGradientBenchmark.twelveAtOnce` | 113 ± 1 µs | 508 kB |
| `DelayGradientBenchmark.twelveAtOnceSized` | 101 ± 3 µs | 305 kB |
| `DelayGradientBenchmark.twelveDelayByDelay` | 143 ± 1 µs | 683 kB |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 132 ± 3 µs | 480 kB |
| `DelayGradientBenchmark.twentyFourAtOnce` | 253 ± 1 µs | 1.1 MB |
| `DelayGradientBenchmark.twentyFourAtOnceSized` | 238 ± 6 µs | 599 kB |
| `DelayGradientBenchmark.twentyFourDelayByDelay` | 340 ± 2 µs | 1.9 MB |
| `DiagnosticsBenchmark.essBulk` | 4.03 ± 0.11 ms | 12.8 MB |
| `DiagnosticsBenchmark.essTail` | 1.95 ± 0.08 ms | 6.2 MB |
| `DiagnosticsBenchmark.looOf200` | 425 ± 53 ms | 956 MB |
| `DiagnosticsBenchmark.mcseMean` | 0.921 ± 0.011 ms | 3.1 MB |
| `DiagnosticsBenchmark.powerScalingOfEightSchools` | 316 ± 6 ms | 749 MB |
| `DiagnosticsBenchmark.rhatRank` | 6.58 ± 0.22 ms | 21.2 MB |
| `DiagnosticsBenchmark.summaryOfEightSchools` | 171 ± 2 ms | 516 MB |
| `ForecastBenchmark.backtestOf24` | 48.5 ± 5.1 ms | 58.2 MB |
| `ForecastBenchmark.calibrateOverFive` | 118 ± 2 ms | 182 MB |
| `ForecastBenchmark.crpsOfOne` | 1 008 ± 19 µs | 1.6 MB |
| `ForecastBenchmark.nowcastOf1000` | 349 ± 7 ms | 2.5 GB |
| `ForecastBenchmark.quantilesOfTenKeys` | 837 ± 16 ms | 1.2 GB |
| `ForecastBenchmark.widen` | 101 ± 3 ms | 35.0 MB |
| `GradientBenchmark.ar1Gradient` | 145 ± 2 µs | 679 kB |
| `GradientBenchmark.ar1Value` | 50.1 ± 0.8 µs | 63.6 kB |
| `GradientBenchmark.varyingGradient` | 95.1 ± 93.3 µs | 969 kB |
| `GradientBenchmark.varyingGradientSmall` | 2.61 ± 0.50 µs | 18.6 kB |
| `GradientBenchmark.varyingGradientWithWrittenOutSlope` | 448 ± 39 µs | 4.1 MB |
| `GradientBenchmark.varyingValue` | 84.2 ± 2.2 µs | 611 kB |
| `ModelGradientBenchmark.countsFourGroups` | 685 ± 62 µs | 1.9 MB |
| `ModelGradientBenchmark.countsOneGroup` | 169 ± 5 µs | 482 kB |
| `ModelGradientBenchmark.countsOneGroupValue` | 88.3 ± 3.5 µs | 356 kB |
| `ModelGradientBenchmark.dogsGradient` | 75.5 ± 8.0 µs | 274 kB |
| `ModelGradientBenchmark.eightSchools` | 1.17 ± 0.04 µs | 6.6 kB |
| `ModelGradientBenchmark.gaussianProcessGradient` | 23.7 ± 2.1 µs | 106 kB |
| `NutsBenchmark.countsOneGroup` | 2 301 ± 106 ms | 7.0 GB |
| `NutsBenchmark.eightSchoolsDense` | 20.0 ± 0.5 ms | 169 MB |
| `NutsBenchmark.eightSchoolsDiagonal` | 12.2 ± 0.7 ms | 80.2 MB |
| `NutsBenchmark.momentumOf50` | 25.3 ± 0.6 µs | 168 kB |

`varyingGradient` is the bimodal benchmark the section on the gradient's two costs describes, and
its error bar says so; it is not read as evidence for or against anything below.

### Where the time goes

`-prof jfr` on eleven of the benchmarks, the share of execution samples under each frame:

| Benchmark | Where the samples are |
|---|---|
| triangle model, one group, gradient | 81 % in the likelihood. A quarter of all samples in boxing (`boxToDouble` 21 %, `boxToInteger` 10 %): the folds of the vectorised primitives, and the generic interface of `Real` on the tape. `log1p` 15 %, from the logistic terms of the delay distribution; the reverse sweep 7 %, `reserve` 6 %, `lgamma` 4 % |
| `dogs`, gradient | 59 % in `Real.vectorOf` on the tape, a generic `tabulate` (`array_apply` 18 %, `Array.tabulate` 9 %) |
| eight schools, NUTS | 40 % in gradients; `cats.Eval` 10 % and `Array.tabulate` 5 %, the `State` steps and the leapfrog's arrays |
| triangle model, NUTS | 98 % in gradients, as above |
| `Summary.of` | the rank transform 56 % (`averageRanks` 43 %), the autocovariance 30 % (`Fft.run` 19 % in itself) |
| `PowerScaling.analyse` | `sensitivity` 98 %: `jensenShannon` 54 %, the weights 27 %, `Pareto.smoothRightTail` 25 %, `essTailParts` 16 % |
| `Loo.psis` | `Pareto.smoothRightTail` 91 %, nearly all of it its boxed stable sort |
| `Ensemble.quantiles` | sorting 90 %: each column is sorted once per probability |
| `Backtest.run` | `Crps.ensemble` 59 % (a boxed sort), `Quantile.quantile` 40 % (a sort per quantile) |
| `ModelError.calibrate` | `widen` 70 %, reading a `List` by position |
| a nowcast forecast | `Forecast.cumulative` 28 %; `cats.Eval` and boxing throughout the simulation |

This confirms the order of the three commits that follow and the changes each plans, with two
refinements. In `Pareto.smoothRightTail` it is the stable sort of boxed doubles that costs, not
only the map it writes the tail back through. And `Forecast.cumulative` is a cost the plan did not
list; it is looked at in the forecasting commit, under the same rules.

The quarter of a nowcast gradient spent boxing has two sources the profile does not separate: the
folds of the vectorised primitives, which the next commit removes, and the generic interface of
`Real` on the tape, which only a refactoring of `Rev` would remove. That refactoring touches an
agreed design and is deferred (D-174); the next commit's figures say how much of the quarter was
the first.

*Corrected on 6 December 2026: the recording holds no boxed double, and the frame these samples
were read under is one a gradient never runs. See "A correction: no double was boxed" in the
section of D-183.*

## After phase 13 — the fitting path, with no number moved

The first of the three commits of the pass (D-174, D-175): what a gradient, a leapfrog step and a
draw cost. Six changes are kept; three were tried, kept every bit, and were taken out because no
benchmark could see them.

### What is asserted

Each change is compared with what defines it — its formula written out in the suite, or the public
function it stands for — bit for bit, on arguments that include both zeros, the infinities and
`NaN` wherever the function accepts them:

| Check | Against | Result |
|---|---|---|
| the eleven vectorised primitives of the tape, value, partials and node count, arguments as tape inputs | each formula written out in `ReversePrimitivesSuite`, summed left to right from zero | green |
| `lgammaPlusOne` at every count from −3 to 1 100, and at halves, neighbours of whole numbers, both zeros, 1e300, the infinities and `NaN` held in a double | `lgamma(k + 1.0)` | green |
| a Gaussian draw, over ten thousand seeds: the value and the seed after it | Marsaglia's polar method written out on `Rng[Rand].uniform` with `tailRecM` | green |
| the velocity and the kinetic term, on random dense and diagonal metrics up to dimension 7 | the sums written out, left to right | green |
| the energy from a velocity already computed | `Leapfrog.energy`, on log densities that include `NaN` | green |
| a dense momentum's back substitution | the substitution written out with its map, summed in increasing `k` | green |
| a row of a model carrying every constraint there is | the public `Model.values`, read through the layout | green |
| a row of a spec whose two blocks share a name | the same, where the last block wins — and the row written out by hand | green |
| the triangle model's target at one and three groups: value, gradient, node count | the likelihood written out cell by cell | green |
| Stan's tree of `NutsTreeSuite`, `BatchSuite`'s element-by-element equality with `Sampling` | unchanged | green |

### Nothing moved

The harness of the previous section, 10 059 lines and about 145 000 numbers, on this commit: the
same file as on the copy of `feb596d`. It was run again after each change was taken out.

### What it buys

The same JMH settings as the baseline, measured on the same day. The "before" column is the
baseline above; `drawsOfEightSchools`, added by this commit to time `Mcmc.draws`, was measured on
the copy of `feb596d`. "Within the errors" marks a change smaller than the two error bars together.

| Benchmark | Before | After | Change | Allocated per operation |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnce` | 113 ± 1 µs | 96.1 ± 2.4 µs | -15 % | 508 kB → 451 kB |
| `DelayGradientBenchmark.twelveAtOnceSized` | 101 ± 3 µs | 87.6 ± 1.5 µs | -13 % | 305 kB → 248 kB |
| `DelayGradientBenchmark.twelveDelayByDelay` | 143 ± 1 µs | 115 ± 2 µs | -20 % | 683 kB → 468 kB |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 132 ± 3 µs | 107 ± 0 µs | -19 % | 480 kB → 265 kB |
| `DelayGradientBenchmark.twentyFourAtOnce` | 253 ± 1 µs | 183 ± 11 µs | -28 % | 1.1 MB → 957 kB |
| `DelayGradientBenchmark.twentyFourAtOnceSized` | 238 ± 6 µs | 166 ± 7 µs | -30 % | 599 kB → 475 kB |
| `DelayGradientBenchmark.twentyFourDelayByDelay` | 340 ± 2 µs | 249 ± 4 µs | -27 % | 1.9 MB → 999 kB |
| `DiagnosticsBenchmark.drawsOfEightSchools` | 2.41 ± 0.03 ms | 1.53 ± 0.66 ms | -37 % | 20.7 MB → 13.6 MB |
| `GradientBenchmark.ar1Gradient` | 145 ± 2 µs | 122 ± 6 µs | -16 % | 679 kB → 463 kB |
| `GradientBenchmark.ar1Value` | 50.1 ± 0.8 µs | 45.5 ± 2.9 µs | -9 % | 63.6 kB → 63.6 kB |
| `GradientBenchmark.varyingGradient` | 95.1 ± 93.3 µs | 43.7 ± 0.9 µs | -54 % (within the errors) | 969 kB → 484 kB |
| `GradientBenchmark.varyingGradientSmall` | 2.61 ± 0.50 µs | 1.20 ± 0.05 µs | -54 % | 18.6 kB → 8.9 kB |
| `GradientBenchmark.varyingGradientWithWrittenOutSlope` | 448 ± 39 µs | 410 ± 9 µs | -9 % (within the errors) | 4.1 MB → 3.6 MB |
| `GradientBenchmark.varyingValue` | 84.2 ± 2.2 µs | 84.0 ± 1.2 µs | -0 % (within the errors) | 611 kB → 611 kB |
| `ModelGradientBenchmark.countsFourGroups` | 685 ± 62 µs | 573 ± 3 µs | -16 % | 1.9 MB → 1.6 MB |
| `ModelGradientBenchmark.countsOneGroup` | 169 ± 5 µs | 150 ± 5 µs | -12 % | 482 kB → 423 kB |
| `ModelGradientBenchmark.countsOneGroupValue` | 88.3 ± 3.5 µs | 78.7 ± 0.7 µs | -11 % | 356 kB → 341 kB |
| `ModelGradientBenchmark.dogsGradient` | 75.5 ± 8.0 µs | 78.0 ± 2.3 µs | +3 % (within the errors) | 274 kB → 255 kB |
| `ModelGradientBenchmark.eightSchools` | 1.17 ± 0.04 µs | 0.992 ± 0.013 µs | -15 % | 6.6 kB → 5.1 kB |
| `ModelGradientBenchmark.gaussianProcessGradient` | 23.7 ± 2.1 µs | 23.0 ± 0.3 µs | -3 % (within the errors) | 106 kB → 101 kB |
| `NutsBenchmark.countsOneGroup` | 2 301 ± 106 ms | 1 970 ± 15 ms | -14 % | 7.0 GB → 6.0 GB |
| `NutsBenchmark.eightSchoolsDense` | 20.0 ± 0.5 ms | 15.8 ± 0.1 ms | -21 % | 169 MB → 85.9 MB |
| `NutsBenchmark.eightSchoolsDiagonal` | 12.2 ± 0.7 ms | 10.2 ± 0.0 ms | -16 % | 80.2 MB → 58.6 MB |
| `NutsBenchmark.momentumOf50` | 25.3 ± 0.6 µs | 14.6 ± 0.2 µs | -42 % | 168 kB → 85.6 kB |

The triangle model's NUTS chain is 14 % faster and allocates a gigabyte less; the eight schools are
16 % faster on a diagonal metric and 21 % on a dense one, where the leapfrog's third product with
the metric was the larger cost. `varyingGradient` is the bimodal benchmark of the earlier section
and is not read as evidence; its after-figure is the lower of its two modes. `dogs`, the Gaussian
process and `varyingValue`, which runs on doubles and not on the tape, did not move (D-175).

### Each change, alone

Where two changes share a benchmark, each was measured by taking it out of the commit again,
everything else in place:

| Change | Benchmark | Without it | With it |
|---|---|---|---|
| the vectorised primitives | `ar1Gradient`, `varyingGradientSmall` | the baseline: no other change touches them | −16 %, −54 % |
| the log-factorial table | `countsFourGroups` | 621 ± 3 µs | 573 ± 3 µs |
| | `countsOneGroupValue` | 84.6 ± 0.3 µs | 78.7 ± 0.7 µs |
| the velocity once per state | `NutsBenchmark.eightSchoolsDense` | 18.26 ± 0.10 ms | 14.82 ± 0.43 ms |
| | `NutsBenchmark.eightSchoolsDiagonal` | 10.26 ± 0.19 ms | 9.93 ± 0.13 ms |
| a Gaussian in one step | `momentumOf50` | the baseline: nothing else draws a momentum | −42 % |
| a row block by block | `drawsOfEightSchools` | the baseline: `Mcmc.draws` is rows and nothing else this commit kept | −37 % |
| the triangle model's data indexed once | `countsOneGroupValue` | 85.2 ± 0.7 µs | 75.3 ± 0.5 µs |
| | `countsOneGroup` | 150.4 ± 3.8 µs | 147.5 ± 2.7 µs, within the errors |

### The quarter spent boxing

The previous section left open how much of the triangle gradient's boxing was the folds of the
vectorised primitives. `-prof jfr` again, with the same settings, on this commit: `boxToDouble` 24 %
and `boxToInteger` 7 % of the samples, against 21 % and 10 % before. The folds no longer box, so
what remains comes from the other source that section named, the generic interface of `Real` on
the tape, which only the refactoring of `Rev` that D-174 defers would remove. The gradient is 12 %
faster and allocates 12 % less, and the share did not fall: the folds were the smaller part.

*Corrected on 6 December 2026: this reading of the recording was wrong, and the conclusion drawn
from it with it. See "A correction: no double was boxed" in the section of D-183.*

### Tried and taken out

| Change | Benchmark | Without it | With it |
|---|---|---|---|
| `ParamSpec` keeping each block's transform, size and layout; a bounded interval's log width held | `ModelGradientBenchmark.eightSchools` | 0.992 ± 0.039 µs | 0.983 ± 0.013 µs |
| | `drawsOfEightSchools` | 1.349 ± 0.021 ms | 1.349 ± 0.146 ms |
| `Summary.flatten` block by block | `summaryOfEightSchools` | 171 ± 2 ms (the baseline) | 169 ± 8 ms, with every change of this commit |
| three checks in `LogDensity` without a list; `log1p` of the lag held in the log-normal regression | none exercises them | | |

### Mutations (6.6)

| Component | Mutation | Test that failed |
|---|---|---|
| `foldIndices` | every sum started at its second term | every primitive's formula, the dual-number oracle, the three interpreters, the sized function, finite differences |
| `doubles` | the last entry of every array left at zero | the formulas of `logSumExp`, the three normal sums and `poissonLogSum`; the oracle, the interpreters, the sized function |
| `sum` | summed from the right | `sum`, left to right |
| the normal sum | the derivative in the mean divided term by term instead of once | the normal sum with one location and one scale |
| `poissonLogSum` | each partial given its neighbour's rate | its formula; the sized function |
| `cumulativeSum` | the chain started from twice the first entry | its formula; the sized function |
| `lgammaPlusOne` | the table holding `lgamma(k)`, one count off | `lgamma(k + 1)` to the last bit |
| `lgammaPlusOne` on a double | a count that is not whole read from the table | the same, at the halves |
| `Seed.nextNormal` | the second variate returned instead of the first | the polar method on the uniforms — and nothing else: `v` is as Gaussian as `u`, and `BatchSuite` compares two paths that share the function |
| `energyWith` | the kinetic term from the velocity alone | the energy from a velocity already known |
| `kinetic` | the momentum read as its own velocity | the sums written out, the energy, a momentum's covariance, a metric as a change of variables |
| the dense velocity | each row summed from its second entry | the sums written out, a dense metric against the diagonal it contains, a momentum's covariance |
| `upperSolve` | the sum above the diagonal taken in decreasing `k` | the back substitution written out |
| `buildTree` | the velocity of the momentum before the step | Stan's tree at depth 3 on `gauss3D` |
| the transition | the starting energy with the momentum as its velocity | none of the three suites aimed at the step, because a unit metric cannot tell them apart; in the whole module, ten: the posteriors of the three conjugate cases and of the eight schools, both adapted metrics, the step size, the five-dimensional Gaussian, the prior-median start, the funnel |
| the criterion | its dot product started at its second term | the two cases Stan asserts, and the case that needs both ends |
| `Mcmc.row` | the blocks written in reverse | the row read through the layout |
| `Model.namesAreUnique` | every layout taken as unique | the spec whose names repeat |
| the triangle model | the longest visible delay dropped | the likelihood by hand, and written out cell by cell |
| the triangle model | the counts read one delay early | the same two |

The `nextNormal` row is the reason the polar method is written out in `RngSuite`: a test of the
draws' distribution cannot see which of the two variates is returned, and the batch path cannot
disagree with a function it shares.

### Still green


`sbt headerCheckAll scalafmtCheckAll "scalafixAll --check" test` under fatal warnings: 628 of 628.
The slow suites — SBC and posteriordb, which run chains through every changed line of the step:
37 of 37. `docs/mdoc` and `doc` compile; the register, private-term, manual, Scaladoc,
terminology, Stan-name and provenance scripts pass.

## After phase 13 — after the fit, with no number moved

The second commit of the pass (D-174, D-176): what a summary, the convergence statistics, power
scaling and LOO cost. Six changes, every one kept.

### What is asserted

| Check | Against | Result |
|---|---|---|
| the forward and inverse FFT at every power of two from 2 to 2 048 | the textbook butterfly written out on immutable vectors, its twiddle computed where it is used | bit for bit |
| `stableOrder` on samples of up to sixty mostly tied draws with both zeros, the infinities, the extremes and `NaN`s of three bit patterns | the permutation `sortBy` gives | the same integers |
| `sortedStable` on the same samples | `List.sorted`, the `NaN`s' own bits included | bit for bit |
| the four statistics of a row, on samples of one to five chains of zero to sixty draws, mostly tied, now and then `NaN` or a constant chain | `rhatRank`, `essBulk`, `essTail`, `mcseMean` | bit for bit |
| `isFiniteAndVaries` on the same samples | its definition: finite, and the largest draw above the smallest | the same |
| every summary row, on samples with ties, both zeros, `NaN` and infinities | the mean and standard deviation written out, the quantiles of `List.sorted`, the four statistics | bit for bit |
| `sensitivity` and `jensenShannon` on both fixture cases, and on samples full of ties and both zeros | both written out in the suite as they stood before this commit: their own reweighting, four sorts by `sortBy` | bit for bit |
| `analyse` on a model of four parameters, at 1 to 450 draws | `sensitivity` called per parameter | bit for bit |
| the smoothed tail, on up to four hundred tied log weights with both zeros and minus infinity, at every tail length | the smoothing written out with its stable `sortBy` and its map | bit for bit |
| Stan's fourteen values, ArviZ's `psense` and PSIS-LOO fixtures, NumPy's and R's quantiles | unchanged | green |

### Nothing moved

The harness, 10 059 lines and about 145 000 numbers, on this commit: the same file as on the copy
of `feb596d`.

### What it buys

The same settings, the "before" column the baseline. The forecasting benchmarks are measured again
in the next commit's section, from this commit; `Ensemble.quantiles` is listed here because the
primitive copy of `sortedCopy` is under every quantile, and it is the only change of this commit
that reaches it.

| Benchmark | Before | After | Change | Allocated per operation |
|---|---|---|---|---|
| `DiagnosticsBenchmark.essBulk` | 4.03 ± 0.11 ms | 1.22 ± 0.02 ms | -70 % | 12.8 MB → 8.7 MB |
| `DiagnosticsBenchmark.essTail` | 1.95 ± 0.08 ms | 1.14 ± 0.05 ms | -41 % | 6.2 MB → 6.1 MB |
| `DiagnosticsBenchmark.looOf200` | 425 ± 53 ms | 127 ± 2 ms | -70 % | 956 MB → 283 MB |
| `DiagnosticsBenchmark.mcseMean` | 0.921 ± 0.011 ms | 0.457 ± 0.002 ms | -50 % | 3.1 MB → 3.0 MB |
| `DiagnosticsBenchmark.powerScalingOfEightSchools` | 316 ± 6 ms | 34.0 ± 2.8 ms | -89 % | 749 MB → 103 MB |
| `DiagnosticsBenchmark.rhatRank` | 6.58 ± 0.22 ms | 1.71 ± 0.05 ms | -74 % | 21.2 MB → 12.1 MB |
| `DiagnosticsBenchmark.summaryOfEightSchools` | 171 ± 2 ms | 49.3 ± 0.6 ms | -71 % | 516 MB → 285 MB |
| `ForecastBenchmark.quantilesOfTenKeys` | 837 ± 16 ms | 808 ± 4 ms | -3 % | 1.2 GB → 720 MB |

### Each change, alone

Each measured by taking it out again, everything else of the commit in place:

| Change | Benchmark | Without it | With it |
|---|---|---|---|
| the twiddle factors once per stage | `mcseMean` | 0.956 ± 0.018 ms | 0.457 ± 0.002 ms |
| | `essTail` | 1.89 ± 0.06 ms | 1.14 ± 0.05 ms |
| `isFiniteAndVaries`, `mean` and `variance` without boxes | `mcseMean` | 0.524 ± 0.001 ms | 0.457 ± 0.002 ms |
| | `rhatRank` | 2.65 ± 0.05 ms | 1.71 ± 0.05 ms |
| the ranks by `stableOrder`, their runs and inverse in arrays | `rhatRank` | 6.82 ± 0.11 ms | 1.71 ± 0.05 ms |
| | `essBulk` | 3.67 ± 0.05 ms | 1.22 ± 0.02 ms |
| the four statistics together | `summaryOfEightSchools` | 64.4 ± 1.0 ms | 49.3 ± 0.6 ms |
| the row's own sort and sums | `summaryOfEightSchools` | 53.7 ± 0.4 ms | 49.3 ± 0.6 ms |
| power scaling, each component and sample once | `powerScalingOfEightSchools` | 238 ± 4 ms | 34.0 ± 2.8 ms |
| Pareto smoothing by `stableOrder` and an index | `looOf200` | 400 ± 43 ms | 127 ± 2 ms |
| | `powerScalingOfEightSchools` | 38.9 ± 2.1 ms | 34.0 ± 2.8 ms |
| `sortedCopy`'s primitive copy | `quantilesOfTenKeys` | 837 ± 16 ms (the baseline: nothing else reaches it) | 808 ± 4 ms |

Without its new order the rank transform is back where the baseline had it, 6.8 ms against 6.6:
the sort is nearly all of `rhatRank`'s gain, and the boxes of `isFiniteAndVaries` only show once it
is gone.

### Mutations (6.6)

| Component | Mutation | Test that failed |
|---|---|---|
| the FFT | each twiddle the angle of the next butterfly | the butterfly written out, the naive definition, the inverse, a constant signal |
| the FFT | a stage's last twiddle left at zero | the same, and Parseval's identity |
| `sortedStable` | the primitive sort taken even with a `NaN` present | **none, and none can on this JDK** — see below |
| `stableOrder` | tied draws placed in decreasing order of index | the permutation `sortBy` gives |
| `stableOrder` | the search by `<` instead of `compare` | the same |
| `averageRanks` | the second place taken into the first run whatever its value | Stan's fourteen values, the ranks by definition and by hand, the antisymmetry, the two hundred thousand |
| `averageRanks` | the last run ended one place early | the same, and the sample with a `NaN` |
| `averageRanks` | the order given back instead of its inverse | the same four |
| `rankTransform` | the chains pooled in reverse | the ranks by definition and by hand, the antisymmetry, the two hundred thousand |
| `summaryStatistics` | the upper tail indicator strict | the four statistics at once |
| `summaryStatistics` | the bulk ESS of the folded ranks | the four statistics, every row |
| `summaryStatistics` | the lower tail at 2.5 % | the four statistics, every row |
| `summaryStatistics` | ESS given from three draws per half | **none, and none can**: `ess` returns `NaN` below four draws per chain itself, so the condition only saves the work |
| `isFiniteAndVaries` | a constant chain taken as moving | its definition, the edge cases the fixture lists |
| `isFiniteAndVaries` | the finite check dropped | the same two |
| `Summary.row` | the variance divided by `n` | every row |
| `Summary.row` | the chains pooled in reverse | every row |
| `analyse` | the likelihood read with the prior's weights | `analyse` against `sensitivity` |
| `analyse` | the reflection not reflected | the same |
| `sensitivity` | the reflection not reflected | the same, the written-out sensitivity on both fixture cases and on ties |
| the distance | the midpoint's denominator from P alone | the written-out sensitivity, the distance of a sample to itself, the fixture's diagnosis |
| the distance | P's integral started at its second term | the same |
| Pareto smoothing | the smoothed values written back in reverse | the written-out tail, ArviZ's LOO and Pareto shapes, ArviZ's `psense` |

Two mutations survive, and both are equivalent to the code: there is no input on which they differ
from it. `sortedStable` keeps `List.sorted` when a `NaN` is present because `compare` calls every
`NaN` equal whatever its bits, a stable sort keeps them in their order, and the specification of
`Arrays.sort` does not promise to. OpenJDK 25's sort does keep it: it moves the `NaN`s to the end
scanning from the right, which preserves their order, and on two hundred thousand random arrays
with four `NaN` bit patterns it changed it in none. The fallback is for the sort the specification
allows, not the one this JDK ships, and costs nothing where there is no `NaN`.

### Still green

`sbt headerCheckAll scalafmtCheckAll "scalafixAll --check" test` under fatal warnings: 638 of 638.
The slow suites, which summarise every fit they make: 37 of 37. `docs/mdoc` and `doc` compile; the
seven scripts pass.

## After phase 13 — forecasting and scoring, with no number moved

The last commit of the pass (D-174, D-177): what an ensemble's quantiles, a score, a backtest, a
calibration and a nowcast forecast cost.

### What is asserted

| Check | Against | Result |
|---|---|---|
| `ModelError.widen` at 0, 1, 2, 17 and 400 samples and three scales: the values and the seed after | the draws of `replicateA` read by position from their list, written out | bit for bit |
| `Hierarchy.newGroup` at 0, 1, 3 and 250 samples, some scales zero: the values and the seed after | the same | bit for bit |
| an ensemble's quantiles, on one to three keys, mostly tied samples with both zeros, the infinities and `NaN`, at probabilities that include 0, 1, ½, −0.1 and `NaN` | `Quantile.quantile` of each period's samples, per probability | bit for bit |
| `Crps.ensemble` on forecasts of up to sixty values with ties, both zeros, the infinities and `NaN`s of three bit patterns, and observations of the same | the score written out with `List.sorted` | bit for bit |
| the score of a forecast sorted once | `Crps.ensemble` | bit for bit |
| every row of a backtest of forty dates at three levels, forecasts with both zeros, `NaN` and infinities, observations with `NaN` | `Crps.ensemble`, `Calibration.pit`, `Calibration.bias`, `intervalScore` and `Quantile.quantile`, called per date | bit for bit |
| the cumulative delay distribution, empty, of one term, with minus infinity, `-0.0` and `NaN` | the running total written out on a vector | bit for bit |
| a forecast whose delay puts all of period h's mass at lag h | the periods it must fill, 0, 2, 4 and 6, and those it must leave empty | exact |
| ForecastSuite's statistical checks, the ensemble's monoid laws, scoringutils' and the closed-form CRPS references | unchanged | green |

### Nothing moved

The harness, 10 059 lines and about 145 000 numbers, on this commit: the same file as on the copy
of `feb596d`, as it was after each of the three commits.

### What it buys

The "before" column is this commit's starting point, measured on the same day after the previous
commit: it already carries that commit's faster quantile copy and the Gaussian draw of the first,
which `widen` and `newGroup` use. `newGroup` is added by this commit; on the copy of `feb596d` it
takes 104 ± 1 ms.

| Benchmark | Before | After | Change | Allocated per operation |
|---|---|---|---|---|
| `ForecastBenchmark.backtestOf24` | 47.3 ± 3.8 ms | 11.0 ± 0.0 ms | -77 % | 45.8 MB → 1.9 MB |
| `ForecastBenchmark.calibrateOverFive` | 105 ± 1 ms | 16.7 ± 0.1 ms | -84 % | 94.0 MB → 82.6 MB |
| `ForecastBenchmark.crpsOfOne` | 1 003 ± 10 µs | 405 ± 9 µs | -60 % | 1.6 MB → 80.0 kB |
| `ForecastBenchmark.newGroup` | 101 ± 2 ms | 3.17 ± 0.08 ms | -97 % | 17.0 MB → 17.3 MB |
| `ForecastBenchmark.nowcastOf1000` | 347 ± 2 ms | 253 ± 1 ms | -27 % | 2.5 GB → 1.9 GB |
| `ForecastBenchmark.quantilesOfTenKeys` | 808 ± 4 ms | 275 ± 4 ms | -66 % | 720 MB → 240 MB |
| `ForecastBenchmark.widen` | 98.0 ± 1.3 ms | 3.20 ± 0.03 ms | -97 % | 17.0 MB → 17.3 MB |

`widen` and `newGroup` were the square of the sample: ten thousand reads by position from a list
of ten thousand, fifty million steps in all.

### Each change, alone

`widen`, `newGroup`, `quantilesOfTenKeys` and `crpsOfOne` each exercise one change and nothing
else of this commit. Where two share a benchmark, each was taken out again:

| Change | Benchmark | Without it | With it |
|---|---|---|---|
| the delay distribution once per period | `nowcastOf1000` | 348.7 ± 5.4 ms | 251.6 ± 1.0 ms |
| a backtest's one sort and one PIT | `backtestOf24` | 31.5 ± 0.3 ms | 11.0 ± 0.0 ms |

### Tried and taken out

| Change | Benchmark | Without it | With it |
|---|---|---|---|
| `SimulatedFuture.addAll`: a future in one pass | `nowcastOf1000` | 252.8 ± 0.6 ms | 251.6 ± 1.0 ms |

Its test went with it. The figure for the nowcast forecast in the table above is the one without
it, which is the code committed.

### Mutations (6.6)

| Component | Mutation | Test that failed |
|---|---|---|
| `widen` | the noise read from the end of its list | the written-out widening |
| `newGroup` | the draws read from the end of their list | the written-out group |
| `Ensemble.quantiles` | a quantile read from the unsorted column | `Quantile.quantile` per column; the quantile of a sum |
| `Ensemble.quantiles` | the periods read in reverse | `Quantile.quantile` per column |
| `Crps` | a forecast with a `NaN` scored | the written-out score — once the suite had `NaN`s of other bit patterns, see below |
| `Crps` | the spread's weights one place early | the written-out score, `properscoring`'s cases, the score's totality |
| `Backtest` | the bias's sign flipped | every row against the public functions |
| `Backtest` | the score of the unsorted forecast | the same |
| `Backtest` | the upper bound at `alpha / 2` | the same, the arithmetic of the pieces, the aggregates |
| `Forecast.cumulative` | its first entry left at zero | the written-out total, the period's own delay |
| the forecast | each period's lags drawn from the next period's delay | the period's own delay — a test this commit added for it, see below |
| the forecast | every event placed a period late | the delay test, the period's own delay |

### Two gaps the mutations found

Two mutations survived their first run, and both were gaps in the suites, not in the code.

Dropping the `NaN` check from `Crps` changed nothing the suite could see. A `NaN` in a forecast
makes both sums `NaN` by arithmetic, and the suite's only `NaN` was the canonical one, which the
arithmetic carries through unchanged. A `NaN` of another bit pattern is carried through as itself,
and the score would be that `NaN` and not the one the function promises. The generator now draws
`NaN`s of three bit patterns, and the mutation fails.

Drawing a period's lags from the next period's distribution changed nothing either: every forecast
in the suite had a delay that does not move with time. The new test tilts the delay so far that all
of period h's mass sits at lag h, and asks which periods fill. The mutation fails it, and so do the
two other mutations of the forecast.

### Still green

`sbt headerCheckAll scalafmtCheckAll "scalafixAll --check" test` under fatal warnings: 646 of 646.
The slow suites: 37 of 37. `docs/mdoc` and `doc` compile; the seven scripts pass.

## After phase 13 — the pass as a whole

Three commits, each measured against its own starting point above; here every benchmark against
the baseline of the first section, the copy of `feb596d` on the same machine and the same day. The
fitting figures are the second commit's, the diagnostics the third's, the forecasting the fourth's:
no later commit touches the code an earlier one timed. The harness gave the same 10 059 lines after
each of the three, and after each change taken out to measure the others.

| Benchmark | Baseline | After the pass | Change | Allocated per operation |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnce` | 113 ± 1 µs | 96.1 ± 2.4 µs | -15 % | 508 kB → 451 kB |
| `DelayGradientBenchmark.twelveAtOnceSized` | 101 ± 3 µs | 87.6 ± 1.5 µs | -13 % | 305 kB → 248 kB |
| `DelayGradientBenchmark.twelveDelayByDelay` | 143 ± 1 µs | 115 ± 2 µs | -20 % | 683 kB → 468 kB |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 132 ± 3 µs | 107 ± 0 µs | -19 % | 480 kB → 265 kB |
| `DelayGradientBenchmark.twentyFourAtOnce` | 253 ± 1 µs | 183 ± 11 µs | -28 % | 1.1 MB → 957 kB |
| `DelayGradientBenchmark.twentyFourAtOnceSized` | 238 ± 6 µs | 166 ± 7 µs | -30 % | 599 kB → 475 kB |
| `DelayGradientBenchmark.twentyFourDelayByDelay` | 340 ± 2 µs | 249 ± 4 µs | -27 % | 1.9 MB → 999 kB |
| `DiagnosticsBenchmark.drawsOfEightSchools` | 2.41 ± 0.03 ms | 1.53 ± 0.66 ms | -37 % | 20.7 MB → 13.6 MB |
| `DiagnosticsBenchmark.essBulk` | 4.03 ± 0.11 ms | 1.22 ± 0.02 ms | -70 % | 12.8 MB → 8.7 MB |
| `DiagnosticsBenchmark.essTail` | 1.95 ± 0.08 ms | 1.14 ± 0.05 ms | -41 % | 6.2 MB → 6.1 MB |
| `DiagnosticsBenchmark.looOf200` | 425 ± 53 ms | 127 ± 2 ms | -70 % | 956 MB → 283 MB |
| `DiagnosticsBenchmark.mcseMean` | 0.921 ± 0.011 ms | 0.457 ± 0.002 ms | -50 % | 3.1 MB → 3.0 MB |
| `DiagnosticsBenchmark.powerScalingOfEightSchools` | 316 ± 6 ms | 34.0 ± 2.8 ms | -89 % | 749 MB → 103 MB |
| `DiagnosticsBenchmark.rhatRank` | 6.58 ± 0.22 ms | 1.71 ± 0.05 ms | -74 % | 21.2 MB → 12.1 MB |
| `DiagnosticsBenchmark.summaryOfEightSchools` | 171 ± 2 ms | 49.3 ± 0.6 ms | -71 % | 516 MB → 285 MB |
| `ForecastBenchmark.backtestOf24` | 48.5 ± 5.1 ms | 11.0 ± 0.0 ms | -77 % | 58.2 MB → 1.9 MB |
| `ForecastBenchmark.calibrateOverFive` | 118 ± 2 ms | 16.7 ± 0.1 ms | -86 % | 182 MB → 82.6 MB |
| `ForecastBenchmark.crpsOfOne` | 1 008 ± 19 µs | 405 ± 9 µs | -60 % | 1.6 MB → 80.0 kB |
| `ForecastBenchmark.newGroup` | 104 ± 1 ms | 3.17 ± 0.08 ms | -97 % | 35.0 MB → 17.3 MB |
| `ForecastBenchmark.nowcastOf1000` | 349 ± 7 ms | 253 ± 1 ms | -28 % | 2.5 GB → 1.9 GB |
| `ForecastBenchmark.quantilesOfTenKeys` | 837 ± 16 ms | 275 ± 4 ms | -67 % | 1.2 GB → 240 MB |
| `ForecastBenchmark.widen` | 101 ± 3 ms | 3.20 ± 0.03 ms | -97 % | 35.0 MB → 17.3 MB |
| `GradientBenchmark.ar1Gradient` | 145 ± 2 µs | 122 ± 6 µs | -16 % | 679 kB → 463 kB |
| `GradientBenchmark.ar1Value` | 50.1 ± 0.8 µs | 45.5 ± 2.9 µs | -9 % | 63.6 kB → 63.6 kB |
| `GradientBenchmark.varyingGradient` | 95.1 ± 93.3 µs | 43.7 ± 0.9 µs | -54 % (within the errors) | 969 kB → 484 kB |
| `GradientBenchmark.varyingGradientSmall` | 2.61 ± 0.50 µs | 1.20 ± 0.05 µs | -54 % | 18.6 kB → 8.9 kB |
| `GradientBenchmark.varyingGradientWithWrittenOutSlope` | 448 ± 39 µs | 410 ± 9 µs | -9 % (within the errors) | 4.1 MB → 3.6 MB |
| `GradientBenchmark.varyingValue` | 84.2 ± 2.2 µs | 84.0 ± 1.2 µs | -0 % (within the errors) | 611 kB → 611 kB |
| `ModelGradientBenchmark.countsFourGroups` | 685 ± 62 µs | 573 ± 3 µs | -16 % | 1.9 MB → 1.6 MB |
| `ModelGradientBenchmark.countsOneGroup` | 169 ± 5 µs | 150 ± 5 µs | -12 % | 482 kB → 423 kB |
| `ModelGradientBenchmark.countsOneGroupValue` | 88.3 ± 3.5 µs | 78.7 ± 0.7 µs | -11 % | 356 kB → 341 kB |
| `ModelGradientBenchmark.dogsGradient` | 75.5 ± 8.0 µs | 78.0 ± 2.3 µs | +3 % (within the errors) | 274 kB → 255 kB |
| `ModelGradientBenchmark.eightSchools` | 1.17 ± 0.04 µs | 0.992 ± 0.013 µs | -15 % | 6.6 kB → 5.1 kB |
| `ModelGradientBenchmark.gaussianProcessGradient` | 23.7 ± 2.1 µs | 23.0 ± 0.3 µs | -3 % (within the errors) | 106 kB → 101 kB |
| `NutsBenchmark.countsOneGroup` | 2 301 ± 106 ms | 1 970 ± 15 ms | -14 % | 7.0 GB → 6.0 GB |
| `NutsBenchmark.eightSchoolsDense` | 20.0 ± 0.5 ms | 15.8 ± 0.1 ms | -21 % | 169 MB → 85.9 MB |
| `NutsBenchmark.eightSchoolsDiagonal` | 12.2 ± 0.7 ms | 10.2 ± 0.0 ms | -16 % | 80.2 MB → 58.6 MB |
| `NutsBenchmark.momentumOf50` | 25.3 ± 0.6 µs | 14.6 ± 0.2 µs | -42 % | 168 kB → 85.6 kB |

Seventeen changes were kept, five tried and taken out because no benchmark could see them, and the
following were left alone, as D-174 records: anything that would move the last bit or the tape —
cut points and delay distributions shared across cells, the zero-Jacobian leaves, pairwise
summation, a real-input FFT — and anything that would touch an agreed design: `Rev` without a boxed
integer per node, which is where the triangle model's remaining boxing is, and the vectorised
primitives overridden in `Real.double`.

## Appendix D — the globe, worked through (D-178)

The book's opening experiment, a tossed globe, is worked through at the end of appendix D with the
façade's verbs, on twenty tosses invented for the page: fourteen waters and six lands.
`GlobeTossingSuite` runs the page's tosses and model with its seeds and settings (`ulam` at
`Seed(9L)`, four chains of 1 000 after 1 000 of warmup; `sim` at `Seed(10L)`) and holds every number
the page prints to the exact Beta(15, 7) posterior.

| What the page shows | Independent reference | Held to |
|---|---|---|
| fourteen waters in twenty tosses | the count | exact |
| the mean on a grid of 101 points | 15/22 | 1e-6: the integrand vanishes with its first six derivatives at both ends, so the trapezoidal rule's first error terms do too |
| `quap`'s mode and spread | 14/20 and `sqrt(0.7 × 0.3 / 20)` | 1e-6 and 1e-4: L-BFGS's tolerance, and a central difference of a central difference |
| `ulam`'s mean | 15/22 | four MCSE from the effective number of samples |
| the ends of `PI` at 89 % | the exact distribution function, written out as a binomial tail, at 5.5 % and 94.5 % | four MCSE of the empirical distribution function at the exact quantiles |
| the chance that less than half is water | 82 160 / 2²¹, in integers | four MCSE of the indicator |
| `sim`'s mean count and chance of fourteen again | the beta-binomial (20, 15, 7) as a ratio of factorials in integers | four MCSE, the simulations kept in their chains |
| the predictive's total, and its variance in the prose, 7.92 | one, and `n a b (a + b + n) / ((a + b)² (a + b + 1))` | exact: both compared in integers |

R-hat is below 1.01. The page's own comparisons print beside each number the exact value it should
be near, computed in the page.

### Mutations (6.6)

| Component | Mutation | Test that failed |
|---|---|---|
| the example | water and land swapped in the likelihood | `ulam`'s posterior; `sim`'s predictive |
| the example | a Beta(2, 2) prior instead of the uniform | `ulam`'s posterior |
| the example | the simulated tosses count land | `sim`'s predictive |
| `Rethinking.PI` | the default mass at 95 % instead of the book's 89 % | `ulam`'s posterior, at the interval's ends |
| `Rethinking.quap` | the gradient's central difference divided by one step instead of two | `quap`'s mode and spread |
| `LogMass.binomial` | the failures counted once too often | the grid, `quap`, `ulam` and `sim` |

### Still green

`sbt headerCheckAll scalafmtCheckAll "scalafixAll --check" test` and `docs/mdoc` pass, and so do the
seven scripts; `check-rethinking-origin.py` still finds no R and none of the package's datasets.

## Mirroring Stan, phase 0 — the hook, the notices, the accounting (D-179, D-180)

The phase prepares the roadmap of D-179 and adds no function a model calls. What it adds is held as
follows.

| What | Independent reference | Held to |
|---|---|---|
| the value of `sin` through `primitive1`, at 0.7, −2.3, 1e-300, 3e5, 0 and −0 | `math.sin` | the same bits, in `Double`, on the tape and in `Dual` |
| the gradients of `sin`, `atan2` (through `primitive2`) and `a b² + exp(c)` (through `primitiveN`), alone and composed with each other and with the existing primitives | the dual-number oracle | 1e-12 relative |
| the same gradients where the arguments are the inputs | each partial written out in the suite | exact: the reverse sweep makes `0.0 + 1.0 × partial` of it |
| the same gradients | central differences at a step of 1e-6 | 1e-7: the truncation error is near 1e-13 and the rounding near 1e-10 on these functions, and a wiring mistake is of order one |
| the tape's size | one node per call | exact |
| `Double`'s hook when a partial is `NaN` | the result | the same bits |
| an input times the cube root of a constant zero, whose partial is infinite | zero, the cube root of zero | exact, on the tape and in `Dual` |
| `wantsPartials` | `false` for `Double`, `true` for the tape and `Dual` | exact |
| the published jars | `LICENSE`, `NOTICE` and the three BSD-3 texts, listed in `checkNotices` independently of the mapping | present in the binary and sources jars of the 13 published modules; absent from the unpublished ones |
| appendix A | the 584 names of the Functions Reference 2.40, from stan-dev/docs `b07b2a9` | every name in exactly one list: 93 here, 383 planned, 108 out of scope |

The index the coverage is held to was compared with the alphabetical index rendered on Stan's site:
the same names, once that page's operators and deprecated entries are set aside.

### Mutations (6.6)

| Component | Mutation | Test or check that failed |
|---|---|---|
| the tape's `primitive1` | the partial dropped | the oracle, the written-out partials, central differences |
| the tape's `primitive2` | the two partials swapped | the oracle, the written-out partials, central differences |
| the tape's `primitiveN` | the partials read one index off | the oracle, the written-out partials, central differences |
| `Double`'s `primitive1` | the partial returned instead of the result | the bit-for-bit values, central differences, the `NaN` partial |
| `Dual`'s hook | the guard for a zero derivative removed | the constant with an infinite partial |
| the jar mappings | `NOTICE` left out | `checkNotices`: `bayes4s-plot_3-….jar lacks META-INF/NOTICE` |
| appendix A | the `gamma_rng` row deleted | `check-stan-coverage.py`: `gamma_rng is in no list` |
| appendix A | `identity_matrix` mapped to `Linalg.identity` | `check-stan-names.py`, which before this phase would have passed it |
| appendix A | `normal_lpdf` mapped to `Cdf.normal`, an owner that does not exist | `check-stan-names.py` |
| appendix A | `sum` listed out of scope as well as mapped | `check-stan-coverage.py`: listed in two lists |
| appendix A | a planned row misspelling `hmm_hidden_state_prob` | `check-stan-coverage.py`: the name in no list, the row matching nothing |
| appendix A | the phase-1 rows still planned after phase 1 (`--through-phase 1`) | `check-stan-coverage.py` |

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices` passes
with 659 tests, `sbt slow:test` with 37, and `docs/mdoc` and `doc` compile every example, the hook's
included. The eight scripts pass; the register of local mutation still counts 31 sites, as the hook
goes through the tape's existing builders. No existing primitive changed, so no existing value,
gradient or draw can have moved; the uncommitted harness of D-174 was therefore not rerun for this
phase, and neither were the benchmarks.

## Mirroring Stan, phase 1 — the scalar functions, with their derivatives (D-181)

Seventy-two names of Stan's go on the tape, and seven that existed off it move there.
Every function is held to a reference that is not this library.

| What | Independent reference | Held to |
|---|---|---|
| every value of the 76 functions of `scalar_functions.json`, at 385 points chosen at the edges of each domain, in the tails and near branch points | mpmath at 50 digits, from each function's definition (`reference/build_scalar_function_fixtures.py`) | `C u (\|f\| + sum \|x_i df/dx_i\|)` plus eight subnormal spacings; `C` 16, 64 for a series, an iteration or a quadrature |
| every partial derivative at those points | mpmath's `diff` of the same definition, a central difference of step 1e-30 (relative below 1), asserted in the generator to agree to 1e-24 with a step 1e4 times finer | `C_g u (\|g_i\| + scale/max(1, \|x_i\|))`, `C_g` 64 or 256; for `Phi_approx` alone, plus `C_g u sum_j \|x_j dg_i/dx_j\|` from mpmath's second derivatives (D-181) |
| the tape's value | `Double`'s | the same bits, at every point |
| the tape's gradient | the dual-number oracle | the value to the bit, partials to 1e-12 |
| the tape's gradient | central differences of step 1e-6 | 1e-7, wherever the differences of steps `h` and `2h` agree to 1e-7; the thirteen points where they do not, each within a step of an edge, a jump or a branch point, are listed, and the list is asserted |
| Stan's conventions at kinks, poles and edges of a domain, and on empty and mismatched vectors | Stan Math's `rev/fun` and `prim/fun` files; C's `round`; Owen's closed forms at `a = 0`, `h = 0`, `a = Inf`; exact binomial coefficients | exact, in `ScalarConventionsSuite` |
| `Special`'s functions and `LogExp`'s | the `Double` interpreter of `Real` | the same bits |

**How close.** In units of roundoff of each function's scale `|f| + sum |x_i df/dx_i|`, the worst
value of every function is within 3.1 (`digamma` at 2.5), and the four Commons Numbers functions
used — `Erf`, `Erfc`, `InverseErfc`, `Gamma` — within 1.3. In units of the partials' scale, every
partial is within 5, except three: `Phi_approx` at -20, 74, for the reason D-181 gives; and
`softmax` and `log_softmax` at `(-1000, -1001, -999.5, -1000.25)`, 33 and 23 of the 256 the bound
allows. Those two are compositions through the tape's `logSumExp`, which forms its partials as
`exp(x - v)` and so carries half an ulp of `v` into `exp`, as `logMix` did before this phase
shifted it; `logSumExp` is an existing primitive, which this phase does not touch, so it is noted
here and left for a phase that may move its bits.

**SciPy**, compared at generation time and not trusted, differs from mpmath where it is wrong:
`ndtr(-38)` is 0, where `Phi(-38)` is 2.9e-316; `ndtri_exp(-1e5)` is 5e-13 off; `lambertw` near
the branch point is 1e-7 off on the lower branch and 2e-10 on the principal one; `beta(0.001, 1000)`
is 7e-13 off, and the log binomial coefficient through `betaln` at `(1e5, 3)` 5e-13. At
`lp = log(0.5)`, whose double lies 2.3e-17 above ln ½, the quantile is 2.9e-17: SciPy gives 0, and
so does this library, within the bound — the quantile's relative condition number there is 6e16.

### Mutations (6.6)

Each was applied, both suites run, and the change reverted, by a script; every one was caught.

| Component | Mutation | Test that failed |
|---|---|---|
| `cbrt` | its derivative divided by `2r²` instead of `3r²` | the partials against mpmath, at 27 |
| `atan2` | its two partials swapped | the partials against mpmath |
| `erfc` | its derivative's sign flipped | the partials against mpmath |
| `invPhi` | its derivative divided by `p`, not `min(p, 1 - p)` | the partials against mpmath, at 0.9 |
| `invErfc` | its derivative divided by `z`, not `min(z, 2 - z)` | the partials against mpmath, at 1.5 |
| `stdNormalLogQf` | its derivative in the lower-tail form above the median | the partials against mpmath, at -1e-20, **narrowly**: 3.5e5 against a bound of 3.0e5 — the two forms are equal on paper, and the mutation costs accuracy only |
| `lambertW0` | its derivative dividing by `1 + w` near the branch point | the partials against mpmath, 9e-11 off |
| Lambert W | `e x + 1` without the low part of `e` | the derivative at the branch point, finite instead of infinite |
| `lchoose` | its partial in `n` as a difference of two digammas | the partials against mpmath, at `(1e5, 3)` |
| `beta` | by composition, `exp(lbeta(a, b))` | the partials against mpmath at `(0.001, 1000)`, **narrowly**: 5.9e-14 against 5.7e-14, the partials' scale there being twice the function's over `b`, not the partial's 1e-3 |
| `logInvLogitDiff` | as Stan writes it | the values against mpmath, at `(30, -30)` |
| `invSquare` | by composition, `1 / (a a)` | the partials against mpmath, at 1e100 |
| `logMix` | its value by `log_sum_exp(log(theta) + lp1, log1m(theta) + lp2)` | the values against mpmath, at `(0.5, 0, -1e-10)` |
| `logMix` of vectors | its weights as `exp(lambda - v)` | the partials against mpmath, at `(0.9, 0.1, -1e4, -10020)` |
| `abs` | its argument passed at zero, derivative 1 | `ScalarConventionsSuite` |
| `round` | halves toward zero | `ScalarConventionsSuite`, at 2.5 |
| `fmin` | the first argument on a tie | `ScalarConventionsSuite` |
| `Special.choose` | without its `Int` overflow check | `ScalarConventionsSuite`, at `(34, 17)` |
| `owensT` | 16-point Gauss–Legendre instead of 32 | the values against mpmath, at `(20, 0.5)` |
| `trigamma` | the reflection formula adding `psi'(1 - x)` | the values against mpmath, at -0.5 |
| `norm2` | without scaling | the values against mpmath, at `(3e200, 4e200)` |
| `max` | the last largest element | `ScalarConventionsSuite` |
| the central-difference check | measuring nowhere | the assertion of the thirteen points it cannot measure |

Three of the points that catch a mutation were added in this phase for the purpose, after the
fault they catch was fixed: `log_mix` at `(0.5, 0, -1e-10)` and at `-1e4`, and the vector form at
`-1e4`, where the old weights are up to 8000 units of roundoff off and the bound allows 768; at
`-700` they were 140, inside it.

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices` passes
with 695 tests, 36 of them new, `sbt slow:test` with 37, and `docs/mdoc` and `doc` compile every
example, `Real`'s four included. The eight scripts pass; `check-stan-coverage.py --through-phase 1`
finds no name still planned for phase 1, and the register of local mutation still counts 31 sites:
the new functions mutate nothing. No existing primitive changed — every function enters as a new
member, through the hook or as a composition — so no existing value, gradient or draw can have
moved, and the harness of D-174 and the benchmarks were not rerun for this phase.

## Mirroring Stan, phase 2 part 1 — the incomplete gamma and beta, with their derivatives (D-182)

Four names of Stan's go on the tape, `gamma_p`, `gamma_q`, `inc_beta` and `inv_inc_beta`, each
with its partials in every argument, the shapes included. Every one is held to a reference that is
not this library.

| What | Independent reference | Held to |
|---|---|---|
| every value of the four, at 203 points: shapes from 1e-6 to 1e6, tails to 1e-300, subnormal arguments and roots, and either side of every change of method | mpmath at 50 digits, from each tail's own definition (`reference/build_scalar_function_fixtures.py`). For `P`, the series where `z < a` or `z <= 1.1` and Legendre's fraction elsewhere. For `I`, `hyp2f1` on the tail's side, asserted in the generator to agree to 1e-40 with the series summed directly and with `mpmath.betainc` (for `a + b <= 2000`). For the inverse, Newton's method at 60 digits, asserted to give `p` back to 1e-40 | D-181's bound, `C` = 64 |
| every partial derivative at those points | mpmath's `diff` of the tail's definition, negated where the function is near 1 | D-181's bound, `C_g` = 256 |
| the tape's value and gradient | `Double`'s, the dual-number oracle, central differences | as in D-181; two more points that central differences cannot measure, `inc_beta(0.5, 0.5, 0.999)` and `inv_inc_beta(2, 3, 0.999999)`, are listed, and the list is asserted |
| the domains, the ends, five closed forms (`P(1, z) = 1 - e^-z`, `P(1/2, z) = erf(sqrt z)`, `I_x(a, 1) = x^a`, `I_x(1, b) = 1 - (1 - x)^b`, `inv_inc_beta(a, 1, p) = p^(1/a)`), the identities `P + Q = 1` and `I_x(a, b) + I_(1-x)(b, a) = 1`, the double next to the root, and the subnormal roots | the closed forms; the limits of the density | `IncompleteConventionsSuite`: exact at the edges and the subnormal roots, 4 units of roundoff for the identities, 1e-14 and 1e-13 for the closed forms |
| development grids, not committed: 3565 beta points, 263 gamma points, and every beta point read back through the inverse in both orientations | mpmath at up to 66 digits | the partials to the stricter scale `min(I, 1 - I)` + conditioning that phase 4's log-CDFs need |

**How close.** As shares of their bounds at the fixture's points:

- Values: `inc_beta` within 0.25, the gamma functions within 0.11, and `inv_inc_beta` within 0.02.
- Partials: `inc_beta` within 0.53, the gamma functions within 0.16, and the inverse within 0.08.

The worst partial is 137 units of roundoff of its scale, at `(1e6, 1e6)` half a standard
deviation above the mean, where the fraction's `beta_m` must be `1 - t s_m`. The gamma's worst is
42 units, at `(1e6, 1e6)`; the inverse's 20, at `(0.1, 5, 0.3)`. At the subnormal points the
bound is the floor of eight subnormal spacings.

On the grids, the worst partial is 0.70 of the stricter bound for the beta, 0.195 for the gamma
and 0.34 for the inverse. The worst value is 0.27 of the bound for the beta, and the worst root
0.28.

**Commons Numbers, SciPy and Boost.** The values of the gamma functions, and of the beta where both
shapes are below 10, are Commons Numbers'. Where a shape is 10 or more, Commons' `RegularizedBeta`
is beyond the value bound at 56 of the grid's 2369 such points, by up to 587 times, every one with
`a <= b`: 1.9e5 units of roundoff at `(30, 1e6)`. At `(2, 1e6, 2.7071e-6)` the closed form
`1 - y^n - n x y^(n-1)`, `n = 1e6 + 1`, gives the exact value: Commons is 1.1e5 units off, SciPy
1.1e5, this library 3. Commons' beta is adapted from Boost's `ibeta`, and SciPy's `betainc` and
Stan's `inc_beta` both call Boost (D-182).

SciPy, compared at generation time and not trusted, differs from mpmath in two ways. Near the mean
of a small shape and a large one it has Boost's error: 1.8e-11 at `(2, 1e6, 2.7071e-6)`, and 1.4e-11
for the inverse at `(2, 1e6, 0.6)`. And it does not reach subnormal results: `gammainc(10, 1e-31)`
and `betainc(2, 3, 1e-160)` are 0, where mpmath gives 2.8e-317 and 6e-320, and
`betaincinv(0.5, 1, 1e-160)` is 2.2e-308, the least normal double, where the root is 1e-320.

### Mutations (6.6)

Each was applied, both suites run, and the change reverted, by a script. Twenty-two of the 23
were caught.

| Component | Mutation | Test that failed |
|---|---|---|
| `L_a` | as `psi(a + b) - psi(a) - 1/a` | the partials against mpmath, at `(1e-6, 1e5, 1.5e-8)` |
| DLMF 8.17.7's series | left out | the partials against mpmath, at `(1e-6, 1e5, 1.5e-8)` |
| its `t_k'` | the sign of its second term flipped | the partials against mpmath, `d/db` at `(1e-6, 1e5, 1.5e-8)` |
| the cancellation budget | every series accepted, whatever it cancels | the partials against mpmath, `d/db` at `(100, 200, 0.6)` |
| the mirror image's partials | in the two shapes swapped | the closed forms `I_x(1, b)` and `inv_inc_beta(a, 1, p)`; the partials against mpmath, at `(0.5, 0.5, 0.999)`; central differences |
| the value where a shape is 10 or more | Commons Numbers' | the values against mpmath, at `(2, 1e6, 2.7071e-6)`, 1.3e-11 off; the inverse's partials, at `(10, 1e5, 0.999)` |
| the value on the mirror side | `1 - P'W'` even where `P'W'` is above 1/2 | the values against mpmath, at `(10, 1e-6, 0.95)`, by 9700 times the bound |
| the fraction's `beta_m` | always `1 - t s_m` | the partials against mpmath, at `(1e-6, 1e5, 2e-5)` |
| the fraction's `beta_m` | always `c_m + u s_m` | the partials against mpmath, at `(1e6, 1e6)` half a standard deviation above the mean, **narrowly**: 4.8e-17 against a bound of 3.5e-17 |
| `logTwo` | without its cubic term | four closed forms; the values against mpmath, at `(0.01, 100, 0.001)`, 9e-6 off; the partials, at `gamma_p(1e-6, 1e-8)`; both central-difference tests |
| the beta prefix's exponent | without its low part | the partials against mpmath, the density at `(1, 1, 1e-320)` |
| the inverse's mirror side | divided by `p`, not `1 - p` | the closed form at `(2.5, 1, 0.7)`; the partials against mpmath, at `(2, 3, 0.999999)`; central differences |
| the inverse | solved on Commons Numbers' values | the values against mpmath, the root at `(2, 1e6, 0.6)` |
| gamma: `dP/da` below the mean | without its `T` term | the partials against mpmath, at `(1e-6, 1e-8)`; central differences |
| gamma: the series' stretch | ending at the mean, not at `a + sqrt(a)` | the partials against mpmath, at `(1e6, 1e6)` |
| gamma: the density's exponent | in one double | the partials against mpmath, at `(1e-6, 1e-300)` |
| a subnormal prefix | rounded before it is multiplied | the partials against mpmath, `dP/da` at `(10, 1e-31)` |
| the beta's density | divided by a subnormal `x y` | the partials against mpmath, the density at `(2, 3, 1e-160)` |
| the inverse's side | chosen by `p` alone | the values against mpmath, the root at `(2, 1e6, 0.6)` |
| the subnormal root | the neighbour whose `I` is nearer `p` | the subnormal test, `inv_inc_beta(0.01, 1, 5e-4)` |
| the inverse's partials | at the subnormal double, not at the root | the partials against mpmath, at `(0.5, 1, 1e-160)` |
| the inverse's partials | with the subnormal factor first | the partials against mpmath, at `(0.5, 1, 1e-160)` |
| Newton's slope where the density overflows | infinite, not `a` | none: it changes the number of steps only (below) |

Points added in this part, with what each found or catches:

- `inv_inc_beta(1e-3, 1e5, 0.3)`, whose root is below the least double: the solver stepped one
  double at a time where the density overflows, and returned 5.4e-309 where the answer is 0.
- `inv_inc_beta(2, 1e6, 0.6)`, a root below 1/2 with `p` above it, which was 1e5 units of
  roundoff off when found as `1 - y`. It catches the inverse's side and its values.
- `gamma_p(10, 1e-31)`, whose `dP/da` was 37 units in its last place off: it was rounded from a
  subnormal `D`. It catches the single rounding.
- `inc_beta(1, 1, 1e-320)` and `(2, 3, 1e-160)`, and `inv_inc_beta(1, 2, 1e-320)` and
  `(0.5, 1, 1e-160)`: subnormal arguments and roots. The beta has the gamma's fault, so these were
  added together with the fix, and not run against the code before it. They catch the four
  mutations that undo it: the exponent's low part, the density's division, the root's offset and
  the order of the products.
- In `IncompleteConventionsSuite`, `inv_inc_beta(0.01, 1, 5e-4) = 0` and
  `inv_inc_beta(0.5, 1, 1e-160) = p²` to the bit. They catch the choice between subnormal
  neighbours, which the fixture's floor of eight subnormal spacings cannot see.
- `inc_beta(10, 1e-6, 0.95)` and `(1e6, 1e6)` half a standard deviation above the mean, added after
  their mutations survived the first run. Each is the grid's worst point under its mutation. Under
  the mirror side's mutation, a dozen grid points or more are beyond the value bound, by up to 9700
  times. Under the fraction's, only this one is, by 1.37 times.

The mutation of Newton's slope survives by construction, for two reasons. The slope's limit `a` is
needed only where the density overflows, below about 1e-308. And a root among the subnormals is
found from the left tail's line, which is exact there, so Newton has nothing to do; only a root
below the least double sends the solver down there. With the infinite slope it steps one double at
a time until its 200 steps run out, and the subnormal rule then gives 0, the same answer. The
mutation costs time only: 238 µs against 118 at `(1e-3, 1e5, 0.3)`, and 133 against 29 at
`(1e-3, 2, 0.3)`.

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices` passes
with 710 tests, 15 of them new. `sbt slow:test` passes with 37, and `docs/mdoc` and `doc` compile
every example, the two new ones in `Real`'s doc included. The eight scripts pass.
`check-stan-coverage.py` counts the four names as mapped; phase 2 stays open, its Bessel and
hypergeometric functions still planned. The register of local mutation still counts 31 sites: the
new code mutates nothing.

The four functions are new members, on `Real` through the hook and in `Special`, and no existing
code calls them. NOTICE is unchanged, since nothing was ported. No existing value, gradient or draw
can have moved, so the harness of D-174 and the benchmarks were not rerun for this part.

## The gradient again — each exponential once, with no number moved (D-183)

The maintainer asked that the work be on `faster-gradients` and that gradients go faster. The
branch was at `feb596d` with no commit of its own, and was fast-forwarded to `main`. What follows
was measured on 6 December 2026, on the machine and with the JMH settings of the baseline above.
Every comparison is of two builds run alternately, two rounds each unless it says otherwise: this
working tree, and a clone of the repository at the commit named, which the harness and the added
benchmark are copied into.

### The phases since the first pass cost nothing, and moved nothing

`f2871a0` is the commit before D-179; `64516cc` is the commit of D-182.

| Benchmark | `f2871a0`, round 1 | `64516cc`, round 1 | `f2871a0`, round 2 | `64516cc`, round 2 |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnceSized` | 88.3 ± 0.3 µs | 90.2 ± 0.7 µs | 88.6 ± 0.7 µs | 88.0 ± 0.8 µs |
| `GradientBenchmark.ar1Gradient` | 118 ± 2 µs | 117 ± 4 µs | 117 ± 3 µs | 118 ± 3 µs |
| `GradientBenchmark.varyingValue` | 84.7 ± 0.4 µs | 84.6 ± 0.4 µs | 86.1 ± 0.5 µs | 84.6 ± 0.3 µs |
| `ModelGradientBenchmark.countsFourGroups` | 578 ± 6 µs | 578 ± 3 µs | 576 ± 2 µs | 576 ± 2 µs |
| `ModelGradientBenchmark.countsOneGroup` | 150 ± 1 µs | 150 ± 3 µs | 150 ± 1 µs | 149 ± 3 µs |
| `ModelGradientBenchmark.countsOneGroupValue` | 79.6 ± 0.3 µs | 79.4 ± 0.2 µs | 75.7 ± 0.4 µs | 79.0 ± 2.5 µs |

No difference is outside the error bars in both rounds, and each one that is outside them in one
round has the other sign, or none, in the other. A first run of the whole set, taken while the
machine was loaded (a load average of 9), showed gradients 12 to 26 % slower and is not evidence
of anything: it is why every comparison here alternates.

The harness of the first pass gives the same 10 059 lines at `f2871a0` and at `64516cc`, and they
are the lines of 5 December.

### A correction: no double was boxed

"The quarter spent boxing", above, read 24 % of the samples of the triangle model's gradient as
`boxToDouble`. In the recording it was read from:

- the frame under those samples is `Real.double.log1mInvLogit`: the `Double` interpreter, which
  `Reverse.valueAndGradient` never calls;
- the 2 682 allocation samples hold no `java.lang.Double`. Leaving out one sample of an iterator
  that the profiler weighted at 30 % of everything, they are arrays of doubles 43 % of the bytes,
  arrays of ints 29 %, `Integer` 21 %, tuples 4 %.

A recording of the same benchmark after the third change below names `boxToDouble` for 9 % of the
samples, under `Real.double.plus` and `Real.double.minus`, in a fork that again runs the tape and
nothing else. So the frame is not to be believed, before or after, and what those samples were the
recording cannot say. What is measured is in the tables below: the gradient lost 18 % of its time
when the logistic terms of the delay distribution were computed another way. Why the sampler names
that frame was not established. The same recording: the reverse sweep 20 % of the samples, reads
of the interpreter's arrays from generic code 15 %, `log1p` 5 %, `reserve` 4 %.

### What is asserted

- `LogExpSuite`: at 447 arguments — both zeros, both sides of where `exp` underflows and
  overflows, the infinities, `NaN` and a ladder between — `decay` is even and each of
  `log1pExpGiven`, `invLogitGiven`, `logInvLogitGiven` and `log1mInvLogitGiven` is its public
  function to the last bit. On 325 vectors of up to twelve elements, some holding an infinity or
  a `NaN`, `logSumExp` is its two folds written out.
- `ReversePrimitivesSuite` already held the Bernoulli and binomial sums to their formulas written
  out with the public functions, value, partials and node count, and still does. It gains a test
  of code that did not change and that the third change leans on: `invLogit`, `logInvLogit`,
  `log1mInvLogit` and `log1pExp` on the tape give the value and the derivative `LogExp` gives, in
  one node each, at log odds that include those `exp` underflows and overflows at.
- `LogDensityGradientSuite` and `LogDensityTotalitySuite` already held every category at once to
  each category in turn: the tape's value, gradient and node count, and the values at any
  doubles, by their raw bits. `LogDensitySuite` adds an interpreter whose `minus` gives the
  double above the difference of the values, where the two forms must still agree.

### Nothing moved

The harness on every state the tree was in — after each change, with each of the three trials
below in place, and on the final tree — against a clone of `64516cc`: the same 10 059 lines every
time.

### What it buys

One round of every gradient and NUTS benchmark, and of the two diagnostics that sum exponentials:
the clone of `64516cc`, then this tree. "Within the errors" marks a change smaller than the two
error bars together.

| Benchmark | Before | After | Change | Allocated per call |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnce` | 97.2 ± 6.0 µs | 92.4 ± 2.5 µs | -5 % (within the errors) | 451 kB → 469 kB |
| `DelayGradientBenchmark.twelveAtOnceSized` | 88.0 ± 0.4 µs | 84.1 ± 0.6 µs | -4 % | 248 kB → 258 kB |
| `DelayGradientBenchmark.twelveDelayByDelay` | 118 ± 3 µs | 117 ± 2 µs | -1 % (within the errors) | 468 kB → 463 kB |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 106 ± 0 µs | 109 ± 1 µs | +3 % | 255 kB → 260 kB |
| `DelayGradientBenchmark.twentyFourAtOnce` | 184 ± 8 µs | 179 ± 1 µs | -3 % (within the errors) | 969 kB → 975 kB |
| `DelayGradientBenchmark.twentyFourAtOnceSized` | 169 ± 7 µs | 162 ± 1 µs | -4 % (within the errors) | 475 kB → 492 kB |
| `DelayGradientBenchmark.twentyFourDelayByDelay` | 257 ± 1 µs | 248 ± 3 µs | -3 % | 999 kB → 971 kB |
| `DiagnosticsBenchmark.looOf200` | 128 ± 1 ms | 118 ± 1 ms | -8 % | 283 MB → 167 MB |
| `DiagnosticsBenchmark.powerScalingOfEightSchools` | 33.3 ± 1.9 ms | 33.4 ± 1.7 ms | +0 % (within the errors) | 101 MB → 99.9 MB |
| `GradientBenchmark.ar1Gradient` | 117 ± 3 µs | 117 ± 3 µs | -1 % (within the errors) | 463 kB → 463 kB |
| `GradientBenchmark.ar1Value` | 43.7 ± 1.3 µs | 43.7 ± 0.5 µs | +0 % (within the errors) | 63.6 kB → 63.6 kB |
| `GradientBenchmark.varyingGradient` | 43.1 ± 0.2 µs | 44.0 ± 0.2 µs | +2 % | 484 kB → 484 kB |
| `GradientBenchmark.varyingGradientSmall` | 1.21 ± 0.01 µs | 1.21 ± 0.01 µs | -0 % (within the errors) | 8.9 kB → 8.9 kB |
| `GradientBenchmark.varyingGradientWithWrittenOutSlope` | 419 ± 4 µs | 417 ± 6 µs | -0 % (within the errors) | 3.6 MB → 3.6 MB |
| `GradientBenchmark.varyingValue` | 84.5 ± 0.4 µs | 84.6 ± 0.4 µs | +0 % (within the errors) | 611 kB → 611 kB |
| `ModelGradientBenchmark.countsFourGroups` | 585 ± 3 µs | 434 ± 2 µs | -26 % | 1.6 MB → 1.6 MB |
| `ModelGradientBenchmark.countsOneGroup` | 149 ± 3 µs | 107 ± 1 µs | -28 % | 423 kB → 409 kB |
| `ModelGradientBenchmark.countsOneGroupValue` | 81.2 ± 0.4 µs | 66.3 ± 0.4 µs | -18 % | 343 kB → 316 kB |
| `ModelGradientBenchmark.dogsGradient` | 76.5 ± 1.0 µs | 64.6 ± 1.9 µs | -15 % | 255 kB → 261 kB |
| `ModelGradientBenchmark.eightSchools` | 0.987 ± 0.001 µs | 0.993 ± 0.003 µs | +1 % | 5.1 kB → 5.1 kB |
| `ModelGradientBenchmark.gaussianMixtureGradient` | 439 ± 2 µs | 422 ± 2 µs | -4 % | 1.7 MB → 1.5 MB |
| `ModelGradientBenchmark.gaussianProcessGradient` | 24.3 ± 0.2 µs | 24.0 ± 0.7 µs | -1 % (within the errors) | 103 kB → 102 kB |
| `NutsBenchmark.countsOneGroup` | 2 095 ± 7 ms | 1 557 ± 7 ms | -26 % | 6.1 GB → 6.1 GB |
| `NutsBenchmark.eightSchoolsDense` | 15.2 ± 0.1 ms | 15.2 ± 0.2 ms | -0 % (within the errors) | 86.4 MB → 86.2 MB |
| `NutsBenchmark.eightSchoolsDiagonal` | 10.2 ± 0.0 ms | 9.84 ± 0.09 ms | -4 % | 58.5 MB → 58.2 MB |
| `NutsBenchmark.momentumOf50` | 14.7 ± 0.1 µs | 14.7 ± 0.1 µs | -0 % (within the errors) | 85.6 kB → 85.7 kB |

The triangle model's gradient is 28 % faster at one group and 26 % at four, and its NUTS chain
26 %: 2.09 s to 1.56 s. Its value on doubles, which takes the same path through the ordered
logistic, is 18 % faster. `dogs`, whose likelihood is one Bernoulli sum, gains 15 %. `Loo` gains
8 % and allocates 116 MB less. The mixture's row is the benchmark with two modes described below.

Three rows are outside their error bars the wrong way: `twelveDelayByDelaySized` by 2.6 %,
`varyingGradient` by 1.9 % and `eightSchools` by 0.6 %. None of the three runs a line this pass
changed — the delay-by-delay function calls `orderedLogistic`, one category at a time — and
`twentyFourDelayByDelay`, which runs none either, is 3.5 % the other way. In the alternating
rounds of this section each of them sits on both sides: `twelveDelayByDelaySized` at 106 to
110 µs in either build, allocating anything from 239 to 265 kB for the same code;
`eightSchools` at 0.987 to 0.993 µs; `varyingGradient` at 42.9 and 44.5 µs in two forks of this
tree. They are the difference between two forks, which the error
bar of one fork does not hold, and they are why the changes were kept or taken out on two rounds
and not on this table.

### Each change, alone

Two rounds each. The first two changes were measured together, and with a third that has since
been taken out (below); `dogs` reaches only the first of the three and `looOf200` only the second.

| Benchmark | Before, round 1 | After, round 1 | Before, round 2 | After, round 2 |
|---|---|---|---|---|
| `DiagnosticsBenchmark.looOf200` | 128 ± 1 ms | 120 ± 0 ms | 129 ± 0 ms | 120 ± 0 ms |
| `ModelGradientBenchmark.dogsGradient` | 75.3 ± 1.2 µs | 63.4 ± 8.5 µs | 75.6 ± 1.3 µs | 62.0 ± 11.0 µs |
| `ModelGradientBenchmark.gaussianMixtureGradient` | 430 ± 11 µs | 419 ± 1 µs | 461 ± 2 µs | 422 ± 2 µs |

The mixture's gradient has two modes about a tenth apart, in either build: the same code gave
418 and 463 µs in two forks of a later comparison. Its figure is not read as evidence; it
allocates 1.5 MB a call where it allocated 1.7 MB.

Neighbouring categories sharing the cut point between them, against the tree before it:

| Benchmark | Before, round 1 | After, round 1 | Before, round 2 | After, round 2 |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnceSized` | 87.4 ± 0.6 µs | 82.6 ± 0.5 µs | 85.1 ± 0.3 µs | 82.7 ± 0.5 µs |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 107 ± 1 µs | 108 ± 2 µs | 107 ± 1 µs | 109 ± 1 µs |
| `DelayGradientBenchmark.twentyFourAtOnceSized` | 164 ± 6 µs | 161 ± 1 µs | 165 ± 7 µs | 159 ± 7 µs |
| `ModelGradientBenchmark.countsFourGroups` | 577 ± 1 µs | 444 ± 4 µs | 547 ± 1 µs | 453 ± 1 µs |
| `ModelGradientBenchmark.countsOneGroup` | 151 ± 3 µs | 123 ± 3 µs | 143 ± 3 µs | 117 ± 3 µs |
| `ModelGradientBenchmark.countsOneGroupValue` | 81.4 ± 0.5 µs | 69.2 ± 0.5 µs | 81.4 ± 0.4 µs | 73.1 ± 1.2 µs |
| `NutsBenchmark.countsOneGroup` | 1 845 ± 5 ms | 1 712 ± 10 ms | 2 071 ± 12 ms | 1 735 ± 42 ms |

Each cut point read once, against the tree before it:

| Benchmark | Before, round 1 | After, round 1 | Before, round 2 | After, round 2 |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnceSized` | 82.6 ± 1.0 µs | 84.2 ± 0.4 µs | 82.5 ± 0.5 µs | 84.0 ± 0.5 µs |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 109 ± 2 µs | 109 ± 1 µs | 109 ± 2 µs | 109 ± 1 µs |
| `DelayGradientBenchmark.twentyFourAtOnceSized` | 161 ± 1 µs | 162 ± 7 µs | 160 ± 2 µs | 161 ± 6 µs |
| `ModelGradientBenchmark.countsFourGroups` | 442 ± 2 µs | 409 ± 1 µs | 451 ± 4 µs | 410 ± 4 µs |
| `ModelGradientBenchmark.countsOneGroup` | 114 ± 1 µs | 106 ± 1 µs | 117 ± 1 µs | 111 ± 2 µs |
| `ModelGradientBenchmark.countsOneGroupValue` | 74.8 ± 0.8 µs | 61.2 ± 0.2 µs | 69.5 ± 0.6 µs | 66.3 ± 0.6 µs |
| `NutsBenchmark.countsOneGroup` | 1 705 ± 7 ms | 1 555 ± 5 ms | 1 707 ± 11 ms | 1 550 ± 3 ms |

Its one loss is the first row: the hand-written function of `DelayGradientBenchmark` pays 2 % for
a `Vector` it had no use for, and is still faster than at `64516cc`.

The triangle model's NUTS chain depends on the fork until the third change, and not after. At
`64516cc` three forks gave 2.00, 2.09 and 2.19 s. With the first two changes the same code gave
1.83 to 1.85 s in four forks and 2.07 s in two; with the third, 1.70 to 1.74 s in four; with the
fourth, 1.54 to 1.56 s in five.

### Tried and taken out

One exponential for the value and the derivative of the tape's `logInvLogit`, `log1mInvLogit` and
`log1pExp`: taken out with every other change in place, and put back.

| Benchmark | Without it, round 1 | With it, round 1 | Without it, round 2 | With it, round 2 |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnceSized` | 84.3 ± 0.4 µs | 84.6 ± 0.3 µs | 84.2 ± 0.8 µs | 83.7 ± 2.1 µs |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 108 ± 3 µs | 108 ± 1 µs | 109 ± 1 µs | 108 ± 1 µs |
| `DelayGradientBenchmark.twentyFourDelayByDelay` | 245 ± 4 µs | 251 ± 3 µs | 250 ± 4 µs | 251 ± 1 µs |
| `GradientBenchmark.ar1Gradient` | 117 ± 2 µs | 117 ± 4 µs | 117 ± 2 µs | 116 ± 2 µs |
| `ModelGradientBenchmark.countsOneGroup` | 107 ± 1 µs | 107 ± 1 µs | 108 ± 1 µs | 107 ± 1 µs |
| `ModelGradientBenchmark.eightSchools` | 0.990 ± 0.007 µs | 0.992 ± 0.004 µs | 0.992 ± 0.003 µs | 0.990 ± 0.004 µs |

Nothing moves outside its error bars, so the three nodes are as they were at `64516cc`. Measured
with the first two changes and before the third, it had gained 2 % on `countsFourGroups` (587 ± 4
to 577 ± 1 µs, and 583 ± 3 to 573 ± 6) and 2 % on `twelveAtOnceSized` in one round of two: the
third change took over the terms it had made cheaper.

The third change written as a recursion over the categories, collecting its terms in a list:

| Benchmark | Before, round 1 | After, round 1 | Before, round 2 | After, round 2 |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnceSized` | 86.1 ± 0.8 µs | 124 ± 2 µs | 86.2 ± 0.6 µs | 126 ± 2 µs |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 109 ± 1 µs | 123 ± 3 µs | 109 ± 1 µs | 123 ± 2 µs |
| `DelayGradientBenchmark.twentyFourAtOnceSized` | 164 ± 8 µs | 232 ± 4 µs | 163 ± 8 µs | 204 ± 6 µs |
| `ModelGradientBenchmark.countsFourGroups` | 549 ± 3 µs | 490 ± 2 µs | 549 ± 16 µs | 505 ± 2 µs |
| `ModelGradientBenchmark.countsOneGroup` | 150 ± 3 µs | 119 ± 2 µs | 149 ± 1 µs | 131 ± 3 µs |

The same bits, 8 to 21 % faster through the model, and 13 to 46 % slower in the hand-written
function, whose delay-by-delay form does not even call it. The form kept has the shape of the code
it replaces.

`vectorOf` writing the tape's own array of indices, through a package-private hook:

| Benchmark | Before, round 1 | After, round 1 | Before, round 2 | After, round 2 |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnceSized` | 82.2 ± 0.9 µs | 83.2 ± 0.6 µs | 82.5 ± 0.7 µs | 83.4 ± 0.8 µs |
| `GradientBenchmark.ar1Gradient` | 117 ± 2 µs | 119 ± 2 µs | 117 ± 3 µs | 119 ± 2 µs |
| `GradientBenchmark.varyingGradient` | 43.0 ± 0.2 µs | 43.1 ± 0.1 µs | 43.0 ± 0.3 µs | 43.1 ± 0.2 µs |
| `ModelGradientBenchmark.countsOneGroup` | 116 ± 3 µs | 120 ± 3 µs | 117 ± 3 µs | 120 ± 3 µs |
| `ModelGradientBenchmark.dogsGradient` | 58.7 ± 8.3 µs | 63.8 ± 3.0 µs | 60.1 ± 9.5 µs | 75.8 ± 15.2 µs |
| `ModelGradientBenchmark.eightSchools` | 0.994 ± 0.004 µs | 1.01 ± 0.01 µs | 0.990 ± 0.010 µs | 1.00 ± 0.00 µs |
| `ModelGradientBenchmark.gaussianMixtureGradient` | 420 ± 1 µs | 425 ± 4 µs | 420 ± 1 µs | 465 ± 10 µs |
| `ModelGradientBenchmark.gaussianProcessGradient` | 24.2 ± 0.3 µs | 23.8 ± 0.2 µs | 24.0 ± 0.0 µs | 24.0 ± 0.1 µs |

None gains in both rounds, and most lose 1 to 3 %.

### A measurement for a decision: a node's index boxed once

D-174 defers a `Rev` that generic code does not box. One form of it was built in the clone only:
`Rev` held as one `java.lang.Integer` made when the node is. The harness gives the same 10 059
lines. "Before" is this tree; the other build also held the change to the three logistic nodes
that the table above shows to be worth nothing.

| Benchmark | Before, round 1 | Boxed once, round 1 | Before, round 2 | Boxed once, round 2 |
|---|---|---|---|---|
| `DelayGradientBenchmark.twelveAtOnceSized` | 84.3 ± 0.4 µs | 87.9 ± 0.9 µs | 84.5 ± 0.2 µs | 87.7 ± 0.4 µs |
| `DelayGradientBenchmark.twelveDelayByDelaySized` | 110 ± 1 µs | 106 ± 6 µs | 109 ± 1 µs | 106 ± 1 µs |
| `GradientBenchmark.ar1Gradient` | 119 ± 1 µs | 112 ± 2 µs | 117 ± 2 µs | 112 ± 3 µs |
| `GradientBenchmark.varyingGradient` | 42.9 ± 0.2 µs | 68.3 ± 0.5 µs | 44.5 ± 0.2 µs | 69.2 ± 0.2 µs |
| `ModelGradientBenchmark.countsFourGroups` | 413 ± 2 µs | 446 ± 2 µs | 410 ± 1 µs | 447 ± 1 µs |
| `ModelGradientBenchmark.countsOneGroup` | 112 ± 1 µs | 119 ± 3 µs | 111 ± 1 µs | 120 ± 2 µs |
| `ModelGradientBenchmark.countsOneGroupValue` | 66.0 ± 0.2 µs | 69.8 ± 0.5 µs | 60.1 ± 1.7 µs | 71.7 ± 1.0 µs |
| `ModelGradientBenchmark.dogsGradient` | 67.2 ± 7.8 µs | 57.1 ± 3.4 µs | 63.0 ± 2.5 µs | 56.7 ± 5.5 µs |
| `ModelGradientBenchmark.eightSchools` | 0.991 ± 0.003 µs | 1.22 ± 0.01 µs | 0.989 ± 0.005 µs | 1.22 ± 0.00 µs |
| `ModelGradientBenchmark.gaussianMixtureGradient` | 418 ± 2 µs | 418 ± 1 µs | 463 ± 1 µs | 419 ± 2 µs |
| `ModelGradientBenchmark.gaussianProcessGradient` | 23.8 ± 0.1 µs | 24.5 ± 0.2 µs | 24.3 ± 0.1 µs | 24.2 ± 0.1 µs |
| `NutsBenchmark.countsOneGroup` | 1 550 ± 5 ms | 1 597 ± 49 ms | 1 544 ± 6 ms | 1 720 ± 7 ms |
| `NutsBenchmark.eightSchoolsDiagonal` | 9.88 ± 0.08 ms | 10.8 ± 0.0 ms | 10.2 ± 0.1 ms | 10.8 ± 0.6 ms |

It is not adopted, and it is not the refactoring D-174 means, which would take the generic
interface out from between the tape and its arithmetic (D-183).

### Mutations (6.6)

Each run against `LogExpSuite`, `ReversePrimitivesSuite`, `LogDensitySuite`,
`LogDensityGradientSuite` and `LogDensityTotalitySuite`, then reverted.

| Component | Mutation | Test that failed |
|---|---|---|
| `decay` | the exponential of `x` on both sides | each logistic function from one exponential, at the 447 arguments |
| `invLogitGiven` | the left-hand form on both sides | the same |
| `log1pExpGiven` | `x` not added back on the right | the same |
| `logSumExp` | the first exponential left out of the sum | its two folds written out; the six vectors of mpmath |
| `logSumExp` | the exponentials summed from the right | its two folds written out, and nothing else: the mpmath values, held to a tolerance, still pass |
| `bernoulliLogitSum` | every cell's derivative from the first cell's exponential | its formula written out |
| `binomialLogitSum` | the two log probabilities exchanged | its formula written out |
| every category at once | a category's end from the exponential of the cut point before | the tape each category in turn leaves; the hand-written model's two forms |
| | a category's start from the logarithm of the cut point after | those two; the values at any argument; each category in turn |
| | the last category as `log1mInvLogit` | those four, and the interpreter whose difference is not the values' |
| | a start's derivative from the inverse logit of `v`, not of `-v` | the tape each category in turn leaves; the hand-written model's two forms |
| | the shared numbers used whatever log odds the interpreter holds | the interpreter whose difference is not the values', and nothing else |
| | the log odds taken as the cut point minus the level | none, and none can: every term then fails its check and is computed from scratch, so each number is the same and only the time of the third change is lost. `countsOneGroup` is the check of it |
| | the cut points held one place late | all five |
| | the first cut point not checked for being finite | each category in turn |
| | the first two cut points not compared | the values at any argument; each category in turn |
| | no cut point at all accepted | each category in turn |

Sixteen of seventeen fail a test. The seventeenth is not a wrong answer: the check that keeps the
function the same for any interpreter is also what makes a broken sharing harmless, and the price
of that is a mutation only a benchmark sees.

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices` passes
with 714 tests, 4 of them new. `sbt slow:test` passes with 37: SBC and the posteriordb posteriors,
which run chains through every changed line. `docs/mdoc` and `doc` compile, and the eight scripts
pass. The register of local mutation still counts 31 sites: the two arrays this pass fills are
fresh arrays wrapped on the way out, as `Quantile.sortedCopy`'s is.

No public signature changed and nothing was added to one: the five helpers in `LogExp` are
`private[bayes4s]`, the rest private to `LogDensity`. The harness is not committed.

## Mirroring Stan, phase 2 part 2 — the Bessel functions, each with its derivative (D-184)

Five names of Stan's go on the tape: `bessel_first_kind`, `bessel_second_kind`,
`modified_bessel_first_kind` and `modified_bessel_second_kind`, each with its derivative in the
argument, and `log_modified_bessel_first_kind` with its derivatives in the order and the argument.
Every one is held to a reference that is not this library.

| What | Independent reference | Held to |
|---|---|---|
| every value of the five, at 288 points: orders to 5000, and to 1e6 for the real one; arguments from 1e-320 to 1e10; either side of every change of method; zeros and extrema, the first and the 318th; values that are subnormal, 0 or infinite | mpmath at 50 digits (`reference/build_scalar_function_fixtures.py`). `J` and `Y` are mpmath's own. `I` is its ascending series and `K` the recurrence in the order from mpmath's `K_0` and `K_1`, asserted in the generator to agree with mpmath's functions to 1e-40 at ten points and at eight | D-181's bound, `C` = 64 |
| every partial derivative at those points | mpmath's `diff` of the same definition | D-181's bound, `C_g` = 256 |
| the tape's value and gradient | `Double`'s, the dual-number oracle, central differences | as in D-181; four more points that central differences cannot measure are listed, and the list is asserted: `bessel_second_kind(300, 1)`, which is `-Inf`, and `log_modified_bessel_first_kind` at the orders -1 and -0.999999, at the edge of its domain |
| the domains and edges; the symmetries in the order and the argument; `I_1/2` and `I_-1/2` as `sinh` and `cosh`; `log I_n` against `I_n`, and its derivative in the order against a central difference | closed forms and DLMF's identities | `BesselConventionsSuite`: exact at the edges and for the symmetries, 1e-13 for the half-integer orders, 1e-7 for the difference |
| the Wronskians `J_(n+1) Y_n - J_n Y_(n+1) = 2/(pi x)` and `I_n K_(n+1) + I_(n+1) K_n = 1/z`, at 13 arguments and across every change of method | DLMF 10.5.2 and 10.28.2 | `8 (n + 4) u` of the right-hand side |
| the Wronskian of `J` and `Y` at an order of nine tenths of the argument, to 180000 steps of the forward recurrence | DLMF 10.5.2 | `32 u` |
| `K_20`, `I_19` and `I_7` against the three-term recurrence with the orders next to them, which another method computes | DLMF 10.29.1 | `16 u` |
| a development grid, not committed: 2700 points, 500 each of `I`, `K` and `log I` and 600 each of `J` and `Y`; a quarter of the points of `J` and `Y` are the doubles nearest a zero or an extremum, the first to the 400th, of an order up to 34 | mpmath at 45 digits | the same bounds |

**How close.** As shares of their bounds:

- At the fixture's points, the values are within 0.027 for `J`, 0.020 for `Y`, 0.007 for `I` and
  0.014 for `log I`. `K` is within 0.016, and 0.125 at `K_0(740)`, a subnormal, where the bound is
  the floor of eight subnormal spacings.
- The partials there are within 0.048 for `J`, 0.051 for `Y`, 0.021 for `I`, 0.015 for `log I`,
  and 0.023 for `K` away from that point.
- On the grid, the values are within 0.065 for `J` and `Y`, 0.028 for `I`, 0.046 for `K` and 0.32
  for `log I`, whose worst is at an order of 6e-4 and an argument of 2.7e-7.
- The partials on the grid are within 0.58 for `J`, 0.031 for `I`, 0.056 for `K` and 0.027 for
  `log I`. For `Y` they are within 0.65 at 598 points and beyond the bound at two, below.

Where a function does not oscillate, its error is a few units of roundoff of itself: on the grid,
`I` within 8.4, `K` within 14.2, and the two uniform expansions within 6.8.

**Two points beyond the bound.** Both are on the grid, at the double nearest an extremum of
`Y_21`: the derivative is 1.44 times its bound off at 556.45, and 1.10 at 889.61. D-184 gives the
reason: at an extremum the bound is `256 u` of the amplitude divided by the argument, and what an
evaluation in doubles leaves there is about `n²/(2x)` units of roundoff of the amplitude. The
ratio of the two, `n²/512`, does not depend on the argument. The grid's extrema of orders up to 13
hold. A prototype of the same methods, at the doubles nearest the extrema of orders 20 to 300,
was beyond the bound by 2 to 8 times. The fixture's own extrema are of orders 0, 1 and 5. No
tolerance was widened.

**What the identities found.** `I_19` against `I_21 + (40/z) I_20` was 42 units of roundoff off
at 150, where every bound of the fixture held: the series ran to hundreds of terms there. The
uniform expansion now takes the orders below 20 from the argument 30 where Hankel's expansion
does not reach, its remainder there measured at 0.31 units at most, and the identity holds to 10.

**SciPy**, compared at generation time and not trusted, differs from mpmath in three ways. At a
zero it keeps an absolute accuracy: `jv(0, x)` at the first zero is 0 where the double nearest
the zero gives -6.1e-17, and at the 318th zero, near 998, it is 3e-7 off in relative terms, and
`yn` 8e-4. It does not reach small results: `iv(2, 1e-160)` is 0 and `kn(0, 700)` is 0, where
mpmath gives 1.25e-321 and 4.7e-306. And at large orders it is 1e-13 off: 7.9e-13 at
`J_100(3000)`, 1.9e-13 at `K_1000(600)`.

### Mutations (6.6)

Each was applied, both suites run, and the change reverted, by a script. Thirty-two of the 33 were
caught.

| Component | Mutation | Test that failed |
|---|---|---|
| Hankel's angle | `x - pi/4` in one double | the partials against mpmath, `J_0'` at 1000, by 2.9 times |
| the quarter turns | the sign of the first exchanged | both Wronskians of `J` and `Y`; the values, at `J_1(30)` |
| Miller's normalisation | `J_0² + sum J_k²`, without the 2 | the Wronskian at `(0, 1.1e-5)`; the values and the partials; central differences |
| Miller's start | two orders above, not `9 cbrt(b) + 12` | the Wronskian at `(0, 0.5)`; the values, 1.4e-9 off at `J_0(0.5)` |
| Neumann's series | the sign of its sum flipped | the Wronskian; the values, at `Y_0(1.1e-5)`; the partials |
| the forward recurrence | its low parts dropped between steps | the Wronskian far up the recurrence, at `(180000, 2e5)` |
| `J_n'` | the sum of the neighbours, not their difference | `J_0' = -J_1`; the partials; central differences |
| `Y_-n'` | not turned with an odd order | the edge at 0; the symmetry in the order; the partials, at `(-3, 4.2)` |
| the series' weights | without the harmonic sums | `d/dv log I` against the difference and against mpmath |
| a coefficient of the uniform expansion | `U_2`'s last, changed in its seventh digit | the Wronskian of `I` and `K`; `K_20` against the recurrence; `log I_20` against `I_20`; the values and the partials of `log I` at `(20, 1e-6)` |
| the uniform expansion | to 10 terms, not 14 | `K_20` against the recurrence, at 5.9 |
| its exponent | in one double | `K_20` against the recurrence, at 5.1; the partials, `I_1000'(600)` |
| Hankel's `d/dv` for `I` | the sign of its second term flipped | `d/dv log I` against the difference, at `(6, 40)`, and against mpmath |
| `log I_-1` | without its `2 K_1 / I_1` | `d/dv log I` against the difference and against mpmath, at `(-1, 0.5)` |
| the trapezoidal rule | a step of 0.2 at every argument | the Wronskian of `I` and `K` at `(0, 19)`; `K_20`; the values and the partials at `K_0(19.9)` |
| `K_1`'s series | without `1/(k + 1)` in its weights | the Wronskian; the values at `K_1(0.7)`; `log I` at the order -1 |
| `K_n'` | `-K_(n-1) + (n/z) K_n` | the partials, at `K_1(1e-8)`; central differences |
| `log I`'s partials | in the order and the argument, exchanged | seven tests, the edges at 0 and `+Inf` among them |
| the series' `I_n'` | `S` for `S/2` | `I_1'/I_1` against `log I`; the partials; central differences |
| `Y`'s overflow | declared from `exp(600)` | the values and the partials at `Y_140(1)`, -4.3e280 |
| `J`'s underflow | declared from `exp(-600)` | the values and the partials at `J_140(1)`, 5.3e-284 |
| Hankel's sums | stopped at 1e-12 | the Wronskian at `(7, 25.1)` |
| Hankel's reach for `J` and `Y` | orders to `sqrt(40 x)` | the Wronskian at `(20, 25.1)`; the values and the partials at `J_30(28)` |
| the series between -1 and 0 | without the 1 of its `d/dv` | `d/dv log I` against the difference, at `(-0.4, 1.5)`, and against mpmath |
| Hankel's `d/dz` of `log I` | without `-1/(2z)` | the half-integer orders; `I_0'/I_0`; the partials at `(0, 30.1)` |
| the uniform `d/dv` | without `-p/(2h)` | `d/dv log I` against the difference, at `(20.5, 3)`, and against mpmath |
| `I_0'` | `(z/2) I_0`, not `I_1` | `I_0' = I_1` to the bit; the partials; central differences |
| `K`'s series | up to 8, not 1 | the Wronskian at `(0, 4.9)`; `K_20`; the values and the partials at `K_5(5)` |
| Hankel's reach for `I` | orders to `sqrt(20 z)` | the Wronskian at `(19, 30.1)`; `I_19` against the recurrence; the partials at `I_19'(30.5)` |
| the uniform expansion's reach | from order 20 only | the same three: the series is back between 30 and 180 |
| the uniform expansion's start | from order 10 | the values and the partials of `log I` at `(10, 8)` |
| `modifiedBesselFirstKind` | wired to `K` | eleven tests |
| `K`'s series | up to 3, not 1 | none (below) |

Points and tests added in this part, with what each found or catches:

- `log_modified_bessel_first_kind(0, 1e-300)`. The suite failed on it at first, and the fault was
  in the reference: the logarithm of a sum that is 1 at any precision a difference can afford has
  a derivative of 0, where it is `z/2`. The reference is now the logarithm of the first term and
  `log1p` of the rest over it.
- `bessel_first_kind(140, 1)` and `bessel_second_kind(140, 1)`, 5.3e-284 and -4.3e280: the last
  orders before `J` underflows and `Y` overflows at 1. Added after the two mutations of the
  early exits survived the first run.
- `(10, 8)` for `I`, `K` and `log I`, where a uniform expansion begun at order 10 is furthest
  off. Added after that mutation survived.
- `(8, 29.9)`, `(8, 30.5)`, `(15, 60)` and `(19, 100)`, and `(8, 30.5)` and `(12.5, 45)` for
  `log I`: the stretch the uniform expansion took over from the series.
- The Wronskian far up the forward recurrence, and the recurrence where the uniform expansion
  begins. Each was added after its mutation survived the first run: the forward recurrence in
  one double, 135 units off at `(180000, 2e5)`, and the uniform expansion to 10 terms, 153 units
  off at `K_20(10.8)`, are both inside the fixture's bounds, which count what a rounding of the
  argument does.

The mutation of `K`'s series to 3 survives because it is not a fault there: between 1 and 3 the
series of `K_0` cancels by a factor of at most 140, and every fixture point and identity still
holds. The series stops at 1 because nothing cancels below it; at 8, where it cancels by 1e4, the
mutation is caught.

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices` passes
with 732 tests, 18 of them new: the conventions suite. `sbt slow:test` passes with 37, and
`docs/mdoc` and `doc` compile every example, the von Mises density in `Real`'s doc included. The
eight scripts pass. `check-stan-coverage.py` counts the five names as mapped; phase 2 stays open,
its hypergeometric functions still planned. The register of local mutation still counts 31 sites:
the new code mutates nothing.

The five functions are new members, on `Real` through the hook and in `Special`, and no existing
code calls them. Two helpers of `Incomplete` are now visible inside the library and are otherwise
as they were. NOTICE is unchanged, since nothing was ported. No existing value, gradient or draw
can have moved, so the harness of D-174 and the benchmarks were not rerun for this part. The grid
and its harness are not committed.

## Mirroring Stan, phase 2 part 3 — the hypergeometric functions, each with its derivatives (D-185)

Four names of Stan's go on the tape: `hypergeometric_1F0`, `hypergeometric_2F1`,
`hypergeometric_3F2` and `hypergeometric_pFq`, each with its partial derivatives in every parameter
and in `z`. Every one is held to a reference that is not this library.

| What | Independent reference | Held to |
|---|---|---|
| every value, at 169 points in ten entries: `1F0` from -1e10 to within 1e-12 of 1; `2F1` below 1, with parameters of both signs and up to 1000, down to -2e4, either side of -1 and up to 0.999; Gauss's sum at 1, next to a pole and with a lower parameter of 2000; `3F2` inside the unit circle; `0F1`, `1F1`, `1F2`, `2F2`, `3F3` and `4F3`; polynomials of `2F1`, `3F2`, `2F0`, `3F1` and `4F3` at every `z`, 1 and beyond it included | mpmath's `hyper` at 50 digits (`reference/build_scalar_function_fixtures.py`). Asserted there to 1e-40: that it agrees with the series summed term by term at 160 digits inside the unit circle, with Pfaff's transformation of `2F1` below 0, and with Gauss's product of gamma functions at 1 | D-181's bound with the constants of a series: `64 u` of the function and of what a rounding of each argument does to it |
| every partial derivative at those points; for a polynomial, in every argument but the degree | mpmath's `diff` of the same definition | D-181's bound, `C_g` = 256 |
| the tape's value and gradient | `Double`'s, the dual-number oracle, central differences | as in D-181; four more points that central differences cannot measure are listed, and the list is asserted: `1F0(2; 1 - 1e-12)`, `2F1(2.5, 1.5; 4; 0.999)`, and Gauss's sum at `(2, 3; 5.000001)` and next to a pole of its derivatives |
| the domains and edges: non-finite arguments, `1F0` at 1 and beyond it, `2F1` beyond 1 and its infinite limits at 1, a lower parameter at 0 or a negative integer, the sizes `3F2` takes, a series that does not end on the unit circle and beyond it, every function at 0 | the limits themselves, and Stan's files for where it throws | `HypergeometricConventionsSuite`: exact |
| closed forms: `-log(1 - z)/z` from -5000 to 0.99, `asin`, `atan`, `(1 - z)^-a` with exponents to 666, Gauss's sums 2, `pi/2` and `4/pi`, Chu and Vandermonde's, `(e^z - 1)/z` from -600 to 600, `e^z`, `cos`, `sinh`, a polynomial of `2F0` with its slopes, Saalschütz's sum | `java.lang.Math`, and DLMF 15.4 and 16.4.3 | 4 to 32 `u`, stated with each |
| two ways of computing against each other: Euler's transformation; the two upper parameters exchanged, below 0 as above; the slope in `z` against the function of the parameters raised by 1; a `3F2` that shares a parameter against the `2F1` without it | DLMF 15.8.1 and 16.3.1 | 8 to 32 `u`; 64 for the exchanged slopes |
| the slope in the parameter that ends a series, for `2F1` from -40 to 0.9 and for `3F2` inside the unit circle | a central difference of the function in that parameter | 1e-7 |
| at 1, the slope in `a` where `b` is 1e-9, a difference of two digammas that agree to nine digits | the trigamma and tetragamma functions at 3 | `32 u` |
| the stop rule's bound on every later ratio of two terms, at nine shapes, five starts each and 600 terms from each | the ratios themselves | `16 u` |
| what is declined: `0F1(; 1/2; -2500)`, which is `cos(100)` of terms that reach 1e42, and a `3F2` of degree 40 that is 2e-5 of terms that reach 1e22; three slopes in the parameter that ends a series, one of them 0.045 of terms that reach 2e21 | the terms themselves, summed by mpmath | `NaN` |
| a development grid, not committed: 4850 points, 300 of `1F0`, 900 of `2F1` below 1, 300 at 1, 400 polynomials of `2F1`, 500 of `3F2` and 400 of its polynomials, and 1450 of six other shapes | mpmath at 75 digits, and its central differences with a step of 1e-30 | the same bounds |

**How close.** As shares of their bounds:

- At the fixture's points, the values are within 0.0074 for `1F0`, 0.016 for `2F1` below 1 and for
  Gauss's sum, 0.0058 for the shapes of `pFq`, and below 0.005 for `3F2` and every polynomial.
- The partials there are within 0.0089 for `1F0`, 0.0056 for `2F1`, 0.0060 for Gauss's sum, and
  below 0.005 for `3F2` and every polynomial. For the shapes of `pFq` they are within 0.057, at
  the derivative in `z` of `1F1(0.013; 500; -600)`.
- On the grid, no value and no partial is beyond its bound. The values are within 0.031 for `2F1`
  and for `1F1`, 0.014 for `1F0`, 0.013 for the polynomials of `2F1`, 0.0097 for Gauss's sum, and
  below 0.005 for every other shape.
- The partials on the grid are within 0.027 for `1F1`, 0.021 for `2F1` and for Gauss's sum,
  0.0057 for `1F0`, and 0.004 for every other shape.

**What the grid declined.** 42 values of the 4850 are `NaN` by design:

- 5 of 900 for `2F1`: four between 0.6 and 0.8 with an upper parameter above 30 and the other
  below -15, and one at -318;
- 25 of 500 for `3F2`, between -1 and -0.5 with parameters up to 22;
- 4 of 400 for the polynomials of `3F2`, of degree 16 to 24 at 1 or beyond it;
- 6 of 250 for `2F2` and 2 of 150 for `3F3`, at arguments from -20 to -37.

At every one the terms cancel by a factor of at least 4.4e10, and up to 1e73, but for one: at
`2F1(280.77, 2.72; 64.78; -318.16)` the series of one transformation overflows before its factor
brings it back, and the other cancels. 42 partials of about 19000 are declined where the value is
given. 15 of them are the slope in the parameter that ends a `2F1` of degree 14 to 30: ten between
0.7 and 1, where Pfaff's argument is below -1 and the series as it stands cancels, and five below
-100.

**How much the bound declines that was right.** With every summed partial accepted, 27 of those
42 are given, and 25 of them are within their bounds. The other two are wrong, both slopes in the
parameter that ends a `3F2`: one by 252 times its bound, the other by 3.8e11 times. The test of
the declined slopes holds a point of each kind. At `3F2(0, 1, 8; 5, -29.5; -0.8)` the slope left
unvouched is 0.04539163316, and the slope is 0.04539163313.

**The slowest.** `2F1(2, 0.5; 5; -20000)` takes 230 ms for the value and its four partials, at
several hundred thousand terms a pass. A series is given a million terms: within about 4e-5 of 1
and below about -27000, `2F1` is `NaN`.

**SciPy**, compared at generation time and not trusted, agrees with mpmath to 2.4e-15 at the points
of `2F1` where it answers. Its `hyp2f1` is `NaN` at five of the fixture's points:
`(1e-3, 1.5; 2000)` and `(300, 200; 600)` at 1, and `(10, 0.013; 1000; -1000)`,
`(120.5, 3.5; 244.5; -375)` and `(287.5, 0.5; 206.25; -155.5)`. At Gauss's sum next to a pole it
is 2.6e-13 off, and its `hyp1f1(0.013, 500, -600)` is 1.9e-14 off.

### Mutations (6.6)

Each was applied, both suites run, and the change reverted, by a script. Forty of the 44 were
caught.

| Component | Mutation | Test that failed |
|---|---|---|
| the arithmetic in two doubles | a product without its low parts | nine tests: `-log(1 - z)/z` at -5000, Gauss's sums, `cos(10)`, Saalschütz's sum, the values at `2F1(12.5, -6.5; 2.25; 0.7)` |
| the stop | at a tail of 1e-10 of the sum | fourteen tests |
| the stop rule's bound | `\|z\|` alone, without the quotients above 1 | the bound against the ratios: at `1F0(5; 0.5)` a ratio is 1.57 times it |
| the slope in `z` | terms weighted by `k`, not `k + 1` | `2F0`'s slope; the slope against the raised function; the partials; central differences |
| the slope in an upper parameter | without the term's own part | seven tests: `2F0`'s slope, the slope in the parameter that ends a series, the partials |
| the slope in a lower parameter | its second part added | the partials, at `2F1(1, 1; 2; 0.5)`; central differences |
| the rounding bound | set to 0 | `0F1(; 1/2; -2500)` is 3.6e10, not `NaN` |
| the acceptance | of any error | the same |
| the acceptance of a partial | of any error | the declined slope at `3F2(0, 1, 8; 5, -29.5; -0.8)` is a number |
| a way that cannot vouch for its value | not handed to the others | `(1 - z)^-a` at `(-55.5, -1e5)`; the values and the partials at `2F1(287.5, 0.5; 206.25; -155.5)` |
| a partial the first way cannot vouch for | not taken from the others | the partials at `2F1(120.5, 3.5; 244.5; -375)` |
| a lower parameter at a pole, at 0 | refused only where the series ends before it | the lower parameter at 0 or a negative integer |
| Pfaff's argument | `z/(z - 1)` in one double | `-log(1 - z)/z` at -5000; the values and the partials at `2F1(2, 0.5; 5; -2e4)` |
| Pfaff's exponent | in one double | `(1 - z)^-a` at `(-0.5, -7)`; the values at `2F1(10, 0.013; 1000; -1000)` |
| Pfaff's sign beyond 1 | always positive | `(1 - z)^3` at 2.5; the polynomials' values and partials |
| Pfaff's `c - b` | in one double | the values and the partials at `2F1(10, 0.013; 1000; -1000)` |
| Pfaff's slope in `z` | its second part added | the slope against the raised function; the partials; central differences |
| Pfaff's slope in its power | without `log(1 - z)` times the function | the exchanged parameters; the slope in the parameter that ends a series; the partials |
| the same slope beyond 1 | given, not `NaN` | the slope in the parameter that ends a series, beyond 1 |
| Pfaff's slope in `c` | without the transformed parameter's part | the partials; central differences |
| Pfaff's slope in the other parameter | its sign | the exchanged parameters; the partials; central differences |
| Kummer's slope in `z` | its second part added | the slope against the raised function; the partials; central differences |
| Kummer's slope in `b` | without the transformed parameter's part | the partials; central differences |
| Kummer's `b - a` | in one double | the values at `1F1(0.013; 500; -600)` |
| Kummer's transformation | not used | `(e^z - 1)/z` at -600 is `NaN`; the values and the partials at `1F1(1; 2; -60)` |
| Gauss's log-gammas | in one double | Chu and Vandermonde's sum; the values at `(1e-3, 1.5; 2000)`; the partials at `(300, 200; 600)` |
| Gauss's digammas | subtracted as they stand | the slope in `a` where `b` is 1e-9: seven digits of it |
| Gauss's slope in `c` | its two steps added | the partials, at `(1, 1; 3)`; central differences |
| Gauss's slope in `z` | `a b / (c - a - b)` | the slope against the raised function; the partials; central differences |
| the polynomial's slope in `z` at 1 | one factor more | the slope in `z` at 1, at `2F1(-2, 3; 3/2; 1)` |
| Gauss's sum at its zero | the parity of the pole exchanged | the partials at `(-2.5, 1.5; 0.5)`; central differences |
| the infinite limit at 1 | `+Inf` in `c` too | `2F1` at 1 where it diverges |
| the digamma next to a pole | the distance from one double | the partials next to the pole, at `(1.2757, -2.0056; -0.7253)` |
| `1F0`'s exponent | in one double | `(1 - z)^-a` at `(7.5, -300)` |
| `1F0`'s slope in `a` | its sign | the partials; central differences |
| `1F0`'s slope at 1 | 0 for `a = -1` | `1F0` at 1 |
| `hypergeometric2F1` | the first two parents exchanged | seven tests |
| `hypergeometricPFq` | the lower parents in reverse | the partials of `3F2`; central differences |
| `hypergeometric1F0` | its two partials exchanged | five tests |
| `hypergeometric3F2` | any number of parameters | the sizes `3F2` takes |
| the unit circle | summed, not refused | none (below) |
| the ways, measured | not sorted by how far they cancel | none (below) |
| the best way, where it cannot vouch | the next not tried | none (below) |
| the first way's value, where a partial is taken elsewhere | taken again from the best of all | none (below) |

Points and tests added in this part, with what each found or catches:

- **The first run of the grid** found two partials beyond their bound, by 2.1 and 1.8 times, at
  Gauss's sum next to a pole of its derivatives: the digamma was given `c - a` rounded to one
  double. It now takes the distance to the pole from both. The point is in the fixture. The same
  run found 14 values declined where the transformation chosen unmeasured overflowed, and the
  others are now tried: `2F1(287.5, 0.5; 206.25; -155.5)` is in the fixture.
- **The first run of the mutations**, of 42, had seven survivors and one that did not compile.
  Five of the seven have a test now:
  - `c - b` and `b - a` in one double: `2F1(10, 0.013; 1000; -1000)`, `(-0.013, 10; 1000; -1000)`
    and `1F1(0.013; 500; -600)`, where the rounded difference moves the value by 714 and 165
    units of roundoff, ten and two and a half times the bound.
  - the stop rule's bound: it is now held against the ratios themselves. A sum stopped by `|z|`
    alone would still be within every bound of the fixture, since the stop is at an eighth of a
    unit and the bound is at 64.
  - the digammas subtracted: the test written for it was vacuous, its tolerance absolute. It is
    now `32 u` of the slope.
  - the acceptance of a partial: the first test written for it held a slope that is declined for
    another reason, its series not converging. The grid, run with every partial accepted, gave
    the two points where the bound is what declines a wrong number.
- **One mutation showed a fault that no test had.** With the slope in an upper parameter broken,
  the tape's value at `2F1(2, 3; 4; -3)` was no longer `Double`'s to the bit: where the way chosen
  unmeasured could not vouch for a partial, the value was taken again from the best of all the
  ways. The value now stays the first way's, and the same mutation no longer moves it. No point
  was found where the two rules differ as the code stands: none among 70000 of `2F1` and 20000 of
  `1F1` drawn at random, and not at `2F1(120.5, 3.5; 244.5; -375)`, where one way gives the value
  and the other two of the partials. Two mutations were added for the rule, 44 in all.

The four mutations that survive change no result that a test could hold:

- **The unit circle, summed.** The stop rule never settles there, and the answer is the same
  `NaN` after a million terms. The condition saves them.
- **The choice among the ways that vouch**, in its three forms. Every way that vouches for its
  value is within a quarter of a unit of roundoff of it by the bound, so the order chooses among
  right answers. The grid was run under two of them: with the ways unsorted, and with only the
  best one tried, no value or partial is declined that was not, and none moves beyond 0.031 of
  its bound. The order is kept for its margin: the way that cancels least has the most digits to
  spare.

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices` passes
with 761 tests, 29 of them new: the conventions suite. `sbt slow:test` passes with 37, and
`docs/mdoc` and `doc` compile every example, the arcsine and the moment generating function in
`Real`'s doc included. The eight scripts pass. `check-stan-coverage.py` counts the four names as
mapped, and with `--through-phase 2` finds no row still planned for the phase: phase 2 is
complete. The register of local mutation still counts 31 sites: the new code mutates nothing.

The generator, run whole, reproduces the committed `scalar_functions.json` byte for byte: 95
functions and 1045 cases.

The four functions are new members, on `Real` through the hook and in `Special`, and no existing
code calls them. One more helper of `Incomplete` is visible inside the library and is otherwise as
it was. NOTICE is unchanged, since nothing was ported. No existing value, gradient or draw can have
moved, so the harness of D-174 and the benchmarks were not rerun for this part. The grid and its
harness are not committed.

## Mirroring Stan, phase 3 part 1 — the eighteen continuous families (D-187)

Eighteen of Stan's families gain a density on the tape, a law and a generator: `uniform`,
`double_exponential`, `skew_double_exponential`, `gumbel`, `exp_mod_normal`, `skew_normal`,
`inv_gamma`, `chi_square`, `inv_chi_square`, `scaled_inv_chi_square`, `weibull`, `frechet`,
`rayleigh`, `loglogistic`, `pareto`, `pareto_type_2`, `beta_proportion` and `von_mises`. Every
one is held to a reference that is not this library.

| What | Independent reference | Held to |
|---|---|---|
| every density, at 243 points: ordinary ones, both tails, the edges of each support, shapes from 1e-3 to 1e6, and scales from 1e-300 to 1e300 | mpmath at 50 digits, each density the sum of the terms of its definition (`reference/build_continuous_family_fixtures.py`) | `64 u` of what the terms weigh and of what a rounding of each argument does, plus eight subnormal spacings (D-181, D-187) |
| every partial derivative, at the 210 of those points where the square of every argument is a double | mpmath's `diff` of the same sum, at two steps that agree to 1e-24 | `256 u` of the partial and of the density's weight over the argument; one partial, named in the suite, to `256 u` of its two terms |
| the tape's value and gradient | `Double`'s bits; the dual-number oracle to 1e-12; central differences to 1e-7 where every argument is between 0.05 and 20 | two points next to an edge that central differences cannot measure are listed, and the list is asserted |
| the 59 density values Stan Math's tests assert for these families | Stan Math (`distributions.json`) | 1e-12 relative; two Fréchet values printed to eight decimals, 5e-9; one von Mises value replaced by mpmath's (D-187) |
| the 101 invalid parameters and 12 variates outside a support that Stan Math's tests reject | Stan Math | `NaN` from the density and `Left` naming the parameter from the law; `-Inf` for a variate |
| the mean and variance of 41 laws | mpmath: the closed form, asserted there to agree to 1e-25 with the quadrature of the density | 1e-12 relative |
| each generator, at 100 000 draws for each of the 41 laws | the same means and variances; nineteen quantiles from the inverse distribution function, each asserted there to cut its probability out of the density's quadrature | the mean and the variance within 4 standard errors, the variance's from the sample's fourth moment (D-22); a chi-squared on twenty cells of equal probability below 43.82, the 0.1 % point at 19 degrees of freedom |
| the von Mises generator, at seven laws | mpmath: `I_1 / I_0`, and the quantiles of the interval of length `2 pi` | the means of `cos` and `sin` within 4 standard errors, the same chi-squared, and every draw within `pi` of the centre |
| the same generators at a million draws: one law of each family, the beta proportion of shapes 0.45 and 0.05, and five von Mises concentrations from 0 to 900 | each law's own moments, held above to mpmath | 4 standard errors (`LawSamplingSlowSuite`) |
| the conventions: outside the support, at an infinite and a `NaN` variate, at each edge, at every invalid parameter, at the corner of the double exponentials, the period of the von Mises, a standardised variate beyond the doubles | the limits themselves, and Stan Math's files for the corner | exact, or a few `u` stated with each (`ContinuousConventionsSuite`) |
| ten identities between families: a chi-square is a gamma, an inverse chi-square an inverse gamma, a Rayleigh a Weibull of shape 2, a skew normal of no skewness a Gaussian, and six more | the other density, validated in phase 1 or above | `16 u` of the larger value |
| far above its location, an exponentially modified normal and its four partials | the exponential's tail, `log lambda - lambda (x - mu) + lambda² sigma² / 2` | 4 to 8 `u` |
| totality: every density on `Double` and on the tape at arbitrary doubles, the awkward ones included | the rule: `NaN` exactly where a parameter is invalid or the variate `NaN`, `-Inf` exactly outside the support | ScalaCheck, exact |
| `log erfc` next to 0 and far in the tail, the slope of `log erfcx` up to 1e150, `log I_0(z) - z` and its slope up to 1e300 | the Taylor series at 0 and the asymptotic series (DLMF 7.12.1, 10.40.1) | `4 u` (`SpecialFunctionsSuite`, `BesselConventionsSuite`) |

**How close.** In units of roundoff of what each bound is stated of:

- The values are within 2.25, where the bound allows 64: the von Mises density. Every other
  family is within 1.80, and nine of the eighteen within 1.
- The partials are within 190, where the bound allows 256, and fifteen of the eighteen families
  are within 4. The three others are the von Mises at 8.7, the beta proportion at 111 and the
  skew normal at 190.
- The skew normal's is its partial in `sigma` at `(0.001 | 0, 0.001, 5)`, one scale from the
  location. It is -0.0074, what is left of `-1/sigma` and `z²/sigma`, two terms of 1000. A
  rounding of `sigma` moves it by 1.1e-13, and so does the rounding of `sigma²` under the tape's
  quotient. The error is 2.1e-13 and the bound 2.9e-13.
- The beta proportion's is its partial in `kappa` at `(0.01 | 0.01, 500)`. It is 1.0e-3, from
  the digammas of 500 and of 495, each near 6.2. The error is 1.3e-15, two roundings of those.
- The von Mises's is its partial in `kappa` at `(0.3 | 0.1, 29.5)`, just below the concentration
  of 30 from which `I_1/I_0 - 1` is computed with no subtraction. The error is 2.5e-16.
- The one partial held to its terms, `scaled_inv_chi_square(1e-80 | 2, 1e-40)` in `sigma`, is
  within 0.08 of a unit of roundoff of the 4e40 its two terms weigh, and 1.6e15 units from what
  every other partial is held to. The test that asserts the second number is what keeps the list
  to one.
- The dual-number oracle and the tape differ by at most 9.7e-14 of the partial, at the same skew
  normal, where the bound is 1e-12.

**Beyond the squares.** Of the 33 points where the square of an argument is not a double, the
partials are within their bounds at 23 and not at 10: two points of the double exponential and of
the scaled inverse chi-square, and one of the exponentially modified normal, the Gumbel, the
inverse gamma, the log-logistic, the Rayleigh and the skew double exponential. Each is the tape's
adjoint of a quotient, `-a / b²`, with `b²` zero or infinite. The values at all 33 are within the
bound above.

**SciPy**, compared at generation time and not trusted, agrees with mpmath to 5.4e-14 where it
returns a number, with one exception: `weibull(1e-160 | 0.5, 1e155)`, where the variate over the
scale is subnormal and SciPy is 1.5e-10 away. At fifteen points it returns `-inf`, `inf` or `nan`
where the density is a number, and the reference file lists them. Eleven are at arguments
beyond 1e150 or below 1e-150. The other four are ordinary: `invweibull` at `(0.1 | 3, 1)` and
`(0.5 | 30, 1)`, where the density is -989.69 and -1.07e9; `laplace` at `(-700 | 3, 0.01)`,
where it is -70296; and `fisk` at `(1e-10 | 1, 100)`, where it is -2274.95.

**A name defined twice.** The law of `pareto` was first named `Pareto`, the name the diagnostics
module already gives its fit of a generalised Pareto. Every suite of the distributions module
passed, as did the compiler as CI runs it. The whole suite did not end: `Loo.psis`, called from the
tests of the `rethinking` and `examples` modules, failed with `NoSuchMethodError` on
`Pareto.tailLength`, and a linkage error stops a test's fiber without a result. The law is
`ParetoType1`, and `scripts/check-unique-names.py` refuses the pair: on the tree as it was it
exits 1 and names `bayes4s.Pareto` with both files, and on the tree as it is it counts 386
top-level names in 214 files, each defined in one module.

### Mutations (6.6)

Each was applied, the suites run, and the change reverted, by a script: `SpecialFunctionsSuite`,
`BesselConventionsSuite` and every suite of the distributions module. 118 of the 122 were
caught.

The first run caught 101, and the 21 that stood were worth more than the 101:

- **The reference weighed a density by terms that cancel.** The exponentially modified
  normal's definition adds `lambda² sigma² / 2` and the logarithm of an `erfc` that takes it
  back. Held to `64 u` of those terms, a form that loses digits passed, and three mutations
  stood: `erfc`'s form at every argument, the exponent as one product, and no Gaussian limit at
  an infinite rate. The reference now takes the smaller of two sums, the definition's and one
  written not to cancel, for this density and for the von Mises, whose definition cancels the
  same way at a high concentration. Seven points and the test of the exponential's tail were
  added.
- **A helper that held nothing against an infinity.** `near` in the conventions suite allowed a
  multiple of the larger of its two numbers, so `-Inf` was near anything. A Pareto and a Pareto
  of type 2 whose bound had left the support stood for that reason. It now refuses a value that
  is not finite.
- **Special functions with no test of their own.** `log erfc` by `log(erfc)` in its middle
  range, and the slope of `log erfcx` as a difference at every argument, were within the
  densities' bounds at the densities' points. Five tests hold the functions themselves: the
  series at 0, the asymptotic series in the tail and for the slope up to 1e150, and each function
  across its changes of form.
- **Edges with no point.** A width of the uniform beyond the doubles, `sigma²` formed before a
  division in the scaled inverse chi-square, a quotient that overflows or is subnormal under a
  logarithm, a standardised variate of `-Inf` in the Gumbel and beyond the doubles in the skew
  normal and the exponentially modified normal: nine points and one test.
- **The von Mises law.** The sign of its circular variance stood, since no test held it; so did
  a generator that is uniform below a concentration of 1, since no law of the quick suite was
  below 1. A test and a law of concentration 0.3 were added.
- **A branch that was not needed.** `log I_0(z) - z` at `+Inf` had a line of its own. Without
  the line, Hankel's expansion below it gives the same `-Inf` and the same slope of 0. The line
  is gone and its test stays.

Two mutations were added since. One removed the line that gave the slope of `log erfcx` at
`+Inf`, and stood for the same reason as the branch above: that line is gone too. The other
moved to 300 the argument from which `log I_0(z) - z` is Hankel's expansion, which is 30. It
stood: between the two the function less its argument is up to 21 units of roundoff off and its
slope up to 150, and the test had no point there. It has five now, against the expansion summed
in the test to twenty terms, which mpmath confirms to 1.2 units.

| Component | Mutation | Test that failed |
|---|---|---|
| logErfc | the tail above 0.5 by log(erfc), not the scaled function | `log erfc` in the tail |
| logErfc | the middle by log(erfc), not log1p(-erf) | `log erfc` next to 0 |
| logErfc's derivative | its sign | `log erfc` across its forms |
| logErfcx's derivative | the continued fraction from level 1, not 2 | the slope of `log erfcx` at a large argument; the slope of `log erfcx` across 2 |
| logErfcx's derivative | two levels of the continued fraction, not sixty | the slope of `log erfcx` at a large argument; the slope of `log erfcx` across 2 |
| logErfcx's derivative | the difference `2x - 2/(sqrt(pi) erfcx)` at every x | the slope of `log erfcx` at a large argument |
| logErfcx's derivative | without the `2x` below 2 | the slope of `log erfcx` across 2 |
| the scaled log I0 | the slope without the `- 1` | the scaled `log I_0` |
| the scaled log I0 | the value without the `- z` | the scaled `log I_0` |
| the scaled log I0 | Hankel's value with `log(pi z)` | the scaled `log I_0` |
| the scaled log I0 | Hankel's slope without `-1/(2z)` | the scaled `log I_0` |
| the scaled log I0 | Hankel's expansion from 300, not 30 | the scaled `log I_0` |
| uniform | the sign of the logarithm | the edges of the supports; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| uniform | the upper bound outside the support | the edges of the supports |
| uniform | a width beyond the doubles not taken by halves | the values |
| uniform | equal bounds accepted | an invalid parameter; totality, two parameters |
| double exponential | without `log 2` | the corner's derivative; the identities between families; the values; Stan Math's values; Stan Math's values through the laws |
| double exponential | an infinite variate not refused | none: see below |
| skew double exponential | the two sides exchanged | the slopes either side of the corner; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| skew double exponential | the corner given the right side's slope | the corner's derivative |
| skew double exponential | a skewness of 1 accepted | an invalid parameter; totality, three parameters |
| skew double exponential | without the factor 2 on the distance | the slopes either side of the corner; the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| Gumbel | the sign of `z` | a variate beyond the doubles; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| Gumbel | a quotient of -Inf not caught | a variate beyond the doubles |
| exponentially modified normal | erfc's form at every `v` | a variate beyond the doubles; the values; the partials; the oracle's partials |
| exponentially modified normal | the scaled form at every `v` | a variate beyond the doubles; the exponential's tail; the values; the partials; the oracle's partials |
| exponentially modified normal | the exponent as `rate (rate / 2 - z)` everywhere | the exponential's tail |
| exponentially modified normal | the exponent as two terms even where `rate²` overflows | a variate beyond the doubles |
| exponentially modified normal | without the normal limit at an infinite rate | the values |
| exponentially modified normal | `log lambda` left out of the scaled form | the values; the partials; Stan Math's values; Stan Math's values through the laws |
| skew normal | the sign of the shape | the values; the partials; Stan Math's values; Stan Math's values through the laws |
| skew normal | without `log omega` | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| skew normal | a quotient beyond the doubles not caught | a variate beyond the doubles |
| inverse gamma | `alpha - 1` for `alpha + 1` | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| inverse gamma | zero in the support | the edges of the supports |
| chi-square | at zero with two degrees of freedom, `-Inf` | the edges of the supports |
| chi-square | at zero below two degrees of freedom, `-Inf` | the edges of the supports |
| chi-square | without `(nu/2) log 2` | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| inverse chi-square | `1/x` for `1/(2x)` | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| scaled inverse chi-square | `sigma²` formed before the division | the values |
| scaled inverse chi-square | `nu log sigma` halved | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| Weibull | the sign of the exponent | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| Weibull | at zero with a shape of 1, `-Inf` | the edges of the supports |
| Weibull | at zero below a shape of 1, the formula | the edges of the supports |
| Fréchet | `alpha - 1` for `alpha + 1` | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| Rayleigh | without the second `log sigma` | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| Rayleigh | zero in the support | none: see below |
| log-logistic | the denominator not squared | the values; the partials; Stan Math's values; Stan Math's values through the laws |
| log-logistic | at zero with a shape of 1, `-Inf` | the edges of the supports |
| Pareto | the lower bound outside the support | the edges of the supports; the identities between families |
| Pareto | `log yMin` for `log x` in the first term | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| Pareto type 2 | `alpha` for `alpha + 1` | the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| Pareto type 2 | the location outside the support | the edges of the supports; the identities between families |
| beta proportion | the two shapes exchanged | the edges of the supports; the identities between families; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| beta proportion | a mean of 1 accepted | an invalid parameter; totality, two parameters |
| von Mises | without the factor 2 on `sin²` | the von Mises period and its uniform limit; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| von Mises | a negative concentration accepted | an invalid parameter |
| von Mises | the half angle not halved | the von Mises period and its uniform limit; the values; the partials; Stan Math's values; Stan Math's values through the laws |
| the logarithm of a quotient | always the logarithm of the quotient | the values |
| the logarithm of a quotient | always the difference of the logarithms | the identities between families |
| the logarithm of a quotient | a subnormal quotient kept | the values |
| the logarithm of a quotient | the sign of its partial in the scale | the partials; central differences |
| the logarithm of one plus a quotient | always `log1p` of the quotient | the values |
| the logarithm of one plus a quotient | its partial in the scale as `-excess / scale²` | the partials; central differences |
| the logarithm of one plus a quotient | its partial in the excess as `1 / scale` | the partials; central differences |
| logErfc on the tape | the partial not asked for | the partials; central differences |
| the scaled log I0 on the tape | its slope negated | the von Mises period and its uniform limit; the partials; central differences |
| Uniform | the variance over 6 | the moments |
| Uniform | the generator on half the width | the draws' moments; the draws' cells |
| Uniform | equal bounds accepted | the refusals by name |
| BetaProportion | the variance over `kappa` | the moments |
| BetaProportion | the generator's shapes exchanged | the draws' moments; the draws' cells |
| BetaProportion | a mean in [0, 1] accepted | the refusals by name; Stan Math's invalid parameters |
| DoubleExponential | the variance `sigma²` | the moments |
| DoubleExponential | the generator's upper half like the lower | the draws' moments; the draws' cells |
| SkewDoubleExponential | the mean's sign | the moments |
| SkewDoubleExponential | the variance without `1 - 2 tau (1 - tau)` | the moments |
| SkewDoubleExponential | the generator's two rates exchanged | the draws' moments; the draws' cells |
| Gumbel | the mean without Euler's constant | the moments |
| Gumbel | the variance over 3 | the moments |
| Gumbel | the generator reflected | the draws' moments; the draws' cells |
| ExpModNormal | the mean `mu + lambda` | the moments |
| ExpModNormal | the variance without the exponential's | the moments |
| ExpModNormal | the generator's exponential subtracted | the draws' moments; the draws' cells |
| SkewNormal | `delta` as `alpha / (1 + alpha²)` | the moments; the draws' moments; the draws' cells |
| SkewNormal | the variance without the factor 2 | the moments |
| SkewNormal | the generator without the absolute value | the draws' moments; the draws' cells |
| SkewNormal | the generator's second weight `1 - delta` | the draws' moments; the draws' cells |
| InvGamma | the mean `beta / alpha` | the moments |
| InvGamma | the variance NaN between shapes 1 and 2 | the moments of a heavy tail |
| InvGamma | the generator `g / beta` | the draws' moments; the draws' cells |
| ChiSquare | the variance `nu` | the moments |
| ChiSquare | the generator's shape `nu` | the draws' moments; the draws' cells |
| InvChiSquare | the mean `1 / nu` | the moments |
| InvChiSquare | the generator `1 / g` | the draws' moments; the draws' cells |
| ScaledInvChiSquare | the variance over `nu - 2` | the moments |
| ScaledInvChiSquare | the generator with `sigma` once | the draws' moments; the draws' cells |
| Weibull | the mean's gamma at `1/alpha` | the moments |
| Weibull | the generator's exponent `alpha` | the draws' moments; the draws' cells |
| Frechet | the variance finite from a shape of 1 | the moments of a heavy tail |
| Frechet | the generator's exponent positive | the draws' moments; the draws' cells |
| Rayleigh | the mean `sigma sqrt(pi)` | the moments |
| Rayleigh | the generator without the factor 2 | the draws' moments; the draws' cells |
| LogLogistic | the mean without the sine | the moments |
| LogLogistic | the generator without the shape | the draws' moments; the draws' cells |
| ParetoType1 | the variance with `alpha - 1` once | the moments |
| ParetoType1 | the generator's exponent positive | the draws' moments; the draws' cells; the draws' support |
| ParetoType2 | the mean without the location | the moments |
| ParetoType2 | the generator by `exp`, not `expm1` | the draws' moments; the draws' cells |
| ParetoType2 | an infinite location accepted | the refusals by name |
| VonMises | the centre as `mu` | the von Mises draws |
| VonMises | the mean cosine as the circular variance | the von Mises draws; the circular variance's digits |
| VonMises | the circular variance's sign | the von Mises draws; the circular variance's digits |
| VonMises | the envelope's parameter with `r - sqrt(2r)` under it | none: see below |
| VonMises | the envelope's `r` without the 1 | none: see below |
| VonMises | every proposal accepted | the von Mises draws |
| VonMises | only the quick acceptance | the von Mises draws |
| VonMises | one side of the centre only | the von Mises draws |
| VonMises | uniform below a concentration of 1 | the von Mises draws |
| VonMises | a negative concentration accepted | the refusals by name; Stan Math's invalid parameters |
| the open unit interval | closed above | the refusals by name; Stan Math's invalid parameters |
| Euler's constant | to four digits | the moments |

The four that stand change no value that a test could hold:

- **The double exponential, with an infinite variate not refused.** The line is the rule's own,
  the same in all eighteen densities. In this one the arithmetic below it reaches `-Inf` by
  itself. It does change the gradient there, from zeros to `1/sigma` and `+Inf`, and D-33 states
  no gradient where there is no density.
- **The Rayleigh, with zero in the support.** At 0 the logarithm of `x / sigma` is `-Inf`, as
  the line says.
- **The von Mises envelope with `r - sqrt(2r)` under the fraction.** That is `1/rho` for `rho`,
  and the envelope's `s = (1 + rho²) / (2 rho)` is the same number for both.
- **The von Mises envelope's `r` without the 1.** It is another envelope. The acceptance test is
  exact for any of them, and only the number of proposals changes. The million draws of the slow
  suite, at each of the five concentrations, were taken under this mutation and pass.

`scripts/check-unique-names.py` was broken the other way round: run on the tree as it was before
the law was renamed, it exits 1 and names `bayes4s.Pareto` with both files.

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices` passes
with 803 tests, 40 of them new: 34 in the three suites of the continuous families, five on
`log erfc` and `log erfcx`, and one on `log I_0(z) - z`. `GITHUB_ACTIONS=true sbt Test/compile`
passes, as CI compiles it. `sbt slow:test` passes with 39, two of them new. `docs/mdoc` and `doc`
compile every example. The first `doc` ended in `OutOfMemoryError`, in a build server that had
just hosted the whole suite and the slow suites; taken again it passed. The nine scripts pass,
`check-unique-names.py` among them, and `check-stan-coverage.py` counts 214 names here, 262
planned and 108 out of scope. The register of local mutation still counts 31 sites: the new code
mutates nothing.

Both generators, run whole, reproduce the committed files byte for byte:
`continuous_families.json`, with 243 points, 41 laws and seven von Mises laws, and
`distributions.json`, with 33 laws, 373 valid cases and 708 invalid arguments.

The densities, the laws and five functions of `Special` and `Bessel` are new members. One
existing function was touched: the body of `LogDensity.beta` moved into a private function that
`betaProportion` shares, with the same operations in the same order. No existing value, gradient
or draw can have moved, so the harness of D-174 and the benchmarks were not rerun for this part.
`NOTICE` lists the two files that follow Stan Math: `Circular.scala` for the generator of
`von_mises_rng.hpp`, and `LogDensity.scala` for the derivative at the corner of the two double
exponentials. The mutation script and the suite that measured the figures above are not
committed.

## Mirroring Stan, phase 3 part 2 — the ten discrete families (D-188)

Ten of Stan's families gain a mass on the tape, a law and a generator: `bernoulli`,
`neg_binomial_2_log`, `categorical`, `categorical_logit`, `discrete_range`, `hypergeometric`,
`ordered_probit`, `poisson_binomial`, `beta_neg_binomial` and `yule_simon`. With them phase 3 is
complete. Every one is held to a reference that is not this library.

| What | Independent reference | Held to |
|---|---|---|
| every mass, at 289 points: ordinary ones, the edges of each support, probabilities of 0 and of 1, parameters from 1e-200 to 1e100, a population of four billion, cut points 1e-12 apart and 38 scales from the location; 124 of them drawn by a seeded generator | mpmath at 50 digits, and at more where the terms cancel, each mass the sum of the terms of its definition (`reference/build_discrete_family_fixtures.py`) | `64 u` of what the terms weigh and of what a rounding of each argument does, plus eight subnormal spacings; a Poisson binomial of `N` trials `3 N u` more (D-181, D-188) |
| every partial derivative: 1303 of them, at the 257 points of the eight masses that have a real argument | mpmath's `diff` of the same sum, at two steps that agree to 1e-24 | `256 u` of the partial and of the mass's weight over the argument; a Poisson binomial `8 N u` more of what its two sums weigh |
| the tape's value and gradient | `Double`'s bits at every point; central differences to 1e-7 where every argument is between 0.05 and 20 and two steps agree, at three points or more of each of the eight masses | the dual-number oracle is asserted to agree to 1e-12 and agrees to the bit: six of the masses are one node, whose partials the oracle reads as the tape does, so for those it checks the hook and not the formula |
| the 11 values Stan Math's tests assert for these families that the fixture did not yet cover, and the values of its unit tests of `categorical`, `poisson_binomial` and `ordered_probit` | Stan Math (`distributions.json`, and the three test files named in the suite) | 1e-12 relative, and the digits a unit test prints |
| the 15 invalid parameters and 5 counts outside a support that Stan Math's tests reject for them | Stan Math | `NaN` from the mass and `Left` naming the parameter from the law; `-Inf` for a count |
| the mean and variance of the 24 laws that count something, the infinite and the undefined ones included | mpmath: the closed form, asserted there to agree to 1e-25 with the sum of the mass over the support | 1e-12 relative; `+Inf` and `NaN` exactly |
| each generator, at 100 000 draws for each of 32 laws | the same means and variances; cells that hold a hundredth of the probability or more, from sums of the same mass | the mean and the variance within 4 standard errors, the variance's from the sample's fourth moment (D-22), three laws of a heavy tail by their cells alone; a chi-squared on the cells below its 0.1 % point; no draw without a mass |
| the same generators at a million draws: twelve laws of the seven that count something, and the three laws on categories | each law's own moments and masses, held above to mpmath | 4 standard errors, for the moments and for each category's share (`LawSamplingSlowSuite`) |
| the conventions: an invalid parameter, a count outside the support, both at once, the outcome that is certain, equal cut points, a moment that is infinite or undefined, a draw beyond the largest `Int`, a law of one outcome, a range over every `Int` | the rules themselves | exact (`DiscreteConventionsSuite`, `DiscreteLawsSuite`) |
| eleven identities: a Bernoulli is a binomial of one trial, trials of one probability are a binomial up to 3000 of them, a negative binomial of a log mean is the one of the mean, a hypergeometric count reads the same from either colour, a beta negative binomial of `r = 1` and `beta = 1` is a Yule–Simon law less one, and six more | the other mass, validated in phase 1 or above; the sum of a law's masses, which is 1; the sum of the ordered probit's partials, which is 0 | a few `u` of the larger value, stated with each |
| four partials of the beta negative binomial that are 1e-10 of any of their four digammas | mpmath at 80 digits: the four digammas, and `diff` of the mass's definition, which agree to 1e-30 | `16 u` of the partial itself |
| totality: every mass on `Double` and on the tape at arbitrary doubles and integers, the awkward ones included | the rule: `NaN` exactly where a parameter is invalid, `-Inf` exactly outside the support, and no `NaN` partial of a finite mass | ScalaCheck, exact; one exception is stated in the property (below) |
| `Special.lbetaWide` at 33 pairs, one argument up to 1e100 times the other; below 20, and at what is not two positive numbers | mpmath at 50 digits; `lbeta`, and the rule | `16 u` of the value and of the smaller argument; `lbeta`'s bits; `NaN`, and `-Inf` at an infinity (`SpecialFunctionsSuite`) |
| `Sampling.poisson` and `Batch.poisson` at an infinite mean | the rule: the largest `Int` | exact, on both paths (`BatchSuite`) |

**How close.** In units of roundoff of what each bound is stated of:

- The values are within 4.71, where the bound allows 64, for nine of the ten masses: the
  Yule–Simon at `(17 | 0.3)`. `bernoulli` and `categorical` are the reference to the bit. The
  Poisson binomial is within 11.3, at 60 successes of 120 trials, where its bound allows 64 and
  three roundings a trial; at its worst it uses 7.8 % of its bound.
- The partials are within 2.92, where the bound allows 256, for seven of the eight masses. The
  eighth is the ordered probit, at 27.8: its partial in the upper cut point at
  `(2 | 0.3, -9, 9)`, a category that holds all the mass but 1.7e-18. The partial is 1.5e-17, the
  normal density 8.7 scales out, and it is right to 6e-15 of itself: the rounding of the
  exponent, -37.8, that the density is `exp` of.
- The tape and the dual-number oracle give the same double for every partial.

**What the drawn points found.** A point someone writes is a point that someone thought of. 124
of the 289 were drawn by a seeded generator over ranges written in the script, and at six of
them a value missed its bound, by 1e-12 of itself: four of the beta negative binomial, one of
the negative binomial and one of the Yule–Simon. The cause was `Special.lbeta`, where both
arguments are above 20 and one is many times the other: `lbeta(64, 4.4e8)` is 7.2e-9 from its
value. The new masses take `Special.lbetaWide`, which is held to mpmath at 33 such pairs.
`lbeta` is not touched (next paragraph), and what it does to the two existing negative binomial
masses is measured in D-188: `negativeBinomial2(19 | 30, phi)` is 1.6e-6 from its value at a
dispersion of 1e12, 0.016 at 1e15, **+6.76 at 1e17 and `+Inf` at 1e20**, where the value is
-4.717. Below a count of 19 it is right. That is reported and not fixed: it moves the numbers
of existing models, and is the maintainer's to decide.

**Nothing that existed moved.** The compiled classes of the core, `ad` and distributions
modules were compared with those of the commit before, method by method and instruction by
instruction, from `javap -c`, with the numbers the compiler gives to lambdas set aside and the
renamed private object read under its old name. Of the 4699 methods of that commit, 4693 are
the same instructions. The six others are what this part set out to change: `Sampling.poisson`
and the Poisson draw of `Batch`, which have one more branch, for an infinite mean, and the
constructor, `logMass`, `sample` and one lambda of `Categorical`. `Special.lbeta`, the ordered
logistic and every mass that existed are among the 4693. The Poisson counts drawn at 40 000
means between 1e-3 and 1e12, on the `State` path and on the batch path, are the bits they were:
a test that prints a digest of them was run in a clone of that commit and in this tree. Neither
the comparison nor that test is committed; both compare the library with itself.

A first form of `lbetaWide` shared one inlined body with `lbeta`. `lbeta` then returned the same
bits at 400 000 pairs, by the same kind of digest, and this comparison showed that its compiled
code had nonetheless changed, by three accessors. `lbeta` was put back as it was and `lbetaWide`
given the one branch of its own.

**What a property found.** The property that no partial of a finite mass is `NaN` failed at
`beta_neg_binomial(2 | 8.78e9, 4.9e-324, 1.0e-320)`: a partial there is four digammas, three
with a pole, and the poles were infinities. Eleven reference points were then written where one
parameter is far below another and both far below 1, before the code was touched. Seven
partials missed their bound, one infinite and six wrong from their seventh digit to their
eleventh. The poles are now taken out of the digammas and written as shares of one sign where
the parameter is not above the nearer of its increments. The eleven points pass, with the
tolerance they had.

**A limit that no suite holds.** Where the parameter is above the nearer increment the shares
are a difference, and on a surface it is nothing. Three points were measured there and are in
no suite: `beta_neg_binomial(3 | 2e-6, 3e-6, 4.5e-6)` in `alpha`, 2.3e-11 from -1.50 where
D-181's bound allows 1.2e-12; `(6 | 5e-10, 1.0000001e-9, 2e-9)` in `alpha`, 4.0e-9 from -46.7
where it allows 3.2e-12; and `neg_binomial_2_log(3 | log 2e-8, 1.00000001e-8)` in `phi`, 8.8e-9
from 0.40 where it allows 1.1e-12. Each is right to what a rounding of its parameter moves it
by. Holding them would take either a list of partials held to their terms, as D-187 has one,
or a difference formed in twice the precision. Neither was done: the first is an exception to a
tolerance, and D-188 leaves both to the maintainer.

**The exception the property of totality states.** A valid parameter and a count inside the
support give a number or `-Inf`, with one exception written into the property: the beta
negative binomial where the sum of its three parameters is not a double, which is `NaN`. The
property first said that such a mass is at most 0. That was more than the mass keeps where one
parameter is 2^53 times another: `(1 | 1e300, 1e299, 5e9)` is 0 where the mass is -1.2e10,
inside D-181's bound, which is stated of terms of 3.4e299. The clause was narrowed to what
holds, and D-188 lists the three limits.

**The reference's own errors.** Two values of the first reference were rounding and nothing
else: `beta_neg_binomial(2 | 1e100, 1e100, 1)` was 6.5e48 where the mass is -2.08, and
`(0 | 1e-100, 5, 2)` was -1.6e-49 where it is -3.7e-101. Fifty digits of terms of 1e100 leave
none of their sum. Both passed, since the bound is stated of the terms. The generator now takes
a sum at as many more digits as its terms lose in cancelling, and no other value of the file
moved.

**SciPy**, compared at generation time and not trusted, returns no number at thirty points
where the mass has one, 27 of them of the beta negative binomial. Where it returns one it is
within 3e-16 for the Bernoulli, the discrete range and the Poisson binomial, 6e-10 for the
hypergeometric, 3e-7 for the Yule–Simon, 5 % for the negative binomial of a log mean, and up to
13 times the value away for the beta negative binomial. Of Stan Math's 123 values it confirms
120: `betanbinom.logpmf(10, 5.5, 2.5, 0.5)` is `nan`, where Stan asserts -5.166741878823932 and
mpmath agrees.

### Mutations (6.6)

Each was applied, the suites run, and the change reverted, by a script, in copies of the tree:
`SpecialFunctionsSuite`, `BatchSuite` and every suite of the distributions module. 131 of the
133 were caught.

The first run was of 131 and caught 120. Nine of the eleven that stood were gaps in what was
held:

- **A beta function the hypergeometric never met.** Its binomial coefficients through `lbeta`
  stood: no point drew twenty or more out of a population of a billion, where `lbeta` loses its
  digits. Three such points were added.
- **A recurrence too short to overflow.** A Poisson binomial whose rows are never brought back
  between 1 and 2 stood. The longest vector held was 200 trials, and a mantissa lasts about a
  thousand steps. The identity with the binomial now goes to 3000 trials, where the middle
  count at a probability of 0.9 has a mass of 1e-667.
- **A bound that does not see a small partial.** The beta negative binomial's digammas, paired
  without looking for the nearer of the two increments, stood. A partial that is 1e-10 of its
  digammas then keeps six digits, and D-181's bound, stated of the mass's weight, allows that.
  Four such partials are now held to `16 u` of themselves, against mpmath.
- **A generator that would start at nothing.** The hypergeometric generator walking up from the
  smallest count stood, where D-188 says the walk must start at the mode. No law of the
  reference had a smallest count whose mass is below the doubles. One was added, 5000 drawn
  from 100 000 of each colour, where that mass is 1e-1533.
- **The cumulative probabilities.** Left undivided by their sum, they stood: nothing asked for
  the last to be 1. A test of them does, with ten tenths, which add up to a rounding less.
- **A negative probability in a sum of 1.** The categorical's refusal of one stood, since the
  one vector that had a negative probability also had one above 1. `(0.6, -0.1, 0.5)` was added.
- **A count of 0.** A `beta` of 0 accepted by the beta negative binomial stood: at the count the
  test used, the arithmetic reaches `NaN` by itself. At a count of 0 it reaches 0 and `-Inf`,
  and two cases there were added.
- **The sum of two `Int`s.** A discrete range's mean, summed in `Int`, stood. A range next to
  the largest integer and the range over all of them are now held.
- **A mutation that changed nothing that was asked.** The beta negative binomial's mean made
  finite between an `alpha` of 0.5 and 1 stood, the test asking at 0.5 and at 1 alone. It now
  asks at 0.75 as well, of that law and of the Yule–Simon.

The eleven were run again on the tree with those tests and points. A row marked as of the
second run is one of the nine. `lbetaWide` was then given a branch of its own in place of a body
shared with `lbeta` (above), and its three rows, the first three of the table, were run on that
form: two of them are new, for the two conditions under which it calls `lbeta`.

| Component | Mutation | Caught by |
|---|---|---|
| `lbetaWide` | the share as `lbeta` takes it | `lbetaWide` against mpmath |
| `lbetaWide` | its own branch below the threshold too | `lbetaWide` against `lbeta` |
| `lbetaWide` | an infinite argument not handed to `lbeta` | `lbetaWide` at its edges |
| the rising factorial | through `lbeta`, not `lbetaWide` | the values; totality |
| the rising factorial | without `log(k + a)` | the identities between families; the values; central differences; Stan Math's values |
| the binomial coefficient | without `log(n + 1)` | the identities between families; the masses' sum; the values; the draws' moments; the draws' cells; Stan Math's values |
| the binomial coefficient | through `lbeta`, not `lbetaWide` | the values (second run) |
| bernoulli | the two outcomes exchanged | a count outside the support; the certain outcome; the identities between families; the values; the partials; Stan Math's values |
| bernoulli | a failure as `log(1 - theta)` | the identities between families; the values |
| bernoulli | an outcome of 2 is `NaN` | a count outside the support; Stan Math's variates; totality; Stan Math's variates through the laws |
| bernoulli | a probability of 1.5 accepted | an invalid parameter; Stan Math's invalid parameters; totality |
| neg_binomial_2_log | the sign of `k log1p(phi / mu)` | the identities between families; the values; central differences; Stan Math's values; totality |
| neg_binomial_2_log | `log1p(mu / phi)` once, not `phi` times | the identities between families; the values; central differences; Stan Math's values |
| neg_binomial_2_log | the partial in `eta` without the dispersion's term | the partials; central differences |
| neg_binomial_2_log | the partial in `phi`: `k`, not `k - 1`, in the pole | the partials; central differences |
| neg_binomial_2_log | the partial in `phi` without the mean's share | the partials; central differences |
| neg_binomial_2_log | the partial in `phi` at a count of 0 without the mean's share | the partials; central differences |
| neg_binomial_2_log | `log1p(mu / phi)` from the quotient where the mean is not a double | the values; the partials |
| neg_binomial_2_log | `log1p(phi / mu)` from the quotient where the mean is not a double | the values |
| neg_binomial_2_log | the mean's share as `up / (1 + up)` at every ratio | the partials; totality |
| neg_binomial_2_log | a negative count is `NaN` | a count outside the support; Stan Math's variates; totality; Stan Math's variates through the laws |
| neg_binomial_2_log | an infinite log mean accepted | an invalid parameter; totality |
| neg_binomial_2_log | a dispersion of 0 accepted | totality |
| categorical | categories from 0 | a count outside the support; the certain outcome; the identities between families; Stan Math's unit tests; categories from 1 to K; the values; the partials; the oracle; the draws' support; the earlier test of `Categorical` |
| categorical | probabilities that sum to 1.2 accepted | an invalid parameter |
| categorical | a negative probability accepted | an invalid parameter (second run) |
| categorical_logit | the value by `log(others)`, not `log1p` | the certain outcome; the identities between families; the masses' sum; the values; central differences; totality |
| categorical_logit | another category's partial positive | the partials; central differences |
| categorical_logit | the largest category's own partial as `(total - 1) / total` | the partials |
| categorical_logit | the largest log odds not looked for | the identities between families; the values; the partials |
| categorical_logit | an infinite log odds accepted | an invalid parameter; totality |
| categorical_logit | the categories counted from the last | the identities between families; the values; the partials; the draws' moments; the draws' cells |
| discrete_range | the width without the 1 | the certain outcome; the masses' sum; the values; the oracle; Stan Math's values; totality |
| discrete_range | the width in `Int` | the values; totality |
| discrete_range | the upper bound outside the support | the certain outcome; the masses' sum; the values; the draws' support; the oracle; Stan Math's values |
| discrete_range | equal bounds refused | the certain outcome; the values; the oracle; Stan Math's values; totality |
| hypergeometric | the third coefficient added | the certain outcome; the identities between families; the masses' sum; the values; the draws' moments; the draws' cells; Stan Math's values; totality |
| hypergeometric | more failures drawn than there are, left in the support | a count outside the support; the masses' sum; totality |
| hypergeometric | more draws than items accepted | an invalid parameter; totality |
| hypergeometric | the items summed in `Int` | the values; totality |
| poisson_binomial | a count above the trials is `NaN` | a count outside the support |
| poisson_binomial | a probability above 1 accepted | an invalid parameter; totality |
| poisson_binomial | read from the other end, the hits not exchanged with the misses | the certain outcome; the masses' sum; Stan Math's unit tests; the values; the partials; the draws' support |
| poisson_binomial | never read from the other end | none: see below |
| poisson_binomial | the partials' sign, read from the other end | the partials; central differences |
| poisson_binomial | the partial as the lower count's share alone | the partials at a probability of 0 and of 1; the partials; central differences |
| poisson_binomial | a row never renormalised | trials of one probability (second run) |
| poisson_binomial | the logarithm without the exponent | trials of one probability; the masses' sum; Stan Math's unit tests; the values |
| beta_neg_binomial | the poles left in the digammas below 1 | the partials; totality |
| beta_neg_binomial | the poles in the form for `x > near`, at every `x` | the partials |
| beta_neg_binomial | the poles in the form for `x <= near`, at every `x` | the partials |
| beta_neg_binomial | the nearer of the two not looked for | the digits of a small partial (second run) |
| beta_neg_binomial | the last digamma without the fourth term | the partials; central differences |
| beta_neg_binomial | the first beta function through `lbeta` | the values |
| beta_neg_binomial | the second beta function of `r` and `beta` | the identities between families; the values; central differences; Stan Math's values |
| beta_neg_binomial | the rising factorial of `alpha` | the identities between families; the values; central differences; Stan Math's values |
| beta_neg_binomial | the partial in `r` with `beta` for `alpha` | the partials; central differences |
| beta_neg_binomial | the partial in `alpha` with the count for `beta` | the partials; central differences |
| beta_neg_binomial | the partial in `beta` with `r` for the count | the partials; central differences |
| beta_neg_binomial | a negative count is `NaN` | a count outside the support; Stan Math's variates; Stan Math's variates through the laws |
| beta_neg_binomial | a `beta` of 0 accepted | an invalid parameter (second run) |
| yule_simon | the slope without `1 / (alpha + 1)` | the partials; central differences |
| yule_simon | the digamma difference over `k`, not `k - 1` | the partials; central differences |
| yule_simon | the beta function at `alpha`, not `alpha + 1` | the identities between families; the values; central differences; Stan Math's values |
| yule_simon | through `lbeta`, not `lbetaWide` | the values |
| yule_simon | without `log alpha` | the identities between families; the values; central differences; Stan Math's values |
| yule_simon | a count of 0 in the support | a count outside the support; Stan Math's variates; totality; Stan Math's variates through the laws |
| ordered_probit | the first category's two slopes of one sign | the partials' sum; the partials; central differences |
| ordered_probit | the last category taken from below its cut point | equal cut points; the masses' sum; Stan Math's unit tests; the values; the partials; central differences; the draws' moments; the draws' cells |
| ordered_probit | the two cut points' partials exchanged | the partials; central differences |
| ordered_probit | the interval's width taken from the two ends | the values; the partials |
| ordered_probit | never the narrow form | the values; the partials |
| ordered_probit | the narrow form up to a half-width of 2 | the values; the partials |
| ordered_probit | four terms of the narrow form's series | the values; the partials |
| ordered_probit | the narrow form without its series | the values |
| ordered_probit | the narrow form's two ends exchanged | the partials' sum; the partials |
| ordered_probit | the narrow form's slope in the location as `m` | the partials' sum; the partials |
| ordered_probit | in a tail, the bracket without the decay | equal cut points; the masses' sum; Stan Math's unit tests; the values; the partials; central differences; the draws' moments; the draws' cells |
| ordered_probit | in a tail, the lower end's slope positive | the partials' sum; the partials; central differences |
| ordered_probit | astride 0, the upper end's slope negative | the partials' sum; the partials; central differences |
| ordered_probit | astride 0, the mass from the two tails at every mass | none: see below |
| ordered_probit | the mirror image with its two ends not exchanged | the partials; central differences |
| ordered_probit | above 0, not read as its mirror image | the values; the partials |
| ordered_probit | the lower tail by `log(Phi)` | Stan Math's unit tests; the values |
| ordered_probit | the slope above 0 as the density | the partials |
| ordered_probit | a category above the last is `NaN` | a count outside the support; totality |
| `Sampling.poisson` | 0 at an infinite mean | the Poisson count at an infinite mean |
| `Batch.poisson` | 0 at an infinite mean | the Poisson count at an infinite mean |
| `Sampling.logGamma` | below a shape of 1, the uniform's logarithm not divided by the shape | the draws' moments; the draws' cells; a draw beyond the largest `Int` |
| `Sampling.logGamma` | below a shape of 1, the shape raised by 2 | the draws' moments; the draws' cells |
| `Sampling.logGamma` | at a shape of 1 and above, the draw and not its logarithm | the draws' moments; the draws' cells |
| Bernoulli | the variance `p (1 + p)` | the moments |
| Bernoulli | the generator's two outcomes exchanged | the draws' moments; the draws' cells; a law of one outcome |
| Bernoulli | a probability of 1 refused | the law's mass, to the bit; a law of one outcome; the refusals by name |
| NegBinomial2Log | the variance `mu + mu / phi` | the moments |
| NegBinomial2Log | the generator's mean without the dispersion | the draws' moments; the draws' cells |
| NegBinomial2Log | a negative log mean refused | the law's mass, to the bit; which laws have moments; the moments; the draws' moments; the draws' cells; the cells' probability; the draws' support; a draw beyond the largest `Int`; the refusals by name; Stan Math's values |
| DiscreteRange | the variance `n² / 12` | the moments |
| DiscreteRange | the mean summed in `Int` | a range next to the largest `Int` (second run) |
| DiscreteRange | the generator one above | the draws' moments; the draws' cells; the draws' support; a law of one outcome |
| DiscreteRange | the generator's offset not held to the width | the draws' moments; the draws' cells; the draws' support; a law of one outcome |
| DiscreteRange | equal bounds refused | the law's mass, to the bit; a law of one outcome; Stan Math's values |
| Hypergeometric | the mean by the failures | the moments |
| Hypergeometric | the variance without the correction for a finite population | the moments |
| Hypergeometric | the generator's ratio upward with one draw more | the draws' moments; the draws' cells |
| Hypergeometric | the generator's ratio downward with one success fewer | the draws' moments; the draws' cells |
| Hypergeometric | the generator never below its mode | the draws' moments; the draws' cells |
| Hypergeometric | the generator's walk from the lowest count | the draws' moments; the draws' cells (second run) |
| Hypergeometric | more draws than items accepted | the refusals by name |
| PoissonBinomial | the variance as the mean | the moments |
| PoissonBinomial | the generator counts the misses | the draws' moments; the draws' cells; a law of one outcome |
| PoissonBinomial | a probability above 1 accepted | the refusals by name |
| BetaNegBinomial | the mean over `alpha` | the moments |
| BetaNegBinomial | the mean finite at an `alpha` between 0.5 and 1 | the moments of a heavy tail (second run) |
| BetaNegBinomial | the variance with `alpha - 1` once | the moments |
| BetaNegBinomial | the variance infinite where there is no mean | the moments of a heavy tail |
| BetaNegBinomial | the generator's odds multiplied | the draws' moments; the draws' cells; a draw beyond the largest `Int` |
| BetaNegBinomial | the generator's `alpha` and `beta` exchanged | the draws' moments; the draws' cells; a draw beyond the largest `Int` |
| BetaNegBinomial | an `r` of 0 accepted | the refusals by name; Stan Math's invalid parameters, by name |
| YuleSimon | the mean `alpha / (alpha + 1)` | the moments |
| YuleSimon | the variance with `alpha` once | the moments |
| YuleSimon | the generator's rate without `alpha` | the draws' moments; the draws' cells; a draw beyond the largest `Int` |
| YuleSimon | the generator from 0 | the draws' moments; the draws' cells; the draws' support |
| YuleSimon | the generator's success for its failure | the draws' moments; the draws' cells; a draw beyond the largest `Int` |
| YuleSimon | an `alpha` of 0 accepted | the refusals by name; Stan Math's invalid parameters, by name |
| Categorical | the generator from 0 | categories from 1 to K; the draws' moments; the draws' cells; the draws' support; a law of one outcome; the earlier test of `Categorical` |
| CategoricalLogit | the generator from 0 | the draws' moments; the draws' cells; the draws' support |
| CategoricalLogit | the generator's masses of the category before | the draws' moments; the draws' cells |
| CategoricalLogit | an infinite log odds accepted | the refusals by name |
| OrderedProbit | the generator from 0 | the draws' moments; the draws' cells; the draws' support |
| OrderedProbit | equal cut points accepted | the refusals by name |
| OrderedProbit | no cut point accepted | the refusals by name |
| the cumulative masses | not divided by their sum | the cumulative probabilities' end (second run) |

The two that stand change no value that a test could hold:

- **The Poisson binomial, never read from the other end.** Counting the failures where they
  are the fewer is the same sum over fewer columns. It changes what an evaluation costs, and the
  value by a rounding.
- **The ordered probit astride 0, its mass taken from the two tails at every mass.** An
  interval that reaches this form is at least a half wide and holds 0, so it has 0.19 of the
  mass or more, and one less the two tails loses three bits at most: inside the bound either
  way. The other form, from two error functions, is those three bits.

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices
githubWorkflowCheck` passes with 854 tests, 51 of them new: 44 in the three suites of the
discrete families, three properties of totality, three on `lbetaWide` and one on the Poisson
generators at an infinite mean. `GITHUB_ACTIONS=true sbt Test/compile` passes, as CI compiles it.
`sbt slow:test` passes with 41, two of them new. `docs/mdoc` and `doc` compile every example.
The nine scripts pass: `check-stan-coverage.py` counts 233 names here, 243 planned and 108 out of
scope, and `check-unique-names.py` 406 top-level names in 223 files. Both reference files are
reproduced byte for byte by their generators, `discrete_families.json` and `distributions.json`,
the second from Stan Math at `dc66941`. The register of local mutation still counts 31 sites: the
new code has no `var` and no `while`, and fills its arrays as D-183's does.

Two things that existed were changed, and the comparison above says nothing else was:
`Categorical` counts from 1, by decision, and `Sampling.poisson` and `Batch.poisson` return the
largest `Int` at an infinite mean. So the harness of D-174 and the benchmarks were not rerun for
this part. `NOTICE` is unchanged: nothing of this part follows a file of Stan Math. The mutation
script, the comparison of the compiled classes, the digest test and the suite that measured the
figures above are not committed.

## `lbeta` as Stan takes it, and `digammaDifference` at the smallest arguments (D-189)

Two functions of the core are changed, on the maintainer's decision of 8 December 2026.
`Special.lbeta` takes the logarithm of the smaller argument's share of the sum as
`log(small / total)`, as Stan Math's `lbeta` does, where it took `log1p(-large / total)`.
`Special.digammaDifference` takes its step as two quotients where the product of its two
arguments is not a normal double. `Special.lbetaWide`, which was that branch of `lbeta`, is
removed.

| What is checked | Against | Tolerance |
|---|---|---|
| `Special.lbeta` at 33 pairs, one argument up to 1e100 times the other | mpmath at 50 digits | `16 u` of the value and of the smaller argument, and the same bits with the arguments exchanged (`SpecialFunctionsSuite`) |
| `Special.lbeta` at what is not two positive numbers | the rule | `NaN`, and `-Inf` at an infinity |
| `Special.digammaDifference` at 40 pairs: twelve of a product that is not a normal double, two of a difference beyond the doubles, five of a negative increment, twelve drawn | mpmath | `64 u` of the value, and `+Inf` where the difference is (`SpecialFunctionsSuite`) |
| `LogMass.negativeBinomial2` and `negativeBinomial` at 84 points each: counts of 5, 19, 40 and 200, means of 0.5, 30 and 5000, dispersions from 1e6 to 1e20, and twelve points drawn, of counts up to 7420 | mpmath, each value asserted equal in the generator to the same mass from its three log-gammas | D-181's bound on a value, `64 u` of what the terms weigh and of what a rounding of each argument does (`DiscreteFamiliesSuite`) |

The tolerances were written before anything was measured: the first is what `lbetaWide` was
held to, the third is D-181's, and the second is from the count of the roundings of a sum of
terms of one sign (D-189).

**The tests came first.** They were written and run on the commit before. 15 of the 33 pairs
failed, 9 of the 40, and 118 of the 168 points: every point of a count of 19 or more but 14.
`lbeta(25.5, 1e100)` was `-Inf`, `digammaDifference(1e-180, 1e-200)` was `+Inf`, and
`negativeBinomial2(19 | 30, 1e20)` was `+Inf`. Before any of them was written, every test and
every slow test of that commit had passed with the change, in a copy: the suites that existed
did not see the loss.

**How close.** In units of roundoff of what each bound is stated of:

| Function | Farthest | Allowed | Where |
|---|---|---|---|
| `lbeta` | 1.78 | 16 | `(208310.6, 26.18)` |
| `digammaDifference` | 1.81 | 64 | `(1, 1e-8)` |
| `negativeBinomial` | 0.93 | 64 | `(40 \| 1e9, 2e9)` |
| `negativeBinomial2` | 1.01 | 64 | `(19 \| 30, 1e12)` |

The largest error of a mass is 2.9e-11, at a count of 7420 whose terms weigh 4.2e5. The two
differences beyond the doubles are `+Inf`.

**Stan Math, compiled and asked.** Stan Math at `dc66941` was compiled with the libraries it
carries and asked for its values at the points of D-188, with mpmath at 120 digits as the
value. It is a measurement and not a reference the suites read: the program is not committed.

- At fifteen points of `neg_binomial_2`, counts of 5, 19 and 40 at a mean of 30 and
  dispersions from 1e9 to 1e20, Stan Math is within 2.2e-13 of the mass. This library was `+Inf`
  at two of them and 11 away at a third, and is now within 2.5e-13.
- At the same fifteen of `neg_binomial`, of a shape and a rate, this library is now within
  2.4e-13. Stan Math is right up to a shape of 1e15 and returns -208.7 for -17.78 at 1e17: it
  adds the count to the shape before taking the coefficient. It is not followed there.
- At the three partials next to a pole that D-188 leaves, Stan Math's error is 2.8e-11, 1.7e-8
  and 3.2e-8, and this library's 2.3e-11, 4.0e-9 and 8.8e-9. At the four partials D-188 holds
  to `16 u`, Stan Math keeps five or six digits.
- A difference of two of Stan Math's digammas is 0 at `(1e-180, 1e-200)`, where the difference
  is 1e160, and keeps eleven digits at `(1e5, 3)`. `digammaDifference` now has both.

**Nothing else moved.** The compiled classes of the core, `ad` and distributions modules were
compared with those of the commit before, method by method and instruction by instruction, as
in D-188. Of the 5204 methods of that commit, 5196 are the same instructions. Six differ:
`Special.lbeta`, the step of `Special.digammaDifference`, and the four of `LogMass` that called
`lbetaWide` and call `lbeta`, which are the two private coefficients, `betaNegativeBinomial` and
`yuleSimon`. The two others are `lbetaWide` and its forwarder, removed.

Where the two functions return what they did was checked by digests of their bits, printed from
a clone of that commit and from the tree: `lbeta` at 400 000 pairs of which one argument is
below 20, in either order, and `digammaDifference` at 480 000 pairs whose product is a normal
double, with arguments from 1e-150 to 1e12 and increments of both signs. The digests are the
same. Neither the comparison nor the digests are committed; both compare the library with
itself.

**What a value moves by.** Where both arguments are 20 or more, `lbeta` moves by at most
5e-17 of the larger: 2.3e-13 below a larger argument of 1e3, 1.8e-10 below 1e6, 5.3e-8 below
1e9 and 5.3e-5 below 1e12, over nine smaller arguments and 400 larger ones a decade. That is
the error it had.

**A limit that is seen and left.** The reference holds the partials of the two masses, and the
suite does not hold the library to them. The partial of `negativeBinomial2` in its dispersion
meets D-181's bound at 2 of the 84 points, and that of `negativeBinomial` in its shape at 3;
the partial in the mean, and in the rate, meets it at all 84. The farthest is 4.9e-15 from a
partial of -1.6e-24. At `(19 | 30, 1e9)` the partial is -5.1e-17, this library returns +1.8e-15
and Stan Math 0; `negativeBinomial2Log` returns -5.0999999e-17. The maintainer left it as it
is: Stan Math subtracts the same two digammas, and the remedy that was tried, in a copy, makes a
gradient through `lbeta` take about twice the time (D-189).

### Mutations (6.6)

Each was applied in a copy of the tree, the tests of the core, `ad` and distributions modules
run, and the change reverted. All four were caught.

| Component | Mutation | Caught by |
|---|---|---|
| `lbeta` | the smaller argument's share as it was, `log1p(-large / total)` | `lbeta` against mpmath; the two negative binomials at a large dispersion; the values of the ten masses of D-188; their totality |
| `digammaDifference` | one quotient whatever the product is | `digammaDifference` against mpmath |
| `digammaDifference` | the two quotients by the argument twice, `d / a / a` | `digammaDifference` against mpmath |
| `digammaDifference` | two quotients only where the product is 0, not where it is subnormal | `digammaDifference` against mpmath |

The last is caught at `(1e-160, 1e-160)` and at `(1e-160, -5e-161)`, where the product is a
subnormal number of twelve bits.

### Still green

`sbt headerCheckAll scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test checkNotices
githubWorkflowCheck` passes with 855 tests, one more than before: the two negative binomials at
a large dispersion. In `SpecialFunctionsSuite` two of the three tests of `lbetaWide` are now of
`lbeta`, the third, which compared the two functions, is gone with `lbetaWide`, and
`digammaDifference` has the first test of its own. `GITHUB_ACTIONS=true sbt Test/compile` passes,
as CI compiles it. `sbt slow:test` passes with 41. `docs/mdoc` and `doc` compile every example.
The nine scripts pass, with the counts of the part before. `discrete_families.json` is
reproduced byte for byte by its generator, and what it held before this change is in it to the
byte. The register of local mutation still counts 31 sites. `NOTICE` lists `Special.scala` for
`lbeta.hpp` as well.

The benchmarks were not rerun: `lbeta` takes one logarithm where it took another, and
`digammaDifference` one comparison more a step. The mutation script, the program that asked
Stan Math, the comparison of the compiled classes and the digests are not committed.
