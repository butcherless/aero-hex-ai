package dev.cmartin.aerohex.domain.validation

import dev.cmartin.aerohex.domain.aircraft.Registration
import dev.cmartin.aerohex.domain.airline.AirlineIcaoCode
import dev.cmartin.aerohex.domain.airport.{AirportIcaoCode, IataCode}
import dev.cmartin.aerohex.domain.country.CountryCode
import dev.cmartin.aerohex.domain.flight.FlightCode
import zio.test.*

// BR-05/BR-06/BR-18: a natural key is unique regardless of how its letters were typed, so every
// code has one canonical, uppercase form, whichever way it is built.
object CanonicalCaseSpec extends ZIOSpecDefault:

  private def canonicalSuite[A](
      name: String,
      raw: String,
      canonical: String,
      validated: String => Option[A],
      unsafe: String => A
  )(valueOf: A => String): Spec[Any, Nothing] =
    suite(name)(
      test("validateAll uppercases the code") {
        assertTrue(validated(raw).map(valueOf).contains(canonical))
      },
      test("unsafeMake uppercases the code, so lookups and references match the stored key") {
        assertTrue(valueOf(unsafe(raw)) == canonical, unsafe(raw) == unsafe(canonical))
      }
    )

  override def spec: Spec[TestEnvironment, Any] =
    suite("Canonical (uppercase) codes")(
      canonicalSuite("CountryCode", "es", "ES", CountryCode.validateAll(_).toOption, CountryCode.unsafeMake)(_.value),
      canonicalSuite("IataCode", "mad", "MAD", IataCode.validateAll(_).toOption, IataCode.unsafeMake)(_.value),
      canonicalSuite(
        "AirportIcaoCode",
        "leMD",
        "LEMD",
        AirportIcaoCode.validateAll(_).toOption,
        AirportIcaoCode.unsafeMake
      )(_.value),
      canonicalSuite(
        "AirlineIcaoCode",
        "ibe",
        "IBE",
        AirlineIcaoCode.validateAll(_).toOption,
        AirlineIcaoCode.unsafeMake
      )(_.value),
      canonicalSuite(
        "Registration",
        "ec-mig",
        "EC-MIG",
        Registration.validateAll(_).toOption,
        Registration.unsafeMake
      )(_.value),
      canonicalSuite("FlightCode", "ux9117", "UX9117", FlightCode.validateAll(_).toOption, FlightCode.unsafeMake)(
        _.value
      ),
      test("a lowercase ISO country code is recognized (BR-16)") {
        assertTrue(CountryCode.validateIso(CountryCode.unsafeMake("es")).isRight)
      },
      // "ß".toUpperCase is "SS": full Unicode uppercasing could push a value past its length bound.
      test("only ASCII letters change, so the length never does") {
        assertTrue(Registration.unsafeMake("ßß-a").value == "ßß-A")
      }
    )
