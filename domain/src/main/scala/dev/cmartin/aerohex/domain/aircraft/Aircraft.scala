package dev.cmartin.aerohex.domain.aircraft

import dev.cmartin.aerohex.domain.airline.AirlineIcaoCode
import dev.cmartin.aerohex.domain.validation.FieldValidation
import zio.prelude.Assertion.*
import zio.prelude.{Assertion, Newtype, Validation}

/** The international code identifying a specific physical aircraft (e.g.
  * `"EC-MIG"`) — formally the *Aircraft Registration Mark* per ICAO Annex 7,
  * informally the *tail number*. A ZIO Prelude smart
  * [[https://zio.dev/zio-prelude/newtypes/ Newtype]] — unlike
  * `CountryCode`/`IataCode`/`AirlineIcaoCode`, real-world registrations vary in
  * shape by country of registry (`"EC-MIG"` Spain, `"N12345"` US, `"G-ABCD"`
  * UK), so no single alphabetic/fixed-length pattern applies across all of
  * them; `assertion` enforces only non-blank plus a maximum length of 10, the
  * same bound the HTTP boundary validated before this type had a smart
  * constructor.
  *
  *   - `Registration("EC-MIG")` — for compile-time-known literals.
  *   - `Registration.make(raw)` — for runtime strings, failing fast with a
  *     single message from `assertion`.
  *   - `Registration.validateAll(raw)` — like `.make`, but accumulates every
  *     failing rule (blank / max length) instead of stopping at the first (see
  *     `CreateAircraftRequest.toCommand`).
  *   - `Registration.unsafeMake(raw)` — for already-trusted data (DB reads,
  *     Tapir-already-validated path params).
  *
  * The canonical form is uppercase: `validateAll` and `unsafeMake` uppercase
  * the ASCII letters of what they are given (so `"ec-mig"` and `"EC-MIG"` are
  * the same code), while a literal or `make` must already be uppercase.
  */
object Registration extends Newtype[String]:
  override inline def assertion: Assertion[String] = matches("^(?!.*[a-z])[^\\p{Cntrl}]{1,10}$".r)
  extension (r: Registration) def value: String    = unwrap(r)
  def unsafeMake(value: String): Registration      = wrap(FieldValidation.canonical(value))

  def validateAll(raw: String): Validation[String, Registration] =
    Validation.validateWith(
      FieldValidation.notBlank("registration", raw),
      FieldValidation.maxLength("registration", raw, 10),
      FieldValidation.noControlCharacters("registration", raw)
    )((_, _, _) => unsafeMake(raw))
type Registration = Registration.Type

/** An airplane capable of flight to transport people and cargo. Belongs to one
  * [[Airline]], referenced directly by [[airlineIcao]] — unlike
  * `Airport`/`Airline`'s relationship to `Country`, this FK is a field on the
  * entity itself rather than a separate parameter threaded through
  * `AircraftRepository.save`/`update`.
  *
  * @param registration
  *   the aircraft's registration mark (e.g. `"EC-MIG"`) and natural key. Shape
  *   is enforced by `Registration`'s own smart constructor; see its scaladoc.
  * @param typeCode
  *   the ICAO aircraft type designator (e.g. `"B788"` for a Boeing 787-8). No
  *   format validation anywhere.
  * @param description
  *   the aircraft's common/marketing name (e.g. `"Airbus A330-900"`), as
  *   distinct from the coded [[typeCode]]. Must not be blank in practice
  *   (BR-14), enforced only at the HTTP write boundary
  *   (`SchemaModifiers.requiredText`), not by this type.
  * @param airlineIcao
  *   the ICAO code of the airline this aircraft belongs to. Shares the
  *   `AirlineIcaoCode` Newtype with `Airline`/`Route`/`Flight`; constructed via
  *   `AirlineIcaoCode.unsafeMake` everywhere on this entity since it's a
  *   cross-entity reference, not `Aircraft`'s own natural key — real format
  *   validation for this field lives on `Airline`'s own `icao` construction,
  *   not here (mirrors `Route.airlineIcao`).
  */
case class Aircraft(
    registration: Registration,
    typeCode: String,
    description: String,
    airlineIcao: AirlineIcaoCode
)

/** Longest texts that can be stored; the same bounds as the table's columns. */
object Aircraft:
  val TypeCodeMaxLength: Int    = 10
  val DescriptionMaxLength: Int = 200
