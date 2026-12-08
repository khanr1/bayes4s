# CLAUDE.md

bayes4s: a general-purpose Bayesian modelling library in Scala 3 (reverse-mode AD, NUTS
conforming to Stan, diagnostics, predictive simulation, forecast scoring, nowcasting models).

## Commands

- Build and test: `sbt test`
- Before every commit: `sbt headerCheckAll scalafmtCheckAll "scalafixAll --check" test checkNotices`
  (`scalafixAll --check` needs the quotes; it takes an argument; `checkNotices` fails when a
  published jar lacks `NOTICE` or a licence text)
- Also before every commit: `GITHUB_ACTIONS=true sbt Test/compile`. CI makes compiler warnings
  fatal and a local build does not, so an unused name passes the line above and fails CI
  (`docs/design.md`, D-186)
- Slow statistical suites (SBC, posteriordb): `sbt slow:test`, sources in each module's
  `src/slow/scala`
- Stress mode (fresh seeds, more draws): `sbt -Dbayes4s.stress=true slow:test`
- Docs: `sbt docs/mdoc` (every code block must compile)
- Private-term check: `python3 scripts/check-private-terms.py`
- Local-mutation register check: `python3 scripts/check-mutation-register.py`
- The other checks: `scripts/check-manual.py`, `check-scaladoc.py`, `check-terminology.py`,
  `check-stan-names.py`, `check-stan-coverage.py`, `check-rethinking-origin.py` and
  `check-unique-names.py`, each run with `python3`
- Benchmarks (JMH; figures in `docs/validation.md`):
  `sbt "benchmarks/Jmh/run -i 5 -wi 3 -w 2s -r 2s -f1 -t1 -prof gc"`
- The build needs a JDK 23 or newer (scalafmt does); the artefacts target Java 17. Homebrew's
  `openjdk@25` is keg-only, so sbt needs
  `export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home`

## How we work

- The maintainer gives the work one phase at a time. Do only the phase asked for, then stop and
  report how to verify it. Never start the next phase on your own.
- Ask before changing a public signature, adding a dependency, or deviating from an agreed design.
  Record every decision in `docs/design.md`.
- Write tests first when possible and show them before implementing.

## Functional programming rules (enforced by scalafix)

- Every public function is referentially transparent. No `var`, `while`, `throw`, `null`,
  `return`, `asInstanceOf`, no mutable type in a public signature, no global randomness or I/O
  outside the `effect` module.
- Errors are values: `Either` / `ValidatedNec` of `BayesError`. Numeric functions are total and
  return `NaN` or `±Inf` outside their domain.
- Randomness is a value: `Seed` and `Rng[F]`, interpreted by `State` in the core.
- Densities are written once against `Real[A]`, never inside `F[_]`.
- The only allowed exception is local mutation that never escapes a pure function (AD tape,
  leapfrog, FFT, batch sampling). Mark each site with `// scalafix:ok` plus one sentence of
  justification, and list it in `docs/design.md`.

## Naming

- Functions with a Stan equivalent use the Stan name in camelCase, without `_lpdf`/`_lpmf`/`_rng`
  (`normal_lpdf` -> `LogDensity.normal`, `inv_logit` -> `invLogit`). Exceptions are listed in
  `docs/design.md`; add none without asking.
- Array indices start at 0; category values (ordered logistic, categorical) run from 1 to K.
- Every Stan name used must appear in the table of the manual's appendix A (checked by
  `scripts/check-stan-names.py`, D-88).
- The optional `rethinking` module mirrors the R package's function names from its documentation
  only. Never read, copy or translate that package's source code (GPL).
- Stan and Stan Math (BSD-3) may be read and ported: name the source file in the Scaladoc and list
  it in `NOTICE`. Never port Boost, Eigen, SUNDIALS, GPL packages (`rstan`, R `loo`), Numerical
  Recipes or ACM TOMS code, and never adapt the prose of Stan's documentation (CC BY-ND); see
  `docs/design.md`, D-179.
- Every Stan function is in appendix A: mapped, planned (with its phase) or out of scope
  (`scripts/check-stan-coverage.py`).

## Plots

- A plot is a pure value (`Plot`) compiled to a Vega-Lite specification; writing files happens only
  in the `effect` module.
- Test the statistics and the content of the specification, and validate it against the committed
  Vega-Lite schema. Never compare images.

## Testing rules

- Compare only against independent references (`testkit/src/main/resources/reference/`, analytic
  results, the `Dual` oracle). Never against earlier output of this library.
- Never widen a tolerance, change a seed or skip a test to make it pass. Investigate and report.
- Monte Carlo checks use the MCSE based on ESS, with the threshold stated in the test.
- Before declaring a component done, break it on purpose, confirm the intended test fails, revert,
  and record the mutation in `docs/validation.md`.
- When references disagree, Stan wins over ArviZ and mpmath wins over SciPy; document the gap.

## Content rules (absolute)

- This repository is generic. No organisation-specific content of any kind: no names, domain
  vocabulary, figures or data from any real business, in code, tests, docs, examples or commit
  messages.
- Examples use only the fictional world in `examples.FictionalWorld` or public data.
- If a name or example might look specific to a real case, choose a more generic one and tell the
  maintainer.
- Never print, log or commit the plain-text private term list, nor the HMAC key. Only
  `.private-terms.sha256`, which holds keyed digests, lives in the repository.
