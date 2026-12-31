package dev.cmartin.aerohex.domain.airline

import dev.cmartin.aerohex.domain.validation.FieldValidation
import zio.prelude.Assertion.*
import zio.prelude.{Assertion, Newtype, Validation}

/** An ICAO-issued airline code, e.g. `"IBE"`. A ZIO Prelude smart
  * [[https://zio.dev/zio-prelude/newtypes/ Newtype]] — `assertion` enforces the
  * exact 3-letter/alphabetic shape (BR-03) at construction. Distinct from
  * `Airport`'s own `AirportIcaoCode` (4 letters) — the two entities' ICAO codes
  * disagree on length, so each gets its own type rather than sharing one that
  * could only enforce shape, not length.
  *
  *   - `AirlineIcaoCode("IBE")` — for compile-time-known literals; a malformed
  *     literal fails to compile.
  *   - `AirlineIcaoCode.make(raw)` — for runtime strings, failing fast with a
  *     single message from `assertion`.
  *   - `AirlineIcaoCode.validateAll(raw)` — like `.make`, but accumulates every
  *     failing rule instead of stopping at the first; the only call sites that
  *     need it are `CreateAirlineRequest.toCommand` and
  *     `AirlineCsvParser.toCommand` — every cross-entity reference field still
  *     goes through `unsafeMake`, matching `CountryCode`'s precedent of
  *     enforcing real validation one entity's own natural key at a time.
  *   - `AirlineIcaoCode.unsafeMake(raw)` — for already-trusted data (DB reads,
  *     Tapir-already-validated path params, cross-entity reference fields).
  *
  * The canonical form is uppercase: `validateAll` and `unsafeMake` uppercase
  * the ASCII letters of what they are given (so `"ibe"` and `"IBE"` are the
  * same code), while a literal or `make` must already be uppercase.
  */
object AirlineIcaoCode extends Newtype[String]:
  override inline def assertion: Assertion[String] = matches("^[A-Z]{3}$".r)
  extension (i: AirlineIcaoCode) def value: String = unwrap(i)
  def unsafeMake(value: String): AirlineIcaoCode   = wrap(FieldValidation.canonical(value))

  def validateAll(raw: String): Validation[String, AirlineIcaoCode] =
    Validation.validateWith(
      FieldValidation.notBlank("airline ICAO code", raw),
      FieldValidation.exactLength("airline ICAO code", raw, 3),
      FieldValidation.lettersOnly("airline ICAO code", raw)
    )((_, _, _) => unsafeMake(raw))
type AirlineIcaoCode = AirlineIcaoCode.Type

/** An organization providing a regular public service of air transport on one
  * or more routes. Belongs to one [[Country]], resolved by relationship rather
  * than stored on this entity — see `AirlineRepository.save`/`update`. Also
  * called an *Air Carrier* or *Operator* in ICAO terminology.
  *
  * @param icao
  *   the airline's ICAO code (e.g. `"IBE"`), exactly 3 letters (BR-03), and
  *   natural key. Shape and length are both enforced by `AirlineIcaoCode`'s own
  *   smart constructor; ICAO membership is not — see its scaladoc.
  * @param name
  *   the airline's full name (e.g. `"Iberia"`). Must not be blank in practice
  *   (BR-14), enforced only at the HTTP write boundary
  *   (`SchemaModifiers.requiredText`), not by this type.
  * @param alias
  *   an alternative commercial name the airline is commonly known by (e.g.
  *   `"Vueling"` for an airline whose registered name differs), if any. Plain
  *   `Option[String]`, no shape rule — mirrors `Flight.alias`'s treatment.
  * @param callsign
  *   the airline's radiotelephony callsign (e.g. `"IBERIA"`), if any. Plain
  *   `Option[String]`, no shape rule.
  * @param iata
  *   the airline's IATA designator (e.g. `"IB"`), if any. Plain
  *   `Option[String]`, no shape rule — unlike `icao`, IATA designators are
  *   alphanumeric (e.g. `"9W"`, `"6E"`), not letters-only, and nothing today
  *   needs to look an airline up *by* this field, so a real validated type
  *   isn't warranted yet (mirrors `alias`/`callsign`'s treatment exactly).
  *   Defaults to `None` so every existing positional `Airline(...)`
  *   construction site keeps compiling unchanged.
  */
case class Airline(
    icao: AirlineIcaoCode,
    name: String,
    alias: Option[String],
    callsign: Option[String],
    iata: Option[String] = None
)

/** Longest texts that can be stored; the same bounds as the table's columns. */
object Airline:
  val NameMaxLength: Int     = 200
  val AliasMaxLength: Int    = 100
  val CallsignMaxLength: Int = 100
  val IataMaxLength: Int     = 2
