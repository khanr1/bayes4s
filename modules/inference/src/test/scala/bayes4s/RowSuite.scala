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

import cats.Id
import org.scalacheck.Gen
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

/** A row is the named values of a point, in the order `params.names` lists them, to the last bit.
  *
  * `Mcmc.row` is what a CSV line, a streamed draw and `Mcmc.draws` are made of. It is defined by
  * the public `Model.values` read block by block through the layout, and that definition is
  * written out here: a row built any faster has to be this row (docs/design.md, D-174). The model
  * carries every constraint there is, so that every transform is read.
  */
object RowSuite extends SimpleIOSuite with Checkers:

  final case class Scalars[A](a: A, b: A, c: A, d: A, e: A, f: A, g: A, h: IArray[A])
  final case class Vectors[A](
      ordered: IArray[A],
      simplex: IArray[A],
      zero: IArray[A],
      positive: IArray[A],
      free: IArray[IArray[A]],
      factor: IArray[IArray[A]]
  )

  private val scalars: ParamSpec[Scalars] =
    (
      ParamSpec.real("a"),
      ParamSpec.positive("b"),
      ParamSpec.unitInterval("c"),
      ParamSpec.bounded("d", -2.0, 3.0),
      ParamSpec.scalar("e", Constraint.LowerBound(1.5)),
      ParamSpec.scalar("f", Constraint.UpperBound(-0.5)),
      ParamSpec.scalar("g", Constraint.OffsetMultiplier(2.0, 0.25)),
      ParamSpec.vector("h", 3, Constraint.Interval(0.0, 10.0))
    ).mapN[Scalars]([A] =>
      (a: Id[A], b: Id[A], c: Id[A], d: Id[A], e: Id[A], f: Id[A], g: Id[A], h: IArray[A]) =>
        Scalars(a, b, c, d, e, f, g, h)
    )

  private val vectors: ParamSpec[Vectors] =
    (
      ParamSpec.vector("ordered", 4, Constraint.Ordered),
      ParamSpec.vector("simplex", 4, Constraint.Simplex),
      ParamSpec.vector("zero", 3, Constraint.SumToZero),
      ParamSpec.vector("positive", 2, Constraint.Positive),
      ParamSpec.matrix("free", 2, 3),
      ParamSpec.choleskyCorr("factor", 3)
    ).mapN[Vectors]([A] =>
      (
          o: IArray[A],
          s: IArray[A],
          z: IArray[A],
          p: IArray[A],
          m: IArray[IArray[A]],
          l: IArray[IArray[A]]
      ) => Vectors(o, s, z, p, m, l)
    )

  private type Both[A] = (Scalars[A], Vectors[A])

  private val model: Model[Both] = new Model[Both]:
    def params: ParamSpec[Both] = scalars.product(vectors)
    def logPrior[A: Real](p: Both[A]): A = Real[A].const(0.0)
    def logLikelihood[A: Real](p: Both[A]): A = Real[A].const(0.0)

  private def bits(x: Double): Long = java.lang.Double.doubleToRawLongBits(x)

  /** The definition: the public named values, read through the layout. */
  private def definition[T[_]](model: Model[T], q: IArray[Double]): List[Double] =
    val values = Model.values(model, q)
    model.params.layout.flatMap(block =>
      (0 until block.size).map(i =>
        values.get(block.name).map(column => column(i)).getOrElse(Double.NaN)
      )
    )

  test("a row is the named values read through the layout, on every constraint") {
    val dimension = model.params.unconstrainedSize
    forall(Gen.listOfN(dimension, Gen.choose(-4.0, 4.0))) { point =>
      val q = IArray.from(point)
      val row = Mcmc.row(model, q)
      expect
        .same(definition(model, q).map(bits), row.toList.map(bits))
        .and(expect.same(model.params.names.length, row.length))
    }
  }

  /** Two blocks with one name: a spec `validated` refuses, and `Mcmc.row` is public, so it can be
    * handed one. The named values keep only the last block of a name, and the row is read from
    * them, so both blocks read the second one's values. Building the row block by block would give
    * each block its own values, which is a different row; this is what keeps that from happening.
    */
  pureTest("a spec whose names repeat gives the row the named values give, last block winning") {
    val repeated: Model[[A] =>> (A, IArray[A])] = new Model[[A] =>> (A, IArray[A])]:
      def params: ParamSpec[[A] =>> (A, IArray[A])] =
        ParamSpec.real("a").product(ParamSpec.vector("a", 2, Constraint.Positive))
      def logPrior[A: Real](p: (A, IArray[A])): A = Real[A].const(0.0)
      def logLikelihood[A: Real](p: (A, IArray[A])): A = Real[A].const(0.0)
    val q = IArray(0.7, -0.3, 1.1)
    val row = Mcmc.row(repeated, q)
    expect
      .same(definition(repeated, q).map(bits), row.toList.map(bits))
      .and(
        expect
          .same(List(math.exp(-0.3), math.exp(-0.3), math.exp(1.1)).map(bits), row.toList.map(bits))
      )
  }
