# Design decisions

One section per decision taken while building the library, in the order they were taken. A
decision is recorded here when it constrains later work: a public signature, a dependency, a
layout, a deviation from what was planned. Where a decision departs from the original design, the
reason is given, so that reversing it is a deliberate act rather than an accident.

This file is the reference for the repository. The planning document that preceded it is not part
of the repository and is never cited from it.

---

## Phase 0 — skeleton

### D-1. Name, licence, native bindings, publishing

- The library is named **bayes4s**: root package `bayes4s`, artefacts `bayes4s-core`,
  `bayes4s-ad`, and so on, and the stress flag `-Dbayes4s.stress=true`.
- It is licensed under **Apache 2.0** (`LICENSE`). The BSD-3-Clause texts of Stan, Stan Math and
  posteriordb sit in `LICENSES/`, because reference data copied from those projects lives in
  `modules/testkit/src/main/resources/reference/` and keeps its own licence.
- **No BridgeStan module, and no native dependency at all in v1.** If the sampler ever falls
  behind, the fallback is `stan-io`: read CmdStan draws and run the predictive simulation, the
  scores and the backtest on them.
- **Publishing is off.** The repository stays private for now, and
  `githubWorkflowPublishTargetBranches := Seq()` is what removes the job: `ci.yml` carries no
  publish job, no Sonatype credentials and no PGP step. sbt-typelevel's `tlCiReleaseBranches` and
  `tlCiReleaseTags` feed into that key, so setting them as well would be dead configuration — sbt
  says as much, through `lintUnused`. There is deliberately no `release.yml` either.

  Turning publishing on later means: confirm the decision, drop that line, set
  `tlCiReleaseBranches := Seq("main")`, pick a group id that matches a verified Sonatype namespace
  (the current `io.github.bayes4s` is a placeholder and has **not** been claimed), fill in
  `developers`, then run `sbt githubWorkflowGenerate` and commit the result.

*Amended by D-179*: every published jar carries `LICENSE`, `NOTICE` and the BSD-3 texts.

### D-2. Dependency versions, checked on 3 November 2026

Every version below was read from Maven Central on that day, not from memory.

| What | Version | Note |
|---|---|---|
| Scala | 3.3.9 | The LTS line. 3.3.9 shipped 2026-10-22, three years after 3.3.0, while 3.7.x stopped at 3.7.4 in November 2025 and 3.8, 3.9 and 3.10 are "Next" releases. Patch releases still arriving on 3.3 is what identifies the LTS. |
| sbt | 1.13.1 | sbt 2.0.x exists, but the whole Typelevel plugin set is still published for the sbt 1.x axis. |
| sbt-typelevel | 0.8.7 | Brings sbt-header, sbt-scalafmt, MiMa, and the CI generator. |
| cats / cats-effect | 2.13.0 / 3.7.1 | |
| fs2 / fs2-data-csv | 3.14.0 / 1.14.1 | `effect` only. |
| circe | 0.14.17 | 0.15.0-M1 is a milestone, not a release. |
| commons-numbers | 1.3 | `-gamma` and `-core`, for `logGamma` and `digamma`. |
| weaver | 0.13.0 | On `org.typelevel`; the old `com.disneystreaming` group is archived. |
| scalafmt-core | 3.11.5 | See D-3. |
| sbt-scalafix / sbt-mdoc / sbt-jmh | 0.14.9 / 2.9.2 / 0.4.8 | |

### D-3. The build needs a JDK >= 23; the artefacts target Java 17

`tlJdkRelease := Some(17)`, so anything published stays usable from Java 17 on. The **build**,
however, needs a newer JDK than that: scalafmt 3.11.5 loads a class compiled for Java 23
(`io.github.alexarchambault.isterminal`, pulled in by the coursier that scalafmt-dynamic uses),
and fails with `UnsupportedClassVersionError` on anything older. CI therefore runs on
**temurin 25**, the current LTS.

The development machine runs **JDK 25.0.5** (Homebrew `openjdk@25`), installed on 4 November
2026 for exactly this reason, and the whole pipeline including `scalafmtCheckAll` runs there.

That formula is keg-only and is not registered with `/usr/libexec/java_home`, so sbt has to be
told where it is:

```
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
```

This deliberately is **not** written into a `.sbtopts`: that path exists on one machine and would
break the Linux runners. On the development machine the export sits in `~/.zshenv`, which zsh
reads for every shell, so sbt finds the right JDK from a script or a hook and not only from an
interactive terminal.

### D-4. `testkit` depends on no bayes4s module

Every module, `core` included, declares `dependsOn(testkit % Test)`. For that to hold without a
dependency cycle, `testkit` itself depends on nothing from this build — only on cats, circe and
weaver. Nothing it currently provides needs a bayes4s type:

- `Reference` loads files and returns `Either`, `Json`, `IArray[Double]`;
- `Approx` and `MonteCarlo` return `weaver.Expectations`.

Generators and oracles that *do* need library types stay in the tests of the module that defines
them and travel with `dependsOn(other % "test->test")`: the `Dual` interpreter in the tests of
`ad`, `TestModels` in the tests of `inference`. The original plan had `testkit` depend on `core`,
which would have made `core`'s own tests a cycle.

### D-5. `Draws` belongs in `core`

`stan-io` parses and renders CmdStan CSV into `Draws`, and `predictive` consumes `Draws`. Keeping
`Draws` in `predictive` would force `stan-io` to depend on it for a plain data type. `Draws` is
therefore a `core` type, and `stan-io` depends on `core` alone.

### D-6. Layout: `modules/<name>`

Each module lives in `modules/<name>` rather than at the top level, so the repository root holds
only build files, documentation and the reference scripts. Reference data consequently sits in
`modules/testkit/src/main/resources/reference/`, and the BSD-3 licence texts that came with it
were moved to `LICENSES/` at the root.

### D-7. The private-term guard uses HMAC, and it is a Python script

The rule is absolute: nothing in this repository relates to the maintainer's employer, sector,
products, clients or data. The automated guard works on digests only, so that the list of terms
never enters the repository. Two deviations from the original design:

1. **HMAC-SHA-256 with a key kept outside the repository**, not a bare SHA-256. A bare SHA-256 of
   ordinary words — a company name, a product, a city — falls to a dictionary attack in seconds,
   so publishing such a file would leak exactly what it is meant to protect. With a key that lives
   only in the maintainer's environment and in a CI secret, the digest file reveals nothing.
2. **Python, not scala-cli.** `scripts/check-private-terms.py`, `scripts/hash-private-terms.py`
   and the shared `scripts/private_terms.py` need no toolchain beyond the Python 3 that is already
   present locally and on the runners. The rule that sbt never launches Python still holds: this
   is a CI step, not an sbt task.

Behaviour, in order of strictness:

- `.private-terms.sha256` absent or empty → the check passes and says nothing is configured. That
  is the state the repository ships in: only the maintainer has the term list.
- digests present, no key → **exit 2**. The check refuses to pass silently when it cannot verify.
- a digest matches → exit 1, naming the file, the line and the first bytes of the digest. Never
  the term: the script does not know it, and the CI log must not carry it.

A single-word line is digested as that word; a multi-word line is digested whole and as pairs of
consecutive words, but not word by word, or an ordinary word of a name ("group", "industries")
would fail CI everywhere. To refuse a single word, give it its own line.

The guard only sees the terms it was given. Human review of every pull request that touches
`docs/` or `examples/` remains the real defence.

### D-8. Slow suites are a configuration, not a tag

`sbt test` must stay fast enough to run on every save. The slow statistical suites — SBC,
posteriordb, parameter recovery — therefore live in their own source directory, `src/slow/scala`
of each module, under an sbt configuration `slow` that extends `Test`:

- `sbt test` compiles and runs `src/test/scala` only;
- `sbt slow:test` runs the slow suites, with `Test`'s classpath available;
- `sbt -Dbayes4s.stress=true slow:test` is what `stress.yml` runs weekly, with fresh seeds and
  more draws.

A separate directory rather than tag filtering: a suite is slow or it is not, and a reader can see
which from the file's path.

### D-9. `Reference` returns `Either`, and quoting non-finite tokens respects strings

`Reference.json` was specified as returning `io.circe.Json` directly. It returns
`Either[Reference.Error, Json]` instead, because errors are values here as everywhere else, and a
missing or malformed reference file must fail a suite with a message that names the file rather
than throw. `Error` is an enum with a `message` method; the suites render it.

The reference files use Python's `Infinity`, `-Infinity` and `NaN`, which JSON does not define.
`Reference.json` quotes those tokens before parsing and `Reference.looseDouble` reads them back as
the IEEE values. The subtlety is that the same words occur **inside** JSON strings — for instance
`"every diagnostic must return NaN"` in `stan/diagnostics/expected.json`. Quoting those would
break the string and the parse. The implementation therefore splits the input on string literals
and rewrites only what lies outside them. `ReferenceSuite` asserts both halves of this, and the
mutation recorded in `docs/validation.md` shows the test that catches it.

### D-10. `GammaPoisson` will live in `distributions`, not `nowcast`

The conjugate Gamma-Poisson update and its negative-binomial predictive are needed from phase 1,
where `worked_examples.json` asserts them, while `nowcast` is not built until phase 9. They are a
property of the distributions, not of the nowcasting model, so `GammaPoisson` goes in
`distributions` and only `GammaPoissonShrinkage` stays in `nowcast`.

### D-11. Everything in the repository is written in English

Code, comments, scaladoc, documentation, scripts, commit messages. The manual is English by
design, and a published library with French comments in its sources would be inconsistent.

### D-12. scalafix runs `DisableSyntax` only, for now

`DisableSyntax` is enabled with `noVars`, `noThrows`, `noNulls`, `noReturns`, `noWhileLoops`,
`noAsInstanceOf`, `noIsInstanceOf` and `noFinalize`, and CI fails on any of them. This is the rule
the design depends on, and it is syntactic, so it works on Scala 3 with no SemanticDB.

`OrganizeImports` is **not** enabled yet: it is a semantic rule, its Scala 3 support depends on
SemanticDB being produced the way it expects, and there is almost no import in the tree to
organise. It is to be enabled in phase 1, when there is real code to check it against.

### D-13. The register of encapsulated local mutation

The one allowed exception to referential transparency is mutation created inside a pure function
that never escapes it. Every such site carries `// scalafix:ok DisableSyntax.var` (or `.while`)
with a sentence of justification, **and** a row below. `scripts/check-mutation-register.py`, run in
CI, fails if the two disagree: an annotation silences the lint, and only the register makes someone
argue the case in prose.

<!-- mutation-register:begin -->

| File | Rule | Sites | Why mutation, and why it cannot escape |
|---|---|---|---|
| `modules/core/src/main/scala/bayes4s/Fft.scala` | `var` | 4 | The stage, block and butterfly indices of an in-place radix-2 transform, and the index of a stage's twiddle factors, computed once per stage into two arrays of the same call (D-174). An immutable butterfly allocates a pair of arrays per stage and per block: for the thousand-draw autocovariance of the diagnostics that is tens of thousands of allocations where two suffice. The arrays are created in `run`, written there, wrapped as `IArray` on the way out, and no two calls share anything. |
| `modules/core/src/main/scala/bayes4s/Fft.scala` | `while` | 4 | The three nested loops of the same transform, and the loop that fills a stage's twiddle factors before its blocks. A tail recursion over three indices would say the same thing less clearly and no faster. |
| `modules/core/src/main/scala/bayes4s/Batch.scala` | `var` | 6 | The threaded seed and the fill index of each batch sampler. A simulation of a hundred thousand futures would otherwise allocate a `State` step per draw. `BatchSuite` asserts that each batch equals the `State` program of the same seed, element by element, so the fast path cannot drift into being a different sampler. |
| `modules/core/src/main/scala/bayes4s/Batch.scala` | `while` | 3 | The fill loop of each batch sampler, over an array created and returned by the same function. |
| `modules/ad/src/main/scala/bayes4s/Reverse.scala` | `var` | 10 | The tape of one gradient: four growable arrays — node values, edge offsets, parents, partial derivatives — two write cursors, and the three index cursors of the reverse sweep; and the fill index of `doubles`, which computes a vectorised primitive's intermediate values into a fresh array without boxing them (D-174). An immutable tape would allocate a structure per elementary operation, and a realistic model's gradient is hundreds of thousands of them; this is the one place in the library where that cost would decide whether a sampler is usable at all. The tape is created in `valueAndGradient` (and in the three functions that read a tape's length and nothing else: `nodeCount`, `presized` and `tapeGrew`), written only through the methods of `Tape`, read once backwards and dropped. A function sized by `presized` carries two integers and no tape (D-171). It appears in no public signature, `Rev` is opaque outside `ad`, and `LogDensityGradientSuite` asserts that sixteen gradients computed concurrently are bit for bit the sixteen computed in sequence. |
| `modules/ad/src/main/scala/bayes4s/Reverse.scala` | `while` | 4 | The edge-filling loop of a vectorised node, the two nested loops of the reverse sweep, and the fill loop of `doubles`, over an array the primitive that asked for it creates and drops. The sweep walks node indices downwards and, for each, its own slice of a flat edge array; written as a fold it would allocate a map of adjoints per node, which is the allocation the flat arrays exist to avoid. |

<!-- mutation-register:end -->

### D-14. Formatting: 100 columns, no alignment, scaladoc in the Scala style

`.scalafmt.conf` sets `maxColumn = 100`, `align.preset = none` and
`docstrings.style = SpaceAsterisk`. The last one matters more than it looks: scalafmt's default
rewrites every scaladoc into the javadoc shape, `/**` alone on its line and asterisks at column
2, whereas cats, fs2 and the rest of the ecosystem write

```scala
/** First line of the text.
  *
  * Continued here.
  */
```

which is what `SpaceAsterisk` produces. Settling this at phase 0 avoids reformatting every
comment in the library later.

### D-15. CI runs on `ubuntu-latest`, and the dependency-graph job is off

sbt-typelevel 0.8.7 still pins `ubuntu-22.04`, an image GitHub has deprecated; a workflow that
names a retired image does not fail a step, it fails to find a runner at all.
`githubWorkflowOSes := Seq("ubuntu-latest")` is right whether or not that image is still served.

`tlCiDependencyGraphJob := false` removes the "Submit Dependencies" job. It calls an API that
needs `contents: write`, which a repository's default `GITHUB_TOKEN` does not have, so it would
fail on every push to the default branch. It is worth turning back on, with the permission
granted, once Dependabot is configured and the repository is one whose dependency graph anyone
reads.

---

## Phase 1 — the core and the laws as values

### D-16. One flat `bayes4s` package

Every public type lives in `bayes4s`, whichever module defines it, so that `import bayes4s.*`
gives a reader `Seed`, `Normal`, `Mcmc` and `Summary` at once. The modules are a unit of
dependency and of publication, not a namespace: a reader should not have to know that `Seed` is in
`core` and `Normal` in `distributions` to write a model. Package-private machinery uses
`private[bayes4s]`.

### D-17. `digamma` is ours, `lgamma` is Commons Numbers'

`LogGamma` from Apache Commons Numbers holds 1e-13 relative against mpmath across the whole
reference grid, negatives included, so it is used as it is, with the reflection formula added for
the negative half line.

`Digamma` does not: at x = 1.001 it is 2e-10 relative away from the truth, and the reflection
formula then carries that error into every negative argument. It is replaced by the recurrence
`psi(x) = psi(x + 1) - 1/x` up to x = 20 and the Bernoulli series above, whose first unused term
there is below 1e-20. This is the only place in phase 1 where a dependency was found wanting; the
test that found it is the 72-point grid, which is why it was written first.

### D-18. The sine of a reflection is folded around the nearest integer

Both reflection formulae need `sin(pi x)`. Folding `x` into one period and then using a quarter
period identity gives `cos(pi (0.5 - r))` with an argument near pi/2, and the *absolute* error of
that argument becomes the *relative* error of a small result: at x = -0.001 it costs three digits
and `digamma` misses its target. Folding around the nearest integer instead keeps the argument of
the sine small, where its relative accuracy is what it should be.

### D-19. Cancellation is designed out of the count laws

Three identities do the work, and each exists because the textbook form loses the answer:

- `lbeta(a, b)` subtracts Stirling's approximation from each log gamma first. The plain
  `lgamma(a) + lgamma(b) - lgamma(a + b)` at a = 300 adds three terms near 1400 to get -0.14:
  eleven digits cancel and the 1e-13 target is unreachable.
- `C(k + a - 1, k)` is computed as `-log(k + a) - lbeta(k + 1, a)`, which keeps every term the size
  of the answer where the three cancelling log gammas would not. At a dispersion of 1e8 — the case
  the specification calls out — the naive form has nothing left.
- A ratio of parameters becomes a `log1p` of the *other* ratio: `alpha * (log beta - log1p(beta))`
  is written `-alpha * log1p(1 / beta)`. The first form cancels six digits and then multiplies the
  remainder by alpha, which at alpha = 1e6 is how a 1e-16 rounding becomes a 1e-10 answer.

### D-20. Where the reference is wrong: `neg_binomial_lpmf(10 | 1e6, 1e5)`

Stan is the reference for this library except where its numerics are demonstrably wrong, and this
is such a place. For that case the coefficient C(1000009, 10) is an integer, so the log mass is
computable exactly: with exact integer arithmetic and 40-digit decimal logarithms it is
`-2.07856664311089194671129470824235`.

| Source | Value | Relative error |
|---|---|---|
| exact | -2.078566643110891946... | — |
| **this library** | -2.0785666431108893 | **1.3e-15** |
| Stan Math asserts | -2.078566643108163 | 1.3e-12 |
| SciPy | -2.078566642705411 | 2.0e-10 |

The fixture recorded the two references as agreeing, because their errors have the same sign and
its threshold was looser than both. Both compute the cancelling log gammas that D-19 exists to
avoid. `StanMathDensitySuite` therefore asserts the exact value for this one case, at 1e-14, and
names the reason in place.

### D-21. Three test expectations that double arithmetic cannot witness

Each of these was written as an assertion, failed, and was found to be asking the impossible
rather than catching a defect. None of them was a tolerance widened to make a test pass; each is a
grid or a direction changed because the arithmetic cannot hold the claim, with the reason in the
test.

- **The antisymmetry of the normal quantile** can only be checked where `1 - p` recovers `p`. At
  p = 1e-12 the subtraction keeps eight digits, so comparing the two tails measures the
  representation of `1 - p` and nothing about the quantile.
- **`logit(logistic(x))`** cannot return `x` to 1e-10 beyond about 14: `logistic(30)` is
  `1 - 9.4e-14`, and a double near 1 holds that deviation to three digits. The demanding assertion
  is made on `logistic(logit(p))`, which keeps every digit even at p = 1e-300, and the saturation
  point is asserted for what it is: `logistic(300)` is exactly 1 and the round trip is `+Inf`.
- **The argument of a smooth minimum** is not worth 1e-10. The objective changes by less than a
  double's resolution once the argument is within sqrt(eps), so `brentMinimize` is held to 1e-7 on
  the argument and 1e-12 on the value. Roots are well conditioned and keep 1e-12 on the argument.

### D-22. The standard error of a sample variance comes from the sample

A variance test first used `sigma^2 sqrt(2 / n)` with a factor of three for safety, and that
underestimates the real standard error by 2.6 for a gamma of shape 0.05 and by 4.7 for a Poisson of
mean 0.0025 — both of which then failed. The suites now use `sqrt((m4 - s^4) / n)` from the
sample's own fourth moment, which assumes nothing about the law and is the right budget for every
one of them.

### D-23. A law is a value behind a trait, and three laws stand apart

`ContinuousLaw` and `DiscreteLaw` give `logPdf` or `logMass`, `mean`, `variance` and `sample`, so
that a suite can hold every law to its own moments in one loop instead of thirteen copies. The
specification sketched extension methods per law; a trait says the same thing once.

`Categorical`, `OrderedLogistic` and `Dirichlet` implement neither: the mean of a category index is
not a quantity anybody wants, and a Dirichlet draw is a vector. They carry their own shape and are
tested against their mass summing to one and against a chi-squared on their frequencies.

### D-24. A parameter must be finite, uniformly

Every smart constructor refuses a parameter that is `NaN` or infinite, and then its own
constraint. Stan's fixture is less uniform than that — it asserts that an infinite scale is
rejected for the logistic and the gamma but not for the normal — so the 46 rejections it asserts
are a subset of what this library refuses. A variate outside the support is not a parameter error:
the density is `-Inf`, which is what lets a sampler reject a proposal instead of crashing on it.

### D-25. `Seed.nextUniform` is the one uniform primitive

The conversion from 64 bits to a double in the open interval (0, 1) lives on `Seed`, so the `State`
interpreter and the batch path cannot disagree about it. The top 53 bits are placed at the centre
of their bucket rather than at its floor, which is what keeps the result away from both ends
without distorting it, and is why no density has to guard against `log(0)`.

`split` and `fold` have no external oracle: `java.util.SplittableRandom` carries a gamma per
instance while a `Seed` here is a single `Long`, so `next` is checked against the JDK bit for bit
and the other two are our own derivation, held to determinism, distinctness and the absence of
correlation. That limit is recorded in `docs/validation.md` rather than papered over.

---

## Phase 1b — multilevel laws, linear algebra, naming, vocabulary

### D-26. The Stan names, with the old ones deprecated

The naming rule was written after phase 1, and five public names contradicted it. They are renamed
and the old name stays as a `@deprecated` forwarder until v0.1:

| was | is | Stan |
|---|---|---|
| `LogExp.logistic` | `LogExp.invLogit` | `inv_logit` |
| `LogExp.logSigmoid` | `LogExp.logInvLogit` | `log_inv_logit` |
| `Special.normalQuantile` | `Special.invPhi` | `inv_Phi` |
| `Quantile.type7` | `Quantile.quantile` | `quantile` |
| `Quantile.type7OfSorted` | `Quantile.quantileOfSorted` | — |
| `Normal.standard` | `Normal.stdNormal` | `std_normal` |

`LogExp.log1mInvLogit` is new, and belongs here rather than to the automatic differentiation: the
Bernoulli on the log-odds scale needs it now.

Two consequences worth stating. First, the call sites in the existing suites were updated, which
the phase criterion could be read as forbidding — "the existing tests stay green without
modification". They do stay green, and not one assertion or tolerance moved; only the name being
called did, which is what a rename is. Leaving them on the deprecated names would have made CI
red, since it turns warnings into errors.

Second, `DeprecatedNamesSuite` is the one place where deprecation warnings are silenced, with
`@nowarn`, because calling those names is its job. It asserts that every alias returns exactly
what its replacement returns, `NaN` and the far tails included: an alias that drifted would be
worse than no alias, since code written against the old name would keep compiling and start
computing something else.

The parameters of the laws keep their own names — `Poisson(rate)`, `Binomial(trials,
probability)` — because the rule governs function names and argument order, not field names, and
because `N` and `theta` appear in public error messages where `trials` and `probability` read
better. The correspondence lives in appendix A and in the glossary.

### D-27. Linear algebra needed no mutation, and two more signatures return `Either`

The plan allowed the encapsulated mutation of 2.1 for `core.linalg` and predicted two annotated
sites. It turned out not to be needed: Cholesky and the triangular solve are folds over a `Vector`
of rows, each row built from the ones before it, and at the sizes this module targets — the
covariance of a few group effects — the difference is not measurable. **The register of mutation
sites stays at fifteen.**

Two signatures depart from the sketch in the plan, both to keep errors as values:

- `Matrix.identity(n)` returns `Either`, because there is no identity below size one and
  returning something for `identity(0)` would be a lie;
- `Linalg.lowerSolve` returns `Either`, because a right-hand side of the wrong length is a
  dimension mismatch like any other.

### D-28. `Cholesky` is an opaque type with a smart constructor

`opaque type Cholesky = Matrix` carries the invariant — lower triangular, positive diagonal — so
that `lowerSolve`, `logDetFromCholesky` and `MultiNormalCholesky` cannot be handed a matrix that is
merely square. `Cholesky.ofLower` validates a factor the caller already has, which the reference
cases need: they give `L`, they do not give the covariance to decompose.

`Linalg.cholesky` refuses an asymmetric matrix rather than silently using one triangle, and names
the **pivot** when a matrix is not positive definite. The message matters: a `NaN` diagonal would
be caught one layer down by `ofLower`, which would report a bad diagonal — true, and useless to
someone whose covariance is not positive definite.

### D-29. The LKJ constant needs no special case at `eta = 1`

The product form of Theorem 5 (Lewandowski, Kurowicka and Joe 2009),

```
log c(K, eta) = sum over k in 1..K-1 of
    (2 eta - 2 + K - k) (K - k) log 2 + (K - k) lbeta(a_k, a_k),    a_k = eta + (K-k-1)/2
```

reproduces all twenty reference constants to 1.8e-14, **including the four at `eta = 1`**. Stan
keeps a separate branch there and the reference data notes that the uniform case has its own
closed form; both are true, and neither is necessary. The separate branch is an optimisation, not
a mathematical requirement, and one formula is easier to keep right than two.

The density is `logConstant + sum over i of (2(eta - 1) + K - i - 1) log L(i,i)`, where the weight
is the exponent of the determinant and the Jacobian of `Sigma = L L'` added together. Dropping the
second half of that weight is a mistake no single case would reveal, which is why the nine
reference densities span three dimensions and four concentrations.

### D-30. A missing moment is reported, not invented

A Cauchy has no mean and a Student-t has no variance below two degrees of freedom. `mean` and
`variance` return `NaN` there, and `+Inf` where the variance is genuinely infinite (one to two
degrees of freedom). The suites then judge those laws by their whole distribution — a
Kolmogorov-Smirnov statistic against the closed-form cumulative — rather than by moments that do
not exist. A library that returned a number there would be lying in a way nothing would catch.

### D-31. Two small things that avoid a public name

`bernoulli_lpmf` is tested through `Binomial(1, theta)`, which is the same mass function exactly;
the specification lists no plain Bernoulli, and adding one would be a public law that says nothing
new.

`StudentT` and `Cauchy` have `private[bayes4s]` constructors rather than `private` ones, so that
`HalfStudentT` and `HalfCauchy` can delegate to the full law instead of duplicating its density.
The constructor stays out of the public API; only the package can reach it.

*Amended by D-179*: a plain `bernoulli` arrives in phase 3, with the rest of Stan's families.

### D-32. The fixture mapping is keyed by law, function **and** parameter

`bernoulli` calls its parameter `theta` in both `lpdf` and `lpdf_logit`, where it is a probability
in the first and a log odds in the second. Keyed by law and name alone, the test mapping would
have sent a log odds to a constructor expecting a probability, and the rejection suite would have
passed while asserting one case fewer than it reported. The key is now the triple, and
`notYetImplemented` is down to a single entry: `neg_binomial_2.lpdf_log_param.eta`, the log-mean
parameterisation the specification does not ask for.

### D-33. The contract distinguishes a value outside the support from a `NaN`

Thirteen of the fourteen out-of-support cases carry a finite value the law cannot produce, and the
density is `-Inf`. One — `exponential` — carries a `NaN`, which is not a value at all and
propagates as IEEE arithmetic requires. The suite asserts each according to the contract; asserting
`-Inf` for both, as it first did, was asserting something false about one of them.

### D-34. The terminology check, and what it does not read

`scripts/check-terminology.py` reads `docs/manual/terminology.csv` and flags the avoided terms in
the manual's prose. Three exclusions, each for a reason:

- fenced code blocks and inline code spans, because `LogDensity.normal` is the very name the
  glossary tells us to keep;
- `appendix-a-*.md`, whose job is to speak Stan;
- the **table rows** of `glossary.md`, which is the list of avoided terms itself. Its prose stays
  under the rule: the page that states the convention is not exempt from following it, only from
  quoting it.

A line ending in `<!-- term-ok -->` keeps its term, for the places where the word means something
else — a draw from a random number generator is not a sample from a posterior. The escape is meant
to stay rare enough to read as a list; it is currently used nowhere.


## Phase 2 — automatic differentiation

### D-35. `Real[A]` carries its own `ClassTag`

Every operation that returns a vector has to build an `IArray[A]`, and that needs the runtime class
of `A`. The alternative was a second context bound on every signature that touches a vector —
`def apply[A: Real: ClassTag]` on `DiffFn`, on every model, on every density — a bound that says
nothing about the mathematics and that a user would have to carry forever. `Real[A]` has a `tag`
member instead: the type class that knows how to add two `A`s is a reasonable place to know what an
`A` is. The sketch in the plan has no such member, and this is the only change to it that was
needed to make the sketch compile.

`bayes4s.syntax` additionally publishes `given tagFromReal[A](using Real[A]): ClassTag[A]`, so a
model that wants `IArray.tabulate` directly can have one. It is behind the import rather than in
`Real`'s companion, so it is opt-in: a `given ClassTag` in implicit scope for every type is more
than anyone asked for.

### D-36. The vectorised primitives carry defaults, and that is what makes the oracle independent

Each vectorised primitive of `Real[A]` has a **default implementation in terms of the scalar
operations**. That is not a convenience for implementers; it is the test design. The default
*defines* what the primitive means; `Real[Double]` and the dual-number oracle inherit it; the
reverse-mode interpreter overrides it with a hand-written adjoint that pushes a single node. A
suite then compares the two, which is comparing a hand-written derivative against the derivative of
the composition it claims to equal — the thing that can be silently wrong and that no comparison of
values would see.

An interpreter that overrode a primitive *and* was used as the oracle would make the comparison
circular, which is why the oracle implements only the scalar operations. The one consequence to
accept is D-43.

### D-37. `Rev` is an opaque `Int`, and the tape lives in its companion

A node of the tape is an index into arrays owned by the current call. `opaque type Rev = Int` gives
that index a type the outside cannot see through, so no value of type `Rev` means anything outside
the gradient that made it, and `DiffFn`'s rank-2 signature stops one being kept at all.

The consequence is a file layout that looks odd and is not: `Tape` and `RevReal` live in
`object Rev`, not in `object Reverse`, because an opaque alias is transparent **only** in its own
companion, and those two are exactly the places where an index has to be read as an index.
`Reverse` is the facade and holds nothing but `value`, `valueAndGradient` and `nodeCount`.

### D-38. `lbeta` is a primitive of `Real[A]` — one addition to the plan's sketch

The trait sketched in the plan has `lgamma` and not `lbeta`, and the negative binomial, the
beta-binomial and the LKJ constant all need `log B(a, b)` of two **parameters**. Written as
`lgamma(a) + lgamma(b) - lgamma(a + b)` it loses what the law layer exists to keep: at a
concentration of 1e6 the two large terms are near 1.3e7 and their difference near 152, so the
result carries an absolute error near 3e-9. Measured, not predicted — this is the mutation recorded
in `docs/validation.md`: with the definition in place of `Special.lbeta`, the Stan Math case
`neg_binomial_lpmf(10 | 1e6, 1e5)` comes out 1.0e-9 away from the exact value, where the suite
asserts 1e-14.

So `lbeta(a, b)` is abstract on `Real[A]` and implemented by each interpreter, like `lgamma`:
`Special.lbeta` for the value, one tape node with the two digamma differences for the reverse mode,
and the same two differences carried forward by the oracle. The oracle's derivative is therefore the
same formula typed twice rather than an independent derivation, which is why `lbeta` is also in the
scalar function that `ReverseSuite` checks against central differences.

This is an addition to a public signature beyond the renamings of 2.9, so it was put to the
maintainer with the alternative — porting Stan Math's `stirling_diff` series against `Real[A]`,
which would duplicate `Special.lbeta` inside a module that holds no reference data for it.
**Confirmed on 5 November 2026: `lbeta` stays a primitive.**

*Amended by D-180*: the scalar functions that come next enter through one hook instead.

### D-39. `@targetName` where the overloads erase alike

`normalSum(ys: IArray[Double], mus: IArray[A], sigma: A)` and
`normalSum(ys: IArray[Double], mus: IArray[A], sigmas: IArray[A])` are both asked for by the
specification and both erase to three `Object`s. The same holds for the three vectorised
`LogDensity.normal`. `@targetName` gives each a distinct JVM name and keeps the Scala-level
overload the specification asks for; the alternative — renaming one of them — would have put a name
in the API that the plan does not use.

### D-40. The out-of-domain contract, read on an abstract scalar

`LogDensity` and `LogMass` branch on the **primal** value of a parameter: `Real[A].value(sigma)`
decides whether to return the formula or `NaN`. Three consequences, all deliberate:

- the branch is a pure function of the inputs, so referential transparency is untouched;
- on the valid side of the branch no test is taken at all, so a gradient in the interior of the
  support is exactly the gradient of the formula;
- a `NaN` returned as a constant is a leaf of the tape, so a model evaluated at an invalid
  parameter has a log density of `NaN` and a gradient of zeros. That is harmless because the
  sampler reads the value first and rejects the proposal; nothing downstream reads the gradient of
  a rejected point.

The rule itself is uniform and slightly stricter than Stan's: every parameter must be finite, and a
scale strictly positive. Stan rejects an infinite scale for some laws and not for others, so its
fixture asserts a subset of what is refused here; `LogDensitySuite` states the extra cases
separately rather than leaving them to the fixture.

### D-41. The ordered logistic goes through Stan's `log_inv_logit_diff`

A middle category is the difference of two logistic functions, and the form that difference is
written in is the whole of its numerical content. Subtracting the two probabilities — the way the
definition reads — gives 1.3e-5 relative error for the second of four categories at a log odds of
30, and 9.4e-12 at a log odds of 15, because both probabilities are then within 1e-13 of one. The
identity used instead is Stan's, with `a = eta - cuts(k-2)` and `b = eta - cuts(k-1)`:

```
log(invLogit(a) - invLogit(b)) = logInvLogit(a) + log(1 - exp(b - a)) + log1mInvLogit(b)
```

Every term is computed where it keeps its digits, and the gap `a - b` is the difference of the two
cut points rather than of two numbers that nearly agree.

The mirror identity, `log(expm1(a - b)) + log1mInvLogit(a) + logInvLogit(b)`, is equally exact and
was what this phase wrote first. `LogDensityTotalitySuite` rejected it: `expm1` overflows above
710, so a gap of 7e9 between two cut points made the log mass `+Inf` — a probability above one —
where the answer is zero to every digit. The two forms are algebraically the same and only one of
them is total, which is the kind of thing a property test exists to find.

Two further decisions fall out of it. **Equal cut points are allowed** and leave their category
exactly no mass, `-Inf`: that is the correct limit, it keeps the function total, and `expm1(0) = 0`
produces it with no branch — where Stan's `check_ordered` refuses them. **Decreasing cut points
give `NaN`**, because they are not an ordering; the middle categories would produce it on their own
through the log of a negative number, and the check is explicit so that the first and last
categories answer the same way.

### D-42. The multivariate densities take a plain matrix, and check it

`MultiNormalCholesky` the law takes a `Cholesky`, the opaque type that carries its invariant
(D-28). `LogDensity.multiNormalCholesky` cannot: in a model the entries of the factor are
parameters, so the invariant has to be re-established at every evaluation and a type built once
says nothing about it. The matrix is checked instead — lower triangular, positive finite diagonal,
consistent lengths — and anything else is an invalid parameter, so `NaN`. The same holds for
`lkjCorrCholesky`.

### D-43. The three interpreters agree to 1e-14, not bit for bit

A vectorised override is free to compute its primitive in a different order from the default it
replaces, and `normalSum` does: the default adds `-0.5 z²` term by term, the override sums `z²` and
scales once, because it needs that sum for the adjoint of the scale anyway. The two therefore
differ in the last two bits — on the reporting-triangle model, a log density near -4357 comes out
`...735293` through the `Double` interpreter and `...735291` through the tape.

Making them agree bit for bit would mean a second pass over the observations inside the hot
primitive of a ten-thousand-row model, to buy a property nothing needs: the sampler reads the tape
and only the tape. The suites therefore assert a relative 1e-14 between interpreters, and say why.
Reproducibility (2.4) is about seeds and thread scheduling and is unaffected: the same seed and the
same interpreter give the same answer, always.

### D-44. The oracle and the test models are shared through `test->test`

The dual-number oracle is a test fixture, not a published interpreter, so it lives in `ad`'s test
sources — and `distributions` needs it, because the densities to differentiate are there.
`distributions.dependsOn(ad % "test->test")` is what shares it, which is also what the plan's
module section describes.

The two realistic models (`TestModels`) live in `distributions`' test sources for the same reason,
and `benchmarks.dependsOn(distributions % "compile->test")` is what lets the benchmarks measure
*them* rather than a third model written for the benchmark alone. A benchmark that measures
something no suite checks measures nothing.

### D-45. `LogDensityUnnormalized` waits for the sampler

The specification asks for a variant without the normalising constants, "for the sampler". There is
no sampler yet, and a second copy of nineteen densities whose only caller is hypothetical is a
second copy to keep correct. It arrives with phase 4, where the thing that benefits from it exists
and can show the benefit.

### D-46. `Real[Double]` inherits the boxing defaults, measured and left alone

The `Double` interpreter overrides only `logSumExp`. Everything else vectorised it inherits from
the defaults, which build an `IndexedSeq` of boxed doubles per primitive. The benchmark makes the
consequence visible and it is startling at first sight: on the ten-thousand-observation model,
`Reverse.value` takes 83 µs while `Reverse.valueAndGradient` — which does strictly more work —
takes 79 µs, because the tape's overrides are loops over primitives and the default is not.

It is left alone for now, deliberately. Overriding the vectorised primitives in `Real[Double]` would
add a third hand-written copy of each one, and the comparison that validates the first two would
not cover it: `Reverse.value` is used for diagnostics and for the value-only path of a
Metropolis-style sampler, neither of which exists yet. The measurement is recorded so that the
decision can be taken by the phase that has a caller to speed up.

### D-47. What "a node count independent of 10 000" means, and what it costs to keep

The criterion of the phase is a model with ten thousand observations in fifty clusters whose tape
size does not depend on the ten thousand. It is met by the varying-intercepts model —
`normalSum(ys, gather(alpha, group), sigma)` is one node for the likelihood and zero for the
indexing — and the suite asserts not that the counts are similar for 100, 10 000 and 100 000
observations but that they are **equal**.

Adding one continuous predictor breaks it, and the measurement is the point: `slope * predictor(i)`
written per observation costs three nodes a row — the constant `predictor(i)` is itself a leaf of
the tape — so the tape grows from 89 nodes to 30 103 and the gradient takes 5.8 times as long. The
fix is not a vectorised `+` on vectors, which would still be a node per element, but fusing the
linear predictor into the density, as Stan's `normal_id_glm_lpdf` does. That is a new primitive and
a new adjoint; the plan allows adding vectorised primitives when the measurement asks for it, and
this records that the measurement asks for one, for the phase that has a multilevel regression to
run.

### D-48. `LogMass.negativeBinomial` exists, and so do the vectorised overloads

The specification sketches `LogMass` with `negativeBinomial2` and not the `(alpha, beta)`
parameterisation. The law layer has both, because `GammaPoisson.predictive` returns one, and a
density layer that could not evaluate the predictive of a conjugate update the library computes
would be a gap with no argument behind it. `LogMass.negativeBinomial(k, alpha, beta)` is therefore
there too, written through the same `lbeta` and checked against the same Stan Math cases.

The vectorised overloads — `LogDensity.normal` in three shapes, `LogMass.poisson`, `poissonLog`,
`bernoulliLogit` and `binomialLogit` on vectors — are what the specification asks for in so many
words: the `...Sum` primitives of `Real[A]` are not meant to be called by a user, and these are how
a model reaches them. Each one checks the lengths and the scale and then delegates; the primitive
keeps the whole vector to one node.

## Phase 3 — transforms, named parameters and models

### D-49. `UnitInterval` is `Interval(0, 1)`, not a transform of its own

Its log Jacobian then carries a `log(1 - 0)` that is exactly zero, so there is nothing to save by
specialising it and one formula fewer to keep right. The fixture's `lub` cases include
`lower = 0, upper = 1`, so the specialisation would have been tested by the same numbers anyway.

### D-50. A matrix is column major, everywhere

Stan stores a matrix column by column and a CmdStan CSV header is in that order, so this library
uses it in all three places a matrix appears: `Block.names` lists `L.1.1, L.2.1, … L.1.2`, the
unconstrained vector holds `u(from + j * rows + i)` for entry `(i, j)`, and the flattened
constrained value of a Cholesky factor is `flat(j * k + i)`.

Picking a different order in any one of them would transpose a matrix read back from a file, with
no error anywhere — which is why one convention is stated once here and asserted in three tests.

### D-51. `ParamSpec` cannot have a cats `Semigroupal`, and the laws are tested anyway

`ParamSpec[T[_]]` abstracts over a type **constructor**: its kind is `(* -> *) -> *`, while cats'
`Semigroupal[F[_]]` wants an `F` of kind `* -> *`. No instance can be written, so `mapN` is spelled
out for the arities two to eight, over `product` and `map`.

The laws are still checked with discipline, on the one shape cats can talk about:
`ParamSpec[[A] =>> V]`, a spec whose value does not depend on the scalar. That is not a degenerate
corner — such a spec still declares blocks, still consumes its slice of the unconstrained vector
and still accumulates a log Jacobian — so `ApplicativeTests` exercises exactly the structure there
is: the layout concatenation and the Jacobian accumulation. Nineteen laws, green.

The `Eq` it needs compares layouts and values exactly and log Jacobians to 1e-12, because
floating-point addition is not associative and the associativity law reassociates exactly those
additions. A dropped block or a dropped Jacobian fails by far more than 1e-12.

### D-52. `.mapN(Params.apply)` is not available; the model writes the lambda

The plan's example writes `.mapN(NowcastParams.apply)`. Scala 3 cannot: it eta-expands a
polymorphic method with `A := Any` before checking it against a polymorphic function type, and the
error says `Found: (Any, Any, …) => Nowcast[Any]`. The model writes the wrapper instead,

```scala
.mapN[Schools]([A] => (mu: A, tau: A, theta: IArray[A]) => Schools(mu, tau, theta))
```

which is a line per model and is explained in chapter 2 of the manual, because the reason is worth
knowing: the assembling function has to work for **every** scalar, since that is what lets one
model be read by the value interpreter, the tape and the oracle. The parameter annotations cannot
be dropped either — `A` is bound by the lambda itself, so there is nothing to infer them from.

The cost is not the verbosity. The field names are declared twice, in the case class and in the
lambda, and two fields of the same type can be swapped without anything failing to compile:
`(tau, mu, theta) => Schools(tau, mu, theta)` is a model wired backwards. The rule that follows,
and that the suites keep: **a model whose blocks share a type needs a test that tells them apart** —
read a point whose blocks have different values and check each field got its own. For the eight
schools that test is already there, because only `tau` is constrained and the log Jacobian is
therefore `u(1)`: a swap makes it fail.

The two alternatives were weighed and refused. A macro building the spec from the case class cannot
use `Mirror`, which does not work on a type constructor `T[_]`, so it would mean hand-written
`Expr`/`TypeRepr` metaprogramming in a library that has none. Dropping the case class for a tuple
puts `p._1._1` in every density. **Confirmed on 5 November 2026: the lambda stays, to be looked at
again at phase 9, where the nowcasting models carry eight blocks and will say whether it hurts.**

### D-53. `ParamSpec` is sealed, and names are checked by `validated`

Every spec comes from the combinators, so `layout` and `read` agree by construction — a
hand-written instance could declare one thing and read another, and nothing would catch it.

Unique names are checked by `ParamSpec.validated`, which returns `Either`, rather than inside
`product`: a combinator that could fail would stop `mapN` being a plain applicative and would make
every model an `Either` of an `Either`. `Model.unconstrain` calls `validated` before reading
anything, so the one operation where a duplicate name does damage cannot be reached without the
check.

### D-54. `BayesError.DuplicateParameter`

A new predictable failure, so a new case: bending `Malformed` (whose job is external input) would
have made the error's own documentation wrong, and `InvalidArgument` would need a `Double` to carry
a clashing name. Adding a case to a sealed trait obliges every exhaustive match on `BayesError` to
grow a branch; none exists, in this repository or outside it, since nothing is published. Appendix
B of the manual describes it with the rest. **Confirmed on 5 November 2026.**

### D-55. `Model.values`, which the sketch does not have

Nothing generic can look inside a `T[Double]`: there is no way to turn a model's parameter object
back into named values. Two things need exactly that — a CSV row is a map from name to values, and
a round trip test needs to go from a point to names and back — so `Model.values(m, q)` reads the
blocks again and names what it finds. It is the inverse of `Model.unconstrain` and the suite
asserts the round trip over random points. Phase 5 needs it twice more: a CmdStan row *is* this
map, and `Summary` reports by name. **Confirmed on 5 November 2026.**

### D-56. `GenerativeModel` carries the data and how to read a model on other data

The sketch is `GenerativeModel(model, generative)` with a `conditionedOn(y)`, and that cannot work:
a `Model`'s likelihood closes over its data, and nothing generic can reach in and replace it. The
case class therefore holds the observed data, a `Y => Model[T]`, and the simulation; `model` is
`conditionedOn(observed)` and is still a member, so the sketch's two names survive.

### D-57. `transforms` depends on `distributions` in test scope only

`Model` is abstract and needs no density, so the published `transforms` artefact does not depend on
`distributions` and the plan's module graph is unchanged. A model to *test* it on does need
densities, so the dependency exists in `Test` only. The eight schools and the model with one block
of every constraint live in `transforms`' test sources for the same reason.

### D-58. The simplex is the isometric log-ratio, and the inverse of `sum_to_zero` was re-derived

Stan Math's `simplex_constrain` is `softmax(sum_to_zero_constrain(y))` today, not stick breaking,
and the fixture says so in as many words. The log Jacobian is `sum(log x) + 0.5 log(N + 1)`.

`sum_to_zero_constrain` is a recursion over an orthogonal basis; its inverse is derived here rather
than ported, because the recursion inverts cleanly: coordinate `N` fixes the last weight, and each
earlier coordinate fixes the next one from the running sum already known. Derived, then checked
against the fixture's fifteen cases and its simplex round trips — which is the order that matters,
since a plausible inverse that is not the inverse would have passed a weaker test.

### D-59. A saturating transform comes back as well as its inverse allows

`atanh` has derivative `cosh²(y)` at `tanh(y)`, so the last bit of a correlation becomes `cosh²(y)`
last bits of the recovered unconstrained value: at `y = 6` that factor is 3.3e4 and the round trip
can be 1e-11 out, at `y = 10` it is 2.4e8 and nothing better than 1e-8 exists. That is arithmetic,
not implementation.

The property that asserts 1e-12 therefore runs on `|y| <= 4` — a correlation of 0.9993 and a
probability of 0.982, which is the whole range a model lives in — and a second test asserts the
conditioning bound `1e-14 cosh²(y)` out to `|y| = 10`. Stating the bound is tighter than a flat
1e-12 everywhere it can be, and honest where it cannot.

### D-60. An error from `Model.unconstrain` names the block

A transform knows a value is negative; only the model knows the value was `tau`. Without
relabelling, reading a bad file reports `value = -1.0 violates value > 0.0` and leaves the user to
find which of thirty parameters it was. `Model.unconstrain` rewrites the error with the block's
name, keeping the transform's rule and the offending value, and keeps the coordinate too where the
transform named one (`ordered, value(1)`). Found while writing chapter 2 of the manual, which is
what a manual is for.

### D-61. `tanh` is not added to `Real[A]`

It is needed in one place, the Cholesky correlation factor, and it is written there from the
operations that exist: `-expm1(-2y) / (exp(-2y) + 1)` for a non-negative argument and its mirror
below zero. The short form, `2 invLogit(2y) - 1`, loses everything near zero — at `y = 1e-10` it
keeps six digits of sixteen — and a branch on the sign keeps every exponential's argument negative
so nothing overflows. One private helper beats a trait member with one caller.

### D-62. The generative part says the same thing twice, and a test closes the gap

`logPrior` evaluates a prior and `samplePrior` draws from one, and nothing in the types makes them
the same prior — the plan lists this as a risk, because a disagreement invalidates every
simulation-based calibration built on it without failing anything.

Two tests close it, and they assert different things. The **identity**: `logPrior` equals the sum
of the three law densities at any point, which is a statement about definitions with no Monte Carlo
in it. The **streams**: `samplePrior` and `simulateData` produce bit for bit what the corresponding
law values produce for the same seed, which pins the duplication to the laws that phase 1b
validated. The third comparison §5.5 asks for — against MCMC samples from `priorOnly` — needs a
sampler and arrives with phase 4.

## Phase 4 — Metropolis, HMC, NUTS and the warmup

### D-63. A `Point` carries the log density, and Stan's integrator carries its negative

Stan's leapfrog works on the potential `V = -log p` and `g = dV/dq`; this library carries the log
density and its gradient everywhere else, and changing convention at the module boundary would
have been worse than converting at one point. So `Point` holds the log density, `Point.potential`
is its negation, and the two places Stan writes `p -= by * g` are written `p += by * gradient`.

That is the whole of the conversion, and it is why the eleven leapfrog cases are asserted **in
Stan's variables**: the fixture states `V`, `q`, `p` and `g`, the suite negates two of them on the
way in and one on the way out, and a sign error there is a sampler that walks uphill and looks
entirely plausible doing it.

### D-64. `build_tree` returns a subtree, and the repository's own port settles what Stan means

`base_nuts.hpp` writes its results into eight references the caller passes in, and two of them
alias the same vector in the recursive call — so reading the C++ alone leaves it genuinely unclear
whether a junction check compares velocities or momenta. For a unit metric they are equal and the
test Stan ships cannot tell.

`reference/build_hmc_fixtures.py`, which built the fixture, is a NumPy port of that code, and the
plan says to read the reference scripts as executable specification. It settles it: the three
checks compare `p_sharp` at the boundaries and use the plain momenta inside the `rho` sums. The
recursion here returns a `Subtree` with those fields named as Stan names them, and the case
`unit_e_nuts_test.cpp` asserts matches to 1e-6 against Stan's own six digits and to 1e-12 against
the port's sixteen.

### D-65. The top-level loop's summed momenta, and where this phase is least pinned

Inside the recursion the fixture pins everything. The doubling loop above it is asserted by no
test Stan ships, and its bookkeeping of `rho` is the one place this phase had to decide rather than
port.

What is implemented: the forward and backward halves keep their own summed momenta; the initial
momentum belongs to **both**, because the starting state is the inner boundary of each; the
whole-trajectory check uses `p0 + rhoBackward + rhoForward` and each junction check uses one side's
sum plus the first momentum of the other. That is the exact analogue of the recursion's own combine
step, which is pinned, and it is the only arrangement under which `rho` is the sum of the momenta
over the states each check is about.

What stands behind it instead of a fixture: the tree depth on an easy target (mean between 1 and 4,
and a criterion that never fired would saturate at 10), the depth saturating at exactly the maximum
when the step size is tiny, the funnel reporting divergences where a Gaussian reports none, and
every statistical test in the suite. The mutation that makes the loop ignore its criterion is
caught by the variance of a standard Gaussian coming out at 0.63.

### D-66. `Adaptation.update` stays pure, and the driver re-runs the heuristic

Stan re-runs the step-size heuristic at every window end, which needs a momentum draw, so its
adaptation is not a pure function. Keeping `update(t): Either[..., Adaptation]` as the
specification sketches it means the effect has to live somewhere else, and the driver is the right
somewhere: it already has the generator.

Three members beyond the sketch make that possible: `metricChanged` says the last update
re-estimated the metric, `restarted(stepSize)` injects what the heuristic then found and sets
`mu = log(10 * stepSize)` as Stan does, and `completed` is the tuning the sampling phase uses —
`exp(xBar)`, the averaged iterate, which is not the last `exp(x)` and is the entire point of dual
averaging.

### D-67. `Mcmc.run` takes a starting point, `runNuts` takes an `Init`

The sketch gives `run` an `init: Init`. It cannot: `Init.Given` names parameters and
`Init.PriorMedian` draws from a prior, and `run` knows only a `DiffFn` — there are no names and no
prior at that level. `run` takes the unconstrained point, `Mcmc.startingPoint` turns an `Init` into
one given a model, and `runNuts` does both for you. Conflating them would have made `run` demand a
model it never uses.

### D-68. The dense metric is chosen through `AdaptationSettings`

The specification asks for `Metric.Dense` as an option and says nothing about how to ask for it.
It is `AdaptationSettings(metric = MetricShape.Dense)`, because the shape of the mass matrix is a
property of the warmup that estimates it, not of the kernel that uses it: the same NUTS kernel runs
with either. `Mcmc.run` builds the identity in the requested shape and the windows fill it in.

### D-69. `Generative.named`, without which `Init.PriorMedian` cannot exist

`Init.PriorMedian` needs prior draws **on the unconstrained space**, and a prior draw is a
`T[Double]`. Nothing generic can look inside one (D-55), so the generative part has to be able to
name its own draw: `named(p): Map[String, IArray[Double]]`, which `Model.unconstrain` then accepts.

The author of the parameter object is the only one who can write it, and they have already written
the `mapN` lambda that assembles it, so it is a mirror of something they have. Simulation-based
calibration will need exactly the same thing in phase 6, to rank a drawn parameter against its own
posterior.

### D-70. `Chain.draws` is on the unconstrained space

That is what the sampler produces, and what a diagnostic **of the sampler** should see: a tree
depth or an energy is about the space the trajectory ran in. `Model.constrain` and `Model.values`
convert, and the chapter-0 example does so in its first line. Returning constrained draws from
`Mcmc.run` was the alternative and it cannot be done at all, since `run` has no model.

### D-71. The acceptance after warmup is above the target, not at it

The specification's criterion is "mean acceptance after warmup of 0.8 ± 0.05". A faithful port does
not do that, and the measurement is in docs/validation.md: the last fifty warmup iterations average
0.77 to 0.79, which is the statistic dual averaging controls, while sampling with the step size it
leaves behind realises 0.84 to 0.93.

The reason is that the step size is restarted at the last window end and then averaged over only
fifty iterations, with `t0 = 10` deliberately slowing the early ones, so `exp(xBar)` is
conservative. Stan behaves the same way — `accept_stat__` after warmup routinely sits above
`adapt_delta` — so the criterion is implemented as the thing it is about: the realised acceptance
is above the target and below one, and **twice** the adapted step size falls below the target. That
pins the step size from both sides without asserting a number the algorithm does not produce.

### D-72. A random walk is given its own acceptance target

Dual averaging aims at whatever target it is given, and 0.8 is the right one for a Hamiltonian
method only. Driven to 0.8, a random walk gets a step size so small that it crawls: the first
version of the three-kernel test had it reporting a variance of 0.52 where the truth is 1, with an
autocorrelation estimator that cheerfully claimed eight hundred effective samples.

So the random-walk tests pass `AdaptationSettings(targetAccept = 0.234)`, the optimal for a
high-dimensional random walk, and the suite additionally checks the **span** of the draws: a chain
that has not explored can look precise to an autocorrelation estimator, and the span is what
catches it. Both facts are in the manual's chapter 3, because a user reaching for the random walk
will meet the first one.

### D-73. The back substitution lives with the metric, not in `core.linalg`

Sampling a momentum from a dense metric means solving `L' p = z`, and the specification limits
`core.linalg` to five operations "and nothing more". The upper-triangular solve is private to
`Metric`, which is its only caller. If a second caller appears it moves.

### D-74. An effective sample size in `testkit`, until the validated one exists

Every Monte Carlo threshold in this phase is `sd / sqrt(ESS)`, because a thousand correlated draws
do not carry a thousand draws' worth of information and a threshold built on the thousand fails a
correct sampler. The diagnostics module, where the validated estimator belongs, arrives in phase 5.

`testkit.Ess` is Stan's estimator — pooled within-chain autocorrelation, truncated by Geyer's
initial positive sequence — written for this phase and used **only to size thresholds, never as a
reference value**. Phase 5 validates `diagnostics` against Stan's own fourteen numbers, and these
suites point at it then. The limitation to know meanwhile: it overstates the effective sample size
for a chain that has barely moved, which is why the random-walk tests also check the span.

### D-75. The sampler needed no local mutation after all

The specification allows the leapfrog and the tree to mutate local arrays, as `core.linalg` was
allowed to in phase 1b. Neither needed it: a leapfrog step is two `IArray.tabulate`s and a subtree
is a case class, and at the sizes a gradient already costs — one tape, one target evaluation per
step — the allocation is not what the time goes on. The register of encapsulated mutation stays at
the 27 sites it had, all of them in `Fft`, `Batch` and the tape.

## Phase 5 — diagnostics and CmdStan's CSV

### D-76. The diagnostics follow Stan, and the gap with ArviZ is asserted

ArviZ 1.x computes three of these differently: the basic effective size on split chains where Stan
does not split, the upper tail with a strict inequality where Stan includes the boundary, and
`mcse_sd` from a different effective size. On the four chains Stan's own tests use, the tail
effective size of `lp__` is 1591.97 here and 1544.09 there — 3 %, and 15 % on `mcse_sd`.

Following Stan is the specification's decision; what this phase adds is that the **disagreement is
a test**. `ConvergenceSuite` asserts that our value is within Stan's tolerance of Stan's and more
than ten tolerances away from ArviZ's, for each of the five statistics where they part company. A
later change that quietly adopted ArviZ's convention — which is a one-character change in two
places — would fail there rather than be discovered by a user comparing two summaries.

### D-77. `reference/stan_analyze_reference.py` is read as the specification

The C++ in `stan/analyze/mcmc` leaves several things undetermined on the cases its own tests cover:
the chains there have an even number of draws, so the split's `floor((n+1)/2)` is invisible; no draw
sits exactly on the 95th percentile, so the inclusive comparison is invisible; and the
autocorrelations are nowhere near the floor on `tau`.

The repository's own line-by-line port settles all of it, and the plan says to read the reference
scripts that way. Every detail of `Convergence` comes from it, and the fourteen values are asserted
twice: against Stan's own assertions at Stan's tolerances, and against the port at 1e-10, which is
the sharper comparison wherever Stan's tolerance is loose.

### D-78. A diagnostic returns `NaN`, never an error

A constant chain, an infinite value, three draws: the answer is `NaN` and not a `Left`. A
diagnostic is a number a user reads in a table, and a `NaN` in that table **is** the diagnosis —
"this row cannot be summarised" — whereas an `Either` would make the caller choose between
discarding the row and discarding the table. The thresholds are Stan's: four draws for an effective
size, eight for `mcse_sd`, because a fourth moment of a shorter sample says nothing.

This is the same reasoning as the out-of-domain contract of the densities (D-33), applied to a
different kind of function.

### D-79. `Draws` is a rectangle, built only through its smart constructor

Every chain the same length, every iteration as wide as there are names, no name twice. A ragged
`Draws` would be summarised without complaint and the summary would be of something that is not a
posterior, so `Draws.of` returns `Either` and the case class constructor is private. It lives in
`core` for the reason D-5 gave: `stan-io` parses into it, `diagnostics` reads it and `predictive`
will consume it, and none of the three should depend on another for a data type.

The draws it holds are **unconstrained** when they come from `Mcmc` (D-70) and constrained when
they come from a CmdStan file, which is CmdStan's own convention. Nothing in `Draws` knows which;
`Summary.of` constrains because it is given a model, and `StanCsv` does not because it is not.

### D-80. `StanCsv.render` writes what CmdStan's reader needs, not what the data holds

`cmdstanpy.from_csv` finds the sampled rows by locating four blocks in order — a header line
beginning with `lp__`, a comment block after it, the rows, and a comment block after those — and
refuses the file outright if any is missing. It then validates the configuration it read, so a
declared warmup of zero with the adaptation engaged is rejected as well.

A `Draws` holds none of that: no step size, no mass matrix, no elapsed time. The renderer therefore
writes **placeholders** where the format needs a value — a step size of 1, a unit diagonal over the
columns that are not the sampler's own, zero seconds — rather than inventing plausible-looking
numbers, and the scaladoc says which is which. The alternative, threading a `Tuning` into
`stan-io`, would make it depend on `inference` for a comment line.

Both rules were found by running the check rather than by reading the format: the first renderer
left out the timing block and declared no warmup, and `reference/check_cmdstan_csv.py` reported
each in turn. `StanCsvSuite` now asserts all four rules, so `sbt test` catches a regression without
Python.

### D-81. The ArviZ check goes through `cmdstanpy`, because `from_cmdstan` is gone

The specification's criterion is "CSV read by `arviz.from_cmdstan`". ArviZ 1.3 has no such
function — the CmdStan reader moved out to `cmdstanpy`, and `arviz_base.from_cmdstanpy` converts
its result — so the check is done through both. That is stricter than the original: the file has to
satisfy Stan's own parser first and ArviZ's conversion second.

`reference/check_cmdstan_csv.py` does it, needs no CmdStan installation and no compiler, and also
compares the values against the originals they were rendered from. What it reported is in
docs/validation.md.

### D-82. `Summary.table` formats in the root locale

`f"$x%.4f"` formats in the **default** locale, which writes a comma for the decimal point in much
of the world: the same fit printed `-54,1903` on the machine this was written on and would print
`-54.1903` on a CI runner. A table nobody can diff between two machines is not a table.
`String.format(Locale.ROOT, ...)` everywhere, and the suite asserts that no comma appears in a
rendered table.

Found by reading the manual's own rendered output, which is the second thing chapter 2 found that
way (D-60).

### D-83. `essTailParts` is public, so that one character can be tested

The tail diagnostic is the smaller of two effective sizes, and on Stan's own chains the lower tail
is the smaller one — so the inclusive comparison in the **upper** indicator changes nothing there,
and a mutation that broke it survived the whole suite.

The two halves are therefore public, and the suite asserts the upper one on a sample built to
separate the conventions: four chains of the integers 0 to 19, whose 95th percentile is exactly 18,
reached by 96 draws and exceeded by 48. The inclusive convention gives 533 effective samples and
the exclusive one 1133.

### D-84. `LogDensityUnnormalized` is deferred a third time, now with a reason that can be measured

Phase 4's known limits said the benefit would become measurable once a sampler existed. It is, and
it is small: the normalising constants of the densities a model uses are `Real[A].const(...)`
leaves and arithmetic that does not depend on any parameter, so dropping them saves a handful of
tape nodes per density per evaluation — of the order of ten nodes against the 89 a multilevel model
already costs, and none at all against the 4955 of the reporting-triangle model.

The cost of having it is a second copy of nineteen densities to keep correct, and the phase-2
benchmark is the instrument that would justify it. Deferred until a model is large enough for the
saving to show, and this decision records the arithmetic so the question does not have to be
reopened from scratch.

## Phase 6 — the reference posteriors and simulation-based calibration

### D-85. The nine Stan models are ported by hand, and two of them cannot be line by line

The specification says the Stan programs are to be translated by hand, and the translation is what
is being tested: the reference summaries came from Stan itself on the same data and the same model,
so a disagreement is either a bug in this library or a mistranslation. Seven of the nine are
mechanical. Two are not, and both say something about the library's own limits.

**`garch11` has a bound that depends on another parameter**: `real<lower=0, upper=(1 - alpha1)>
beta1`. `Constraint` has no case for that and should not — a constraint is a value written in a
model's source, and one that closed over another parameter would have to be read from the
unconstrained vector before it could be used to read the unconstrained vector. The translation
declares `beta1Raw` on the unit interval, sets `beta1 = (1 - alpha1) beta1Raw`, and adds
`log(1 - alpha1)` to the target by hand — which is **exactly** Stan's own transform for that
declaration, term for term. The posterior is the same one, the comparison confirms it, and the
mutation that drops the Jacobian moves `alpha1`'s posterior mean by 0.047 against a budget of
0.013.

**`gp_pois_regr` needs the Cholesky factor of a parameter-dependent matrix.** §5.3 leaves a
differentiable `cholesky_decompose` out of `Real[A]` on purpose, because models are expected to
parameterise a factor directly. That is right for a correlation matrix and wrong for a Gaussian
process, whose covariance is built from its parameters. The recursion is therefore written in the
model, out of the scalar operations, and the tape differentiates the composition — no new primitive
and no hand-written adjoint. At eleven dimensions it is a few hundred nodes; at a hundred it would
be the wrong approach, and that is the honest limit to record.

### D-86. The acceptance rule is the collection's own, and both sides are noisy

`|mean_ours - mean_ref| <= 4 sqrt(mcse_ours² + mcse_ref²)`, and the same for the standard deviation
with `mcse_sd`. The reference is ten chains of a thousand thinned draws of a long Stan run — a
Monte Carlo estimate, not a truth — so the threshold is built from **both** errors. A fixed
tolerance would be either unfalsifiable or impossible depending on the parameter.

The suite asserts its own fit's convergence first, and separately: a comparison against a chain
that has not mixed says nothing, and the message should say that rather than report a gap. The
mutation that breaks the mixture's weights is caught by that guard rather than by the comparison —
R-hat 1.73 and a bulk effective size of 6 — which is the right failure to see.

### D-87. `Sbc` lives in `diagnostics`, and thins before ranking

Simulation-based calibration is not in the specification's module sketch; it appears in §6.5 as a
test procedure. It is in `diagnostics`' published API because three later phases need it — the
reduced delay model of phase 9, the component combinations of phase 10, the correlated-effects
model of phase 6b — and a procedure reimplemented in three test suites is a procedure that will
differ between them.

It is also the only test in the library that checks a generative model's **two readings against
each other** end to end: the prior as a density against the prior as a sampler, the likelihood
against the simulator, every Jacobian, and the sampler. The suite proves it has that power rather
than claiming it: a model whose density says `Gamma(3, 4)` while its simulation draws `Gamma(3, 1)`
gives a chi-squared of well past the 0.1 % point, where the honest version passes.

The samples are **thinned** before ranking, as Talts et al. require: consecutive samples of a
Markov chain are correlated, and ranking against correlated samples gives the histogram a shape of
its own. The mutation that removes the thinning is caught on the multilevel model, where the
autocorrelation is highest, and not on the two easy ones — which is exactly where it should bite.

`uniformityChiSquared` returns `NaN` when the bins do not divide the possible ranks evenly, rather
than a statistic computed against unequal expected counts, which would reject a correct sampler.

### D-88. Appendix A's table is checked by a script, not by a suite

The specification asks for the table to be "read by `StanNamesSuite`". It is read by
`scripts/check-stan-names.py` instead, which looks each Scala name up in
`modules/*/src/main/scala` as a definition, an enum case or an object.

Two reasons. The repository already runs its other two table checks that way — the register of
local mutation and the manual's vocabulary (D-7, D-34) — so this is one mechanism rather than two.
And a Scala suite would check the names **compile**, which they do by being written down, whereas
the failure worth catching is a name that was renamed and a row that was not; a grep over the
sources catches that and a compiled reference cannot, because a renamed function would stop the
suite from compiling at all and the CI error would point at the test rather than at the table.

The check is one-directional on purpose: a function this library has and the table does not is not
an error, because the table is for names Stan also has.

*Amended by D-179*: the check now requires the owner to define the member, and a row may
list several names.

### D-89. ArviZ is the reference for leave-one-out and power scaling, with its source read as the specification

Stan does neither of these: `loo` lives in the R package of that name and `priorsense` in another,
and neither ships a fixture this repository can read. ArviZ does both in Python, from the same
papers (Vehtari, Simpson, Gelman, Yao, Gabry 2024 for the smoothing; Kallioinen, Paananen,
Bürkner, Vehtari 2024 for the scaling), so `reference/multilevel.json` carries `az.loo` and
`az.psense` on fixed draws and the suites match them at 1e-6.

There is no port of either algorithm to read as a specification — the earlier phases had
`reference/build_hmc_fixtures.py` and `reference/stan_analyze_reference.py` — so the installed
ArviZ source was read instead, and three behaviours in it are decisions rather than consequences
of the papers:

- the tail length is `floor(3 sqrt(n / r_eff))` when `n r_eff > 225` and `floor(n / 5)` otherwise;
- the empirical-Bayes fit of the generalised Pareto distribution uses a grid of
  `30 + floor(sqrt(n))` inverse scales and the priors `prior_bs = 3`, `prior_k = 10`, which shrink
  the shape towards 0.5;
- a smoothed weight is capped at the largest observed one, so the smoothing never invents mass.

Each of the three is a mutation in `docs/validation.md`, because each is invisible to the papers
and visible to the fixture.

### D-90. Stan's tail effective size reproduces ArviZ's `r_eff` exactly, so there is no second one

PSIS needs a relative effective number of samples per observation to choose its tail length, and
ArviZ computes it with its own effective-size function, which differs from Stan's in the upper
tail (D-80, D-83). On the four arrays of `multilevel.json` the two agree to every digit that
matters — 0.870602 and 1.013745, giving tail lengths of 203, 203, 203 and 188 — because the
divergence between them only shows up with ties and these draws are continuous. So
`Convergence.essTail` is what `PowerScaling.sensitivity` calls when the caller does not supply a
value, and no second effective size exists in the library. If a future fixture has ties, the
tail length will differ by one draw and the suite will say so.

### D-91. `tail = "both"` changes the tail length and still smooths only the right tail

ArviZ's `_ps_tail` takes a `tail` argument, and with `"both"` it halves the available draws and
floors the length at five — and then smooths the right tail only. Power scaling calls it that way.
Reading the argument as "smooth both tails" and implementing that would have been the obvious
thing and would have put every sensitivity out by a few parts in a thousand, which the 1e-6
comparison would have caught as a mystery. `Pareto.tailLength(draws, relativeEss, bothTails)`
therefore takes a flag that changes the **length** and `Pareto.smoothRightTail` is named for what
it does.

### D-92. `PointwiseLikelihood` is a trait of its own, mixed into a model, and lives next to `Loo`

A log likelihood per observation is not part of being a model — the sampler never needs it, and a
model whose likelihood does not factorise over observations (a Gaussian process, a time series with
a shared history) cannot provide one honestly. So it is a separate trait, a model declares it by
mixing it in, and cross-validation asks for `Model[T] & PointwiseLikelihood[T]`.

It lives in `Loo.scala` rather than in `transforms` with `Model`: it exists for cross-validation,
`diagnostics` is where cross-validation lives, and putting it next to `Model` would suggest every
model ought to have one.

The one law — the sum of `pointwise` is `logLikelihood` — cannot be checked by the type, so it is
asserted for every model in the test suites and stated in chapter 4. Nothing in the library can
verify it for a user's model, which is why the manual says to test it.

### D-93. `Loo.compare` takes the standard error of a difference from the pointwise differences

The elpd of two models fitted to the same observations are not independent — the same observation
is easy or hard for both — so `sqrt(se₁² + se₂²)` overstates the error of their difference, often
by a factor of several. The error is computed instead from the per-observation differences, which
is what `loo_compare` does and what makes a difference of 0.3 against an error of 1.2 readable as
"cross-validation cannot tell these apart".

The mutation is the obvious wrong version, and the test that catches it compares a model with
itself shifted by a constant: the difference is exact, so its error must be exactly zero, and the
quadrature version reports something large.

### D-94. `Hierarchy` lives in `predictive`, and pairs each sample's location with its own scale

Predicting a group that is not in the data is prediction, not inference, so `Hierarchy` is in
`predictive` alongside the simulators rather than in `nowcast`, which is one application of it, or
in `diagnostics`, which is about the fit it already has.

`newGroup(levels, scales)` takes two arrays of the same length and uses index `s` of both. The
alternative — a location and a scale drawn independently from their marginals — is a mistake that
produces plausible-looking numbers from a posterior nobody has, because the two are correlated in
every multilevel fit. Both functions return an empty array rather than an error when the lengths
disagree, which is the library's rule for a vectorised operation with nothing to compute.

### D-95. A matrix of `A` is built by `Real[A].matrixOf` or `rowsOf`, never by `IArray.tabulate`

Phase 6b found this by crashing. For an abstract `A`, the compiler cannot synthesise a `ClassTag`
that knows a row is a `double[]` rather than an `Object[]`, so
`IArray.tabulate(n)(i => IArray.tabulate(m)(...))` inside a generic method builds an array of
objects — and the first caller that has fixed `A` to `Double`, which is every model read for its
values rather than its gradient, fails the cast the compiler inserted on the way out. The failure
is a `ClassCastException` with nothing in the source to point at.

`ClassTag[A].wrap` is the one thing that knows, so `Real[A].rowTag` is `ClassTag(tag.wrap.runtimeClass)`
and `matrixOf` and `rowsOf` are built on it. `ParamSpec.matrix` and `ParamSpec.choleskyCorr` now go
through them, which is the library-side fix: before it, **any** model with a matrix parameter
crashed in `pointwise`, in `derived` and in predictive simulation, and the nine ported posteriors
never noticed because they are only ever read generically.

The test is a runtime-class assertion plus the operation that provoked it — `matVec`, whose
signature is `IArray[IArray[Double]]`, so calling it *is* the cast. Three `final` methods were
added to a public trait to fix it; that is the smallest change that stops user models hitting it,
since a `private[bayes4s]` helper would leave the trap in place for anyone writing a model outside
the library. **Confirmed on 6 November 2026: the three methods stay on `Real[A]`.**

### D-96. Simulation-based calibration ranks derived quantities, and names a quantity it cannot find

`Sbc` compared the drawn parameter against `Model.values`, which reads the declared blocks only. A
generative part that names a derived quantity — `rho`, read off a Cholesky factor — therefore had
no column to be ranked against, `exists` was false for every sample, and the rank was zero in every
replication: a correct model reported as the worst failure the test can express, with nothing
saying why. The correlated model of phase 6b is the first model to name one, which is why this
surfaced now; it gave a chi-squared of 48 on four bins where uniformity gives about 3.

The posterior values now include `derived`, and a name in `named(truth)` with no column is a
`BayesError.UnknownParameter` rather than a rank — the same choice as everywhere else in the
library, that a missing thing is an error and not a default. A length that disagrees is a
`DimensionMismatch`. With the fix the correlated model's `rho` is calibrated at 256 replications.

### D-97. The multilevel test models live in `diagnostics`' test sources, and the manual repeats them

`MultilevelModels` is in `modules/diagnostics/src/test/scala`, where the slow suites can see it
(the `slow` configuration extends `Test`) and `CalibrationModels` already lives. It is not in
`testkit`, which carries the reference data and the comparison helpers and would then need a
dependency on `transforms` and `distributions` for the sake of six test models.

The consequence is that chapter 11 cannot import them and writes its own, which is the right
outcome for a manual anyway: a chapter that says "use `MultilevelModels.varyingInterceptsNonCentred`"
teaches nothing, and a chapter whose models are compiled by mdoc proves that what it shows is what
a reader can write.

### D-98. The example where leave-one-out prefers partial pooling needs two datasets

The phase's criterion asks for "an example where LOO prefers partial pooling to both extremes".
Ranking first is easy and says little; a difference larger than its own standard error on **both**
sides turned out to be impossible, and not for want of data.

The reason is structural. The multilevel fit interpolates between the extremes — `tau` large is no
pooling, `tau` near zero is complete pooling — so it is always close to whichever extreme the data
supports, and the difference on that side is inside the noise by construction. Twenty datasets were
measured: the rejected extreme comes out at 1.8 to 9.9 standard errors, and partial pooling is
never more than 0.8 behind the leader. One configuration — a between-cluster spread of half the
within-cluster one over thirty clusters of three — genuinely rejects partial pooling, by 2.3
standard errors, because the data says `tau` is zero and the hierarchical model still pays for
estimating it.

So the suite uses two datasets, each rejecting one extreme, and asserts what is true of both:
partial pooling ranks first, and the extreme that is wrong for the data is rejected. The honest
claim is that partial pooling is the only model rejected on neither, and chapter 11 says so in
those words rather than overselling the comparison.

### D-99. `Ensemble`'s monoid is lawful across shapes, and the laws are checked to a few ulp

The specification asks for a `CommutativeMonoid[Ensemble[K]]` that sums "sample by sample, key by
key" and says nothing about two ensembles of different shapes. An instance that required equal
shapes could not be a monoid: `combine` would have nowhere to put a mismatch, since its signature
has no room for an error and `empty` has neither periods nor samples.

So `combine` is total. The periods become the run covering both (`Periods.cover`), the samples the
larger count, and a cell neither side has is zero. `Periods.cover` is associative and so is `max`,
so the instance is associative and commutative for **every** value rather than only for the ones a
simulation produces — where all ensembles share a shape and no padding ever happens.

Padding samples positionally deserves a word, because it looks like a statistical claim and is not
one. Sample `s` of two ensembles over the same run came from the same posterior sample — that is
what `Simulator.run` guarantees — which is exactly why they may be added. Two ensembles with
different sample counts did not come from one run, so the shorter contributes zero where it has
nothing; the alternative is to refuse, and a monoid cannot refuse.

The law check uses an equality that allows a few ulp while the published `Ensemble.eq` stays exact.
`Ensemble`'s monoid is associative over the reals: each cell is a sum of the same terms whichever
grouping is used. `Double` addition is not associative, so the two groupings can land one ulp apart
— measured at 1.776e-15, exactly `ulp(10.0)` for cells drawn from (-5, 5). Publishing a tolerant
`Eq` would be the wrong semantics for a value type and would hide real differences; claiming a law
`Double` does not obey would be false. The suite therefore asserts the gap is bounded by a few ulp
and never claims it is zero.

### D-100. `Simulator.run` stacks futures into rows; summing them by monoid would collapse them

§5.8 comments `run` with "somme par monoïde". Read literally — sum the per-future ensembles — it
would add future 1 to future 2 and leave a single story where there were a thousand, which
contradicts the same section's rule that quantiles are computed at the end from an ensemble.

What `run` does is place each future in its own row, which **is** the monoid sum of the per-future
ensembles once each has been placed in its own row: disjoint rows, so addition is placement. The
suite asserts exactly that — the stacking and the literal monoid fold agree cell for cell — so the
specification's sentence is satisfied rather than reinterpreted. Stacking is what the code does
because the monoid version allocates a full matrix per future to hold one row of content.

### D-101. `SimulatedFuture` exists, and a contribution outside the run is dropped

Between a `ContributionRule`, which returns contributions at offsets from an event's close, and an
`Ensemble`, which is indexed by offsets from the start of a run, something has to do the placement.
§5.8 sketches no such type, so one is added: `SimulatedFuture[K]`, a total per key per period that
events are added to one at a time. It is the smallest thing that can hold a future under
construction, and it is what makes the placement testable on cases built by hand — which the
phase's own criterion asks for.

A contribution landing outside the run is **dropped**: not clamped to the last period, not wrapped,
not collected in an overflow bucket. Clamping is the tempting choice and it is the wrong one: it
piles every delay longer than the horizon onto the final period and makes that period look busy,
which is a bias towards the end of every forecast. Dropping states what is true — the run does not
cover that period — and the suite asserts both halves, that nothing lands outside and that nothing
is clamped inside.

### D-102. A stratum's pool is the whole item array under a weight vector that is zero outside it

`TemplatePool[P]` is generic in the payload and holds `IArray[P]`. Building a sub-array per stratum
would need a `ClassTag[P]` — an `IArray` of an abstract type cannot be built without one (D-95) —
and that bound would appear in every signature that touches a pool, for the sake of copying
payloads around.

Instead a stratum's pool is the same `items` array with a weight of zero outside the stratum. The
alias table does the selecting, nothing is copied, no payload is moved, and `TemplatePool` needs
nothing of `P` at all. `StratifiedPools` keeps the stratum sizes separately, because a pool's
`size` is now the number of items rather than the size of the stratum and the mixing weight needs
the latter.

### D-103. `ModelError` carries the term, not its calibration, and the lognormal bias is documented

§5.8 asks for `eta ~ Normal(0, sigma_err)` on the log rate with "`sigma_err` calibrated by grid on
past dates". The term is here; the calibration is not, because scoring a grid of candidates against
what actually happened is a backtest, and `Backtest` arrives with the scoring module in phase 8.
Delivering a calibration without a scoring rule would mean inventing one here and replacing it
there.

What is delivered instead of a second API is a fact, asserted: multiplying a rate by `exp(eta)`
leaves the median alone and raises the mean by `exp(sigma²/2)` — 4.6 % at a sigma of 0.3. A
mean-preserving variant (`exp(eta - sigma²/2)`) was deliberately **not** added: it is not in the
specification, and which of the two a forecast wants depends on what the forecast is for. The
scaladoc and the manual say what the term does to a mean so that nobody meets the 4.6 % by
accident.

### D-104. `Periods` lives in `predictive`, and aggregating periods waits for `forecast`

The period axis is what a simulated future is indexed by, so it sits with the simulation rather
than in `core` — nothing below `predictive` has any use for a run of months. Quarters are the
calendar's own, from `java.time`: a run that starts in February starts mid-quarter and its first
quarter is short, which is the answer a report wants and not the one counting in threes gives.

Summing an ensemble's months into quarters is **not** here. It is one line for a caller who has
`Periods.quarterOf`, and §5.8 gives it to `forecast` in phase 9, where quarterly output is asked
for; adding a second aggregation API now would mean guessing its shape before its use exists.

### D-105. The `Ensemble` generators live in `predictive`'s test sources, not in `testkit`

§6.9 puts the ScalaCheck generators of law-tested types in `testkit`. For `Ensemble` that is a
cycle: `testkit` would need `predictive`, which depends on `testkit` for its own tests. Same shape
as D-97 and the same resolution — the generator is in the suite that checks the laws, where it is
also the only place it is used.

### D-106. Counts below the visibility threshold are `NaN`, not errors and not uncorrected

`ReportingTriangle.correctedCounts` divides an observed count by the share of its events that could
have been reported by now. For the newest creation period that share is near zero, and dividing by
it turns one early report into an enormous estimate — the classic way a nowcast explodes at the
right-hand edge.

Three answers were possible: refuse the whole call, return the uncorrected count, or return `NaN`
for the periods that cannot be corrected. The first punishes the periods that are fine; the second
is the dangerous one, because an uncorrected count looks like a number and will be plotted next to
corrected ones. `NaN` is the library's existing convention for "outside the domain" (2.1), and it
propagates rather than misleading.

### D-107. `Special.phi` is added to `core`: Stan's `Phi`, written through `erfc`

The Gaussian CRPS needs a standard normal cumulative function and the library had none — only
`invPhi`, its inverse, since phase 1b. So `Special.phi` is added, named by 2.9 (Stan's function is
`Phi`, and the pairing `phi`/`invPhi` says which is which), and it is a **public addition to
`core`** rather than a private helper in `scoring`, because a cumulative normal belongs with the
other special functions and every later module will want it.

It is `0.5 erfc(-x/sqrt 2)` rather than `0.5 (1 + erf(x/sqrt 2))`. The two are equal on paper and
not in floating point: at `x = -10` the value is 7.6e-24, and the `erf` form computes it as the
difference of two numbers near one, losing every digit. `Erfc` comes from
`commons-numbers-gamma`, which the build already depends on, so no dependency is added.

### D-108. The sample CRPS uses the `1/n²` estimator, not the unbiased `1/(n(n-1))`

The second term of `E|X - y| - 0.5 E|X - X'|` can be estimated two ways, and they are different
numbers: `1/n²` counts the `n` zero terms where a sample is paired with itself, `1/(n(n-1))` omits
them and is unbiased for the population quantity. properscoring, and therefore the reference values
in `python/scoring.json`, use `1/n²`; so does `scoringRules`' `crps_sample` by default.

This library follows them, and the scaladoc says so, because the two differ by a factor
`n/(n-1)` on the spread term — half a per cent at `n = 100`, far above the 1e-12 the suite asserts
— and a library that quietly chose the other one would disagree with every published score while
looking right. The mutation that switches estimators is in `docs/validation.md`.

### D-109. Both forms of the score are public, and the suite says they are one function

`Crps.energy` is `O(n²)` and nothing should call it on a real forecast; `Crps.ensemble` sorts and
is `O(n log n)`. Keeping the slow one private was tempting, and would have made the phase's own
criterion — "the sorted form equals the energy form" — a statement about a private method that a
user could not check.

Both are public. The definition is readable, the fast one is the one to use, and the property that
links them is a public property. The sorted form's trick is that `sum_i sum_j |x_i - x_j|` is
`2 sum_i (2i - n - 1) x_(i)` once sorted, which needs no special case for ties; the tied case from
the fixture is asserted to the bit.

### D-110. A tie counts as half a sample in the transform, and the bias is positive when the forecast is too high

`Calibration.pit` counts `#{x < y} + 0.5 #{x = y}`, the expectation of the randomised transform.
The alternative — counting ties in full — makes any forecast with repeated values, which is every
count forecast, pile its transforms at the top of the range and look miscalibrated when it is not.

`bias` is `1 - 2 pit`, which is scoringutils' convention: **+1 means the forecast sat entirely
above what happened**. The sign is worth stating because it is invisible when wrong — a bias
reported with the wrong sign is still a plausible-looking number — and the suite pins both ends.

### D-111. `Backtest` scores a sequence; it does not produce it

A leave-future-out backtest has two halves: refit the model at each origin so that no fit has seen
its own target, and score what each fit predicted. The second half is here. The first needs a model
and a sampler, and `scoring` depends on neither — by the module graph, and deliberately, so that
the arithmetic everyone compares against is in a module with nothing behind it.

`Backtest.run` therefore takes the forecasts as given, one per date, and the protocol that produced
them belongs to the caller. The scaladoc says so, because a "backtest" that silently scored
in-sample forecasts would flatter every model and look identical from the outside.

### D-112. The block bootstrap returns its replicates, not a standard error

`blockBootstrap` gives back one mean per replication rather than their standard deviation. A
standard error is one summary of them, a compatibility interval is another, and a histogram is the
honest thing to look at when the score distribution is skewed — which a CRPS over a short run
usually is.

Blocks, rather than single dates, because scores on neighbouring dates are correlated: a model
wrong in March is usually wrong in April. The suite measures what that costs — on an AR(1) run of
scores with `phi = 0.9`, where the true inflation over the independent standard error is about
4.4, blocks of 40 give an error more than 1.5 times the ordinary one while blocks of one reproduce
the ordinary one's blindness.

### D-113. An infinite sample makes the score `NaN`, because the two infinities do not cancel

Found by the totality test rather than reasoned out in advance. With a sample at infinity, both
`E|X - y|` and `E|X - X'|` diverge, so the score is `∞ - ∞`: indeterminate, not infinite. `NaN` is
therefore the correct value and not a shortcut, and the scaladoc says why so that nobody
"improves" it into an infinity later.

### D-114. Scored rows are generic in the date, rather than using `Periods`

`Scored[D]` and `BacktestResult[D]` take whatever the caller indexes its forecasts by — a
`YearMonth`, an `Int`, a label. `Periods` lives in `predictive` and `scoring` does not depend on
it; inventing a second period type here would be worse, and depending on `predictive` would put a
simulation module behind a scoring module that needs nothing from it.

The only thing the backtest does with a date is carry it through to the scored row, so a type
parameter costs nothing and keeps the dependency out.

### D-115. `RateComponent.project` takes the future's times, not a horizon

§5.10 sketches `project(p, group, horizon: Int, seed)`. A trend cannot be projected from a count:
"three periods ahead" is three months only if the time covariate is months, and the component has
no way to know what the caller's `t` meant — it is handed `t` for the data and nothing else.

So `project` takes `futureT: IArray[Double]`, the times to project at, and its length is the
horizon. The component stays stateless, which is what lets a model hold two of them without
either knowing about the data, and the suite checks the projection against the trend line
evaluated at exactly those times.

### D-116. `Mcmc.draws` bridges a fit to named values, because nothing did

A `Chain` carries unconstrained points; `Draws` carries named constrained ones. The first is what
the sampler needs, the second is what a CSV row is, what ArviZ reads, and what a predictive check
has to invert back into parameters. Nothing in the library turned one into the other — which means
`StanCsv.render`, shipped in phase 5, has had no way to be called on a fit since phase 5.

`Mcmc.draws(model, chains)` is that bridge, in `inference` because it is the lowest module that
sees both a `Model` and a `Chain`: `Draws` lives in `core` and knows nothing of models, and
`transforms` knows nothing of chains. It writes the **declared** blocks only, in `params.names`
order, because that is the shape `Model.unconstrain` can invert — a derived quantity has no
unconstrained point of its own.

`Checks.posteriorPredictive` reads such a row back by walking the model's own layout, block by
block, rather than by splitting names on a dot: the second works until a block's name contains one.

### D-117. The persistence gets a Beta(2, 2) prior, which cancels the stationary singularity

`Ar1Trend` initialises its wobble from the stationary distribution, whose scale is
`tau/sqrt(1 - phi²)`. With a uniform prior on `phi` over (-1, 1) that scale is unbounded at the
boundary, and the posterior inherits the singularity.

The reference run measured what that costs: **173 divergent transitions in 32 000** with a uniform
prior, at a target acceptance of 0.99, against **1** with a Beta(2, 2) on `(phi + 1)/2`. The Beta's
density is proportional to `1 - phi²`, which is exactly the reciprocal of the squared stationary
scale, so the two cancel and the geometry becomes ordinary. It also says something defensible —
that a unit root is less likely than a middling persistence — which is what a model that assumes
stationarity ought to say.

Both the Scala component and `reference/build_nowcast_reference.py` carry it, because the
cross-comparison is only meaningful if the two models are the same model.

### D-118. The hierarchical dispersion is bounded, for a numerical reason

`GammaPoissonHierarchical` declares `alpha` on `(1e-3, 1e6)` rather than merely positive.

The inferential part of that is free: as `alpha` grows the groups become identical and the marginal
becomes Poisson, so with an exposure of about ten per group nothing above a few hundred is
distinguishable from infinity. The bound at `1e6` is four orders of magnitude above anything the
data can speak to.

The numerical part is the reason it is there. Above `alpha` of about `10^13` the negative binomial's
**gradient** with respect to `log alpha` degenerates (D-119). Unbounded, a chain wandered there
during warmup and the step-size adaptation froze it at `10^-32`: the fit then reported one chain at
`alpha = 3e21` and another, correct, at 3.9, and the two methods' comparison came out as nonsense
rather than as a failure. Bounded seven orders of magnitude below the breakdown, that cannot
happen — and the fit went from 1 minute 47 to 1 second.

### D-119. The negative binomial's gradient degenerates for a huge shape: reported, not fixed

Measured while diagnosing D-118, on `LogMass.negativeBinomial(1, alpha, alpha/10)` differentiated
with respect to `log alpha`:

| `log alpha` | value | gradient | what it should be |
|---|---|---|---|
| 10 | -7.6955994936 | -1.8e-3 | correct |
| 20 | -7.6974148246 | -6.6e-7 | correct |
| 30 | -7.6974149070 | **+1.2e-2** | wrong sign, ~1e-13 |
| 38, 41, 50 | -7.6974149070 | **-2.0 exactly** | ~0 |

The **value** is right everywhere — it converges to `Poisson(1 | 10)` to the last bit, which is
what `Real[A].lbeta` was made a primitive for (D-38). It is the derivative that collapses, and a
wrong constant gradient is worse than a wrong value because the sampler follows it.

This is phase 2's component, and fixing it means reworking the adjoint of a cancelling expression —
out of this phase's scope. Phase 9 keeps its own models away from the region (D-118) and reports
the measurement here. Anyone writing a model whose dispersion can reach `10^13` should know that
the gradient there is not to be trusted.

### D-120. The predictive statistic is the arrival diagonal, not the creation row

`Checks` replicates the number of reports that **arrived** in each calendar period — the cells with
`month + delay = period` — rather than the number of events created in each month.

Creations in the recent months are precisely what nobody has observed; they are what the model is
for. Checking a model against its own estimate of them would be checking it against itself. Reports
per period is the series that exists, and a model that gets the rate right while getting the delay
wrong will match the totals and fail the diagonal, which is the failure worth catching.

### D-121. The hierarchical rates are integrated out, and the mixture is summarised by hand

`GammaPoissonHierarchical` samples only `alpha`: the per-group rates are integrated out
analytically, since `theta[j] ~ Gamma(alpha, alpha)` against a Poisson leaves a negative binomial.
That makes the fit one-dimensional and fast, and it removes `J` parameters from the geometry.

What it costs is that the rates are no longer sampled, so `theta` reconstructs each one as a
**mixture** of `Gamma(alpha + n, alpha + e)` over the samples of `alpha`, by the law of total
variance: the mean of the conditional variances plus the variance of the conditional means. The
second term is the uncertainty about `alpha` — exactly what empirical Bayes drops — and it is
asserted exactly rather than statistically, because a mutation that removed it survived every
statistical test in the suite.

### D-122. A size is its own model, and the cap is a parameter with no default

`Forecast` asks a `SizeModel[P]` how big an event is, rather than taking sizes from the template
pool. A pool says which kind of event happens; how large it is depends on the application, and the
log-normal answer — trending, depending on how late the report was — is provided because it is the
usual one.

The cap is optional and has no default. A log-normal has no largest value, so a long enough
simulation will draw something absurd, and one absurd event can dominate a total and make an
interval meaningless. Capping says sizes above some value do not happen in this application;
leaving it off says they do. Neither is the library's business to assume.

### D-123. The reference posterior records its one divergent transition rather than reseeding

`reference/build_nowcast_reference.py` asserts at most three divergent transitions in 32 000, not
zero, and the fixture's `inference` block carries the actual count — one.

Zero would have been obtainable by trying seeds until one gave it, which is exactly the practice
the repository forbids elsewhere. One divergence in 32 000, with a worst R-hat of 1.0005 and a
smallest bulk effective size of 8 076, is a sound reference; hiding it would make the fixture less
trustworthy, not more.

### D-124. `nowcast` borrows three modules in test scope only

`ad % "test->test"` for the dual-number oracle, so the count model's gradient is checked the way the
ported posteriors' are; `diagnostics % Test` for the convergence guard and `Sbc`; `stanIo % Test`
for the reference-summary parser. None of `nowcast`'s own sources depends on any of them, and the
module graph of §4 is unchanged for anything that ships.

### D-125. Calibration ranks the interpretable parameters, not the innovations

`DelayCountModel.generative`'s `named` returns `a`, `b`, `phi`, `tau`, `cut0` and `beta` — not the
twelve innovations of the AR(1) nor the increments of the cut points.

The innovations are standard normal by construction and there are as many of them as there are
months, so ranking them would multiply the number of checks, and the announced failure rate with
it, without testing anything the rate they build does not already test. The rate is ranked through
`a`, `b`, `phi` and `tau`; a mistake in how the innovations assemble into it shows up there.

### D-126. The full fit is not asserted to be wider than the shortcut at four groups

The phase's criterion asks for `GammaPoissonHierarchical` to be "notably more uncertain" than
`GammaPoissonShrinkage` with four groups. Measured over six seeds, the ratio of their interval
widths ran from **0.852 to 1.148** — the full fit is sometimes narrower.

That is not a defect, and the reason is worth stating. The shortcut's width is set by wherever its
point estimate landed, and with four groups that estimate ranged from 1.3 to 10.8 across seeds: a
large `alphaHat` makes the shortcut absurdly confident and a small one makes it wide. "More
uncertain" is therefore a statement about the **dispersion**, not a guarantee about every group's
interval, and that is what the suite asserts: `alpha`'s own relative posterior spread is 4.3 to
12.6 at four groups against 0.125 to 0.139 at two hundred, thirty to ninety times wider, and the
two methods' per-group answers differ by 12 % to 58 % against under 1.6 %.

### D-127. Nine blocks need a nested sub-spec, because `mapN` stops at eight

`ParamSpec`'s `mapN` is written out for arities two to eight. `Ar1TrendHierarchical` declares nine
blocks, so its AR(1) part — `phi`, `tau`, `eps` — is composed as a sub-spec of its own and unpacked
into the flat parameter class.

The declared names and their order are identical to a flat declaration, so nothing downstream can
tell: a CSV row, a summary table and `Model.unconstrain` all see `muA, muB, sigmaA, sigmaB, aRaw,
bRaw, phi, tau, eps` in that order. Adding a ninth arity was the alternative; nesting costs three
lines at one call site and the arity would cost thirty in a public file, for a model that is
already at the edge of what one component should declare.

### D-128. Centred and non-centred are a flag on one component, not two components

§5.10 asks for "centrée ou non centrée" as "un réglage, pas deux modèles", and that is what
`Ar1TrendHierarchical(centred = ...)` is. The two parameterisations describe the **same posterior**
and differ in one place each: how the group effects are read (`a[g]` itself, or
`muA + sigmaA * aRaw[g]`), and which prior the declared effects carry (the group prior, or a
standard Gaussian).

The suite asserts both halves of that: the rates agree to 1e-14 for parameters that describe the
same levels, and the two priors **differ** — because a flag that changed nothing would be a flag
that does nothing. The default is non-centred, which is the one that still samples when `sigmaA`
approaches zero.

### D-129. `LocalLevel` projects with `phi = 1`, which is what makes it a walk

`Ar1.project(1.0, sigma, last, horizon, seed)`: the persistence is one, so there is no pull back to
a level and the forecast is the last value plus accumulated noise. Its mean is flat and its spread
grows as the square root of the horizon — the honest statement that the further out you look the
less you know, and the exact opposite of a trend, which claims to know the direction better the
further it extrapolates.

That is also how the component answers the phase's criterion. It has no trend parameter, so it
cannot report one; the measurable version of "does not detect a trend" is that its projection does
not drift, which is asserted over 20 000 seeds at eight horizons.

### D-130. The whole group is simulated inside one future, never forecast separately and added

`Forecast.byGroup` loops over the groups **inside** each simulated future, from one sample from the
posterior. The alternative — forecast each group on its own and add the ensembles afterwards — is
easier to write and wrong: the groups share the AR(1) wobble, the delay's shape and the
hyperparameters, and simulating them in separate runs makes those shared things independent. The
total's interval then comes out too narrow, which is the same error as adding quantiles and just as
invisible.

The rule is a function of the group so that contributions can be keyed by it, which is what lets
the per-group ensemble and its `total` come out of one simulation. The suite asserts that keying
the same run two ways gives totals that agree exactly — keying is labelling, and if it changed a
single draw the two would differ.

### D-131. `ModelError.calibrate` takes its scoring rule as an argument

The scale of the model's own error is calibrated by widening past forecasts by each candidate and
keeping the one that scores best. That needs a scoring rule, and `predictive` does not depend on
`scoring` — by the module graph of §4, and usefully, since a scale calibrated under one rule is not
calibrated under another.

So the rule is a parameter: `Crps.ensemble` is what anyone would pass, and the suite passes it
through a test-scope dependency rather than a shipping one. The convention is that **lower is
better**, which CRPS, the interval score and the log score all are; a rule where higher is better
must be negated by the caller, and the scaladoc says so.

Two details the suite pins. Widening draws one `eta` **per sample**, not one per ensemble: one per
ensemble would shift it bodily and leave its width alone, which is the opposite of the intention.
And every candidate is scored on the same underlying noise, derived from the seed and the
candidate's index, so the comparison between candidates is a comparison of scales rather than of
two draws of noise — and the whole search is a function of its seed, which is asserted directly.

### D-132. `calibrate` is not generic in `F`, because it interprets `State` itself

It takes a `Seed` and returns a value, like `Ar1.project` and `Simulator.run`: a grid search is one
answer rather than a program the caller composes with, so threading an `F` through it would be
ceremony. The dead `[F[_]: Monad: Rng]` it was first written with was caught by the compiler's
unused-parameter warning under CI's fatal-warning settings, which is the second time this phase
that those settings found something a local build would not.

### D-133. Every rate component is total in its time axis, and in its group

Found by the manual: a chapter asked for the rate at times beyond the data's, and
`Ar1Trend.logRate` **threw** — it indexed the wobble by month without checking that there was an
innovation for it. That breaks 2.1's rule that a public function returns a value rather than an
exception, and it had been there since phase 9.

All three components now return `NaN` for a month whose innovation was never declared, and for a
group that does not exist. `NaN` rather than an exception because it is the library's convention
for outside-the-domain, and rather than silently reading the first group's rate because that is a
plausible-looking answer to a question about a group that is not there. The future is reached
through `project`, which is given its own times, and the manual now says so where the mistake was
tempting.

### D-134. The two rate variants cannot be separated by their predictive score, and the chapter says so

§9.3 asks chapter 8 for a worked comparison of two rate variants. It is there, and its finding is
that the comparison is **inconclusive**: measured across three trend strengths (0.6, 1.5, 3.0 a
year) and two horizons (10 and 24 periods), the ratio of the walk's mean CRPS to the trend's ran
from 0.990 to 1.002 — and at the longer horizon the walk was marginally ahead twice, on data the
trend component generated.

The reason is worth the chapter's space. A walk forecasts from the last level, which already
embodies what the trend has done, and its uncertainty widens with the horizon; on a smooth
exponential series that tracks the truth about as well as extrapolating the slope, and the score is
dominated by the rate's own uncertainty, which both inflate the same way. What does separate them is
the **parameter**: fit the trend component to walk-generated data and ask whether its trend excludes
zero, which is what `MultiGroupFitSlowSuite` asserts.

Writing a rigged example that made the trend win was the alternative. Reporting the measurement is
more useful, and it demonstrates the chapter's own cautions about short horizons and single
realisations instead of merely stating them.

### D-135. `Mcmc.run` is a fold over `Mcmc.step`, so a stream and a batch cannot drift apart

A pure program wants a whole chain in one call; a stream wants one iteration, a state, and the
chance to stop in between — because an effectful sampler must be cancellable **between**
iterations and never half way through a transition (§5.12).

Those could have been two loops. They are one: `Progress` carries the point, the adaptation and the
frozen tuning, `step` does one iteration, and `run` is a `tailRecM` over `step`. There is therefore
one implementation of the warmup schedule, of the step-size restart when the metric changes, and of
the freezing of the tuning at the warmup boundary — and "the streamed chain equals the folded
chain" is true by construction rather than by two implementations agreeing.

Rewriting phase 4's loop is the kind of change that needs evidence rather than argument. The whole
suite passed unchanged afterwards — the eleven leapfrog and `build_tree` fixtures, the nine
posteriordb reference posteriors, every SBC suite, all on fixed seeds — which is what says the
observable behaviour did not move.

`step` takes no `AdaptationSettings`: the adaptation state carries everything it needs, and the
parameter it was first written with was dead. The compiler's unused-parameter warning found that
under CI's fatal-warning settings, which is the third phase running where those settings caught
something a plain local build does not.

### D-136. `RefRng` runs the pure programs through a `Ref`, rather than reimplementing them

`RefRng.normal` is `ref.modify(seed => Rng[Rand].normal.run(seed).value)`. It does not implement a
Gaussian: it interprets the **same program** the `State` interpreter does, and only changes how the
seed is carried.

That is the hinge of the module. The library's claim is that a fit is a function of its seed, and
every test of a model is pure; if the effectful interpreter drew even slightly different numbers,
nothing run in `IO` could be reproduced by a pure test and the test suite would stop covering the
code anyone actually runs. Reimplementing the generators would make that claim rest on two
implementations agreeing — this way they cannot differ, and the suite asserts it holds for
interleaved longs, uniforms and normals, in that order, because a generator that drew the right
numbers in the wrong order would pass a test of each method alone.

### D-137. One generator per chain, seeded `seed.fold(chain)`

A `Ref` is safe to share between fibres, and sharing one would be wrong: what each chain drew would
then depend on the order the scheduler happened to run them in, and a parallel fit would not equal
a sequential one.

So `Sampler.chain` makes its own `RefRng` at `seed.fold(chainId)` — the same derivation
`Mcmc.runNuts` uses for its chains. That is what makes "parallel equals sequential, bit for bit"
hold, and the suite asserts the four-chain `IO` fit equals `Mcmc.runNuts` on the same seed value for
value, not in distribution.

The shared-`Ref` case is tested anyway, for what it is worth: eight fibres drawing from one
generator get 200 distinct values which are exactly the multiset the pure interpreter would have
produced. Which fibre got which is not asserted, because it is not knowable — and that is the
reason the sampler does not share one.

### D-138. `Mcmc.row` is public, so there is one place that knows how a point becomes a row

A `Chain` holds unconstrained points; a CSV line, an ArviZ array and a streamed `Draw` all want the
named constrained values in `params.names` order. `Mcmc.draws` had that walk inside it; the
streaming sampler needs it per iteration, and copying it into `effect` would have been two
implementations of the same layout traversal.

### D-139. One CmdStan file holds one chain, and asking otherwise is refused

`PosteriorCsv.write` takes draws of **one** chain and raises a named error for more, rather than
writing the first and dropping the rest. `writeAll` is the one to use after a fit: it writes
`<stem>-1.csv`, `<stem>-2.csv` and so on, numbered from one as CmdStan numbers them, and returns the
paths it wrote.

Silently truncating a four-chain fit to its first chain is the failure worth preventing: the file
would look right, parse fine, and summarise a quarter of the posterior. The refusal says which
method to use instead, because an error that only says no is half an error.

### D-140. A CmdStan file with a header and no draws is malformed

Found by writing the effectful reader. `StanCsv.parse` accepted a file whose only line was a
header, returning a posterior of zero draws — from which every summary comes back `NaN` with
nothing to say why. A truncated file and a mistyped path that happens to exist both look like that.

It now returns `Malformed`, which is a behaviour change to phase 5's codec: the stan-io suite
passed unchanged, since a real CmdStan file always has at least one draw. What is deliberately
**not** detected is a file whose header is not a plausible CmdStan header — any comma-separated
line is one, so claiming to catch that would be claiming more than can be done.

### D-141. `BacktestRunner` streams, and the no-peeking contract stays the caller's

The loop phase 8 left out (D-111) lives here, and it is a `Stream` because a backtest refits once
per origin — the most expensive thing the library does. A stream lets the rows be watched as they
arrive, written out one at a time, and stopped after any of them; the suite asserts that taking two
rows costs **two** refits, which is the only property that distinguishes this from a list.

The forecast is a function from an origin to an ensemble in `F`, so the refit is the caller's and
the runner knows nothing about models. That also means the runner cannot enforce the contract that
matters — no fit may see its own target — so chapter 8 states it and says what happens when it is
broken.

The rows are phase 8's `Scored[D]` rather than a new `BacktestRow`: §5.12 sketches the latter, and
`Scored` already carries exactly those fields, having been built for exactly this.

### D-142. The graphical statistics live in `diagnostics`, not in `plot`

`Density`, `Ranks` and `Ecdf` are statistics that happen to be looked at as pictures. They are
compared against ArviZ, they have nothing to do with Vega-Lite, and a reader who wants a kernel
density estimate without a figure should not have to depend on a plotting module to get one. So
they sit in `diagnostics` next to `Convergence` and `Summary`, and `plot` depends on them.

That also keeps `plot`'s own suite honest about what it is testing: everything numerical is
already covered against the reference file, and what is left for `plot` is whether the right
numbers reach the right encodings.

### D-143. Vega-Lite's schema is committed, and the validator is a test dependency

`modules/testkit/src/main/resources/reference/plot/vega-lite-schema.json` is Vega-Lite v6's own
schema, 1.9 MB of it, with its version in a file beside it. It is the independent reference the
specifications are checked against — Vega-Lite's opinion of them, not this library's.

`com.networknt:json-schema-validator` is therefore a **test** dependency of `plot` and of
`examples`, never a dependency of the published library: nothing at run time validates a
specification, because a specification that this library built is either right or a bug.

Its 3.x API is not its 2.x one — `SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_7)`
replaces `JsonSchemaFactory.getInstance(VersionFlag.V7)`, and `Error` replaces
`ValidationMessage` — and it carries jackson 3 under `tools.jackson.databind`. The suites validate
from a string with `InputFormat.JSON`, which needs none of that to be visible.

### D-144. A faceted specification hoists its data, and each layer filters itself back out

Found by the schema, which is the whole argument for having committed it. `VegaLite.spec` inlines
each layer's own data, and wrapping such a specification in a `facet` is rejected: Vega-Lite's
facet operator reads its data at the **top** level, so the object matched no branch of the schema
and the error came back as "`facet` is not defined in the schema".

A faceted plot therefore pools the rows of every layer into one dataset, tags each row with the
layer it came from, and gives each layer a `filter` transform on that tag. Without the schema this
would have shipped and shown a reader an empty panel.

### D-145. `Html.report` and `Html.page` are one renderer

A demonstration page needs a heading and a caption per figure; `PlotFile.writeHtml` needs neither.
Two renderers would be two places that pin the vega versions, escape the titles and install the
error hook, and they would drift. So `page` is `report` with nothing to say, and the suite asserts
that the plain page carries no empty heading, caption or opening paragraph.

### D-146. ArviZ's ranks are ordinal, and this library's are too

`arviz.stats.stats_utils._float_rankdata` assumes no ties and ranks by position, where SciPy's
`rankdata` averages them. On samples from a posterior ties are measure zero, so the two agree on
anything real — but the reference file holds a matrix with three equal values in it, deliberately,
and only the ordinal convention reproduces it. `Ranks.pooled` sorts stably, so equal values keep
the order they arrived in and the ranks are a function of the data rather than of the sort.

### D-147. The simultaneous ECDF band is estimated by simulation, and takes a seed

Säilynoja, Bürkner and Vehtari (2022) adjust the pointwise level until the whole curve stays
inside with the stated probability. There is no closed form, so the adjustment is estimated by
drawing complete samples from the reference and taking a quantile of how extreme the most extreme
point of each is. That makes the band a function of a `Seed`, which is a parameter rather than a
hidden global, and makes the figure reproducible.

The pointwise band stays public beside it, because the suite's job is to show that the pointwise
one does **not** cover what a reader assumes it covers.

### D-148. The fictional world's unit of time is the month

§9.2 does not say what a period is. The month is the unit `Periods`, `ReportingTriangle` and
`DelayCountData` are written in, so a history of this world can be handed to the count model of
`nowcast` without rescaling anything — which is the point of having one invented world rather than
one per chapter.

`World` is a value with the views the examples read: `arrivals`, `counts` by city and month,
`triangle` by delay, and `visible(maxLag, asOf)` for what an observer standing in a given month
can see. A reporting delay longer than `maxLag` is in no cell, because the lag is the horizon of
the model that reads the triangle.

### D-149. The demonstration page is a pure function of its settings

`CatalogueDemo.figures` returns the page's figures as values and the `IOApp` around it only writes
them. Three things follow. The suite validates every figure of the **real** page against the
committed schema, rather than hand-built data that happens to resemble it. The page is reproducible
from a seed, which the suite asserts by building it twice. And CI can build the same page under
reduced settings — `CatalogueDemo.quick`, the same code with fewer samples — in seconds.

The two models on the page are small on purpose: a gamma-Poisson likelihood with a rate per city
needs every figure in the catalogue — pooling to compare, dispersion to be sensitive to, a held-out
year to forecast — and is cheap enough to fit twice and calibrate.

Two claims about them are asserted beyond the figures, because a broken model would still draw:
`pointwise` sums to `logLikelihood`, and a draw from the prior survives the round trip through the
unconstrained space that calibration puts it through.

### D-150. A browser's opinion of the page is a Node script, run in CI

A specification can validate against the schema and still throw when Vega runs it — an encoding
Vega-Lite accepts and Vega cannot execute, a transform that cannot find its field, a pinned version
that no longer loads. Only a renderer can say, so `scripts/smoke-plots.mjs` opens the page in
Chromium through playwright, waits for every figure to draw, and fails on anything written to the
console, thrown, failed to load, or reported into the page's own error box.

It is a **CI and development** dependency, pinned in `scripts/package.json`, with its own
`node_modules` ignored; nothing in the build or the library depends on Node. And it never compares
images: what it asserts is that each figure produced a drawing and that nothing complained. The
mutation that proves it works is a mark renamed to something Vega-Lite's schema still accepts —
the page then reports `TypeError: Cannot read properties of undefined`, and the step fails.

### D-151. The page is built by a command, because there is no site job yet

§8.2 asks for the demonstration page to be published with the site. Publishing is off (D-1): there
is no site project, no release branch and no Pages job, so there is nowhere to publish it to. The
page is therefore built by `sbt 'examples/runMain bayes4s.examples.CatalogueDemo <path>'`, chapter
12 says so, and CI builds and renders it on every run. When the site is turned on, the page is one
more file to copy and the command is already there.

### D-152. The site is generated by `sbt-typelevel-site`, and never deployed

§9.2 asks for the manual to be published with `sbt-typelevel-site` on GitHub Pages. Publishing is
off (D-1) and the repository is private, so there is nowhere to publish it to — and §10.1 makes
publication a decision for the maintainer rather than a default. `tlSitePublishBranch := None` with
`tlSitePublishTags := false` is what separates the two: CI **builds** the whole site on every run,
and there is no deployment job, no Pages permission and no token.

Turning it on later is one setting and a regeneration, as with publishing itself.

Two details of the wiring are worth recording because neither is obvious.

The plugin adds its job through `ThisBuild / githubWorkflowAddedJobs +=` inside the **docs
project's** settings, so a `~=` on that key in `build.sbt`'s build-level section runs *before* the
job exists and silently does nothing. The mapping that fixes the job's OS — `ubuntu-22.04`, the
retired image of D-15 — therefore lives in the `docs` project's own settings, after the plugin's.

And laika parses a page's content as markdown unless told otherwise, which a specification full of
colour codes does not survive: `["#0072B2", …]` is read as a link reference and the build fails
with "unresolved link id reference". `laikaConfig := LaikaConfig.defaults.withRawContent` is what
lets the figures through, and removing it fails the site build with 120 errors rather than quietly
dropping them.

### D-153. A figure in the manual is an HTML fragment that mdoc prints

The manual's pages are written by mdoc and rendered by laika, so `Html.page` — which owns a whole
document — cannot be what puts a figure in a chapter. `Html.scripts` is the three pinned script
tags a page needs once, `Html.embed(id, spec, alt)` is one figure, and a chapter emits both from an
`mdoc:passthrough` block. The figure is therefore drawn from the current build every time the
manual is compiled, and a stale image is impossible.

`alt` is a required argument rather than an option. A figure drawn by a script is invisible to a
reader who cannot see it and, until it draws, invisible to everyone; the text is rendered inside
the container, so it also stands in when the script never runs. The browser smoke test asserts that
every figure has one.

The container is **not** cleared when the figure draws: Vega replaces the contents itself, and
removing the fallback text as well deletes the figure. That is what the first version did, and only
Chromium noticed — the specification was valid, the page was correct, and the figure vanished a
moment after appearing (docs/validation.md).

### D-154. The manual's checklist is a script, not a habit

§9.5 is a list of ten promises about the manual. Five of them are mechanisable and
`scripts/check-manual.py` checks those five on every run: every capability of §1.4 has an example
(through `docs/manual/capabilities.csv`, which maps each promise to a chapter and a marker), every
`BayesError` is in appendix B, no example uses `throw`, `var`, `while`, `asInstanceOf` or `.get` on
an `Either`, no line is wider than a hundred columns, and every chapter whose subject is a
diagnostic, a check or a forecast draws a figure.

It also keeps the README honest. The README's quick start is not compiled by mdoc — the README is
not a manual page — so the check requires every line of it to appear in chapter 0, which *is*
compiled. The README can therefore show less than the chapter, never something different.

The rule that found the most was the one about `.get`: ten examples across four chapters used
`.toOption.get`, which §9.2 forbids in so many words. They are now `getOrElse` where a neutral
value exists and `map` over the `Either` where none does — which is what a reader has to write
anyway, and is the better teaching for it.

### D-155. The manual is set in one invented world, arranged once

`examples.LibraryHistory` turns the invented world into what a count model reads: a grid of group,
month of arrival and processing delay, with the cells nobody has heard about yet masked off, plus
the delay shares, the exposure, the corrected counts and the book returns. Chapters 7, 8 and 11 all
start from it, so a reader who follows them in order is never asked to learn a second world, and
the arrangement has a suite of its own rather than being retyped per chapter.

`docs` therefore depends on `examples`. Both are unpublished, so this costs nothing and buys the
thing §9.2 asks for: the long examples are compiled **and tested** code the manual includes by
reference, not prose it repeats.

### D-156. Three claims in the manual were changed to match what the code actually does

The figures and outputs in the manual are produced by mdoc, so a claim in the prose can be checked
against the output beside it. Three were wrong, and the prose was corrected rather than the
examples engineered to agree with it (docs/validation.md records all three):

- a robust prior on the between-cluster spread was said to widen the upper end of its interval; on
  twelve clusters whose spread is clearly not zero, the two priors agree to two decimals;
- full Bayes was said to be wider than empirical Bayes with four groups; over thirty-six months the
  two agree exactly, and over one month the **full** version is the narrower one, because the
  posterior of the dispersion puts its mass far above the maximum-likelihood estimate;
- the sum of two anti-correlated parts' 90th percentiles was said to exceed the percentile of the
  total by about a third; it is half again as large.

The second is the interesting one, because it contradicts the plan's own shorthand for this
comparison. The honest statement is not "full Bayes is wider with few groups" but "empirical Bayes
replaces a distribution by one point, and when that distribution is wide and skewed the point is
not representative — in either direction".

### D-157. The manual teaches its own vocabulary before it uses it

The complaint that prompted this was that the manual reads as though you already know both the API
and the statistics. Two different gaps, and they wanted different answers.

**The statistics** are now `docs/manual/the-ideas.md`, a page with no code in it: what a posterior
is, what a sampler does and why warmup exists, what a divergent transition means and what
non-centred fixes, why a prior cannot say nothing, what shrinkage is, what a reporting delay does
to a count series, why percentiles are added last, and what a proper score is. It is linked first
from the index and from the chapters that lean on it hardest. A reader who knows all of it loses
nothing by skipping it, which is why it is a page rather than a chapter.

**The API** was the worse gap, because the manual was using vocabulary it never introduced:
`.lift[A]` appears forty-eight times and was explained once, in appendix A, which is the last place
anyone looks. Chapter 0 now ends its model with six glosses — one per unfamiliar token, each
pointing at where it is taught — and chapter 1 opens with the seven words every example uses, with
`Real[A]` and `.lift[A]` demonstrated on their own before either appears inside a model.

The principle: a reader meets each piece of vocabulary in a two-line example before meeting it in a
twenty-line one.

### D-158. The reference appendix is checked against the code, name by name

"Exhaustive" is a claim that decays. `docs/manual/appendix-e-every-knob.md` lists every parameter
block, constraint, settings field, `Init`, rate and delay component, figure, scoring function and
effectful entry point — and `scripts/check-manual.py` extracts those names from the sources and
fails if one is missing from the page. Adding a twelfth constraint without documenting it is a red
build, which is the only way a reference page stays true.

Two details of that check are worth recording, because both were wrong first.

A substring match accepted `ParamSpec.pureX` as evidence for `ParamSpec.pure`, so a match that ends
on a word character now has to end at a word boundary — while a template that already ends in
punctuation, such as `` `sbcPlot( ``, needs no guard.

And a regex for "the class that extends `RateComponent`" matched whatever class happened to sit
above the component's closing paren, because a component's parameter list contains `(Double,
Double)` pairs and a non-greedy match ran past them. Each `extends …Component` is now paired with
the declaration immediately above it.

Appendix **D** is deliberately absent: §9.3 reserves it for the optional `rethinking` module, which
is not built. The page says so, so that a reader does not go looking.

### D-159. Every numbered chapter links the glossary, and the width rule ignores a comment

§9.6 asks a chapter that uses the book's vocabulary to name the glossary at the first occurrence.
Where that occurrence is, is a judgement; that there is one is not, so the check is that every
numbered chapter links `glossary.md` somewhere. All thirteen now do, at the place where the term
first needs it rather than in a boilerplate line at the end.

That had one consequence worth noting. The sentences that do this work — "this manual's word for
what you may have met as a credible interval" — *use* the term the glossary forbids, which is
exactly what `<!-- term-ok -->` exists for and what the glossary page itself does. The escape has to
sit at the end of the line it excuses, which made three lines exceed a hundred columns, so the
width check now measures the line with any trailing HTML comment removed: a comment is not text a
reader sees.

The six other terms the vocabulary check flagged in the new pages were genuine slips and were
reworded rather than excused — "draws an opinion" became "samples an opinion", "a million draws"
became "a million values". The escape is meant to be rare enough to read as a list.

### D-160. Scaladoc examples are compiled, and `@example` is forbidden

The Scaladoc existed and CI built it, but it had two code blocks in the whole library and no
examples at all: a reference that gives a signature and no call sends the reader back to the manual
for every method. Every entry point a model-writer touches now carries a worked example showing
the methods a caller actually uses.

The examples are **compiled**. Scala 3's scaladoc has a snippet compiler, and
`Compile / doc / scalacOptions += "-snippet-compiler:compile"` turns it on: a fenced `scala` block
in a doc comment is type-checked against the module's own classpath, so an example that stops
compiling fails `sbt doc` exactly as a manual example that stops compiling fails `docs/mdoc`. That
was proved before a single example was written, by putting a call to a method that does not exist
into a doc comment and watching the build go red.

The key has to be set **per project**. Scoped to `ThisBuild` it is silently unused, because
`Compile / doc / scalacOptions` falls back to `Compile / scalacOptions` rather than to a
build-level doc scope, and sbt says so only through `lintUnused`.

**`@example` is forbidden, and the check refuses it.** The snippet compiler does not look inside
`@example` tags: a block there renders beautifully and is never compiled, so a call to a method
that does not exist passes `sbt doc` without a word. Every example written during this work was
first put under `@example`, all of them "passed", and the trap was found only by deliberately
breaking one. They now live in the body of the comment under a `**Example.**` heading, and
`scripts/check-scaladoc.py` fails on any `@example` that contains a snippet.

Snippets are type-checked and **not run**, so an example can say what a call looks like but never
what it returns. Numbers belong in the manual, where mdoc evaluates them; an example here that
claimed a result would be an unchecked claim wearing the clothes of a checked one.

Three consequences for how the examples are written. A snippet sees its own module's classpath, so
`Real`'s examples use `Real`'s arithmetic rather than `LogDensity`, which lives a module above and
is a test dependency only — the first draft did not, and the compiler said so. Setup that would
drown the point goes in a `//{ … //}` block, which is compiled and not rendered. And an example
that must handle an `Either` handles it, because the examples are held to the same rule as the
manual's.

### D-161. The coverage map for examples, and a parser that had to learn to nest

`docs/scaladoc-examples.csv` maps each entry point to the methods its example must show, and
`scripts/check-scaladoc.py` checks that the example exists and names them. The two halves are
deliberately separate: `sbt doc` cannot be satisfied by writing code about something else, and the
check cannot be satisfied by writing plausible-looking code that does not compile.

The check's comment parser was wrong first, and the mutation round is what found it. Scanning
backwards from a declaration for the nearest `/**` finds the **inner** comment when an example
documents its own `def` — Scala's block comments nest — so six examples that had just been written
were reported as missing. It now scans comment spans forward, counting depth.

The list is curated rather than derived: it is the surface appendix E already claims to cover, so
the two agree by construction. Deriving it from every public member would demand an example of
every case class's `copy`.

### D-162. The `rethinking` façade is written from the documentation, and a script says so

The R package is GPL. Reproducing its function **names** and the **parameterisations its
documentation states** does not copy code; translating its source would make this module a derived
work under a licence incompatible with Apache 2.0. The rule, without exception: implemented from
the published documentation and the papers it cites, never from the source, which has not been
read; none of its text, examples or datasets reproduced.

A script cannot verify that rule. `scripts/check-rethinking-origin.py` enforces the mechanical
floor under it, in CI: no R syntax and no R files in the module, none of the package's fifteen
dataset names anywhere in the repository, and a stated provenance in the façade's own
documentation. Its one deliberate omission is a rule for R's `df$column`, because in Scala `$` is
string interpolation and the pattern fires on every interpolated name — a check that cries wolf
gets switched off.

*Amended by D-178*: the manual works through one of the book's experiments, on its own data.

The module is its own artefact (`bayes4s-rethinking`), so a user who does not want the book's
vocabulary never sees it, and it carries its own README saying all of the above. This is not legal
advice, and the plan says to confirm it with a lawyer before any public release.

**Running a package is not reading it.** The two rules the reference marks `confirm_with_R` were
confirmed by running `coda::HPDinterval` and `loo::waic` from CRAN and comparing numbers — the same
relationship the reference data already has with NumPy and SciPy, and the opposite of reading a
source. The script is `reference/confirm-rethinking-with-r.R`, beside the Python generators, and
`reference/` is never compiled. It deliberately needs neither the `rethinking` package nor a
toolchain to build it: `coda` *is* the algorithm §5.13 names, and `loo` is an independent
implementation of the same published WAIC formula, which is a better witness than the package would
be because it shares no author with it.

### D-163. The façade returns the core's types, and the 89 % default lives only here

`precis` returns `List[Summary]`, `PSIS` returns the core's `LooResult`, `extractSamples` returns
`Draws`. No parallel types, because a reader who learns the façade should be learning this library.
The suite holds that claim to account directly: `precis` is asserted **equal** to `Summary.of`, and
`PSIS`'s estimate equal to `Loo.psis`'s.

One consequence worth stating. The book's `precis` takes a `prob`; this one does not, because a
`Summary` row carries the 5th, 50th and 95th percentiles and nothing else, and a function that
accepted a mass and ignored it would be worse than one that does not offer it. `precisText`, which
computes the interval itself, is where the 89 % appears.

The book's 89 % default lives in this module only. The core always takes the mass explicitly: a
default that differs between two parts of one library is a trap.

### D-164. `Intervals.hpd` is now `coda::HPDinterval`, exactly

§5.13 says `HPDI` is `Intervals.hpd` with coda's algorithm, so the core's function **became** that
algorithm rather than the façade carrying a second one. The rule: the interval spans
`round(n × mass)` gaps between order statistics, and the index chosen is the one minimising the
width.

The detail that matters is the rounding. R's `round` is half **to even**, which is `Math.rint` and
not `math.round`; with half-up, two of the nine reference cases come out one order statistic wide
of the published interval. Brute-forcing the four plausible rules against the reference was what
settled it: floor 5 of 9, ceil 7 of 9, half-up 7 of 9, half-to-even 9 of 9.

This changed the behaviour of a published function — by one index, in the same direction a
different convention would — so it is recorded here as a change rather than an addition. The whole
diagnostics suite, including the `worked_examples.json` comparison that `hpd` was originally
written against, passes unchanged: both rules are consistent estimators and the test's tolerance is
a Monte Carlo standard error.

### D-165. `quap` works on the parameters' own scale, with numerical gradients

The book's `quap` is a quadratic approximation of the log posterior **as written**, not of its
unconstrained reparameterisation, and the reference data is explicit about it: the Gamma(7.5, 1.6)
kernel's mode is `(a-1)/b = 4.0625` on `lambda`'s own scale, which is not the mode of its
logarithm.

So `quap` takes a function of the constrained parameter vector rather than a `Model`, and
differentiates it by central differences. There is no automatic-differentiation path to a
constrained-scale density: `Transform.unconstrain` is `Double`-only, so a `Real[A]` function of the
constrained coordinates cannot be built generically, and going round through
`unconstrain`-then-`constrain` would differentiate an identity for nothing. For the handful of
parameters a quadratic approximation is honest for, `2n` evaluations a step costs nothing; for
anything larger, `ulam` is the path, which is what the book says too.

A flat or runaway posterior has no quadratic approximation, and the Cholesky of the curvature
failing is how that is detected: `quap` returns the reason rather than a number.

### D-166. Two additions to the core, and a Cholesky written in `Real[A]`

§5.13's last bullet asks for both.

`LogMass.zeroInflatedPoisson(k, p, lambda)` is the mixture — `p + (1-p) exp(-lambda)` at zero,
`(1-p) Poisson(k)` above it — written entirely on the log scale through `logSumExp` and `log1p`, so
a tiny `p` and a tiny rate are both exact. At `p = 0` it collapses onto the Poisson **exactly**,
which the suite asserts with `==` rather than a tolerance.

`LogDensity.lkjCorr(R, eta)` is the LKJ density on a correlation matrix:
`logConstant(K, eta) + (eta - 1) log det R`. The determinant comes from a Cholesky written in
`Real[A]` rather than from `core.linalg`, so the density is differentiable like every other one
here — the factorisation is a fold over an immutable vector of rows, which for the handful of
dimensions a correlation matrix has costs less than the mutation would be worth and needs no
annotation in the register.

Writing that factorisation is where the one real bug of the phase was: the diagonal's inner sum is
over the row **being built**, not over a row that does not exist yet, and the first version indexed
past the end of the vector. The reference cases caught it immediately.

### D-167. `Optimize.lbfgs` and `Optimize.hessian` take functions, not models

Both live in `core`, beside Brent, and take plain functions: `lbfgs` a value and a gradient,
`hessian` a gradient. Where the gradient comes from is the caller's business — reverse-mode
automatic differentiation when there is a model, central differences when there is not — and that
keeps the optimiser below `ad` in the stack where `Optimize` already was.

`lbfgs` is the two-loop recursion over at most `memory` remembered pairs, with Nocedal's scaling
and the standard guard that skips a pair with no positive curvature. The line search is
backtracking on the Armijo condition only, which is the simple half of a textbook one; three
details earn their place and all three were found by the tests rather than by reading:

- the **first** step is scaled by `1/|g|`. With no curvature remembered the direction is steepest
  descent and its length is the gradient's, which on Rosenbrock is 232: without the scaling the
  line search spent thirty halvings before its first useful move and the method did not converge in
  five hundred iterations.
- there is a **second stopping rule**, on the objective no longer changing to the resolution of a
  double. A gradient-norm test alone walks a flat valley for ever, which is exactly what
  Rosenbrock's is.
- a direction that is not downhill restarts from steepest descent rather than failing, because a
  memory can go bad and steepest descent always descends.

`hessian` differences the **gradient** rather than the value: `2n` gradient evaluations instead of
`4n²` function evaluations, and far less lost precision, since a second difference of the value
divides by the square of the step. The result is symmetrised, because the two one-sided estimates
of a mixed partial differ by rounding and a curvature matrix that is not symmetric is not one.

### D-168. `dmvnorm2` builds its covariance symmetrically, because the naive form is not

`diag(sigma) Rho diag(sigma)` written as `sigma(i) * rho(i)(j) * sigma(j)` is **not bit-symmetric**:
the entry below the diagonal multiplies the same three numbers in a different order and differs in
the last bit. `Linalg.cholesky` rightly refuses a matrix that is not symmetric, so the density came
out `NaN` for every one of the three reference cases.

The covariance is now built from the upper triangle and mirrored. The lesson generalises: anywhere
a symmetric matrix is assembled from a product, assemble half of it.

### D-169. `Init.Uniform` can draw several candidates, and the default is still Stan's

The failure the scheduled stress run kept hitting was never a sampler fault: it was the **start**.
`arma-arma11`'s log likelihood is an error recursion whose feedback term carries `theta`, so
outside `|theta| < 1` the errors grow geometrically over two hundred steps and the log density runs
to -1e30 and beyond. A uniform draw on (-2, 2) — Stan's default, and this library's — puts a chain
there often, and once there the step-size search collapses to 1e-50 and dual averaging drives the
adapted step to 1e-8. A chain with a step that small can no longer travel far enough to escape, so
it spends the fit going nowhere.

`Init.Uniform(radius, attempts)` draws `attempts` candidates and keeps the one with the highest log
density. One attempt — the default — is a single draw, consuming exactly `dimension` uniforms, so
every existing fit is unchanged. Measured on the seed that failed in CI: a single draw gave a start
whose log density was **-9.6e111**; four candidates were enough for all four chains to find the
posterior, and the fit ran **ten times faster**, because the trapped chains had been burning their
budget at the maximum tree depth.

Four designs were tried and three discarded, which is worth recording because each failed for a
reason:

1. **Restart a chain that explored nothing**, detected by tree-depth saturation. Implemented,
   tested, and **discarded**: at the failing seed two chains were trapped and saturation caught
   only one of them (90.3 % against 0.7 %). A detector that catches half the cases is worse than
   none, because it would be trusted.
2. **Restart a chain whose adapted step size collapsed**, relative to the step size found at
   initialisation. **Discarded on measurement**: three of the four chains began with a collapsed
   search — 1e-48, 1e-59, 1e-50 — and one of those three recovered perfectly. The signal does not
   separate the chains that fail from the chains that do not.
3. **Restart the chains that disagree with the majority.** Discarded on principle: it is sound
   nowhere and unsound somewhere, because on a genuinely multimodal posterior it deletes the
   minority mode. A library must not do that by default. `low_dim_gauss_mix` is in the same suite.
4. **Fix the start.** Intrinsic, per chain, no cross-chain comparison, no transition changed, and
   it addresses the cause. This one.

Why it is opt-in rather than the default: Stan draws one uniform point, and conformance with Stan
is a property this library asserts against Stan's own test cases. The default therefore stays a
single draw, and `runNuts` is unchanged — not nearly, exactly.

The attempts logic lives in `Mcmc.uniformStart`, against a `DiffFn` rather than a `Model`, so that
`startingPoint` and a caller holding a ported target — which is what the posteriordb suite holds —
share one implementation and cannot drift.

### D-170. The posteriordb suite starts from the best of four, and says so

That suite's claim is that this library's posterior agrees with Stan's reference. A start whose log
density is -9.6e111 does not test that claim; it tests initialisation luck. So the suite asks for
four candidates.

Nothing else about it is relaxed: the tolerances are the same, the seeds are the same, and the
guard that refuses to compare a fit whose Rhat is above 1.01 is the same — so an initialisation
that fails anyway is still reported rather than compared. The fixed-seed run passes, the seed that
failed in CI now passes all nine posteriors, and reverting the suite to a single draw brings the
failure straight back, which is the mutation that proves the change is load-bearing.

`-Dbayes4s.seed=<n>` now pins the root seed in stress mode as well. Diagnosing the failure of
9 November meant reading the seed out of a test's name and hand-editing a suite; one flag is
better.

### D-171. A function can remember the length of its tape, and the samplers ask it to

A tape starts with room for sixteen nodes and thirty-two edges and doubles whenever it is full. For
a model of a few thousand operations that is eight or ten rounds of allocating and copying inside
every gradient, and a sampler takes hundreds of thousands of gradients of one function whose tape
has the same length each time. The copying is not arithmetic and buys nothing.

`Reverse.presized(f, at)` reads `f` once at `at` and returns `f` together with the number of nodes
and edges that reading recorded. A tape made for such a function starts with that room. Three
designs were considered, and the two discarded ones are worth recording:

1. **A tape kept from one gradient to the next**, per thread or inside a kernel. It would save the
   allocation as well as the copying, and it is the larger gain. Discarded: the whole argument for
   the tape's mutation is that it is created in a call and dropped by it (the register above), and
   a kernel is a value that two fibres may run at once. Something mutable that outlives the call
   is exactly what this library does not have.
2. **A larger first size for every tape.** Discarded: no number is right. A three-node function
   would pay for a thousand nodes, and a model of fifty thousand would still grow six times.
3. **The size travels with the function.** Chosen. What is remembered is two integers in an
   immutable value; every gradient still writes a tape of its own; one sized function serves any
   number of concurrent gradients, which `ReverseSuite` asserts.

The size is a start and not a limit. A function whose tape is longer somewhere else — a branch
that records more — grows its tape there as it always has, and a function sized where it is short
is simply sized badly. Nothing can go wrong, only slower.

It changes no number. Where a tape's arrays start has no part in what is written on them, so the
value and the gradient are the same to the last bit, and so is every draw of a chain:
`InitSuite` compares the chains of `runNuts` with the same chains run by hand on a target that was
never sized, position by position.

Why a wrapper recognised by a type match, and not a member of `DiffFn`: `DiffFn` is the one-method
trait a model-writer implements, and the length of a tape is a detail of one of its three
interpreters. `Rev.Sized` is private to the library, `Rev.tapeFor` is the single place that asks
whether a function is one, and `presized` unwraps before it wraps, so sizing twice measures again
rather than nesting.

Who sizes: every place the library starts a chain of its own — `Mcmc.runNuts`,
`Mcmc.runNutsGenerative`, the short chain behind `Init.PriorMedian`, `Sampler.chain` and `Sbc` —
each at the point its chain starts from, for one more reading of the target per chain.
`Mcmc.run` does not: it is handed a kernel already built on a target, and a caller who drives it
directly sizes the target first, which is what `presized` is public for.

`Reverse.tapeGrew` is private to the library and exists for the suite: without it, a `presized`
that did nothing would pass every test, since doing nothing is also bit for bit the same function.

### D-172. Every category of an ordered logistic at once: private, and the same tape

`LogDensity.orderedLogistic(k, eta, cuts)` checks that the cut points are finite and increasing,
as it must — it cannot know it was just asked about the same cut points. A delay component asks
for every category of one set of cut points, so with `K` categories the cut points were checked
`K` times: `K²` comparisons for `K` categories of arithmetic. At twenty-four delays the checks
cost more than the distribution (the figures are in `docs/validation.md`).

`LogDensity.orderedLogisticAll(eta, cuts)` checks once and returns every category. Each category
is computed by the function `orderedLogistic` itself now delegates to, in the same order, so the
two cannot drift apart and a tape records **the same nodes in the same order**.

That last property was a choice, and the alternative is recorded because it is tempting. Two
neighbouring categories both need `eta - cut`; computing it once would shorten the tape by a
fifth and give the same derivative. It would not give the same *bits*: the adjoints would be added
in another order, the last digit of a gradient would move, and a sampler would follow another
trajectory from the first transition on. Every fit made with these components would then come out
as different draws from the same posterior — harmless statistically, and a silent break for
anyone who stores fits and compares them. So the tape is left exactly as it was, and the shorter
one is available later as a deliberate change that says so.

It is `private[bayes4s]` because it has no name in Stan, and a public name on `LogDensity` is a
naming decision (the appendix of names, the rule about Stan's vocabulary) that this change did not
need: the components are its only callers. A model-writer who needs a whole distribution uses
`OrderedLogitDrift` or `OrderedLogitDriftByGroup`, which are public.

`increasing` also stopped building a `List` of the cut points to ask whether each is finite. That
is the same answer by an index.

### D-173. The rank transform is one sort, and a sample with a `NaN` has no ranks

`averageRanks` was correct and quadratic. It sorted the draws into a `List`, then walked that list
by position for every draw and appended to another: the square of the sample for each call, and
`rhatRank` and `essBulk` call it three times per parameter. On four chains of six hundred draws
that is 45 ms a call, and a summary of two hundred parameters spent half a minute there.

It is now one stable sort and three passes over arrays: the order of the draws, for each place the
first and last place of its run of equal values, and the order turned round. The rank of a draw is
half the sum of the first and last ranks of its run, which is the same integer divided by two as
before — so the ranks are **the same doubles**, and everything computed from them is unchanged to
the last bit. The suite checks them against the definition (one more than the number of draws
below, plus half the number of other draws equal), which costs the square too and is therefore
kept to small samples, where it runs eighty of them.

Two things about equality were kept exactly. The sort is by `Ordering[Double]`, which puts `-0.0`
before `0.0`, and the runs are found by `==`, which calls them equal: the two zeros are one value
and share their ranks, as SciPy's `rankdata` has it. And a run is compared with its **first**
draw, as before, not with its neighbour.

One thing changed, and it is a defect corrected rather than a behaviour altered.
`Convergence.rankTransform` is public, and on a sample with a draw that was not a number it threw
`NoSuchElementException: key not found` — an exception from a file whose first paragraph says it
returns `NaN` for a sample it cannot summarise. Nothing in the library could reach it: `rhatRank`
and `essBulk` refuse a sample that is not finite before they rank anything. A caller could. The
choice was between ranking the `NaN` last, as the sort would, and saying that the sample has no
ranks; the first returns sixteen plausible numbers for a sample with a hole in it, so it is the
second. Every draw of the transform is `NaN`, which is also what `rankdata` does when asked to
propagate.

An infinite draw is not a `NaN` and is ranked where it belongs, at an end, as it was.

No `var` and no `while` were needed, so the register above is unchanged.


### D-174. A performance pass that moves no number: five kinds of change, kept only if it pays

The maintainer asked for the library to go faster without giving up anything agreed, and chose the
strict reading: **nothing moves**. Every value, gradient and draw of every chain, every diagnostic,
every score and every `Reverse.nodeCount` stays what it was, to the last bit. A faster fit that
followed another trajectory would be a correct fit and a different one, and anyone who stores fits
and compares them would see the difference as a break (the argument of D-172, made for the whole
pass).

**The five kinds.** Every change in the pass is one of these, and none of them changes an
operation, its operands or their order:

| Kind | What it is |
|---|---|
| **B**, boxing removed | the same `+` and `*`, left to right, in a `@tailrec` loop or a registered `while` instead of a `foldLeft` or `tabulate` that boxes each double |
| **O**, once and not twice | the same pure function of the same arguments, kept instead of computed again |
| **T**, a table | an immutable table holding exactly `f(k)`, computed by `f`, read in place of `f(k)` |
| **S**, a primitive sort | `Arrays.sort` on a fresh `double[]` instead of a boxed `List.sorted`; the default `Ordering[Double]` is `Double.compare`, which is that order exactly (`-0.0` before `0.0`, `NaN` last), and D-173 already relies on it |
| **I**, indexing | a list read by position, or a `Map` used as an array, replaced by access to the same elements in constant time |

**How "nothing moves" is checked.** Twice, in two ways that do not lean on each other.

1. *In the suites*, each change is compared bit for bit with what defines it: the formula written
   out in the suite in the same order (the method of D-172), or the public function the faster form
   stands in for. A test never compares with output this library produced before, which the testing
   rules forbid.
2. *Across the whole library*, a harness that is never committed prints the raw bits of about
   145 000 numbers — the gradients of every benchmarked model, chains of `runNuts` on several
   models and metrics, `Sbc`, the batch samplers, summaries, `Loo`, power scaling, the FFT,
   ensembles, scores, a backtest, a calibration and a nowcast forecast — and the output of the code
   being changed is compared with the output of a copy of commit `feb596d`, made for the purpose.
   It runs twice on the copy first, to show it is deterministic. It is a comparison of two builds,
   not a golden file: a golden file would be earlier output of this library kept as a reference.

**Keep or revert.** A change goes in only if the harness comparison is empty **and** a benchmark
that exercises it gains more than its error bars. Otherwise it is reverted, and recorded in
`docs/validation.md` as tried and not kept. An annotated site or an extra helper is a cost, and a
change has to pay for it.

**What the benchmarks measure.** Only models a suite already checks, as the build comment on
`benchmarks` asks: the eight schools, `dogs` and the Gaussian process of the posteriordb suite, and
a reporting-triangle model whose synthetic data moved from `DelayCountSuite` into a shared test
object, `DelayCountFixtures`, so that the grid that is timed is the grid that is checked. The suite
gained a test of that grid against the dual-number oracle. `benchmarks` depends on the test code
of `nowcast`, `distributions` and `diagnostics`, and on `scoring`; it is not published.

**Rules kept.** No public signature changes; every new helper is `private[bayes4s]`. No dependency
is added; the profilers are JMH's own `-prof gc` and `-prof jfr`. New `var` and `while` go only in
files already in the register of D-13, each annotated and counted there; everywhere else a loop is
a local `@tailrec` function. A fresh array written in place and wrapped on the way out follows
`Quantile.sortedCopy`, which already does it.

**Deferred, because each moves bits or the tape.**

- Sharing the cut points and the delay distribution across months and groups — about two fifths of
  a nowcast tape. The adjoints would be summed in another order.
- Dropping the leaves of a zero Jacobian, and the `0.0 + exp(u)` of a lower bound at zero.
- `scale` and `shift` primitives on `Real`.
- Pairwise summation, a real-input FFT, alias tables over a stratum's members only.

**Deferred, because each touches an agreed design**, though in principle each keeps the bits.

- A `Rev` that is not boxed as an `Integer` wherever generic code handles it. The profile of a
  nowcast gradient puts a quarter of its samples in boxing, much of it there; removing it is a
  refactoring of `Real` and `Rev`, not a change inside them. *Corrected by D-183: the recording
  holds no boxed double, and the quarter is not what this item would give back.*
- Overriding the vectorised primitives in `Real.double`, which would stop it inheriting the
  defaults that say what those primitives mean.
- A cache of `logBinomialCoefficient` per cell, which would be state that outlives a call.

### D-175. The fitting path: six changes kept, three tried and taken out

The first of the three commits of D-174. Each change below is one of its five kinds, is compared
in a suite with what defines it, and is kept because a benchmark that exercises it gained more
than its error bars; where several changes share a benchmark, each was measured alone by taking it
out again (the figures are in `docs/validation.md`).

1. **The vectorised primitives of the tape** (B, O). `sum`, `logSumExp`, the Poisson, normal,
   Bernoulli and binomial sums, `dot` and `cumulativeSum` summed with `foldLeft` over a range and
   built their intermediate arrays with `IArray.tabulate`, and both box every double. The sums are
   now local tail-recursive loops through an inline helper, `foldIndices`, which adds in the same
   order from the same start; the arrays come from `doubles`, a `while` that fills a fresh array in
   index order and is one more row of the register (D-13). `poissonLogSum` computes each
   exponential once, for the value and for the partial, where it was the same `math.exp` of the
   same log rate twice. `cumulativeSum` pushes the same additions in the same order into an array
   instead of a vector, and `Tape.gradient` copies its adjoints with `Arrays.copyOf`.
   `ReversePrimitivesSuite` compares every primitive with its formula written out — value,
   partials, node count — on arguments that include both zeros, the infinities and `NaN`.
2. **Log-factorials from a table** (T). `Special.lgammaPlusOne(k)` reads `lgamma(k + 1.0)` from an
   immutable table of the 1 024 first counts, which `lgamma` itself filled, and calls `lgamma`
   outside it. Every Poisson term used it: the tape's two sums, the defaults of `Real` (so the
   `Double` interpreter), both laws, both log densities and both rejection samplers. The name says
   what it returns and is not a Stan name; it is `private[bayes4s]`. A form for a count held in a
   double serves the samplers and reads the table only for a whole number in it.
3. **The leapfrog** (O, B, I). Every state of a trajectory needs its velocity `M⁻¹p` for the
   criterion, and its energy computed the same velocity again: `Leapfrog.energyWith` takes the one
   already computed, so a step costs two products with the metric instead of three. The dense
   velocity, the kinetic term and the criterion's dot products are tail-recursive loops, and the
   back substitution of a dense momentum keeps the entries it has found in a list instead of a map,
   summing over them in the same increasing order. The public `velocity`, `kinetic` and `energy`
   are unchanged; `Metric.upperSolve` became `private[bayes4s]` so that its suite can read it.
4. **A Gaussian in one step** (O). Marsaglia's polar method was two `State` steps per attempt
   inside `tailRecM` for the interpreter and a loop on the seed for the batch path. It is now one
   function on the seed, `Seed.nextNormal`, which both call: the same uniforms in the same order,
   and the same seed after it, which `RngSuite` checks over ten thousand seeds against the method
   written out on `Rng[Rand].uniform`.
5. **A row block by block** (I). `Mcmc.row`, which `Mcmc.draws` calls per draw and the effectful
   sampler per iteration, built the map of named values and then looked every value up in it. It
   now constrains each block straight into its place. The two are the same row wherever the block
   names are unique; where they are not — a spec `validated` refuses, which a caller can still pass
   — the map keeps only the last block of a name, and the row keeps the map, so even that case is
   unchanged. `RowSuite` checks both, on every constraint.
6. **The triangle model's data, indexed once** (O). Each month's visible delays and each group's
   counts at them were found again in every reading of the likelihood; they are data, and are now
   found when the model is built. The likelihood calls the same components in the same order, so
   the tape is the same nodes: `DelayCountSuite` compares it with the likelihood written out cell
   by cell, value, gradient and node count.

**Tried and taken out.** Each was correct, kept the bits, and paid for nothing a benchmark could
see:

- `ParamSpec` keeping each block's transform and size, `layout` held rather than rebuilt, the
  size of a block held, and the log of a bounded interval's width held: the eight-schools gradient
  is 0.992 ± 0.039 µs without them and 0.983 ± 0.013 with them, and the rows did not move.
- `Summary.flatten` block by block, as `Mcmc.row`: a summary spends its time elsewhere, and the
  next commit is about that.
- Three checks in `LogDensity` that build a list to ask a question of it, and `log1p` of the lag
  computed once in the log-normal regression: no benchmark exercises them.

**Not attempted.** Writing a primitive's edges without the closures of `nary`, which the plan made
conditional on the profile showing them, and it did not single them out; the vector of pairs in
an elementwise transform, which no profile showed.

**What it leaves.** The gradients of `dogs` and of the Gaussian process did not move. The profile
puts 59 % of the first in `Real.vectorOf` on the tape, a generic `tabulate` of boxed tape entries,
which only the deferred refactoring of `Rev` (D-174) would change; the second was not profiled.

### D-176. After the fit: the sorts, the ranks and the transforms each done once

The second of the three commits of D-174. Every change keeps the bits and is compared in a suite
with what defines it; each was measured alone by taking it out again (`docs/validation.md`).

1. **Two sorts of primitive doubles that stand in for boxed ones** (S). `Quantile.sortedCopy`
   copies its input primitively instead of through a generic `tabulate`, and becomes
   `private[bayes4s]` with two companions:
   - `sortedStable(xs)` is `xs.toList.sorted` to the last bit. On numbers a primitive sort gives
     the same array, because two numbers `compare` calls equal are the same bits; with a `NaN`
     present it keeps the stable sort, since `compare` calls every `NaN` equal whatever its bits and
     `Arrays.sort` need not keep their order.
   - `stableOrder(xs)` is the permutation `(0 until n).sortBy(xs.apply)` gives: a primitive sort,
     then each draw finds the first place of its value by a binary search with `Double.compare`,
     and draws of one value take the places from there in the order of their indices. Stable, so
     the same integers; `-0.0` before `0.0` and every `NaN` last and together, as `compare` orders
     them.
2. **The rank normalisation's order and its runs** (S, B). `averageRanks` orders the draws with
   `stableOrder` and finds its runs and the inverse permutation in one pass each over arrays it
   creates and fills, where it used `sortBy` twice and two scans of boxed integers. The runs are
   found by the same `==` on the same places.
3. **A stage's twiddle factors once** (O). The FFT computed the cosine and sine of
   `sign * pi * k / size` in every butterfly; it now computes them once per stage, before its
   blocks, from the same expression, into two arrays of the same call — one more row of the
   register (D-13). That is `n - 1` pairs per transform instead of `(n / 2) log2 n`.
4. **A summary row's four statistics together** (O). `Convergence.summaryStatistics`,
   `private[bayes4s]`, gives `(rhatRank, essBulk, essTail, mcseMean)`: the chains are split and
   checked once, the halves ranked once for the bulk R-hat and the bulk ESS, which rank the very
   same halves, and their pool sorted once for the median and both tail quantiles. Each statistic
   keeps its own condition for `NaN`, and `mcseMean` is the public function, called last as the row
   called it. `Summary.row` uses it, sorts its pooled draws with `sortedStable`, and its mean and
   variance are tail-recursive sums in the same order. `isFiniteAndVaries` finds a chain's largest
   and smallest draw in one pass with `math.max` and `math.min`, which on finite draws are the
   ones the ordering gives, the two zeros aside — and the comparison that follows is `>`, for
   which the two zeros are equal. A later chain with no draws keeps the expression it had, and the
   exception it throws.
5. **Power scaling prepares each component and each sample once** (O, I). The two reweightings
   of the posterior depend on the component and not on the parameter: `analyse` computes them once
   per component instead of once per parameter. Each parameter's sample and its reflection are
   sorted once for the four distances asked of them, which share the order, the spacings, the
   uniform cumulative function and its integral; the two sums that divided by the log of the same
   midpoint compute it once. The public `sensitivity` and `jensenShannon` keep their signatures and
   delegate.
6. **Pareto smoothing** (S, I). `smoothRightTail` orders the weights with `stableOrder` — stable
   still, because ties decide which draws are in the tail — and writes the smoothed tail back into
   a fresh copy through the permutation, instead of through a map from position to value.

Not done: `Intervals.equalTailed` and `hpd`, and `Ecdf.values`, still sort boxed doubles; no
benchmark times them.

### D-177. Forecasting and scoring: arrays read by index, each sort once

The last of the three commits of D-174, under the same rules (`docs/validation.md`).

1. **Draws read as an array** (I). `ModelError.widen` and `Hierarchy.newGroup` drew their noise
   with `replicateA`, which returns a list, and read it by position: the square of the sample in
   list steps, which is what `calibrate` spent 70 % of its time on. Both now index an array made
   from the list once. The same draws in the same order, read at the same places.
2. **One sort per period** (O, S). `Ensemble.quantiles` sorted each period's samples once per
   probability; it now sorts them once with `sortedCopy` and reads every probability with
   `quantileOfSorted`, which is what `Quantile.quantile` does with one sort.
3. **A score from a primitive sort** (S, B). `Crps.ensemble` sorts with `sortedCopy`, and its two
   sums are loops in the same order. With no `NaN` the sorted forecast is the array `List.sorted`
   gives; with one the score is `NaN` whatever the order. `Crps.ensembleOfSorted`,
   `private[bayes4s]`, scores a forecast already sorted.
4. **A backtest sorts each forecast once** (O). Both quantiles and the score read the one sorted
   copy, and the PIT is computed once for the row's PIT and its bias, taken as `1 - 2 pit`, which
   is the expression `Calibration.bias` evaluates.
5. **The delay distribution once per period** (O, B). The forecast recomputed the cumulative
   distribution of a period's delays for every event of the period; it now computes it once per
   period, into an array, from the same running total.

**Tried and taken out.** `SimulatedFuture.addAll`, a future built from all its events in one pass
instead of a copy of a row per contribution, with the cells added in event order and the keys
entering the map in the order `add` gives them. It kept every bit, and the nowcast forecast took
252.8 ± 0.6 ms without it and 251.6 ± 1.0 ms with it. All of that benchmark's gain is the delay
distribution computed once.

### D-178. The manual works through the book's globe, on tosses of its own

On 6 December 2026 the maintainer asked for the book's opening example as a worked example in the
guide: tossing a globe to estimate the share of its surface that is water. The book's own counts
were considered and set aside; the page uses twenty tosses invented for it, fourteen waters and six
lands. The experiment is an exception to D-162's "none of its examples", and it is made once.

- **What is taken** is the idea of the experiment, which is not text. The tosses, the prose, the
  code and the checks are this library's, and neither the package's source nor its documentation
  was consulted to write them. The one outside number the page uses is a public one: about 71 % of
  the Earth's surface is water.
- **Where it lives**: appendix D, the page for readers of the book, and nowhere else. That page's
  paragraph on the package and the module's README say so, and point here.
- **How it is held**: `GlobeTossingSuite`, in the module's tests, runs the appendix's tosses and
  model with its seeds and settings, so the numbers the page prints are the numbers asserted. The
  posterior is Beta(15, 7) in closed form. Its distribution function is written out as a binomial
  tail, and its predictive as a ratio of factorials in exact integers, so that the predictive's
  total and the variance the prose states are checked with no rounding at all. The grid's mean and
  `quap`'s mode and spread are compared to the accuracy of each method. `ulam`'s mean, its
  interval's ends, its tail probability and `sim`'s predictive are held within four standard
  errors from the effective number of samples.

The section uses the façade throughout — `quap`, `ulam`, `precisText`, `PI`, `HPDI`, `dens`, `sim`,
`dbetabinom` — because showing the book's verbs on the book's first model is what the page is for.

## Mirroring the rest of Stan

### D-179. Everything Stan has, accounted for; what may be ported, and the notices that travel

On 6 December 2026 the maintainer asked for a plan to add what this library does not yet mirror
from Stan, and for a check that doing so is legal under Stan's licences. Measured against the 584
function names of the Stan Functions Reference 2.40: 20 of Stan's 78 distribution families are here
in full and 4 in part; no family has its distribution functions (`_cdf`, `_lcdf`, `_lccdf`); some
seventy scalar functions are missing and six exist on `Double` only; the tape has no linear algebra
beyond `dot`, `matVec` and `lowerSolve`; there are no solvers.

**The roadmap**, one phase at a time, each started by the maintainer and ended by a report:

1. the scalar functions whose derivatives are in closed form;
2. the special functions with derivatives in every argument — incomplete gamma and beta, Bessel,
   hypergeometric;
3. the univariate families: a density or mass on the tape, a law, a generator;
4. the distribution functions — objects `Cdf`, `LogCdf` and `LogCcdf`, and `cdf`, `lcdf`, `lccdf`
   on the laws — and truncation;
5. linear algebra on the tape, the multivariate families, the GLMs and the matrix parameter types;
6. the solvers: hidden Markov models, `integrate_1d`, the algebraic solvers, the ODE solvers, then
   the stiff ones and DAEs.

This entry and D-180 are the phase that prepares them. **Out of scope**, and listed so in appendix
A: complex numbers and the FFT, the embedded Laplace approximation, `map_rect` and `reduce_sum`,
`wiener`, `gaussian_dlm_obs`, the unnormalised forms (D-45), and the container utilities Scala's
collections already are.

**The licences**, read on 6 December 2026 from each project's own licence file or page:

| Source | Licence | What this library may do |
|---|---|---|
| Stan, Stan Math, stanc3, CmdStan, posteriordb, R's `posterior` | BSD-3-Clause | read, port, copy test values; keep the notice with the source **and** with any binary; claim no endorsement |
| Stan's documentation | code BSD-3; text and images CC BY-ND 4.0 | use its facts — names, signatures, formulas; adapt none of its prose |
| the Stan name and logo | registered trademarks of NumFOCUS | refer to Stan, as an open-source package may; no logo, no "Stan" in this library's name, nothing that suggests the project endorses it |
| `rstan`, R's `loo` | GPL-3 | never read or translate; the same caution for the other R interfaces until each is checked |
| ArviZ, properscoring | Apache-2.0, as this library | follow, with attribution |

**What may be ported.** Papers and DLMF come first. Stan and Stan Math may be read and ported, as
the sampler, its adaptation and the diagnostics were; a ported function's Scaladoc names the file it
follows, and `NOTICE` lists it. Never ported: the code Stan Math bundles from Boost, Eigen and
SUNDIALS, under licences of their own — their algorithms come from the literature; any GPL package,
as for the rethinking module (D-162); Numerical Recipes and ACM TOMS code; and the prose of Stan's
documentation, whose sentences are written fresh here.

**The notices that travel.** BSD-3 asks for the notice with a redistribution in binary form as well
as in source. `LICENSES/` was in the repository, which covers the source; but the jars carried no
notice at all — not even the Apache licence — and the README attributed only the data. Nothing had
been released, so nothing infringed; now:

- `NOTICE`, at the root, names every file that follows Stan's code (the leapfrog, NUTS, the
  adaptation, the effective sample size, the transforms, the type-7 quantile) or ArviZ's arithmetic
  (PSIS, leave-one-out, power scaling, the KDE), what each follows, and the trademark;
- every published module's binary, sources and documentation jars carry `LICENSE`, `NOTICE` and
  `LICENSES/*` under `META-INF/`, through the packages' mappings, so nothing lands on a test
  classpath; the unpublished modules carry none;
- `checkNotices` opens each published module's binary and sources jars and fails when one of those
  files is missing. Its list is written out rather than read from the mapping, so a file dropped
  from the mapping is caught instead of being dropped from both. CI runs it, and so does the line
  CLAUDE.md asks for before every commit.

This is not legal advice. D-162's recommendation — a lawyer's look before any public release —
stands for this as for the rethinking module.

**Every name accounted for.** `reference/extract_stan_function_index.py` reads the sources of the
Functions Reference, at stan-dev/docs `b07b2a9`, into `reference/stan/functions-index-2.40.txt`:
names only, which are facts, with its normalisation stated in its header. Appendix A holds them in
three lists — the mapped table, the planned list with each row's phase, the out-of-scope list with
each row's reason — and `scripts/check-stan-coverage.py` fails when a name is in none of them or in
two, when a row names nothing Stan has, and, with `--through-phase N`, when a closed phase still has
planned rows. A row may hold several names; `stem_*` stands for a family's `_lpdf` or `_lpmf`,
`_cdf`, `_lcdf`, `_lccdf` and `_rng` only, so that `normal_*` does not swallow `normal_id_glm_lpdf`,
and `*_cdf` for every name ending that way. An exact listing outranks a pattern. Today: 93 names
here, 383 planned, 108 out of scope.

The mapped table gained the rows of what existed without one: `exp`, `expm1`, `log`, `log1p`,
`sqrt`, `pow`, `sum`, `identity_matrix` (which is `Matrix.identity`), `lkj_corr_lpdf`, the 21
generators, and the transforms' `_unconstrain` and `_jacobian`. Its Cholesky-correlation row now
carries the language's name, `cholesky_factor_corr_constrain`, rather than Stan Math's C++ one.

**`check-stan-names.py` is stricter** (amending D-88). It matched a row's last segment anywhere in
the sources, so a row naming `Cdf.normal` would have passed because `LogDensity` has a `normal`. The
owner must now be declared, and the member defined in its body; and a row may list several names.

**What this amends.** D-31: a plain `bernoulli` arrives in phase 3, with the rest of Stan's
families. Appendix A's "laws outside the specification" is gone, replaced by the lists. D-1: the
jars carry the licence texts.

### D-180. New scalar functions enter `Real[A]` through one hook

The roadmap adds some seventy differentiable functions. One abstract method each — the precedent of
`lgamma` and `lbeta` (D-38) — would grow the trait and each of its three interpreters by as many,
and every interpreter written outside this repository with them. On 6 December 2026 the maintainer
chose a hook instead: three abstract methods, once.

```scala
def primitive1(a: A, result: Double, partial: Double): A
def primitive2(a: A, b: A, result: Double, pa: Double, pb: Double): A
def primitiveN(count: Int, parentAt: Int => A, result: Double, partialAt: Int => Double): A
def wantsPartials: Boolean = true
```

The caller computes the value and the partial derivatives from the arguments' values. `Double`
returns `result`; the tape records one node through the builders it already has, so no annotated
site is added and the register of D-13 is unchanged; the dual-number oracle applies the chain rule,
skipping an argument whose derivative is zero — a constant carries none, and an infinite partial
there, the cube root's at zero, must not become `Inf × 0 = NaN`. The tape never carries an adjoint
into a constant either, so the two agree. `wantsPartials` is `false` for `Double` alone: phase 2's
derivatives of the incomplete gamma and beta in their shapes cost many times their values, and a
value-only read can skip them.

The shapes are chosen. `primitiveN` copies the tape's own `nary`: no length can mismatch — which
the no-throw rule would have to answer with a `NaN` in three places — and a caller with several
groups of arguments indexes into them instead of copying them into one array. `result`, because
`value` would shadow `Real.value` in every implementation. `primitive1/2/N`, because `unary` would
sit beside `unary_-`, `lift` is taken, and one overloaded `primitive` would erase alike for `A` and
`IArray[A]`.

What it costs, said once:

- a source break for any `Real` instance outside this repository. None is published — there is no
  tag, so MiMa has no baseline — and the three here are the only ones;
- the hook is first order, like every primitive already: a `Double` partial is not differentiated
  again;
- **the oracle's independence.** The derivative is typed once, by the caller, and the dual-number
  oracle can vouch only for the wiring: which argument receives which partial, and that the chain
  rule is applied. A function added through the hook is therefore held to central differences as
  well, and to a reference derivative (mpmath's `diff`) where the phase provides one.
  `PrimitiveHookSuite` checks the wiring on functions whose partials differ from each other, so a
  swap shows.

The existing primitives are untouched, and every existing tape keeps its bits. This amends D-38 for
what comes next; `lgamma` and `lbeta` stay what they are.

### D-181. Stan's scalar functions, with their derivatives, on `Real[A]` (phase 1)

Phase 1 of D-179 puts on the tape every scalar function of appendix A whose derivative has a closed
form: some eighty, from `abs` to Owen's T, and the reductions of a vector. Each is a **concrete
member of `Real[A]`**, so an interpreter has them all once it has D-180's hook, and each has a free
function in `syntax`, as `exp` has. The `Double` values that `java.lang.Math` lacks are in
`Special` (`erf`, `erfc`, `invErfc`, `tgamma`, `trigamma`, `lchoose`, `choose`, `lambertW0`,
`lambertWm1`, `owensT`, `stdNormalLogQf`) and in a private `Elementary` (`asinh`, `acosh`, `atanh`,
`round`, `trunc`), and `Special`'s agree with the `Double` interpreter to the bit.

**Three ways in, chosen per function.**

- *Branching on the value*, with Stan Math's convention at a kink, read from its `rev/fun` file:
  `abs` passes its argument's gradient with its sign and gives 0 at 0; `fmin` and `fmax` return the
  other argument where one is `NaN` and the second on a tie; `fdim` is a constant 0 where `a <= b`;
  `min` and `max` pass the gradient to the first extreme element. `step`, `floor`, `ceil`, `round`
  and `trunc` are constants: Stan gives them the derivative 0, and a constant costs no edge.
  `int_step` returns an `Int`, as Stan's does.
- *A composition* of the primitives that exist, where it is as accurate as one primitive would be:
  `square`, `inv`, `invSqrt`, `log1m`, `binaryLogLoss`, `invCloglog`, `phiApprox`,
  `logInvLogitDiff`, `lmgamma`, the two plain factorials, `mean`, `variance` (two passes), `sd`,
  `prod`, `norm1`, `dotSelf`, `squaredDistance`, `logSoftmax`, `softmax`.
- *One node through the hook* everywhere else: where the derivative is a function of its own (the
  trigonometric and hyperbolic functions, `erf` to `owensT`), and where a composition would lose
  what the hook keeps — `invSquare`, whose composed derivative underflows at `1e100` to 0 instead of
  -2e-300; `beta`, whose composed partial `B (psi(b) - psi(a + b))` cancels to 6e-11 at
  `(0.001, 1000)`; `lchoose` and the two log factorials, whose partials are differences of digammas
  and are computed as one difference (`Special.digammaDifference`); `logMix`, whose composition has
  a `NaN` partial at `theta = 0`; `norm2` and `distance`, scaled.

**Derivatives that keep their digits.** The quantiles' derivatives are written with Mills' ratio,
`R(x) = Phi(-x)/phi(x)`, by Commons Numbers' `Erfcx`: `1/phi(x)` at the quantile of `p = 1e-300`
would multiply the error of `x` by `x²`, 1400, where `R(|x|)/min(p, 1 - p)` is the same number and
as accurate as `x`. Lambert W's derivative `W/(x(1 + W))` takes `1 + W` from the branch series
without its leading -1 near the branch point, where `1 + w` would keep nine digits of sixteen.
`erf`'s and `erfc`'s carry `x²` in two doubles (`Math.fma`).

**Signatures and names.** Stan's integer arguments stay integers: `lmgamma(k: Int, a)`,
`ldexp(a, n: Int)`, `binaryLogLoss(y: Int, yHat)`, `fallingFactorial(a, n: Int)`,
`risingFactorial(a, n: Int)`. `choose` counts, so it is `Special.choose(n: Int, k: Int):
Either[BayesError, Int]`, with `InvalidArgument` for a negative argument and `NumericalOverflow`
past `Int.MaxValue`, where Stan throws; it is not on `Real`, having no derivative. `logMix` has a
scalar form and a vector form, both Stan's. `Phi`, `Phi_approx` and `inv_Phi` are `phi`, `phiApprox`
and `invPhi`, by D-107's pairing; `std_normal_qf`, which has `inv_Phi`'s values, is `invPhi` too.
No naming exception is added.

**Where the values differ from Stan's formula, and why.** The function is Stan's; the formula keeps
digits Stan's loses, and the references are the functions' definitions at 50 digits.

- `inv_cloglog` is `-expm1(-exp(x))`; Stan's `1 - exp(-exp(x))` is 30% off at `x = -37` and 0 below
  -37.43, where the value is `e^x`.
- `log_inv_logit_diff` is `log_inv_logit(x) + log1m_exp(y - x) + log1m_inv_logit(y)`; Stan's
  `x - log1p_exp(x) + ...` cancels its first two terms, and at `(30, -30)` it is 0.6% off.
- `log_mix` is shifted by the largest density of positive weight, which is an argument and so
  exact; its log is `log1p` of a sum of non-positive terms while that sum is above -1/2. Stan's
  `log_sum_exp(log(theta) + lambda1, log1m(theta) + lambda2)` keeps seven digits of sixteen at
  `(0.5, 0, -1e-10)`, and its partials `exp(lambda - v)` carry half an ulp of `v` into `exp`: up to
  8000 units of roundoff at `v = -10000`.
- `log_falling_factorial` and `log_rising_factorial` are `lgamma(n) - lbeta(.., n)` where both
  arguments of `lbeta` are positive; Stan's difference of two log-gammas cancels when `x` is large.
- `norm2` and `distance` divide by the largest magnitude before squaring, so `(3e200, 4e200)` has
  the norm 5e200 rather than an overflow.
- Where Stan throws on an argument outside a function's domain, the function returns `NaN`, as
  every numeric function here does; `choose` returns a `Left`.

`lchoose` follows Stan Math's `binomial_coefficient_log.hpp` (its branches, its domain
`n >= -1, k >= -1, n - k >= -1`), ported and listed in `NOTICE`; the conventions at kinks name their
`rev/fun` files in the Scaladoc. `Phi_approx` is Stan's logistic approximation with Stan's
constants, and no more accurate than Stan's.

**What comes from Commons Numbers**, measured as D-17 measured `Digamma`: `Erf`, `Erfc`,
`InverseErfc` and `Gamma` stay, their worst error at the reference points 1.3 units of roundoff of
the scale `|f| + sum |x_i df/dx_i|` where the bound below allows 64, and so does `Erfcx`, through
which the quantiles' derivatives come within 1.8. `Trigamma` does not: at `x = 10` it is 6.7e-13
relative away from mpmath, some six thousand units of roundoff, where the bound allows 128. `trigamma` is the recurrence to 20 and the asymptotic
series above (DLMF 5.15), with the reflection formula below zero, and holds 1.8e-16 relative. Owen's
T is 32-point Gauss–Legendre over `[0, min(a, 10/h)]` with Owen's reduction (1956) above `a = 1`;
Lambert W is the series of Corless et al. (1996) at the branch point, Halley's iteration elsewhere
and Newton's on `w + log|w| = log|x|` far out.

**The references and the tolerance.** `reference/build_scalar_function_fixtures.py` writes each
function's values by mpmath at 50 digits from its definition, and its partials by mpmath's `diff`
of that definition, a central difference of step 1e-30 (relative below 1), asserted to agree to
1e-24 with one 1e4 times finer; and next to each partial `sum_j |x_j dg_i/dx_j|` from the second
derivatives. `ScalarFunctionsSuite` holds a value to `C u (|f| + sum |x_i df/dx_i|)`, `C` 16, or 64
for a series or an iteration, and a partial to `C_g u (|g_i| + scale/max(1, |x_i|))`, `C_g` 64 or
256, with a floor of eight subnormal spacings; the tape gives `Double`'s bits, the dual-number
oracle agrees to 1e-12, and central differences agree to 1e-7 wherever they measure the derivative,
which is wherever their steps `h` and `2h` agree. The thirteen points where they do not, each a step
from an edge, a jump or a branch point, are listed in the suite.

The suite's first run found five faults in the library — `invSquare`'s underflow, `beta`'s
cancelling partial, `log_inv_logit_diff` written as Stan writes it, the quantiles' `1/phi(x)`, and
Lambert W's `1 + w` near the branch point, 9e-11 off — each corrected in the code as described
above; measuring every function against its bound afterwards found a sixth, `log_mix`'s weights,
140 units of roundoff from the reference within a bound of 256. It found faults in its own
references too, each corrected in the generator and none by a tolerance: partials of `floor`,
`ceil`, `round` and `trunc`, which measured a jump (they now carry none, and
`ScalarConventionsSuite` holds Stan's 0); `sin`, `cos` and `tan` at `1e22`, differentiated with a
step relative to the argument, which was wider than their period; the singleton `log_softmax`,
whose derivative of a constant was mpmath's noise; and Lambert W at 2.3e-15 from its branch point,
where a step of 1e-20 left a truncation error of 3e-13. One function needed more room than the partials' bound gives:
`Phi_approx` at -20, whose polynomial argument is -596, so that rounding it, and Stan's constants
as doubles, put up to a thousand units of roundoff into `exp` in any evaluation in doubles, Stan's
included. Its partials alone add `C_g u sum_j |x_j dg_i/dx_j|`, which is that rounding's share.
Making that the rule for every function was considered and refused: it would excuse `1/(1 - x²)`
for `atanh`'s derivative at `0.999999999`, six digits lost, fourteen thousand times over, where the
bound as it is catches it.

**What phase 1 does not do as Stan does** is listed for the reader in appendix A, "Where a name here
does less than Stan's": `pow` of two reals (below), Stan's element-wise forms on containers,
`log_mix` over an array of vectors, the matrix and row-vector forms of the reductions (phase 5),
complex arguments (out of scope), exceptions (a `NaN` here, rejected by the sampler as Stan's throw
is), and derivatives beyond the first. One limit is this library's own and not a difference from
Stan: the tape's `logSumExp`, an existing primitive, forms its partials as `exp(x - v)` and carries
half an ulp of `v` into them — 33 units of roundoff on `softmax` at -1000 — and is left for a phase
that may change an existing primitive's bits (`docs/validation.md`, phase 1).

**Deferred: `pow(A, A)`.** Stan's `pow` takes two reals; `Real.pow` takes an `A` and a `Double`. An
overload `pow(A, A)` is ambiguous where `A` is `Double`, inside the `given` and at a call site alike,
so it needs another name, and a name outside Stan's is a naming exception that only the maintainer
adds. Until then `exp(b * log(a))` is the composition, for `a > 0`.

### D-182. The incomplete gamma and beta, with their derivatives in every argument (phase 2, part 1)

Part 1 of phase 2 puts on the tape Stan's `gamma_p`, `gamma_q`, `inc_beta` and `inv_inc_beta`, as
members of `Real[A]` through D-180's hook, with free functions in `syntax` and `Double` forms in
`Special`. Phase 2 is done in three parts, each stopped and reported: these four, then the Bessel
functions, then the hypergeometric functions (maintainer, 6 December 2026).

**Written from DLMF, not ported from Stan Math (maintainer, 6 December 2026).** The plan said to
port Stan Math's `grad_reg_inc_gamma`, `grad_reg_lower_inc_gamma` and `inc_beta_dda`/`ddb`. Their
own documentation states an absolute accuracy of 1e-10 (1e-5 near `(0, 0)`), their series stop at
1e-10 or 1e-6, and `gamma_p`'s reverse mode returns a zero derivative wherever `z / a > 10`. Phase
1 held every partial to a few units of roundoff, and the maintainer chose to hold these to the same
bounds, so the derivatives in the shapes are written here from DLMF chapters 8 and 15 and no Stan
Math code is ported (NOTICE is unchanged).

**The incomplete gamma.** Its values are Commons Numbers' `RegularizedGamma`. Below the mean,
`P(a, z) = D S` with `D = z^a e^-z / Gamma(a + 1)` and `S` the series of DLMF 8.7.1, differentiated
term by term: `dP/da = D [(log z - psi(a + 1)) S - T]`, with `T` the series weighted by the
harmonic sums `sum_j 1/(a + j)`. Above it, `Q(a, z) = a D F` with `F` Legendre's fraction (DLMF
8.9.2) in its even contraction, evaluated by Lentz's method and differentiated with it. The series
takes `z < a + sqrt(a)`, where the fraction's terms alternate and lose digits, and every
`z <= 1.1`, where the fraction converges as `exp(-4 sqrt(n z))` and would need a million terms at
`z = 0.001`. `dP/dz` is the density, `D a / z`, with `log(a / z)` added to `D`'s exponent in two
doubles: at `(1e-6, 1e-300)` that exponent is near 690, and one double would cost 300 units of
roundoff. Where `D` itself is subnormal, the logarithm of the factor that multiplies it joins the
exponent first, so that the product is rounded once. At `(10, 1e-31)` `dP/da` is 74 times a
subnormal `D`: rounded first, `D` would cost it 37 units in its last place.

**The incomplete beta's derivatives.** `I_x(a, b) = P W` with `P = x^a (1 - x)^b / (a B(a, b))`
and `W = 2F1(a + b, 1; a + 1; x)` (DLMF 8.17.8), so that `dI/da = P (W L_a + W_a)`, with `L_a`
the derivative of `log P`, and the same for `b`; `dI/dx` is the density. `W` and its two
derivatives come one of three ways, on a side: `I_x(a, b)` itself, or its mirror image
`I_(1-x)(b, a) = 1 - I`, whose derivatives are negated.

- *The series* of DLMF 15.2.1, whose terms are positive. Its derivatives' sums `W L_a + W_a` and
  `W L_b + W_b` share a sign below the side's mean and cancel above it.
- *The fraction* of DLMF 8.17.22, contracted to its odd part. Its `beta_m = 1 + d_2m + d_2m+1` is
  formed either as `c_m + u s_m` or as `1 - t s_m`, whichever bounds its error smaller. Here `u`,
  the complement `1 - t`, is given exactly by the caller, and `c_m = 1 - s_m` has a closed form:
  where `t` is near 1 and `p` is large, `1 + d_2m+1` keeps few digits. The fraction is evaluated
  by Lentz's method, differentiated with it.
- *DLMF 8.17.7's series*, for a first shape `s` below 1: `I_u(s, r) = R F` with
  `F = 2F1(s, 1 - r; s + 1; u)`, in which `s` is a factor of everything that would cancel. At
  `(1e-6, 1e5, 1.5e-8)`, where `I` is near 1 and `dI/db` is of the order of `a`, `W L_b + W_b`
  cancels by a factor of a million. The mirror image's fraction, with one shape near 0 and its
  argument near 1, needs thousands of terms there and lost 2e6 units of roundoff.

The side and the way are chosen by measurement, not prediction. On the side whose first shape is
the smaller, the series is tried where its argument is at most 0.75, and kept if its larger
cancellation `(|u| + |v|)/|u + v|`, times the square root of its length (at least 16), is at most
256. Failing that, a first shape below 1 tries DLMF 8.17.7's series under the same budget.
Otherwise the fraction is used on `x`'s tail: `I` below the mean, its mirror image above it. The
budget was measured, not derived: of 128, 192, 256 and 384, only 256 left no point of the grid
below beyond the bound, where 192 left two (within 1.9 times it) and 384 one (within 1.1). A series
the budget could not keep, longer than `256²` terms, is not summed: judged from where its terms
stop growing, that turns 6 ms at `(100, 1e6, 0.5)` into 2 µs. `L_a` is formed as
`psi(a + 1 + b) - psi(a + 1) - 1/(a + b)`. As `psi(a + b) - psi(a) - 1/a` it kept none of its
digits at `a = 1e-6`, the two terms being 1e6 each.

**The prefix, in two doubles.** `P`'s logarithm is a sum of terms in the thousands (`a log x` is
-1381 at `(100, 1e6, 1e-6)`), and `exp` turns half an ulp of it into a thousand units of roundoff.
So the exponent is carried in two doubles and evaluated as `exp(hi)(1 + lo)`, times the factor
it multiplies. Where `exp(hi)` is near the subnormal range, the factor's logarithm joins the
exponent first, as in the gamma's, so that each output is rounded once. At `(1, 1, 1e-320)` the
density is 1 though both `P` and `x` are subnormal, and `1/x` overflows below 5.6e-309.

- For two shapes of 10 or more, it is Stirling's form, with `a log1pmx(w/a) + b log1pmx(-w/b)`
  for the excess `w = x (a + b) - a`, carried exactly.
- For one shape of 10 or more and one below, it is Stirling's series for the two large gamma
  functions.
- Below 10 for both, it is `Special.lbeta`.
- Logarithms of a number in two doubles are reduced to `[1/sqrt 2, sqrt 2]` and summed by the atanh
  series, its cubic term also in two doubles.

The first version, with exponents in one double, was off by up to 1.5e5 units of roundoff in the
far tails.

**The value of the incomplete beta.** Below 10 for both shapes it is Commons Numbers'
`RegularizedBeta`. Where either shape is 10 or more, it is `P W`, or `1 - P' W'` on the mirror side,
from the same evaluation as the derivatives. Commons' implementation is `BoostBeta`, adapted from
Boost's `ibeta`, and it loses digits there; so does SciPy's `betainc`, and so does Stan's
`inc_beta`, which calls `boost::math::ibeta`.

- At `(2, 1e6, 2.7071e-6)`, the closed form `I = 1 - y^n - n x y^(n-1)` with `n = 1e6 + 1` gives
  the exact value: Commons' is 1.1e5 units of roundoff off, SciPy's 1.1e5, and this one 3.
- Across the grid, Commons is beyond the value bound at 56 of the 2369 points with a shape of 10
  or more, by up to 587 times (1.9e5 units of roundoff at `(30, 1e6)`). Every one has `a <= b`.
  This value is within 0.27 of the bound at all 3565 points.
- Below 10 the roles reverse. There `P` carries `Special.lbeta`'s absolute error, which at tiny
  shapes is a relative one of a few dozen units, and the fraction converges slowly near `x = 1`.
  Commons is within 0.14 of the bound there.
- On the mirror side, where `P' W'` is above 1/2, `1 - P' W'` would keep only an absolute
  accuracy, and the value is Commons'. On the grid this happens only with `a > b`, where Commons is
  accurate.

This is the plan's rule (D-179): Commons Numbers where it meets the reference, DLMF otherwise. The
inverse solves on these values.

**The inverse.** The double nearest the root of `I_x(a, b) = p`. Where the root or `p` is at most
1/2, `x` is solved for directly; otherwise `1 - x` is, from the mirror image at `1 - p`. Two
things decide this:

- A root below 1/2 keeps its digits only if found as itself. At `(2, 1e6, 0.6)` the root is 2e-6,
  and `1 - y` for a `y` near 1 kept `y`'s absolute accuracy, 1e5 units of roundoff of `x`. The
  first version chose the side by `p` alone.
- For `p` below 1/2, `1 - p` would round.

Whether the root is below 1/2 is decided by `I` at 1/2, computed only when `p` is above 1/2.

The root is found by Newton's method on `log I` in `log x`, kept in a bracket that every step
narrows, with a bisection in the bits of the double where a step leaves it. Where the density
overflows, near 0, the slope of `log I` is its limit `a`. Of the two doubles around the root, the
one whose `I` is nearer `p` is taken. Among the subnormals the neighbours are far apart for their
size and `I` is no straight line between them; but there `I = C x^a` to the double's precision, and
the nearer neighbour comes from that line. At `(1e-3, 1e5, 0.3)` the root is near 1e-528, so the
answer is 0, though `I` at 5e-324 is nearer `p` than `I(0) = 0` is.

The partials come from the implicit function theorem, `dx/da = -(dI/da)/(dI/dx)` and
`dx/dp = 1/(dI/dx)`, from the same sums. `P` is not formed: at the root `P = p / W`, and `P` moves
by `a` units of roundoff when `x` moves by one. So the partials are those at the root wherever the
doubles are a unit of roundoff apart. Among the subnormals, the root's offset from its double,
`log(root/x)`, is taken from `I = C x^a` and joins them: at `(0.5, 1, 1e-160)` the root,
`p² = 1e-320`, is 2024 times the least double, and one part in 90000 from its double. The smaller of `x` and `1 - x` enters each product
last, so that a subnormal is rounded once. Where the root is next to 1 and `p` is at most 1/2 (a
tiny `b`), the partials, proportional to `1 - x`, are those at the double returned. That double
keeps only some of `1 - x`'s digits.

**Domains and edges.** Every function is `NaN` outside its domain, where Stan throws (shapes
positive and finite, `z >= 0`, `x` and `p` in `[0, 1]`), with `NaN` partials. At the ends the
values are exact, the derivatives in the shapes 0, and the one in the argument the limit of the
density (`+Inf`, a constant or 0, as the shape of that end is below, at or above 1). A sum gives
`NaN` past a million terms. That happens to the incomplete gamma's series a few standard
deviations below the mean of a shape of 1e11 or more; the beta's sums converge at the mean of two
shapes of 1e12.

**References and tolerance.** `reference/build_scalar_function_fixtures.py` writes each value at
50 digits from the tail's own definition:

- for `P`, the series where `z < a` or `z <= 1.1` and Legendre's fraction elsewhere;
- for `I`, `mpmath.hyp2f1` on the tail's side, asserted to agree to 1e-40 with the series summed
  directly (to 20000 terms) and with `mpmath.betainc` (for `a + b <= 2000`). It is evaluated with
  ten guard digits: at 53 digits or fewer it does not finish half a standard deviation from the
  mean of two shapes of 1e6;
- for the inverse, Newton's method at the working precision.

Each derivative is that of the tail, negated where the function is near 1. A function of 1e-300
from 1 cannot be differentiated as itself at any affordable precision. The fixture holds 56
points of each gamma function, 67 of `inc_beta` and 24 of `inv_inc_beta`, under D-181's
bounds.

The partials' bound scales with the value, which in an upper tail is loose by the tail's inverse.
The development grids held the derivatives to the stricter scale with `min(I, 1 - I)` in place of
`I`, which is what phase 4's log-CDFs need: the worst point is 0.70 of the bound. There were three
grids:

- 3565 beta points, each shape from 1e-6 to 1e6, at up to 15 standard deviations and at fixed
  arguments down to 1e-12;
- 263 gamma points;
- every beta point read back through the inverse, both as `I_x(a, b) = p` and, above 1/2, as its
  mirror image. Worst partial: 0.34 of the bound; worst root: 0.28.

The grids are not committed: their references took hours at up to 66 digits. The fixture's points
were chosen from them, where a method changes or once failed. The grids reached neither subnormal
arguments nor `p` above 1/2 with a small root, so the fixture's points there came from analysis,
and they found the three faults that the inverse and the subnormal paragraphs above describe.

**Not done as Stan does, and one thing done better.** These partials hold to a few units of
roundoff where Stan's hold to 1e-10, and `dP/da` is the derivative where Stan's reverse mode gives 0
(`z / a > 10`). A domain error is a `NaN`, not an exception. `inc_beta`'s value, where a shape is
large, keeps digits that Boost's, and so Stan's, does not.

**Reported and not changed.** `Special.lbeta(a, b)` for `b` much larger than `a` forms
`log1p(-large/total)`, and keeps four digits of sixteen at `(30, 1e6)`. The prefix here does not
use it for a large shape. Changing it would move existing bits, which is the maintainer's call.

**For part 2.** Stan Math's `log_modified_bessel_first_kind` follows Boost, which may not be
ported (D-179). It will be written from DLMF and the papers, as these were.

## The gradient, a second pass

### D-183. The gradient again: each exponential taken once, and a correction about where the time is

**The branch.** On 6 December 2026 the maintainer asked that the work be on `faster-gradients`
and that gradients go faster. The branch was still at `feb596d`, the commit the pass of D-174
started from, and had no commit of its own: D-174 to D-182 had all gone to `main`. It was
fast-forwarded to `main`, so there was nothing to reconcile.

**The phases since cost nothing and moved nothing.** Two checks, before any change here:

- The gradient benchmarks at `f2871a0`, the commit before D-179, against `64516cc`, the commit
  of D-182, in alternating runs on the same day: no difference is outside the error bars in both
  rounds (`docs/validation.md`).
- The harness of D-174 on the two commits: the same 10 059 lines, which are also the lines of
  5 December. The hook of D-180 and the functions of D-181 and D-182 changed no number that
  existed before them.

**The rules are D-174's.** Nothing moves. Each change is one of its five kinds, is compared in
a suite with what defines it, leaves the harness's output what a copy of `64516cc` gives, and is
kept only if a benchmark that exercises it gains more than its error bars.

**A correction: no double was boxed.** D-174 and `docs/validation.md` read the JFR recording of
the triangle model's gradient as "a quarter of its samples in boxing", 24 % of them in
`boxToDouble`. Two facts in the same recording say otherwise:

- the frame under those samples is `Real.double.log1mInvLogit`, the `Double` interpreter, which a
  gradient on the tape never calls;
- its allocation samples hold no `java.lang.Double` at all. By weight, one outlying sample left
  out (`docs/validation.md`), they are arrays of doubles 43 %, arrays of ints 29 %, `Integer`
  21 %, tuples 4 %.

So the frame is not to be believed, and it still is not after the third change below: the same
sampler then names `boxToDouble` under `Real.double.plus` and `Real.double.minus` for 9 % of the
samples, in a fork that runs the tape alone. What the samples were, the recording cannot say. What is measured is
that the gradient lost 18 % of its time when the third change below took the logistic terms of
the delay distribution another way, and that the share under that name fell from 24 % to 9 %
with it. Why the sampler names that frame, and why those terms cost more through
`DelayCountModel` than in the hand-written function of `DelayGradientBenchmark`, were not
established. Two things follow:

- The boxed `Integer` of a node's index is real: a fifth of the bytes a gradient allocates. But
  nothing shows that the refactoring of `Rev` that D-174 defers would give back a quarter of the
  time, and the one form of it that could be tried in an afternoon loses time (below).
- A recording's leaf frames are a place to look and not a measurement. Every change here was
  kept or taken out on a benchmark, and the one the recording suggested most strongly — a single
  exponential per logistic node — is among those taken out.

**Kept: four changes.**

1. **A cell of a logit sum takes one exponential and one logarithm** (O). `bernoulliLogitSum`
   took two exponentials and a logarithm per cell, `binomialLogitSum` three and two. Both log
   probabilities of a cell and its probability are functions of the same `exp(-|eta|)`, and the
   two log probabilities of the same `log1p` of it. `LogExp.decay` computes the exponential, and
   `logInvLogitGiven`, `log1mInvLogitGiven` and `invLogitGiven` are the public functions with it
   taken out, branch for branch. All are `private[bayes4s]`; the public functions are untouched.
2. **`LogExp.logSumExp` is two loops** (B). Its two folds over an array boxed every element and
   every partial sum. The loops take the same maximum and add the same exponentials from the
   left. It is the function under the tape's `logSumExp`, `Loo` and the Pareto smoothing.
3. **Neighbouring categories of an ordered logistic share the cut point between them** (O). One
   category reads that cut point as `log1mInvLogit(eta - cut)` and the next reads it as
   `logInvLogit(eta - cut)`: one exponential and one logarithm serve both. `orderedLogisticAll`
   computes them once per cut point and pushes each term through the hook of D-180,
   `primitive1`, which on the tape is the node `logInvLogit` pushes: the same nodes in the same
   order, holding the same doubles. A term checks that the interpreter's difference is the
   number its exponential was computed for, and is computed from scratch otherwise, so the
   function is the same for an interpreter whose `minus` is not the difference of the values.
   `LogDensitySuite` holds it to that, with such an interpreter. `orderedLogistic`, one category
   at a time, is untouched.
4. **`orderedLogisticAll` reads each cut point once** (O). Every category read two cut points
   from the interpreter's array and the checks read them all, each read through a test of what
   the array holds. They are read once into a `Vector`, and their values once into an array of
   doubles, which the checks and the log odds are computed from: the same comparisons of the
   same numbers.

The arrays of doubles of the last two are filled by `java.util.Arrays.setAll` on a fresh array
wrapped on the way out, as `Quantile.sortedCopy` wraps its sorted copy: no `var`, no `while`, and
no new row in the register of D-13.

**Tried and taken out.**

- *One exponential for the value and the derivative of the tape's `logInvLogit`,
  `log1mInvLogit` and `log1pExp`.* It was the first change written, and with the first two it
  gained 2 % on the triangle model's gradient at four groups and, in one round of two, on the
  hand-written function of `DelayGradientBenchmark`. Once the third change existed, the terms
  that had gained no longer went through those nodes: taken out again with everything else in
  place, none of six benchmarks moved outside its error bars, and so it did not stay. The three
  nodes are as they were.
- *The third change as a recursion over the categories*, carrying the shared numbers from one
  category to the next and collecting the terms in a list. The same bits, and 8 to 21 % faster
  through `DelayCountModel`; but 13 to 46 % **slower** on the hand-written function, where even
  the form that does not call it lost time. The form kept has the shape of the code it replaces,
  a small function per category.
- *`vectorOf` writing the tape's own array of indices*, through a package-private hook, instead
  of the generic `tabulate`. Eight benchmarks: none gained in both rounds, and most lost 1 to
  3 %.

**One loss.** The fourth change costs the hand-written function of `DelayGradientBenchmark` 2 %,
outside its error bars in both rounds: it builds a `Vector` per call where that function's reads
were already cheap. Through `DelayCountModel`, which is how a model reaches it, the same change
gains 5 to 9 %. With the third change the hand-written function is still faster than it was.

**What it buys.** The figures are in `docs/validation.md`. The triangle model's gradient goes
from 149 to 107 µs at one group and from 585 to 434 µs at four, and its NUTS chain from 2.09 to
1.56 s; `dogs` from 76 to 65 µs; `Loo` on 4 000 × 200 from 128 to 118 ms, with 116 MB less
allocated. Nothing else moves by more than two forks of the same code differ.

**The benchmark added.** `ModelGradientBenchmark.gaussianMixtureGradient`, the two-component
mixture of the posteriordb suite: one `logSumExp` of two terms per observation, which no
benchmark exercised on the tape.

**What is left is the maintainer's to decide**, because each either moves the last bit or adds
to a public interface.

- *The delay distribution written once per group, not once per month.* The cut points and the
  terms between neighbouring cut points do not depend on the month, and the triangle model
  writes them again for each: about two fifths of its tape (D-174). Sharing the nodes would
  shorten the tape by that much, and the adjoints of the cut points would be summed in another
  order: a correct gradient that differs in the last bit, and so other trajectories (D-174's
  first deferred item).
- *The same numbers reused across months, the nodes kept.* The terms between neighbouring cut
  points are the same numbers every month. Each month's nodes would stay and be filled from the
  numbers computed for the first, through the hook as in the third change. It keeps every bit
  and needs a package-private path through `DelayComponent`. It was not measured.
- *A weighted sum with data weights*, `dot(xs, weights: IArray[Double])`, as one node. A model
  that weights parameters by data writes a constant leaf and a product per term today. It is a
  new member of `Real`.
- *`Rev` without a boxed `Integer`* (D-174's deferred item). One form of it was measured and
  not adopted, in a copy that is not in the repository: `Rev` held as one `java.lang.Integer`
  made when the node is, so that generic code neither boxes the index again nor reads it through
  a test of what an array holds. Every number stayed the same. The triangle model's gradient was
  6 to 8 % slower, the eight schools' 23 %, `varyingGradient` 55 to 59 %; only `ar1Gradient`
  gained, 5 %. The form that would be free of boxes — a tape whose arithmetic the generic
  interface does not stand between — is a redesign of `Real` and `Rev`, and nothing measured
  here says what it would give.

## Mirroring the rest of Stan, continued

### D-184. The Bessel functions, each with its derivative (phase 2, part 2)

Part 2 of phase 2 puts on the tape Stan's `bessel_first_kind`, `bessel_second_kind`,
`modified_bessel_first_kind`, `modified_bessel_second_kind` and `log_modified_bessel_first_kind`:
members of `Real[A]` through D-180's hook, free functions in `syntax`, and `Double` forms in
`Special`. The four of integer order take the order as an `Int`, as Stan's take an `int`, and are
differentiated in the argument. The logarithm of `I_v` takes a real order on the tape and is
differentiated in both. The numerics are one object, `Bessel`, private to the library.

**Written from DLMF chapter 10; nothing ported.** Stan's four functions of integer order call
Boost, and its `log_modified_bessel_first_kind.hpp` says of itself that it is derived from Boost
and distributed under Boost's licence, so none of it may be ported (D-179). Only the domain checks
of those files were read. NOTICE is unchanged. This is the decision of D-182 carried on: written
from DLMF and held to phase 1's bounds.

**`J_n` and `Y_n`.** Each changes method where the one before stops being the accurate one.

- Below 1e-5, the first two terms of the ascending series, and for `Y_0` and `Y_1` the first terms
  of DLMF 10.8.1.
- Below 25, Miller's backward recurrence for `J`, from `9 cbrt(b) + 12` above the larger `b` of
  the order and the argument, normalised by `J_0² + 2 sum J_k² = 1` (DLMF 10.23.3), whose terms are
  positive. `Y_0` and `Y_1` are Neumann's series in the same `J_k` (DLMF 10.8.3), and `Y_n` the
  forward recurrence, in which `Y` is the solution that grows.
- From 25, Hankel's expansion (DLMF 10.17.3 and 10.17.4) for an order whose square is at most four
  times the argument. Its angle `x - pi/4` is formed in two doubles. In one it loses `x / 2^53` of
  a radian, which near a zero of the function is all there is of it: the derivative of `J_0` at
  1000 is then 2.9 times its bound off.
- From 25 and for a larger order, the forward recurrence from Hankel's orders 0 and 1, carried in
  two doubles: below the argument both solutions oscillate, so the recurrence neither damps nor
  grows a rounding error, and the errors of `n` steps add up. `Y` takes it at every order, and `J`
  up to an order near the argument, beyond which it is Miller's again.
- An order far above the argument is decided before any recurrence. Kapteyn's inequality
  (DLMF 10.14.5) bounds `J` from above, and through the Wronskian `Y` from below: where the bound
  on `J` is below the least double it is 0, and where the one on `Y` is beyond the largest, `-Inf`.

**`I_n`, `K_n` and `log I_v`.**

- `I`: the ascending series (DLMF 10.25.2), whose terms are positive, summed in units of its
  second term so that nothing underflows before the sum does. From the argument 30, Hankel's
  expansion (DLMF 10.40.1) for an order whose square is at most twice the argument. And the
  uniform expansion in the order (DLMF 10.41.3), which holds at every argument: from order 20, and
  from the argument 30 for the orders below 20 that Hankel's does not reach. That last stretch was
  the series' at first; hundreds of terms long there, it was 42 units of roundoff off at
  `I_19(150)`.
- The uniform expansion is summed to 14 terms. Its polynomials are generated exactly by
  `reference/build_debye_polynomials.py` from the recurrence DLMF 10.41.9, and rounded once. At
  order 20 what is left is at most 0.22 units of roundoff of the sum, for `I` and for `K`, over
  arguments from 1e-4 to 1e4 times the order; with 10 terms it is 57, and with 12, 5. Its exponent
  `sqrt(v² + z²) - v asinh(v/z)` is carried in two doubles: in one, half a unit in the last place
  of an exponent near 650 is 512 units of roundoff of `I_43(650)`, and of its derivative.
- For an integer order from 20 and an argument below a quarter of it, that exponent is several
  times the order. `I_n` is then the series, with its power as a product, and `K_n` the
  recurrence.
- `K_0` and `K_1`: their series (DLMF 10.31.1 and 10.31.2) up to 1, where nothing cancels in them,
  and beyond it the trapezoidal rule on `K_v(z) = int exp(-z cosh t) cosh(v t) dt` (DLMF 10.32.9),
  with a step of 0.2, or of `0.5/sqrt z` once the integrand is narrower. `K_n` is the forward
  recurrence, whose terms are positive, and from order 20 the uniform expansion (DLMF 10.41.4).
- `log I_v` for an order between -1 and 0 is the series normalised by `Gamma(v + 2)`, whose first
  term does not vanish as the order nears -1. At -1, `I_-1 = I_1`, and the derivative in the order
  is `2 K_1 / I_1` less that of `I_1`, from DLMF 10.27.2.

**Derivatives.** In the argument, each is the difference or the sum of the two neighbouring orders
(DLMF 10.6.1 and 10.29.1), or the function times the derivative of its logarithm where the same
sums give that. `J_0' = -J_1`, `Y_0' = -Y_1`, `I_0' = I_1` and `K_0' = -K_1` hold to the bit: each
is computed as the other. The derivative of `log I_v` in the order is each expansion
differentiated term by term (DLMF 10.38.1 for the series).

**Domains and edges.** `J` and `I` take every real argument, and `Y` and `K` a positive one, as in
Stan. Where Stan throws, these return `NaN`, with a `NaN` derivative. The edges are the limits:

- at 0, `Y_n` is `-Inf` with a derivative of `+Inf`, and `K_n` is `+Inf` with one of `-Inf`, where
  Stan throws at 0 as below it;
- at `+Inf`, `J`, `Y` and `K` are 0 and `I` is `+Inf`;
- a value that has overflowed carries an infinite derivative of the sign of its growth;
- `log I_v(0)` is 0 at order 0, `-Inf` above it and `+Inf` between -1 and 0, as in Stan. At the
  order -1 it is `-Inf`, because `I_-1 = I_1`, where Stan returns `+Inf`.

An order beyond a million that no expansion reaches gives `NaN`: a recurrence is given a million
steps.

**What Stan's derivatives do not do.** The file `log_modified_bessel_first_kind.hpp` warns that
its orders 0 and 1 do not differentiate in the order. Here the derivative in the order is
computed at every order from -1 up.

**A limit: the derivative at an extremum of `J_n` or `Y_n` of order above about 13.** D-181's bound
on a partial is `256 u` of the partial, plus `256 u` of the function's scale divided by the
argument. At an extremum the first is nothing, and the second falls as `1/x`. What an evaluation
in doubles leaves there is about `n²/(2x)` units of roundoff of the amplitude: at a zero of
`P sin w + Q cos w` the two products cancel, and `Q` is `(4n² - 1)/(8x)`. The ratio of the two
does not depend on `x`. The development grid holds the doubles nearest zeros and extrema of orders
up to 34. Two of its 600 points of `Y` are beyond the bound, both at an extremum of `Y_21`: by 1.44
times at 556.45 and by 1.10 at 889.61. In a prototype of the same methods, the doubles nearest the
extrema of orders 20 to 300 were beyond it by 2 to 8 times. Stan's own derivative,
`v f / x - f_(v+1)`, cancels the same way. The fixture's extrema are those of orders 0, 1 and 5,
which hold; the tolerance was not widened, and no function was added to the suite's list of those
that round their definition. The values meet their bound everywhere, since it counts what a
rounding of the argument does.

**References and tolerance.** `reference/build_scalar_function_fixtures.py` writes each value at
50 digits:

- `J` and `Y` are mpmath's, given the precision and the terms that a large order or argument
  needs;
- `I` is its ascending series, whose terms are positive, and mpmath's function where that takes
  more than 500000 terms; `log I` is the logarithm of the series' first term and `log1p` of the
  rest over it, since at `(0, 1e-300)` the sum is 1 at any precision a difference can afford;
- `K` is mpmath's `K_0` and `K_1` and the recurrence in the order. mpmath's own `K_1000(600)` takes
  four seconds a value and its `K_5000(6000)` fails after three minutes.

The series of `I` and the recurrence of `K` are asserted in the generator to agree with mpmath's
own functions to 1e-40, at ten points and at eight. The fixture holds 288 points of the five,
under D-181's bounds with the constants of a series.
`BesselConventionsSuite` holds what the fixture does not reach: the domains, the edges, the
symmetries, the half-integer orders, the Wronskians across every change of method, and two
identities that tie two methods together more tightly than the Wronskians' bound.

**Two helpers of `Incomplete` are shared.** `expTimes` and `logTwo`, private to `Incomplete` in
D-182, are now private to the library: the uniform expansion's exponent uses both. The new code
mutates nothing, so the register of D-13 still counts 31 sites.

### D-185. The hypergeometric functions, each with its derivatives (phase 2, part 3)

Part 3 of phase 2 puts on the tape Stan's `hypergeometric_1F0`, `hypergeometric_2F1`,
`hypergeometric_3F2` and `hypergeometric_pFq`: members of `Real[A]` through D-180's hook, free
functions in `syntax`, and `Double` forms in `Special`. `2F1` takes its four arguments one by one,
as Stan's does; `3F2` and `pFq` take the upper parameters and the lower ones as two `IArray`s, as
Stan's take two vectors. Each is differentiated in every argument, the parameters included. The
numerics are one object, `HypergeometricFunctions`, private to the library; it was
`Hypergeometric` until D-188 gave that name to a law. With this part, phase 2 is complete.

**Written from DLMF chapters 13, 15 and 16; nothing ported.** Stan's four functions take their
values from Boost, which may not be ported (D-179), and Stan Math's own series for the
derivatives (`grad_2F1.hpp`, `grad_F32.hpp`, `grad_pFq.hpp`) were not followed either: they sum
logarithms of terms to a fixed precision of 1e-14, which is not the bound of D-181. Only the domain
checks of Stan's files were read. NOTICE is unchanged.

**One series, in two doubles.** `pFq(a; b; z)` is `sum_k t_k` with `t_0 = 1` and
`t_(k+1) = t_k z prod (a_i + k) / ((k + 1) prod (b_j + k))` (DLMF 16.2.1). Each pass of it is
carried in two doubles (106 bits): the terms, their products and the sum.

- The derivative in `z` is `sum_k k t_k / z`, formed in the same pass from the terms before their
  multiplication by `z`.
- The derivative in a parameter obeys the same recurrence with one more term:
  `d_(k+1) = r_k d_k + t_k dr_k`, where `r_k` is the ratio of two terms and `dr_k` is
  `r_k / (a_m + k)` or `-r_k / (b_m + k)`. It takes one more pass a parameter. For an upper
  parameter it is formed from the ratio without its factor `a_m + k`, so it stays finite where
  that factor is 0.
- A series stops when what is left of it is below an eighth of a unit of roundoff of its sum. The
  bound on what is left is the geometric series of a bound on every later ratio: the ratio is
  `|z|` times quotients `(a_i + k)/(b_j + k)`, each of which moves towards 1 from one side, so
  the larger of each quotient and 1 bounds it from there on. It is applied once every factor is
  positive. The suite holds that bound against the ratios themselves.

**Nothing is returned that the arithmetic cannot vouch for.** Each pass keeps a bound on what
rounding left in its sum: the `k`-th term is a product of `k` rounded ratios, so the terms are
summed weighted by their index, and the partial sums with them. For a derivative in a parameter,
whose two parts may cancel, the same recurrence is run on magnitudes. The bound is carried
through the sums and products a transformation makes of the series. An output is given only where
it is at most a quarter of a unit of roundoff of the output's own scale:

- for the value, its size and what one rounding of `z` does to it;
- for a partial, its size and the function's scale over the argument's, which is D-181's bound.

Elsewhere the output is `NaN`. In practice two doubles hold a series whose terms cancel by up to
about ten digits. Stan throws where Boost reports that it did not converge; these return `NaN`,
as every function of `Real` does. The value is settled from the passes for the value alone, and
before any partial is summed, so it is the same double whether or not the partials are asked for.

**Where the series is summed.**

- One that ends, because an upper parameter is 0 or a negative integer: at every `z` and for every
  `p` and `q`. Stan's `hypergeometric_pFq` refuses `p > q + 1` away from 0, and `p = q + 1`
  beyond the unit circle, a series that ends included.
- One that does not end: for `p <= q` at every `z`, and for `p = q + 1` inside the unit circle.
- A lower parameter at 0 or a negative integer gives `NaN`, unless the series ends before reaching
  it, as in Stan.

**`1F0(a; ; z)` is `(1 - z)^-a`** (DLMF 15.4.6), with the exponent `-a log(1 - z)` in two doubles.
It is given for every `z < 1`, where Stan stops at `|z| < 1`. At 1 it is the limit. Beyond 1 it is
real only for `a` at 0 or a negative integer, where it is a polynomial with no derivative in `a`.

**`2F1` beyond its series.**

- Below 0, Pfaff's transformation (DLMF 15.8.1) moves `z` to `w = z/(z - 1)`, between 0 and 1:
  `(1 - z)^-a F(a, c - b; c; w)` or `(1 - z)^-b F(c - a, b; c; w)`. `c - b`, `1 - z` and `w` are
  carried in two doubles, and so is the exponent of the power. The partial derivatives are those
  of the transformed series by the chain rule, each with its bound.
- Where the parameters say that one way has only positive terms, it is taken unmeasured: the
  series for positive parameters above 0, one of Pfaff's two below 0. Elsewhere each open way is
  summed once for its value, and the one whose terms cancel least is kept.
- A way that cannot vouch for a value hands it to the next: a transformed series can overflow
  before its factor brings it back, as at `(287.5, 0.5; 206.25; -155.5)`. A partial it cannot
  vouch for is taken from the next as well, and the value stays the first way's: at
  `(120.5, 3.5; 244.5; -375)` one of Pfaff's two gives the value and two of the partials, and the
  other the two that overflowed in the first.
- A polynomial is summed as it stands, or by Pfaff's transformation in the parameter that ends
  it, which holds at every `z` but 1. At 0.9 the terms of `2F1(-10, 20; 3; z)` cancel by a factor
  of 4e5 as they stand and of 43 once transformed.
- At 1, Gauss's sum `Gamma(c) Gamma(c - a - b) / (Gamma(c - a) Gamma(c - b))` (DLMF 15.4.20) for
  `c > a + b`. Its four log-gammas are formed in two doubles: with `c` at 12 and the function
  near 1, one double left it 2.2 times its bound off. The derivatives are differences of
  digammas, each formed as a difference where the arguments are positive. Where `c - a` or `c - b`
  is 0 or a negative integer the sum is exactly 0, and its derivatives are those of `1/Gamma` at
  its zero.
- At 1 with `c <= a + b` the function diverges, and the result is the limit from below: infinite,
  with the sign of `Gamma(c) / (Gamma(a) Gamma(b))`. Stan throws there.
- Beyond 1 it is `NaN` unless the series ends: the function is not real there.

**`1F1` has Kummer's transformation** (DLMF 13.2.39), `e^z 1F1(b - a; b; -z)`, chosen as Pfaff's
is: `1F1(1; 2; -60)` is `1/60` to the last bit or so, where the series as it stands cancels by a
factor of 1e26.

**The derivative in a parameter that ends the series** is itself a series that does not end. It is
given where that series converges: everywhere for `p <= q`, and inside the unit circle for
`p = q + 1`. For `2F1` Pfaff's transformation gives it at every `z` below 0 as well, and Gauss's
sum at 1. Beyond 1 the function of that parameter is not real, and the derivative is `NaN`; the
other partials are given.

**Limits, each a `NaN` and none a wrong number.**

- A series that does not end, on the unit circle: `3F2` and `pFq` with `p = q + 1` at 1 and -1.
  Stan's `hypergeometric_3F2` gives a value at 1 where `b1 + b2 > a1 + a2 + a3`. The series
  converges there as a power of `k`, and reaches a double within a million terms only where that
  excess is above about 3. `beta_neg_binomial`'s distribution function, in phase 4, is such a
  sum, with one of the distribution's shapes as its excess: it needs a method of its own, which
  this part does not provide. The sums a `beta_binomial` distribution function is made of end,
  and are given.
- `2F1` within about 4e-5 of 1 and below about -27000, where the series takes more than a million
  terms. No transformation to `1 - z` or `1/z` is used.
- `2F1` between 0 and 1 with parameters of both signs whose terms cancel beyond ten digits, and
  `3F2` near -1 with large parameters. On the development grid this is 5 of 900 points of `2F1`
  and 25 of 500 of `3F2`; each has terms that cancel by a factor above 4e10, but for one, whose
  transformed series overflows.
- `0F1`, `2F2` and the other shapes with `p <= q` at a negative argument where the terms cancel
  beyond ten digits: below about -150 for `0F1`, and about -20 for `2F2`. Only `1F1` has a
  transformation.

**References and tolerance.** `reference/build_scalar_function_fixtures.py` writes each value at
50 digits from mpmath's `hyper`, and each partial by mpmath's `diff`. Three things are asserted of
mpmath in the generator: that it agrees to 1e-40 with the series summed term by term at 160
digits, at every point inside the unit circle; that `2F1` below 0 agrees with Pfaff's
transformation of it; and that Gauss's sum is its product of gamma functions. The fixture holds
169 points in ten entries, under D-181's bounds with the constants of a series. A polynomial has
entries of its own, where its degree is an argument that is not differentiated: the derivative in
it does not exist beyond 1. `HypergeometricConventionsSuite` holds what the fixture does not
reach: the domains and edges, the closed forms, the identities between two ways of computing, and
that a series beyond two doubles is `NaN`.

**One more helper of `Incomplete` is shared.** `stirlingRemainder` joins `expTimes` and `logTwo`
as private to the library: Gauss's sum uses all three. The new code mutates nothing, so the
register of D-13 still counts 31 sites.

### D-186. Before a commit, the tests are compiled as CI compiles them

The build makes compiler warnings fatal on GitHub Actions and nowhere else, which is
sbt-typelevel's default. A warning is therefore silent in the checks run before a commit and an
error in CI. D-132 and D-135 record two things those settings caught.

On 6 December 2026 it cost five runs. A test of `PowerScalingSuite` named a label it never used,
in the commit that made `Summary` cheaper. Every local check passed. Each of the five pushes that
followed, four to `main` and one to `faster-gradients`, failed CI at its Test step on that one
name, and the steps after it did not run: binary compatibility, the API documentation, the manual,
the notices and the demonstration page. The phases recorded that day were declared done with
their tests green locally and red in CI, which is not the definition of done the changelog
states. The runs were first read on 7 December.

`GITHUB_ACTIONS=true sbt Test/compile` now stands in CLAUDE.md beside the line to run before every
commit. It sets the variable sbt-typelevel reads, so the compiler runs with CI's flags on every
module's sources and tests. The build's own setting is left as it is: a warning does not stop
work in progress.

With the name gone, CI's steps `test`, `mimaReportBinaryIssues`, `doc`, `docs/mdoc` and
`checkNotices` pass under that variable at the head of `faster-gradients`, with 761 tests.

### D-187. The continuous families: a density on the tape, a law and a generator (phase 3, part 1)

Phase 3 of D-179 is Stan's univariate families. On 8 December 2026 the maintainer split it in
two: the eighteen continuous families here, and the ten discrete ones in part 2. Two decisions of
that day belong to part 2 and are written here so that they are not lost. `Categorical` will
count its categories from 1 to K, as CLAUDE.md asks and as it does not yet. And Stan's
`loglogistic` is `logLogistic` here, as its `lognormal` is `logNormal`.

**What a family is.** Three things, for each of `uniform`, `double_exponential`,
`skew_double_exponential`, `gumbel`, `exp_mod_normal`, `skew_normal`, `inv_gamma`, `chi_square`,
`inv_chi_square`, `scaled_inv_chi_square`, `weibull`, `frechet`, `rayleigh`, `loglogistic`,
`pareto`, `pareto_type_2`, `beta_proportion` and `von_mises`:

- a density in `LogDensity`, written once against `Real[A]`, with Stan's arguments in Stan's
  order and its constants included;
- a law, a case class behind `ContinuousLaw` with `logPdf`, `mean`, `variance` and `sample`,
  built by an `of` that returns `Left` naming the parameter it refuses;
- a generator, the law's `sample`, a program in `Rng`.

The laws are in four files named for what they are over: `Bounded.scala`, `Line.scala`,
`HalfLine.scala` and `Circular.scala`. A law's `logPdf` is the density of `LogDensity` read at
`Double`, so there is one formula and not two that a test must hold together. The distribution
functions, `_cdf`, `_lcdf` and `_lccdf`, are phase 4.

**Names.** The arguments carry the names of Stan's reference: `xi`, `omega` and `alpha` for the
skew normal, `nu` and `sigma` for the scaled inverse chi-square, `alpha` and `beta` for the scale
and the shape of the log-logistic, `yMin` for the Pareto's bound. The variate is `x`, as
everywhere in `LogDensity`. No naming exception is added beyond `logLogistic` for the densities.

One law does not carry its family's name. The law of `pareto` is `ParetoType1`, beside
`ParetoType2`, and its density stays `LogDensity.pareto`. It was `Pareto` until the whole suite
was run: `bayes4s.Pareto` is already the fit of a generalised Pareto to a tail, a public object
of the diagnostics module that `Loo.psis` and `PowerScaling` call. The two modules do not depend
on each other, so each compiled and passed its own tests. A module with both on its classpath
loaded one class under the name and called it with the other's methods: `Loo.psis` failed with
`NoSuchMethodError`, and the test run that met it never ended, because a linkage error stops the
fiber without a result. The maintainer chose on 8 December 2026 to rename the law, which was not
yet committed, and to leave the public name as it is.

`scripts/check-unique-names.py` now refuses a top-level name defined in two modules, in the main
sources and in the tests, and runs in CI with the other checks. It was run on the tree before
the rename, where it names `bayes4s.Pareto` and both files, and on the tree after, where 386
names in 214 files are each defined once.

**Outside the domain**, the rules of D-24, the same for all eighteen:

- An invalid parameter gives `NaN` from `LogDensity` and `Left` from `of`. Every parameter must be
  finite and every scale strictly positive. Stan accepts an infinite scale for the Gumbel, the
  Rayleigh and the skew normal.
- A variate outside the support gives `-Inf`, and a `NaN` variate `NaN`.
- An infinite variate gives `-Inf`: no law here puts mass at an infinity. Stan throws there for
  the von Mises, the Weibull and the log-logistic, and computes for the others.
- The skew double exponential's `tau` is strictly between 0 and 1. Stan accepts both ends, where
  `log(tau) + log(1 - tau)` is `-Inf` at every variate: that is not a law.
- An edge that belongs to the support has the density's limit there. The uniform is closed at
  both bounds, as Stan's is; the Pareto holds `yMin` and the Pareto of type 2 its `mu`. At 0 the
  Weibull, the log-logistic and the chi-square are `+Inf`, finite or `-Inf` as the shape is
  below, at or above the exponential's, which is the gamma's rule. The other five laws on the
  half line vanish at 0.
- At its corner the double exponential has no derivative in `x` or `mu`, and neither has the
  skewed one. Both are given 0 there, as Stan Math gives them
  (`double_exponential_lpdf.hpp`, `skew_double_exponential_lpdf.hpp`).
- A moment that is infinite is `+Inf`, and one that does not exist is `NaN`: an inverse gamma of
  shape 1.5 has a mean and an infinite variance, and of shape 0.5 an infinite mean and no
  variance.

**The von Mises stands apart**, as three laws do in D-23. An angle has no mean and no variance in
the sense `ContinuousLaw` promises: the average of 1 degree and 359 is not 180. `VonMises` has
`logPdf`, `sample`, and in their place `centre`, the location brought into `[0, 2 pi)`;
`meanCosine`, `I_1(kappa) / I_0(kappa)`; and `circularVariance`, one less that, formed without the
subtraction. Its density is a function of period `2 pi` on the whole line, as Stan's is, and its
draws fall within `pi` of `centre`, as Stan's do. A concentration of 0 is the uniform law on the
circle, and is accepted.

**Where the form is not the one Stan Math writes.** Each density was written from its definition.
Nine are not the expression of Stan Math's file, because that expression has no value in a
double where the density has one. What Stan Math's expression gives was estimated by evaluating
it in doubles in a script, with SciPy's `erfc`; Stan Math itself was not run.

| Density | Stan Math's expression | Here | What it keeps |
|---|---|---|---|
| `exp_mod_normal` | `lambda (mu - y + lambda sigma² / 2) + log(erfc(v))`, `v = (mu - y + lambda sigma²) / (sigma sqrt 2)` | for `v >= 0`, `log lambda - log 2 - z² / 2 + log erfcx(v)`; below 0, Stan's terms with a logarithm of `erfc` that keeps its tail | `erfc(v)` underflows to 0 near 27. At `(-40 \| 0, 1, 1)` the density is -804.63, and at `(1 \| 0, 1, 100)`, a Gaussian of scale 1 with an exponential of mean 0.01, it is -1.409: the expression gives `-Inf` at both. Below that the two terms are each `v²` and cancel |
| `skew_normal` | `log(erfc(-alpha z / sqrt 2))` | `log erfcx(t) - t²` above 0.5, `log1p(-erf(t))` around 0 | `-Inf` from `alpha z` near -38: at `(-6 \| 0, 1, 10)`, where the density is -1823.24, and at `(10 \| 0, 1, -20)`, -20056.44 |
| `von_mises` | `kappa cos(mu - y) - log(2 pi) - log I_0(kappa)` | `-log(2 pi) - (log I_0(kappa) - kappa) - 2 kappa sin²((y - mu) / 2)`, the middle term from Hankel's expansion from 30 | at a concentration of 1e8 the first and the last are two numbers of 1e8, and the density is 8.2 |
| `loglogistic` | `log1p((y / alpha)^beta)` | `log1pExp(beta log(y / alpha))` | the power overflows: `-Inf` at `(1e10 \| 1, 100)`, where the density is -2321.0 |
| `pareto_type_2` | `log1p((y - mu) / lambda)` | the same, or the difference of the two logarithms where the quotient is beyond a double | `-Inf` at `(1e300 \| 0, 1e-300, 0.25)`, where the density is -1037.5 |
| `weibull`, `frechet`, `rayleigh`, `pareto`, `loglogistic` | powers and logarithms of `y` and the scale apart | the logarithm of `y / scale`, taken of the quotient where that is a normal double and as the difference of two logarithms where it is not | the quotient is exact to a rounding where the two are close, and at `(1e200 \| 0.001, 1e-200)` it is not a double |
| `scaled_inv_chi_square` | `sigma² / y` | `sigma (sigma / y)` | at `(1e300 \| 4, 1e155)` the square is beyond a double and the quotient is 1e10 |
| `uniform` | `log(beta - alpha)` | the same, by halves where the width is beyond a double | `(0 \| -1.5e308, 1.5e308)` |
| `gumbel`, `skew_normal`, `exp_mod_normal` | — | `-Inf` where the standardised variate is itself beyond a double | `Inf - Inf` and `0 Inf` would be `NaN` |

The exponentially modified normal has two more limits. Where `lambda sigma` is beyond a double it
is the Gaussian, `-z² / 2 - log sigma - log(2 pi) / 2`. And below `v = 0` the exponent is Stan's
two terms, `lambda (mu - x)` and `lambda² sigma² / 2`, kept apart: written as one product,
`lambda sigma (lambda sigma / 2 - z)`, its partial in `sigma` is the difference of two numbers of
`lambda z` that leaves `lambda² sigma`, and at `(2 | 1, 0.001, 0.5)` that kept ten digits.

**Derivatives.** A density is a sum of nodes of the tape, and its partials are the tape's. Five
private primitives enter through D-180's hook, each with the partials written for it:

- the logarithm of a quotient, with `1/x` and `-1/scale`, and the logarithm of one plus a
  quotient, with `1/(scale + excess)` and `-excess / (scale (scale + excess))`. Left to the
  division their partials would hold `x / scale²`, which leaves the doubles long before `x` or
  `scale` does: the partial of `pareto_type_2` in `lambda` at `(1e120 | 0, 1e-120, 0.25)` was
  infinite, and is 2.5e119.
- `log erfc`, whose slope is `-2 / (sqrt(pi) erfcx)`, and `log erfcx`, whose slope is
  `2x - 2 / (sqrt(pi) erfcx(x))` below 2. From 2 that difference loses a digit and more, by
  `2x²`, and the slope is Laplace's continued fraction, `-1 / (x + 1/(x + (3/2)/(x + ...)))`, to
  sixty levels: at 2 they leave 1.7 units of roundoff, at 2.5 a thousandth of one, and from 3
  nothing.
- `log I_0(kappa) - kappa`, with the slope `I_1 / I_0 - 1`: `Bessel.logModifiedFirstKindZeroScaled`,
  the function of D-184 below 30 and Hankel's expansion from 30, where both are formed with
  nothing subtracted.

**The generators.** Eleven invert the distribution function of one uniform draw: the uniform, the
double exponential and its skewed form, the Gumbel, the Weibull, the Fréchet, the Rayleigh, the
log-logistic, the two Paretos. The Pareto of type 2 uses `expm1`, so that a draw next to its
location keeps its digits. Four take a gamma draw of `Sampling.gamma`: the inverse gamma and the
three chi-squares. The beta proportion is `Sampling.beta` of its two shapes. The exponentially
modified normal is the sum of a Gaussian and an exponential draw. The skew normal is Azzalini's
`delta |z1| + sqrt(1 - delta²) z2` with `delta = alpha / sqrt(1 + alpha²)`, formed as
`alpha / hypot(1, alpha)`.

The von Mises generator follows Stan Math's `von_mises_rng.hpp`, and `NOTICE` lists it: Best and
Fisher's rejection from a wrapped Cauchy (Applied Statistics 28, 1979), uniform below a
concentration of 1.4e-8. One number is written otherwise. The envelope's parameter, Stan's
`(r - sqrt(2r)) / (2 kappa)`, is the difference of two numbers that agree to `kappa²` of
themselves; it is `2 kappa / (r + sqrt(2r))` here, the same number with nothing subtracted.
The draws are von Mises draws whichever of the two is used: the acceptance test is exact for any
envelope, and the envelope decides only how many proposals a draw costs.

**The references.** `reference/build_continuous_family_fixtures.py` writes
`continuous_families.json`, from mpmath at 50 digits:

- 243 points of the eighteen densities. Each density is written there as the list of terms its
  definition adds, and a point holds their sum, the sum of their magnitudes, every partial
  derivative by `diff` of the same sum, and for each partial the sum of the magnitudes of the
  partials of the terms. No derivative is typed.
- 41 laws of the seventeen families on a line, each with its mean and variance, computed twice
  and asserted equal to 1e-25, from the closed form and by quadrature of the density, and with
  nineteen quantiles, each the inverse of the distribution function and asserted to cut the
  probability it should out of the density's own quadrature.
- seven von Mises laws on their circle, with `centre`, the mean cosine and nineteen quantiles
  of the interval of length `2 pi`.

SciPy is compared there and not trusted. Where it returns a number it agrees to 5.4e-14, but
for `weibull(1e-160 | 0.5, 1e155)`, where the variate over the scale is subnormal and it is
1.5e-10 away. At fifteen points it returns `-inf`, `inf` or `nan` where the density is a number;
the file lists them.

Stan Math's own tests are the second reference. `extract_stan_math_distributions.py` now reads
fifteen more of its test directories, and `distributions.json` holds 33 laws, 373 valid cases and
708 invalid arguments. The densities of this part are held to its 59 density values, are `NaN`
at its 101 invalid parameters and `-Inf` at its 12 variates outside a support; its distribution
functions wait for phase 4. Three of its values need a word:

- `von_mises_lpdf(pi/3 | pi/6, 1e-8)` is asserted there as -1.837877066409345, which is
  `-log(2 pi)`, the density at no concentration at all. At 1e-8 the density is
  -1.8378770577490915 by mpmath, and SciPy agrees. Stan's test compares to 1e-8, and the two are
  8.7e-9 apart. The suites assert mpmath's value at 1e-14, as D-20 does for the negative
  binomial.
- Two of its Fréchet values are printed to eight decimals, -1.88629436 and -6.86383351, where
  the others have sixteen digits. They are held to half a unit of the last decimal printed.
- The script wrote `null` for an invalid argument it could not read, `-stan::math::pi() - 1.0`,
  which the loader refuses. It now reads it, and an argument it cannot read is an error.

The eighteen laws already in the file are unchanged but for eleven `scipy_value` fields, moved in
their last digits by the SciPy that ran this time. Nothing reads those fields.

**The tolerances** are D-181's, stated before the code was written. A value is within `64 u` of
what its terms weigh plus what a rounding of each argument does to it,
`scale + sum |x_i df/dx_i|`. A partial is within `256 u` of itself plus that weight over the
argument, where the argument is above 1. Both carry a floor of eight subnormal spacings, `u` is
half the spacing of the doubles at 1, the tape gives `Double`'s bits, and the dual-number oracle
agrees with the tape to 1e-12.

`scale` is the smaller of two sums for the exponentially modified normal and the von Mises: the
definition's terms, and the same sum written so as not to cancel. Held to the definition's terms
alone, the first run of the mutations could not tell the two forms of the first apart.

One partial is held otherwise, and the suite names it: `scaled_inv_chi_square(1e-80 | 2, 1e-40)`
in `sigma`. It is `nu / sigma - nu sigma / y`, two numbers of 2e40 that would cancel if `sigma²`
were `y`. As doubles the two differ in their last place and the partial is 2.06e24; a rounding of
`sigma` moves it by 4e24, and the tape gives 2.42e24. It is held to `256 u` of what its two terms
weigh, and a test asserts that it is beyond the bound of every other partial, so the list cannot
shelter one that needs no shelter.

The bound of D-181 has no term for this. It allows a partial a share of itself and of the
density's weight over the argument, and neither grows when a partial is what is left of two terms
in `1/sigma` at a small `sigma`. The skew normal's partial in `sigma` at `(0.001 | 0, 0.001, 5)`
is such a remainder, -0.0074 from two terms of 1000, and is within 190 units where 256 are
allowed. The same point at a scale a thousand times smaller would need listing too. The fixture
now carries, for every partial, what its terms weigh. Whether the bound should be stated of
that, in place of the partial's own magnitude, is the maintainer's to decide: it was tried here,
passed at every point with the worst partial at a fifth of it, and was taken out because it is
not what D-181 says.

**A limit that is the tape's, not these densities'.** The adjoint of a quotient `a / b` is
`-a / b²`, in `Reverse` and in `Dual` alike. Where `b²` leaves the doubles, beyond about 1e154
and below about 1e-154, the partial is 0, infinite or `NaN` whatever the function is. The values
of the eighteen densities are held at all 243 points, to the edges of the doubles. Their partials
are held at the 210 points where the square of every argument is a double, between 1e-150 and
1e150 in magnitude, and the other 33 are listed in the suite and counted. At 23 of those 33
every partial is within its bound all the same, and at 10 one of them is not:
`double_exponential(1e300 | 0, 1e300)` has -1e-300 in `sigma` where the partial is 0.

The division is left as it is. It is older than this phase, every model's gradient passes
through it, and a change to it moves numbers that D-174 promised would not move. Whether to
write its adjoint as `-(a / b) / b` is the maintainer's to decide; these densities avoid the
square where they could, through the two logarithms of a quotient above.

**Found on the way.**

- The first reference had wrong partials at small arguments. Its step was 1e-30 of the argument
  and its precision fifty digits, which at 1e-300 resolves nothing: `chi_square(1e-300 | 2)` had
  0 in `y`, where the partial is -0.5. The precision now grows with the step.
- A partial that is exactly zero had a reference of 1e39. A difference of step `h` leaves `h²` of
  the third derivative, which at a scale of 1e-100 is 1e40 from terms of 1e100. The step is now
  made smaller until two steps agree to 1e-24 of the partial and of the density's weight.
- A beta proportion of mean 0.9 and precision 0.5 cannot be judged by twenty cells: its shapes
  are 0.45 and 0.05, a quarter of its mass is within 1e-12 of 1, and the last two of its
  nineteen quantiles are 1 as doubles. Its cells are taken at a precision of 5, and the slow
  suite holds the law of precision 0.5 to its moments. A draw may also round to an edge where
  the density is infinite, so the check on the draws is that each has a density, not a finite
  one.
- A helper of the conventions suite held nothing against an infinity: its tolerance was a
  multiple of the larger of the two numbers. The mutations found it, through a Pareto whose
  bound had left the support without a test failing.

**What this amends.** D-23: the von Mises is a fourth law apart. D-24: the eighteen follow it.
Appendix A: 36 names move from planned to mapped, and the families' rows of the planned list are
gone; their distribution functions stay under `*_cdf`, phase 4. The new code mutates nothing, and
the register of D-13 is unchanged.

### D-188. The discrete families: a mass on the tape, a law and a generator (phase 3, part 2)

Part 2 of phase 3 is Stan's ten discrete families that this library did not have: `bernoulli`,
`neg_binomial_2_log`, `categorical`, `categorical_logit`, `discrete_range`, `hypergeometric`,
`ordered_probit`, `poisson_binomial`, `beta_neg_binomial` and `yule_simon`. With it phase 3 is
complete. The two decisions D-187 wrote down for this part are carried out, and the maintainer
took a third on 8 December 2026, on two names.

**What a family is.** The same three things as in D-187:

- a mass, written once against `Real[A]`, with Stan's arguments in Stan's order, the count
  first. Nine are in `LogMass`. `orderedProbit` is in `LogDensity`, beside `orderedLogistic`,
  which it is the Gaussian form of;
- a law, built by an `of` that returns `Left` naming the parameter it refuses. Seven are
  `DiscreteLaw`s, in `DiscreteFamilies.scala`: `Bernoulli`, `NegBinomial2Log`, `DiscreteRange`,
  `Hypergeometric`, `PoissonBinomial`, `BetaNegBinomial` and `YuleSimon`. Three are laws on
  categories and stand apart as D-23 has it, with a `logMass` and a `sample` and no mean:
  `Categorical`, which existed, and `CategoricalLogit` and `OrderedProbit` in `Categories.scala`;
- a generator, the law's `sample`.

A law's `logMass` is the mass read at `Double`, so there is one formula. The distribution
functions are phase 4.

**Names.** Stan abbreviates two of these, and the masses spell them out:
`LogMass.negativeBinomial2Log` and `LogMass.betaNegativeBinomial`, as `negativeBinomial2` and
`negativeBinomial` already did. The maintainer chose this on 8 December 2026; it extends the
exception those two names are, and adds no other. The laws keep the abbreviation their
neighbours have: `NegBinomial2Log` and `BetaNegBinomial`, beside `NegBinomial2`.

The arguments carry the names of Stan's reference where it has letters for them: `eta` and
`phi`, `theta`, `beta`, `lower` and `upper`, `r`, `alpha`. The hypergeometric mass takes Stan's
`N`, `a` and `b` as `n`, `a` and `b`, and its law names them `draws`, `successes` and
`failures`. `Bernoulli`'s field is `probability`, as `Binomial`'s is.

The law `Hypergeometric` took a name that was in use. The numerics of D-185 were a private
object of that name in the core module, and `scripts/check-unique-names.py` refuses a name
defined in two modules. The private object is now `HypergeometricFunctions`; nothing public
changed.

**Categories run from 1 to K.** `Categorical.logMass` takes a category from 1 to K and
`Categorical.sample` draws one, as `OrderedLogistic` does and as CLAUDE.md asks. Until this part
they ran from 0. This breaks a caller of `Categorical`: nothing in this repository called it
outside its tests. `Sampling.categorical`, in the core module, still returns a position in the
array it is given, from 0.

The three laws on categories draw through `Sampling.categorical`, which reads cumulative
probabilities. They are now the cumulative sums divided by their total, so that the last is
exactly 1. A sum of masses that fell a rounding short of 1 left a uniform draw above it, which
went to the last category whether or not that category had any mass.

**Two masses return a `Double`.** `LogMass.discreteRange` and `LogMass.hypergeometric` have
integers for arguments and nothing to differentiate. They take no `Real[A]`, as Stan's return a
`double`; a model adds one to its target as a constant.

**Outside the domain**, the rules of D-24 and D-33:

- An invalid parameter gives `NaN` from the mass and `Left` from `of`. Every real parameter is
  finite, and `phi`, `r`, `alpha` and `beta` strictly positive. A probability is in `[0, 1]`,
  both ends included: a Bernoulli of probability 0 is a law with one outcome, and the mass of
  the other is `-Inf`. The probabilities of `categorical` sum to 1 within 1e-9, the bound
  `Categorical.of` already had. The log odds of `categoricalLogit` are finite, which is what
  Stan asks of a parameter. `orderedProbit` wants at least one cut point, each finite and none
  below the one before it, as `orderedLogistic` does; two equal cut points leave the category
  between them no mass. The law `OrderedProbit` asks for a strict increase, as the law
  `OrderedLogistic` does. The hypergeometric's three counts are not negative and no more is
  drawn than there is. A discrete range's lower bound is not above its upper one.
- A count outside the support gives `-Inf`: a Bernoulli outcome of 2, a category of 0, more
  successes than a draw holds, a Yule–Simon count of 0. Stan throws for most.
- A Poisson binomial of no trial is allowed, and has all its mass at 0.
- A moment that is infinite is `+Inf` and one that does not exist is `NaN`, as in D-187: the
  beta negative binomial and the Yule–Simon have an infinite mean at `alpha <= 1` and an
  infinite variance at `alpha <= 2`. `NegBinomial2Log` at a log mean of 800 has a mean beyond
  the doubles, and says `+Inf`.
- A count is an `Int`. Those three laws can draw beyond the largest one, and such a draw is the
  largest one.

**One node a mass.** Six masses are a single node of the tape each, with the value from a
`Double` kernel and the partials written by hand, through D-180's hook: `negativeBinomial2Log`,
`categoricalLogit`, `orderedProbit`, `poissonBinomial`, `betaNegativeBinomial` and `yuleSimon`.
`bernoulli` and `categorical` are a `log` or a `log1p` of the tape's. One node is shorter on
the tape than a composition, and four of the six have partials that the composition would get
wrong:

- The beta negative binomial and the Yule–Simon are made of `lbeta`, and the tape's partial of
  `lbeta` is the difference of two digammas, which keeps no digit at large arguments (D-119).
  Their partials are differences of digammas that `Special.digammaDifference` forms without
  subtracting, and so is the negative binomial's in `phi`. At a parameter of 1e8 the four
  digammas of a partial of the beta negative binomial are 18, and the partial is 3e-8.
- The ordered probit is the logarithm of a difference of two normal distribution functions,
  and so are its partials.
- The Poisson binomial is a recurrence over the trials.

**Where the form is not the one Stan Math writes.** Each mass was written from its definition.
What Stan Math's expression gives was read from its source, not run.

| Mass | Stan Math's expression | Here | What it keeps |
|---|---|---|---|
| `neg_binomial_2_log` | `n eta - phi log1p_exp(eta - log phi) - n (log phi + log1p_exp(eta - log phi))`, and a partial in `phi` with `digamma(phi) - digamma(n + phi)` | `-k log(1 + phi / mu) - phi log(1 + mu / phi)`, each a `log1p` of the quotient where the mean and the quotient are ordinary doubles and Stan's `log1p_exp` where one is not; the digammas by their difference | the rounding of `eta - log phi` is that of `log phi`, 230 units of the quotient at a dispersion of 1e100; and the two digammas are 18 at a dispersion of 1e8, where their difference is 1e-8 |
| `ordered_probit` | `log_diff_exp` of two `std_normal_lcdf` | `NormalInterval.between`: a Hermite series about the middle of a narrow interval, Mills' ratio for one in a tail, the two tails taken from 1 for one astride 0 | two logarithms that agree to a rounding where the cut points are close or far out: at cut points 1e-13 apart and 1e5 from the location the two ends are one double, and the mass is not zero |
| `poisson_binomial` | the recurrence on the logarithms, a `log_sum_exp` a step | the recurrence on the probabilities, each a mantissa and a power of two | a step's rounding is a unit of the probability, not of its logarithm, which is hundreds of times larger in a tail |
| `beta_neg_binomial` | `lbeta(n + r, alpha + beta) - lbeta(r, alpha)` and three `lgamma` of `n + beta`, `n + 1` and `beta` | the two `lbeta`, and the three `lgamma` as one rising coefficient | the three cancel at a large `beta` |
| `yule_simon` | `log alpha + lgamma(n) + lgamma(alpha + 1) - lgamma(n + alpha + 1)` | `log alpha + lbeta(k, alpha + 1)` | the three cancel at a large `alpha` |

**The ordered probit's interval.** `NormalInterval` holds the logarithm of the mass a standard
normal variate puts below a point, and on an interval, with the derivatives. An end category is
`log Phi`, which below -1 is `log R(-x) - x²/2 - log sqrt(2 pi)` with `R` Mills' ratio, and
whose slope is `1 / R(-x)`. A middle category takes the two ends measured from the location
and, separately, the gap between the two cut points, which the two ends no longer hold where
the location is far from both. Turned so that its middle `m` is at or below 0, with `h` half
the gap, an interval is one of three:

- narrow, `h max(1, |m|) <= 1/4`: the density expanded about the middle and integrated term by
  term, twenty terms of Hermite polynomials by their recurrence;
- on one side of 0: `phi(b) (R(-b) - exp(gap m) R(-a))`, from `Phi(x) = phi(x) R(-x)`;
- astride 0: one less the two tails where they are below a half, and half the sum of two error
  functions where they are not.

Nothing in it follows Stan Math.

**The Poisson binomial's recurrence.** `BernoulliSums` adds one trial at a time:
`f_i(j) = (1 - theta_i) f_{i-1}(j) + theta_i f_{i-1}(j - 1)`. Every term is positive. A
thousand trials of probability 0.001 give 500 successes with probability 1e-1200, and the
entries of one row span more than the doubles do, so each entry is a mantissa and an `Int`
power of two; a step aligns the two it adds by `scalb`, exactly, and the mantissas are brought
back between 1 and 2 every 128 steps. Whichever of the successes and the failures is the fewer
is counted. The partial in a trial's probability is `(Q(k - 1) - Q(k)) / P(k)`, with `Q` the
law of the other trials, the convolution of a forward row and a backward one. The mass is
linear in each probability, so the partial exists at 0 and at 1. An evaluation costs the trials
times the fewer of the successes and the failures, in time, and as much in memory where the
partials are asked for. Nothing in it mutates: a row is filled from its index, by
`Unboxed.doubles` and `Unboxed.ints`. Those are the `java.util.Arrays.setAll` on a fresh array
that D-183 wrote for the ordered logistic, in a file of their own for the new masses to share:
no `var`, no `while`, and no new row in the register of D-13. The ordered logistic keeps the
helper it had.

**`Special.lbetaWide`, and `lbeta` as it was.** D-182 reported that `Special.lbeta` loses digits
where both arguments are above 20 and one is far above the other: it forms
`log1p(-large / total)`, whose argument is within a rounding of -1. This part's reference has
124 points that were drawn at random, and six values failed their bound at them on that
account: four of the beta negative binomial, one of the negative binomial and one of the
Yule–Simon, by 1e-12 of themselves. `lbeta(64, 4.4e8)` is 7.2e-9 from its value.

`lbeta` is not touched: it is under the negative binomial, the binomial and the beta binomial
of every existing model, and D-174 promised those numbers would not move. `Special.lbetaWide`,
private to the library, is that one branch with `log(small / total)`, and calls `lbeta` for
everything else. Below 20 the two are one function, to the bit; where neither argument is four
times the other they agree to 1e-13. The four masses of this part that are made of `lbeta` take
`lbetaWide`, through two private functions of `LogMass`, a rising coefficient and a binomial
one.

A first form shared one inlined body between the two. `lbeta` then returned the same bits, at
400 000 pairs between 1e-6 and 1e18, by a digest printed from a clone of the commit before and
from the tree; but its compiled code read two constants and called one function through
accessors the inlining had made. That is nothing once compiled to machine code, and it is not
"untouched". The source of `lbeta` is now the commit's, and so are its instructions, one for
one.

**The existing masses still go through `lbeta`, and at a large dispersion that is worse than a
loss of digits.** Above a ratio of 2^53 between the two arguments the quotient `large / total`
is 1, its `log1p` is `-Inf`, and so is `lbeta`: `lbeta(25.5, 1e100)`, where the value is -5815.
`lbeta(20, 1e15)` is 0.016 from its value. The negative binomial calls it with the count plus
one and the dispersion, so from a count of 19:

| `negativeBinomial2(k \| 30, phi)` | `phi` = 1e9 | 1e12 | 1e15 | 1e17 | 1e20 | the Poisson it tends to |
|---|---|---|---|---|---|---|
| `k` = 5 | right | right | right | right | right | -17.7815 |
| `k` = 19 | 5e-8 away | 1.6e-6 away | -4.7015 | **+6.76** | **`+Inf`** | -4.7171 |
| `k` = 40 | 3e-8 away | 1.9e-5 away | -4.2404 | **-7.51** | **`+Inf`** | -4.2727 |

`negativeBinomial2Log` at the same laws is within 3e-13 of its value in every column.
`negativeBinomial`, of a shape and a rate, takes the same coefficient through the same `lbeta`.
D-119 measured it at a count of 1, which takes the other branch of `lbeta`, and found its value
right everywhere; it is, below a count of 19. A log mass of `+Inf` at a dispersion a sampler can
wander to is not a loss of digits, and this is reported here as a defect of the two existing
masses, found and not fixed. The fix is one line, the branch of `lbetaWide` in `lbeta`, and it
moves the numbers of every model with a count of 19 or more: the maintainer's to decide.
(Decided the same day: D-189.)

**The partials next to a pole.** A partial of the beta negative binomial is four digammas,
`psi(x + p) + psi(x + q) - psi(x) - psi(x + p + q + rest)`, with `x` the parameter. Below 1
three or four of them have a pole, and what is left of the poles can be far below any one. A
property test found it first, as a `NaN`: at two parameters below the normal doubles the poles
are infinities and their difference is not a number. Eleven reference points were then
written where one parameter is far below another and both far below 1, seven for this mass and
four for the negative binomial, before anything was changed. Seven partials missed their bound:
one was infinite, and the others were wrong from their seventh digit to their eleventh.

The poles are now taken out by `psi(x) = psi(x + 1) - 1 / x` and written as shares between -1
and 1 over `x`, so that their sum is a number or an infinity of the right sign. Where the
parameter is not above the nearer of its two increments the shares are of one sign and nothing
is subtracted. The negative binomial's partial in `phi` had the same two poles, `1 / phi` and
`k / (mu + phi)`, and is written the same way.

The four digammas are taken as two differences, each over the nearer increment, so that each
is as small as the partial. Paired the other way they are two numbers of size 1 whose
difference is the partial: at `beta_neg_binomial(5 | 2, 1e-10, 1e-10)` the partial in `r` is
3.4e-11 and would keep six digits. D-181's bound is stated of the mass's weight and does not
see that, so four such partials are held to `16 u` of themselves, against mpmath.

**A limit, and it is left to the maintainer.** Elsewhere the shares are a difference, and it
is nothing on a surface: about where `x²` is the product of the two increments, for the beta
negative binomial, and where `mu` is `(k - 1) phi`, for the negative binomial. There the partial
is right to what a rounding of the parameter moves it by, `u / x`, and D-181's bound, which is
stated of the partial and of the mass's weight, has no term for that. Measured:

| Partial | Value | Error | D-181 allows |
|---|---|---|---|
| `beta_neg_binomial(3 \| 2e-6, 3e-6, 4.5e-6)` in `alpha` | -1.50 | 2.3e-11 | 1.2e-12 |
| `beta_neg_binomial(6 \| 5e-10, 1.0000001e-9, 2e-9)` in `alpha` | -46.7 | 4.0e-9 | 3.2e-12 |
| `neg_binomial_2_log(3 \| log 2e-8, 1.00000001e-8)` in `phi` | 0.40 | 8.8e-9 | 1.1e-12 |

These three points are in no suite. They are the phenomenon D-187 met at
`scaled_inv_chi_square(1e-80 | 2, 1e-40)`, where one partial is listed and held to what its
terms weigh. Listing these would be an exception to a tolerance, which is not taken without
the maintainer; the other way is to form the difference in twice the precision. A parameter
below 1e-3 and on that surface is not where a sampler lives, and the partial there is as good
as the parameter's own last digit.

**Three more limits, of the beta negative binomial's value.**

- It is made of beta functions of sums of its parameters. Where a sum is beyond the doubles
  the mass is `NaN`: `(1 | 1.8e308, 1.2e299, 7.4e9)`, where it is -1.6e11. The property test of
  totality found it, and states it: a valid parameter gives a number or `-Inf`, except this
  mass where the sum of its three parameters is not a double.
- Where one parameter is 2^53 times another the sum does not hold the smaller, and the value
  is right to what its terms weigh and no further: `(1 | 1e300, 1e299, 5e9)` is 0, where the
  mass is -1.2e10 and its terms are 3.4e299. D-181's bound is stated of the terms, and holds.
  Its three partials there are right. Stan Math forms the same sums.
- At `(0 | 1e10, 1e10, 1e-5)` the value is -7.6e-6 where it is -6.9e-6, from two terms of
  1.4e10. Its three partials there are right to the last digit: they do not pass through the
  sum.

**The generators.**

- `Bernoulli` compares a uniform draw with its probability, and `PoissonBinomial` one for each
  trial. `DiscreteRange` scales a uniform draw to its width.
- `Hypergeometric` inverts its distribution function from the mode outwards, on one uniform
  draw: the mass at the mode is the law's own, and each neighbour's is the one before it times
  a ratio of four integers. A walk from the smallest count would start at a mass below the
  doubles for a large population. Stan Math's generator calls Boost's distribution and is not
  followed.
- `NegBinomial2Log` is a Poisson count whose rate is `exp(eta)` times a gamma variate of shape
  `phi` and mean 1, and `BetaNegBinomial` one of rate `G_r G_beta / G_alpha`, three gamma
  variates of those shapes. Each rate is formed from the logarithms of its factors.
  `Sampling.logGamma`, private to the library, is the logarithm of a gamma variate: below a
  shape of 1 it is `log G(shape + 1) + log(u) / shape`, where the variate itself is below the
  doubles more often than not at a shape of 0.001. It takes the uniforms `Sampling.gamma`
  takes.
- `YuleSimon` is the trial of the first success at a probability `exp(-w)`, with `w`
  exponential of rate `alpha`: a geometric variate by inversion.
- The three laws on categories draw from their cumulative probabilities.

**`Sampling.poisson` at an infinite mean.** A rate that is `+Inf` gave a count without meaning,
on the `State` path and on the batch path. Both now return the largest `Int`, as they do for a
finite rate beyond it. No existing law reaches it: every constructor refuses an infinite rate.

**The references.** `reference/build_discrete_family_fixtures.py` writes
`discrete_families.json`, from mpmath at 50 digits:

- 289 points of the ten masses, as in D-187: the sum of the definition's terms, the sum of
  their magnitudes, every partial by `diff` of the same sum, and for each partial what the
  partials of the terms weigh. 124 of the points were drawn by a seeded generator, over ranges
  written in the script, and are in the file with the others; the points someone chose are the
  ones that someone thought of, and the drawn ones found the loss of `lbeta`. A sum is taken at
  as many more digits as its terms lose in cancelling.
- 32 laws, each with its mean and variance where it has them, and the cells of a chi-squared
  test from sums of the same mass.
- 33 pairs for the logarithm of the beta function, of which one argument is up to 1e100 times
  the other.

SciPy is compared there and not trusted: it is not finite at 30 of the points, and where it
returns a number it is up to 13 times the value away for the beta negative binomial.

Stan Math's tests are the second reference. `extract_stan_math_distributions.py` reads four
more of its test directories, and `distributions.json` holds 37 laws, 401 valid cases and 763
invalid arguments. This part is held to 11 more density values, 15 more invalid parameters and
5 more counts outside a support. `neg_binomial_2_log` was the one parameterisation of the
fixture that D-32 listed as not implemented, and that list is empty. `bernoulli_lpmf` is read
through `Bernoulli` and `LogMass.bernoulli`, where it went through a binomial of one trial.

**The tolerances** are D-181's, as D-187 states them. The Poisson binomial of `N` trials is `N`
steps, each of which rounds `1 - theta`, a product and a sum: its value is allowed `3 N u` more,
and its partial `8 N u` of what its two sums weigh, both written from the count of the roundings
before anything was measured. `lbetaWide` is held to `16 u` of its value and of its smaller
argument.

**Found on the way.**

- `Special.digammaDifference(a, d)` forms `d / (a (a + d))`, and below 1e-154 the product is
  not a double: at `(1e-180, 1e-200)` it returns `+Inf`, where the difference is 1e160. It is
  reported and not changed: the masses of this part no longer call it below 1, and a change
  moves the last digit of what the functions of D-181 and D-182 return through it. (A change
  that moves no digit is in D-189.)
- SciPy's `betanbinom.logpmf(10, 5.5, 2.5, 0.5)` is `nan`. Stan Math asserts -5.166741878823932
  there and mpmath agrees to the last digit; the extractor counts it among SciPy's three
  disagreements, with `bernoulli_logit(0 | 25)` and `frechet(0.25 | 3.9, 1.7)`.
- The first reference had two values that were rounding and nothing else:
  `beta_neg_binomial(2 | 1e100, 1e100, 1)` was 6.5e48, where the mass is -2.08 and its terms
  are 1e100 at fifty digits, and `(0 | 1e-100, 5, 2)` was -1.6e-49, where it is -3.7e-101.
  Both passed, the bound being stated of the terms. The generator now takes a sum at as many
  more digits as its terms lose, and those two values are the mass.
- A sentence of `StanMathDensitySuite` said SciPy confirmed 124 values with no disagreement. It
  confirms 120 of the 123 this library is held to.

**What this amends.** D-23: `CategoricalLogit` and `OrderedProbit` are two more laws apart, and
a category counts from 1. D-32: nothing of the fixture's densities is left unimplemented. D-182:
`lbeta` has a sibling. D-185: its private object is `HypergeometricFunctions`. D-187: its two
deferred decisions are carried out. Appendix A: 19 names move from planned to mapped, and the
two rows of phase 3 are gone from the planned list; the families' distribution functions stay
under `*_cdf`, phase 4. The new code mutates nothing, and the register of D-13 is unchanged.

### D-189. `lbeta` as Stan takes it, and a difference of digammas at the smallest arguments

D-188 left three things to the maintainer, who asked on 8 December 2026 what Stan does at each
and why this library could not do the same. Stan Math was compiled at `dc66941`, with the
libraries it carries, none of which was read, and asked for its values at the points D-188
reports; mpmath at 120 digits is the value. Two of the three are changed here, on the
maintainer's decision of that day, and the third is what Stan does already.

**`Special.lbeta`.** Where both arguments are above the threshold of Stirling's form, Stan
Math's `lbeta` takes the logarithm of the smaller argument's share of their sum as
`log(x / (x + y))`. This library took it as `log1p(-large / total)`, which D-182 and D-188
report: what is left of 1 once a number within a rounding of it has been taken away. `lbeta`
now takes it as Stan does. `negativeBinomial2(19 | 30, phi)`, which tends to the Poisson mass
-4.7171 (at fifteen such points, of three counts, Stan Math is within 2.2e-13 of the mass and
this library now within 2.5e-13):

| `phi` | Before | Stan Math | Now |
|---|---|---|---|
| 1e9 | 5e-8 away | 1.2e-13 away | 5e-14 away |
| 1e12 | 1.6e-6 away | 9e-14 away | 1.1e-13 away |
| 1e15 | 0.016 away | 4e-14 away | 4e-14 away |
| 1e17 | +6.76 | 9e-14 away | 1e-13 away |
| 1e20 | `+Inf` | 1.3e-13 away | 2e-14 away |

`Special.lbetaWide`, the private sibling D-188 gave the new masses, was that one branch, and is
removed: the masses of D-188 call `lbeta`.

**What moves, and D-174.** D-174 promised that the numbers under an existing model would not
move, and this moves them, by decision. `lbeta` returns another number only where both
arguments are 20 or more: a negative binomial at a count of 19 or more and a dispersion of 20
or more, a binomial of at least 19 successes and 19 failures, a beta, a beta-binomial or a beta
proportion of two shapes of 20 or more, an LKJ of a shape of 20 or more. Where an argument is
below 20 it returns the bits it did, at 400 000 pairs and with the arguments in either order,
by a digest printed from a clone of the commit before and from the tree. Elsewhere it moves by
at most 5e-17 of the larger argument, which is the error it had: 2.3e-13 below 1e3, 1.8e-10
below 1e6,
5.3e-8 below 1e9 and 5.3e-5 below 1e12, measured over nine smaller arguments and 400 larger
ones a decade. Below a larger argument of 1e3 that is less than the rounding of a sum of a
hundred log masses, and a sampler's draws at a given seed are nonetheless other draws: a
trajectory does not keep a difference in the last digit to itself. A program that compares
this library's draws with stored ones, bit for bit, will find them changed for such a model.
Every test and every slow test of the commit before passed with the change, before a test was
added: nothing that existed saw the loss, which is why the tests below were written first.

**`Special.digammaDifference`.** Its recurrence adds `d / (a (a + d))`, and below 1e-154 the
product is under the normal doubles: 0 at `(1e-180, 1e-200)`, where the function returned
`+Inf` and the difference is 1e160. Stan has no such function and subtracts two digammas:

| `(a, d)` | `psi(a + d) - psi(a)` | Stan Math's two digammas | Before | Now |
|---|---|---|---|---|
| `(1e-180, 1e-200)` | 1e160 | 0 | `+Inf` | 1e160 |
| `(1e-170, 3e-170)` | 7.5e169 | 7.5e169 | `+Inf` | 7.5e169 |
| `(1e-300, 1e-300)` | 5e299 | 5e299 | `+Inf` | 5e299 |
| `(1e-160, 1e-160)` | 5e159 | 5e159 | 5.00006e159 | 5e159 |
| `(1e5, 3)` | 2.999970000499991e-5 | eleven digits of it | all of it | all of it |

Neither is the other's better everywhere, and the function now has both: where the product is
not a normal double the step is two quotients, `d / (a + d) / a`, of which the first is at most
1 in magnitude. Wherever the product is a normal double the step is the quotient it was. D-188
would not change the function because a change moved the last digit of what D-181 and D-182
return through it. That was true of two quotients everywhere, and is not of two quotients
there: at 480 000 pairs whose product is a normal double, with arguments from 1e-150 to 1e12
and increments of both signs, the function returns the bits of the commit before, by a digest
printed from a clone of that commit and from the tree.

**The partials next to a pole are what Stan's are, and stay.** Stan Math writes each of those
partials as a sum of digammas in double precision. At the three points of D-188:

| Partial | Stan Math's error | This library's |
|---|---|---|
| `beta_neg_binomial(3 \| 2e-6, 3e-6, 4.5e-6)` in `alpha` | 2.8e-11 | 2.3e-11 |
| `beta_neg_binomial(6 \| 5e-10, 1.0000001e-9, 2e-9)` in `alpha` | 1.7e-8 | 4.0e-9 |
| `neg_binomial_2_log(3 \| log 2e-8, 1.00000001e-8)` in `phi` | 3.2e-8 | 8.8e-9 |

At the four partials D-188 holds to `16 u` of themselves, which are 1e-10 of their digammas,
Stan Math keeps five or six digits. So there is nothing of Stan's to take here. What differs is
the bound: Stan Math's tests hold a gradient to 1e-4 of a finite difference
(`test/prob/test_fixture_distr.hpp`), and D-181 allows 1e-12 at these points. The three are
right to what a rounding of the parameter moves them by, which no arithmetic in double
precision betters, and they stay as D-188 records them: in no suite, and under no exception.

**What is seen and left.** Measuring found one more of the same kind, in a mass that existed.
The partial of `negativeBinomial2` in its dispersion is, at a large dispersion, what is left of
terms a hundred million times its size: at `(19 | 30, 1e9)` it is -5.1e-17, this library
returns +1.8e-15 and Stan Math 0. `negativeBinomial2Log`, which D-188 wrote as one node,
returns -5.0999999e-17. Of the 84 reference points below, that partial meets D-181's bound at
2, and the partial of `negativeBinomial` in its shape at 3; the others are within 4.9e-15 of a
number that is smaller than that. No sampler sees 5e-15 on a gradient, no test holds it, and it
is not changed: the two masses are a composition of scalar functions, and holding their
partials there is writing them as one node. It is the maintainer's to ask for.

**It is left, by decision.** The maintainer asked the same day how Stan computes it. Stan Math's
`neg_binomial_2_lpmf` is one function with its two partials written by hand, and the one in the
dispersion is `(mu - n) / (mu + phi) + log1p(-mu / (mu + phi)) - digamma(phi) + digamma(n + phi)`:
two digammas, subtracted. At `(19 | 30, phi)`:

| `phi` | The partial | Stan Math | This library |
|---|---|---|---|
| 1e3 | -4.81104062674e-5 | 6e-16 away | 7e-16 away |
| 1e6 | -5.09969911e-11 | 4e-16 away | 1.2e-15 away |
| 1e9 | -5.1e-17 | 0 | +1.8e-15 |
| 1e12 | -5.1e-23 | 0 | +1.8e-15 |

So Stan has the same limit, and there is nothing of its to take. This library's loss is the same
subtraction in one place: the tape's `lbeta` gives its two partials as
`digamma(a) - digamma(a + b)` and `digamma(b) - digamma(a + b)`. Giving them as
`-digammaDifference(a, b)` and `-digammaDifference(b, a)` was tried in a copy. Both partials of
both masses then meet D-181's bound at all 84 points, `(19 | 30, 1e9)` returns -5.0999995e-17,
and every test and slow test passes. A gradient through `lbeta` then takes about twice the
time: 293 ns to 742 for `negativeBinomial2(25 | 30, 50)`, 262 to 618 for
`negativeBinomial(25 | 50, 1.6)`, 343 to 700 for a beta density, by a rough timing of one
gradient with its tape, twice over, and not by the benchmarks. Twice the time of a gradient for
5e-15 of it is not taken. A form that takes `digammaDifference` only where the two digammas
lose their difference would cost nothing elsewhere; it was not built. The partial stays as it
is.

Stan Math is not followed where it is wrong: its `neg_binomial`, of a shape and a rate, adds
the count to the shape before it takes the coefficient, and at a shape of 1e17 it returns
-208.7 where the mass is -17.78. This library's is right there.

**The references.** `build_discrete_family_fixtures.py` writes two more sections of
`discrete_families.json`, after everything that draws from its seed, so that what the file held
is the same to the byte:

- `large_dispersion`: `neg_binomial_2` and `neg_binomial` at 84 points each, as the masses of
  D-188 are, with their partials and what their terms weigh. The counts are 5, 19, 40 and 200,
  the means 0.5, 30 and 5000, the dispersions 1e6, 1e9, 1e12, 1e15, 1e17 and 1e20, and twelve
  points are drawn. A count of 5 takes the branch of `lbeta` that never lost a digit. Each
  value is asserted equal to the same mass from its three log-gammas, at the digits they lose.
  SciPy's `nbinom` is compared there and not trusted: it is not finite at 17 of the 84 points,
  and where it returns a number it is up to a hundred times the value away.
- `digamma_difference`: 40 pairs, of which twelve have a product that is not a normal double,
  two a difference beyond the doubles, five a negative increment, and twelve are drawn over
  two hundred and ten decades.

**The tolerances.** The two masses are held on their values to D-181's bound, `64 u` of what
their terms weigh and of what a rounding of each argument does. `lbeta` is held at the 33
pairs of D-188 to what `lbetaWide` was, `16 u` of its value and of its smaller argument.
`digammaDifference` is a sum of terms of one sign, at most 21 steps of four roundings on an
argument that has itself been added to, then the series: `64 u` of the value, written from
that count before anything was measured. Before the change 118 of the 168 points, 15 of the 33
pairs and 9 of the 40 pairs failed.

**`NOTICE`.** The branch was in `lbetaWide` before Stan Math's `lbeta.hpp` was read, as the
identity `log(1 - large / total) = log(small / total)`. It is `lbeta`'s because Stan's is so,
and `Special.scala` is listed for it.

**What this amends.** D-174: the numbers of a model that reaches `lbeta` with two arguments of
20 or more have moved, by the amounts above. D-182: the loss it reports in `lbeta` is gone.
D-188: `lbetaWide` is removed, the defect of the two existing masses is fixed, and
`digammaDifference` is right below 1e-154; the limit of the partials next to a pole stands.
The new code mutates nothing, and the register of D-13 is unchanged.
