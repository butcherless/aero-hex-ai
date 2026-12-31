package dev.cmartin.aerohex.domain.country

import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.domain.validation.FieldValidation
import zio.prelude.Assertion.*
import zio.prelude.{Assertion, Newtype, Validation}

/** ISO 3166-1 alpha-2 country code, e.g. `"ES"`. A ZIO Prelude smart
  * [[https://zio.dev/zio-prelude/newtypes/ Newtype]] — `assertion` enforces the
  * 2-letter/alphabetic shape (BR-01) at construction, not as a separately
  * callable, easy-to-forget validator (see
  * `docs/analysis/validation-analysis-hexagonal.md` §2 for why the previous
  * opaque-type version's validating constructor ended up dead code).
  *
  *   - `CountryCode("ES")` — for compile-time-known literals; a malformed
  *     literal like `CountryCode("E")` fails to compile.
  *   - `CountryCode.make(raw)` — for runtime strings; returns
  *     `Validation[String, CountryCode]`, failing fast with a single message
  *     from `assertion`.
  *   - `CountryCode.validateAll(raw)` — like `.make`, but accumulates every
  *     failing rule (blank / length / shape) instead of stopping at the first;
  *     bridged to this project's `IO[DomainError, _]` convention via
  *     `.toEitherWith` + `ZIO.fromEither` (see `CreateCountryRequest.toCommand`
  *     and `CountryCsvParser.toCommand`, the only call sites that need runtime
  *     validation — every other one rebuilds a `CountryCode` from data that was
  *     already validated once, either by this same assertion at a previous
  *     construction or by having come back out of the database, and uses
  *     `unsafeMake` accordingly).
  *
  * The canonical form is uppercase: `validateAll` and `unsafeMake` uppercase
  * the ASCII letters of what they are given (so `"es"` and `"ES"` are the same
  * code), while a literal or `make` must already be uppercase.
  */
object CountryCode extends Newtype[String]:
  override inline def assertion: Assertion[String] = matches("^[A-Z]{2}$".r)
  extension (c: CountryCode) def value: String     = unwrap(c)
  def unsafeMake(value: String): CountryCode       = wrap(FieldValidation.canonical(value))

  def validateAll(raw: String): Validation[String, CountryCode] =
    Validation.validateWith(
      FieldValidation.notBlank("country code", raw),
      FieldValidation.exactLength("country code", raw, 2),
      FieldValidation.lettersOnly("country code", raw)
    )((_, _, _) => unsafeMake(raw))

  /** BR-16: is this a real ISO 3166-1 alpha-2 code, not just any 2-letter
    * string. A pure, in-memory check against [[IsoCountryCodes]] -- this
    * reference list changes on the order of years (ISO adding/retiring a
    * country), not at runtime, so it needs no I/O, unlike BR-04's "does a
    * referenced parent already exist in our own `countries` table" (which does,
    * since that table is this app's own dynamic data).
    */
  def isRecognized(code: CountryCode): Boolean = IsoCountryCodes.all.contains(code.value)

  def validateIso(code: CountryCode): Either[DomainError, Unit] =
    Either.cond(
      isRecognized(code),
      (),
      DomainError.InvalidCountryCode(List(s"${code.value} is not a recognized ISO 3166-1 alpha-2 country code"))
    )
type CountryCode = CountryCode.Type

/** A nation with its own government, occupying a particular territory.
  * Aggregate root, identified by its ISO 3166-1 alpha-2 [[code]] — the everyday
  * IATA/industry term for what ICAO documents call a *Contracting State*.
  * Referenced by `Airport` and `Airline` indirectly, by relationship — neither
  * entity stores `CountryCode` on itself; `AirportRepository.save`/`update` and
  * `AirlineRepository.save` all take a `CountryCode` parameter separately
  * instead.
  *
  * @param code
  *   the country's ISO 3166-1 alpha-2 code (e.g. `"ES"`) and natural key. Shape
  *   (BR-01) is enforced by `CountryCode`'s own smart constructor; ISO 3166-1
  *   membership (BR-16, is this code a *real* country) is a separate, pure
  *   in-memory check — see `CountryCode.isRecognized`/`validateIso`.
  * @param name
  *   the country's full name (e.g. `"Spain"`). Must not be blank in practice
  *   (BR-14), but that rule is enforced only at the HTTP write boundary
  *   (`SchemaModifiers.requiredText` on create/update DTOs), not by this type.
  */
case class Country(code: CountryCode, name: String)

/** Longest texts that can be stored; the same bounds as the table's columns. */
object Country:
  val NameMaxLength: Int = 100
