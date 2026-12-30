package dev.cmartin.aerohex.adapter.http.common

import dev.cmartin.aerohex.adapter.http.aircraft.{CreateAircraftRequest, UpdateAircraftRequest}
import dev.cmartin.aerohex.adapter.http.airline.{CreateAirlineRequest, UpdateAirlineRequest}
import dev.cmartin.aerohex.adapter.http.airport.{CreateAirportRequest, UpdateAirportRequest}
import dev.cmartin.aerohex.adapter.http.country.{CreateCountryRequest, UpdateCountryRequest}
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

  override def spec: Spec[TestEnvironment, Any] =
    suite("Request validation")(
      suite("BR-14: required texts must not be blank")(
        requiredTexts.map { f =>
          test(f.name) {
            assertTrue(f.accepts("São Tomé 1"), !f.accepts(""), !f.accepts(" "), !f.accepts(" \t "))
          }
        }*
      )
    )
