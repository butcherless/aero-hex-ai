package dev.cmartin.aerohex.adapter.http.flight

import dev.cmartin.aerohex.adapter.http.common.{CodePatterns, SchemaModifiers}
import dev.cmartin.aerohex.domain.airline.AirlineIcaoCode
import dev.cmartin.aerohex.domain.airport.IataCode
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.domain.flight.{CreateFlightCommand, UpdateFlightCommand}
import dev.cmartin.aerohex.domain.flight.{Flight, FlightCode}
import io.circe.Codec
import java.time.LocalTime
import sttp.tapir.Schema
import sttp.tapir.Validator
import zio.{IO, ZIO}

// Shared verbatim by CreateFlightRequest/UpdateFlightRequest's originIata/destinationIata/airlineIcao below.
private val originIataSchema: Schema[String] => Schema[String] = _.description(
  "IATA code of the route's origin airport."
)
  .validate(Validator.minLength(3))
  .validate(Validator.maxLength(3))
  .validate(Validator.pattern(CodePatterns.alpha3))
  .encodedExample("MAD")

private val destinationIataSchema: Schema[String] => Schema[String] = _.description(
  "IATA code of the route's destination airport."
)
  .validate(Validator.minLength(3))
  .validate(Validator.maxLength(3))
  .validate(Validator.pattern(CodePatterns.alpha3))
  .encodedExample("TFN")

private val airlineIcaoSchema: Schema[String] => Schema[String] = _.description(
  "3-letter ICAO code of the operating airline."
)
  .validate(Validator.minLength(3))
  .validate(Validator.maxLength(3))
  .validate(Validator.pattern(CodePatterns.alpha3))
  .encodedExample("AEA")

case class FlightDto(
    code: String,
    alias: Option[String],
    schedDeparture: String,
    schedArrival: String,
    originIata: String,
    destinationIata: String,
    airlineIcao: String
) derives Codec.AsObject

object FlightDto {
  def fromDomain(flight: Flight): FlightDto =
    FlightDto(
      code = flight.code.value,
      alias = flight.alias,
      schedDeparture = flight.schedDeparture.toString,
      schedArrival = flight.schedArrival.toString,
      originIata = flight.origin.value,
      destinationIata = flight.destination.value,
      airlineIcao = flight.airlineIcao.value
    )

  given Schema[FlightDto] = Schema.derived[FlightDto]
    .modify(_.code)(_.description("Primary airline flight code.").encodedExample("UX9117"))
    .modify(_.alias)(_.description("Alternative commercial flight code.").encodedExample("AEA9117"))
    .modify(_.schedDeparture)(_.description("Scheduled local departure time (HH:mm).").encodedExample("07:05"))
    .modify(_.schedArrival)(_.description("Scheduled local arrival time (HH:mm).").encodedExample("08:55"))
    .modify(_.originIata)(originIataSchema)
    .modify(_.destinationIata)(destinationIataSchema)
    .modify(_.airlineIcao)(airlineIcaoSchema)
}

// The times are LocalTime, not String, so a malformed one is a decoding failure (400) and can never
// reach toCommand.
case class CreateFlightRequest(
    code: String,
    alias: Option[String],
    schedDeparture: LocalTime,
    schedArrival: LocalTime,
    originIata: String,
    destinationIata: String,
    airlineIcao: String
) derives Codec.AsObject

object CreateFlightRequest {
  def toCommand(req: CreateFlightRequest): IO[DomainError, CreateFlightCommand] =
    ZIO
      .fromEither(FlightCode.validateAll(req.code).toEitherWith(errs =>
        DomainError.InvalidFlightCode(errs.toChunk.toList)
      ))
      .map(code =>
        CreateFlightCommand(
          code = code,
          alias = req.alias,
          schedDeparture = req.schedDeparture,
          schedArrival = req.schedArrival,
          origin = IataCode.unsafeMake(req.originIata),
          destination = IataCode.unsafeMake(req.destinationIata),
          airlineIcao = AirlineIcaoCode.unsafeMake(req.airlineIcao)
        )
      )

  given Schema[CreateFlightRequest] = Schema.derived[CreateFlightRequest]
    .modify(_.code)(
      _.description("Primary airline flight code.")
        .validate(Validator.minLength(1))
        .validate(Validator.maxLength(8))
        .encodedExample("UX9117")
    )
    .modify(_.alias)(SchemaModifiers.optionalText(
      "Alternative commercial flight code.",
      "AEA9117",
      Flight.AliasMaxLength
    ))
    .modify(_.schedDeparture)(
      _.description("Scheduled local departure time (HH:mm).").encodedExample("07:05")
    )
    .modify(_.schedArrival)(_.description("Scheduled local arrival time (HH:mm).").encodedExample("08:55"))
    .modify(_.originIata)(originIataSchema)
    .modify(_.destinationIata)(destinationIataSchema)
    .modify(_.airlineIcao)(airlineIcaoSchema)
}

case class UpdateFlightRequest(
    alias: Option[String],
    schedDeparture: LocalTime,
    schedArrival: LocalTime,
    originIata: String,
    destinationIata: String,
    airlineIcao: String
) derives Codec.AsObject

object UpdateFlightRequest {
  def toCommand(code: String, req: UpdateFlightRequest): UpdateFlightCommand =
    UpdateFlightCommand(
      code = FlightCode.unsafeMake(code),
      alias = req.alias,
      schedDeparture = req.schedDeparture,
      schedArrival = req.schedArrival,
      origin = IataCode.unsafeMake(req.originIata),
      destination = IataCode.unsafeMake(req.destinationIata),
      airlineIcao = AirlineIcaoCode.unsafeMake(req.airlineIcao)
    )

  given Schema[UpdateFlightRequest] = Schema.derived[UpdateFlightRequest]
    .modify(_.alias)(SchemaModifiers.optionalText(
      "Alternative commercial flight code.",
      "AEA9117",
      Flight.AliasMaxLength
    ))
    .modify(_.schedDeparture)(
      _.description("Scheduled local departure time (HH:mm).").encodedExample("07:05")
    )
    .modify(_.schedArrival)(_.description("Scheduled local arrival time (HH:mm).").encodedExample("08:55"))
    .modify(_.originIata)(originIataSchema)
    .modify(_.destinationIata)(destinationIataSchema)
    .modify(_.airlineIcao)(airlineIcaoSchema)
}
