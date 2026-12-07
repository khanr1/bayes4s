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

import scala.reflect.ClassTag

/** Operators and free functions, so that a density reads as a formula rather than as a sequence of
  * method calls on a type class.
  *
  * `import bayes4s.syntax.*` turns `r.minus(r.times(a, b), c)` into `a * b - c`. The alternative —
  * writing densities against the type class directly — is correct and unreadable, and a density
  * nobody can read is a density nobody can check.
  */
object syntax:

  /** The runtime class of the interpreter's scalar, from its arithmetic.
    *
    * A model that writes `IArray.fill(y.length)(p.mu)` needs it, and asking every model for a
    * second context bound that says nothing about the mathematics would be the alternative. It
    * lives behind this import so that it is opt-in.
    */
  given tagFromReal[A](using r: Real[A]): ClassTag[A] = r.tag

  extension [A](a: A)(using r: Real[A])
    def +(b: A): A = r.plus(a, b)
    def -(b: A): A = r.minus(a, b)
    def *(b: A): A = r.times(a, b)
    def /(b: A): A = r.div(a, b)
    def unary_- : A = r.negate(a)
    def +(b: Double): A = r.plus(a, r.const(b))
    def -(b: Double): A = r.minus(a, r.const(b))
    def *(b: Double): A = r.times(a, r.const(b))
    def /(b: Double): A = r.div(a, r.const(b))
    def primal: Double = r.value(a)

  extension (x: Double)
    /** A constant of the interpreter's scalar type: `2.0.lift[A]`. */
    def lift[A](using r: Real[A]): A = r.const(x)
    def plusLifted[A](a: A)(using r: Real[A]): A = r.plus(r.const(x), a)
    def minusLifted[A](a: A)(using r: Real[A]): A = r.minus(r.const(x), a)
    def timesLifted[A](a: A)(using r: Real[A]): A = r.times(r.const(x), a)

  def exp[A: Real](a: A): A = Real[A].exp(a)
  def expm1[A: Real](a: A): A = Real[A].expm1(a)
  def log[A: Real](a: A): A = Real[A].log(a)
  def log1p[A: Real](a: A): A = Real[A].log1p(a)
  def sqrt[A: Real](a: A): A = Real[A].sqrt(a)
  def pow[A: Real](a: A, p: Double): A = Real[A].pow(a, p)
  def invLogit[A: Real](a: A): A = Real[A].invLogit(a)
  def logInvLogit[A: Real](a: A): A = Real[A].logInvLogit(a)
  def log1mInvLogit[A: Real](a: A): A = Real[A].log1mInvLogit(a)
  def log1pExp[A: Real](a: A): A = Real[A].log1pExp(a)
  def lgamma[A: Real](a: A): A = Real[A].lgamma(a)
  def lbeta[A: Real](a: A, b: A): A = Real[A].lbeta(a, b)
  def logSumExp[A: Real](xs: IArray[A]): A = Real[A].logSumExp(xs)
  def cumulativeSum[A: Real](xs: IArray[A]): IArray[A] = Real[A].cumulativeSum(xs)

  // Stan's scalar functions (docs/design.md, D-181), as free functions
  def abs[A: Real](a: A): A = Real[A].abs(a)
  def fmin[A: Real](a: A, b: A): A = Real[A].fmin(a, b)
  def fmax[A: Real](a: A, b: A): A = Real[A].fmax(a, b)
  def fdim[A: Real](a: A, b: A): A = Real[A].fdim(a, b)
  def fmod[A: Real](a: A, b: A): A = Real[A].fmod(a, b)
  def step[A: Real](a: A): A = Real[A].step(a)
  def intStep[A: Real](a: A): Int = Real[A].intStep(a)
  def floor[A: Real](a: A): A = Real[A].floor(a)
  def ceil[A: Real](a: A): A = Real[A].ceil(a)
  def round[A: Real](a: A): A = Real[A].round(a)
  def trunc[A: Real](a: A): A = Real[A].trunc(a)
  def square[A: Real](a: A): A = Real[A].square(a)
  def inv[A: Real](a: A): A = Real[A].inv(a)
  def invSqrt[A: Real](a: A): A = Real[A].invSqrt(a)
  def invSquare[A: Real](a: A): A = Real[A].invSquare(a)
  def cbrt[A: Real](a: A): A = Real[A].cbrt(a)
  def hypot[A: Real](a: A, b: A): A = Real[A].hypot(a, b)
  def exp2[A: Real](a: A): A = Real[A].exp2(a)
  def log2[A: Real](a: A): A = Real[A].log2(a)
  def log10[A: Real](a: A): A = Real[A].log10(a)
  def log1m[A: Real](a: A): A = Real[A].log1m(a)
  def lmultiply[A: Real](a: A, b: A): A = Real[A].lmultiply(a, b)
  def fma[A: Real](a: A, b: A, c: A): A = Real[A].fma(a, b, c)
  def ldexp[A: Real](a: A, n: Int): A = Real[A].ldexp(a, n)
  def sin[A: Real](a: A): A = Real[A].sin(a)
  def cos[A: Real](a: A): A = Real[A].cos(a)
  def tan[A: Real](a: A): A = Real[A].tan(a)
  def asin[A: Real](a: A): A = Real[A].asin(a)
  def acos[A: Real](a: A): A = Real[A].acos(a)
  def atan[A: Real](a: A): A = Real[A].atan(a)
  def atan2[A: Real](y: A, x: A): A = Real[A].atan2(y, x)
  def sinh[A: Real](a: A): A = Real[A].sinh(a)
  def cosh[A: Real](a: A): A = Real[A].cosh(a)
  def tanh[A: Real](a: A): A = Real[A].tanh(a)
  def asinh[A: Real](a: A): A = Real[A].asinh(a)
  def acosh[A: Real](a: A): A = Real[A].acosh(a)
  def atanh[A: Real](a: A): A = Real[A].atanh(a)
  def erf[A: Real](a: A): A = Real[A].erf(a)
  def erfc[A: Real](a: A): A = Real[A].erfc(a)
  def invErfc[A: Real](a: A): A = Real[A].invErfc(a)
  def phi[A: Real](a: A): A = Real[A].phi(a)
  def phiApprox[A: Real](a: A): A = Real[A].phiApprox(a)
  def invPhi[A: Real](a: A): A = Real[A].invPhi(a)
  def stdNormalLogQf[A: Real](a: A): A = Real[A].stdNormalLogQf(a)
  def invCloglog[A: Real](a: A): A = Real[A].invCloglog(a)
  def logInvLogitDiff[A: Real](a: A, b: A): A = Real[A].logInvLogitDiff(a, b)
  def logMix[A: Real](theta: A, lp1: A, lp2: A): A = Real[A].logMix(theta, lp1, lp2)
  def logMix[A: Real](theta: IArray[A], lambda: IArray[A]): A = Real[A].logMix(theta, lambda)
  def binaryLogLoss[A: Real](y: Int, yHat: A): A = Real[A].binaryLogLoss(y, yHat)
  def logit[A: Real](a: A): A = Real[A].logit(a)
  def log1mExp[A: Real](a: A): A = Real[A].log1mExp(a)
  def logDiffExp[A: Real](a: A, b: A): A = Real[A].logDiffExp(a, b)
  def tgamma[A: Real](a: A): A = Real[A].tgamma(a)
  def digamma[A: Real](a: A): A = Real[A].digamma(a)
  def trigamma[A: Real](a: A): A = Real[A].trigamma(a)
  def lmgamma[A: Real](k: Int, a: A): A = Real[A].lmgamma(k, a)
  def beta[A: Real](a: A, b: A): A = Real[A].beta(a, b)
  def lchoose[A: Real](n: A, k: A): A = Real[A].lchoose(n, k)
  def fallingFactorial[A: Real](a: A, n: Int): A = Real[A].fallingFactorial(a, n)
  def risingFactorial[A: Real](a: A, n: Int): A = Real[A].risingFactorial(a, n)
  def logFallingFactorial[A: Real](a: A, n: A): A = Real[A].logFallingFactorial(a, n)
  def logRisingFactorial[A: Real](a: A, n: A): A = Real[A].logRisingFactorial(a, n)
  def lambertW0[A: Real](a: A): A = Real[A].lambertW0(a)
  def lambertWm1[A: Real](a: A): A = Real[A].lambertWm1(a)
  def owensT[A: Real](h: A, a: A): A = Real[A].owensT(h, a)
  def gammaP[A: Real](a: A, z: A): A = Real[A].gammaP(a, z)
  def gammaQ[A: Real](a: A, z: A): A = Real[A].gammaQ(a, z)
  def incBeta[A: Real](a: A, b: A, x: A): A = Real[A].incBeta(a, b, x)
  def invIncBeta[A: Real](a: A, b: A, p: A): A = Real[A].invIncBeta(a, b, p)
  def besselFirstKind[A: Real](v: Int, x: A): A = Real[A].besselFirstKind(v, x)
  def besselSecondKind[A: Real](v: Int, x: A): A = Real[A].besselSecondKind(v, x)
  def modifiedBesselFirstKind[A: Real](v: Int, z: A): A = Real[A].modifiedBesselFirstKind(v, z)
  def modifiedBesselSecondKind[A: Real](v: Int, z: A): A = Real[A].modifiedBesselSecondKind(v, z)
  def logModifiedBesselFirstKind[A: Real](v: A, z: A): A = Real[A].logModifiedBesselFirstKind(v, z)
  def hypergeometric1F0[A: Real](a: A, z: A): A = Real[A].hypergeometric1F0(a, z)

  def hypergeometric2F1[A: Real](a1: A, a2: A, b: A, z: A): A =
    Real[A].hypergeometric2F1(a1, a2, b, z)

  def hypergeometric3F2[A: Real](a: IArray[A], b: IArray[A], z: A): A =
    Real[A].hypergeometric3F2(a, b, z)

  def hypergeometricPFq[A: Real](a: IArray[A], b: IArray[A], z: A): A =
    Real[A].hypergeometricPFq(a, b, z)

  def mean[A: Real](xs: IArray[A]): A = Real[A].mean(xs)
  def variance[A: Real](xs: IArray[A]): A = Real[A].variance(xs)
  def sd[A: Real](xs: IArray[A]): A = Real[A].sd(xs)
  def prod[A: Real](xs: IArray[A]): A = Real[A].prod(xs)
  def min[A: Real](xs: IArray[A]): A = Real[A].min(xs)
  def max[A: Real](xs: IArray[A]): A = Real[A].max(xs)
  def norm1[A: Real](xs: IArray[A]): A = Real[A].norm1(xs)
  def norm2[A: Real](xs: IArray[A]): A = Real[A].norm2(xs)
  def dotSelf[A: Real](xs: IArray[A]): A = Real[A].dotSelf(xs)
  def squaredDistance[A: Real](xs: IArray[A], ys: IArray[A]): A = Real[A].squaredDistance(xs, ys)
  def distance[A: Real](xs: IArray[A], ys: IArray[A]): A = Real[A].distance(xs, ys)
  def logSoftmax[A: Real](xs: IArray[A]): IArray[A] = Real[A].logSoftmax(xs)
  def softmax[A: Real](xs: IArray[A]): IArray[A] = Real[A].softmax(xs)
  def gather[A: Real](values: IArray[A], index: IArray[Int]): IArray[A] =
    Real[A].gather(values, index)
