package dev.cmartin.aerohex.adapter.http.common

import dev.cmartin.aerohex.adapter.http.aircraft.{CreateAircraftRequest, UpdateAircraftRequest}
import dev.cmartin.aerohex.adapter.http.airline.{CreateAirlineRequest, UpdateAirlineRequest}
import dev.cmartin.aerohex.adapter.http.airport.{CreateAirportRequest, UpdateAirportRequest}
import dev.cmartin.aerohex.adapter.http.country.{CreateCountryRequest, UpdateCountryRequest}
import dev.cmartin.aerohex.adapter.http.flight.{CreateFlightRequest, UpdateFlightRequest}
import java.time.LocalTime
import sttp.tapir.Schema
import zio.test.*

// Checks the validators on the request schemas themselves: Tapir runs them on every decoded body
// and answers 400 when any fails (see the XxxEndpointsSpecs), so there is no need to go through HTTP
// once per field.
object RequestValidationSpec extends ZIOSpecDefault:

  /** A text field of a request, with how to tell whether a value is accepted
    * when every other field is valid.
    */
  private final case class TextField(name: String, accepts: String => Boolean)

  private def field[A](name: String)(request: String => A)(using schema: Schema[A]): TextField =
    TextField(name, value => schema.applyValidation(request(value)).isEmpty)

  private val createAirport = CreateAirportRequest("MAD", "LEMD", "Barajas", "Madrid", "ES", 40.4, -3.5)
  private val updateAirport = UpdateAirportRequest("LEMD", "Barajas", "Madrid", "ES", 40.4, -3.5)
  private val createAirline = CreateAirlineRequest("IBE", "Iberia", None, None, "ES", None)
  private val updateAirline = UpdateAirlineRequest("Iberia", None, None, "ES", None)
  private val createPlane   = CreateAircraftRequest("EC-MIG", "B788", "Dreamliner", "IBE")
  private val updatePlane   = UpdateAircraftRequest("B788", "Dreamliner", "IBE")

  private val createFlight =
    CreateFlightRequest("UX9117", None, LocalTime.of(7, 5), LocalTime.of(8, 55), "MAD", "TFN", "AEA")
  private val updateFlight = UpdateFlightRequest(None, LocalTime.of(7, 5), LocalTime.of(8, 55), "MAD", "TFN", "AEA")

  // BR-14's fields, on every request that can write them.
  private val requiredTexts = List(
    field("CreateCountryRequest.name")(v => CreateCountryRequest("ES", v)),
    field("UpdateCountryRequest.name")(v => UpdateCountryRequest(v)),
    field("CreateAirportRequest.name")(v => createAirport.copy(name = v)),
    field("UpdateAirportRequest.name")(v => updateAirport.copy(name = v)),
    field("CreateAirportRequest.city")(v => createAirport.copy(city = v)),
    field("UpdateAirportRequest.city")(v => updateAirport.copy(city = v)),
    field("CreateAirlineRequest.name")(v => createAirline.copy(name = v)),
    field("UpdateAirlineRequest.name")(v => updateAirline.copy(name = v)),
    field("CreateAircraftRequest.description")(v => createPlane.copy(description = v)),
    field("UpdateAircraftRequest.description")(v => updatePlane.copy(description = v))
  )

  // Every free-text field with the size of the column it is stored in (see the Flyway migrations):
  // a longer value would only be rejected by Postgres, as an unexpected error.
  private val boundedTexts = List(
    field("CreateCountryRequest.name")(v => CreateCountryRequest("ES", v))              -> 100,
    field("UpdateCountryRequest.name")(v => UpdateCountryRequest(v))                    -> 100,
    field("CreateAirportRequest.name")(v => createAirport.copy(name = v))               -> 200,
    field("UpdateAirportRequest.name")(v => updateAirport.copy(name = v))               -> 200,
    field("CreateAirportRequest.city")(v => createAirport.copy(city = v))               -> 100,
    field("UpdateAirportRequest.city")(v => updateAirport.copy(city = v))               -> 100,
    field("CreateAirlineRequest.name")(v => createAirline.copy(name = v))               -> 200,
    field("UpdateAirlineRequest.name")(v => updateAirline.copy(name = v))               -> 200,
    field("CreateAirlineRequest.alias")(v => createAirline.copy(alias = Some(v)))       -> 100,
    field("UpdateAirlineRequest.alias")(v => updateAirline.copy(alias = Some(v)))       -> 100,
    field("CreateAirlineRequest.callsign")(v => createAirline.copy(callsign = Some(v))) -> 100,
    field("UpdateAirlineRequest.callsign")(v => updateAirline.copy(callsign = Some(v))) -> 100,
    field("CreateAirlineRequest.iata")(v => createAirline.copy(iata = Some(v)))         -> 2,
    field("UpdateAirlineRequest.iata")(v => updateAirline.copy(iata = Some(v)))         -> 2,
    field("CreateAircraftRequest.typeCode")(v => createPlane.copy(typeCode = v))        -> 10,
    field("UpdateAircraftRequest.typeCode")(v => updatePlane.copy(typeCode = v))        -> 10,
    field("CreateAircraftRequest.description")(v => createPlane.copy(description = v))  -> 200,
    field("UpdateAircraftRequest.description")(v => updatePlane.copy(description = v))  -> 200,
    field("CreateFlightRequest.alias")(v => createFlight.copy(alias = Some(v)))         -> 8,
    field("UpdateFlightRequest.alias")(v => updateFlight.copy(alias = Some(v)))         -> 8
  )

  override def spec: Spec[TestEnvironment, Any] =
    suite("Request validation")(
      suite("BR-14: required texts must not be blank")(
        requiredTexts.map { f =>
          test(f.name) {
            assertTrue(f.accepts("São Tomé 1"), !f.accepts(""), !f.accepts(" "), !f.accepts(" \t "))
          }
        }*
      ),
      suite("texts must fit in their column")(
        boundedTexts.map { (f, max) =>
          test(s"${f.name} accepts up to $max characters") {
            assertTrue(f.accepts("x" * max), !f.accepts("x" * (max + 1)))
          }
        }*
      )
    )
