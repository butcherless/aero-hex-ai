package dev.cmartin.aerohex.adapter.http.airline

import dev.cmartin.aerohex.adapter.http.common.SchemaModifiers
import dev.cmartin.aerohex.domain.airline.{Airline, AirlineIcaoCode}
import dev.cmartin.aerohex.domain.airline.{CreateAirlineCommand, UpdateAirlineCommand}
import dev.cmartin.aerohex.domain.country.CountryCode
import dev.cmartin.aerohex.domain.error.DomainError
import io.circe.Codec
import sttp.tapir.Schema
import sttp.tapir.Validator
import zio.{IO, ZIO}

// Shared verbatim by AirlineDto/CreateAirlineRequest's icao field below.
private val icaoSchema: Schema[String] => Schema[String] = _.description("3-letter ICAO airline code.")
  .validate(Validator.minLength(3))
  .validate(Validator.maxLength(3))
  .encodedExample("IBE")

case class AirlineDto(
    icao: String,
    name: String,
    alias: Option[String],
    callsign: Option[String],
    iata: Option[String]
) derives Codec.AsObject

object AirlineDto {
  def fromDomain(airline: Airline): AirlineDto =
    AirlineDto(
      icao = airline.icao.value,
      name = airline.name,
      alias = airline.alias,
      callsign = airline.callsign,
      iata = airline.iata
    )

  given Schema[AirlineDto] = Schema.derived[AirlineDto]
    .modify(_.icao)(icaoSchema)
    .modify(_.name)(_.description("Full airline name.").encodedExample("Iberia"))
    .modify(_.alias)(_.description("Alternative commercial name, if any.").encodedExample("Vueling"))
    .modify(_.callsign)(_.description("Radiotelephony callsign, if any.").encodedExample("IBERIA"))
    .modify(_.iata)(_.description("2-letter IATA designator, if any.").encodedExample("IB"))
}

case class CreateAirlineRequest(
    icao: String,
    name: String,
    alias: Option[String],
    callsign: Option[String],
    countryCode: String,
    iata: Option[String]
) derives Codec.AsObject

object CreateAirlineRequest {
  def toCommand(req: CreateAirlineRequest): IO[DomainError, CreateAirlineCommand] =
    ZIO
      .fromEither(
        AirlineIcaoCode.validateAll(req.icao).toEitherWith(errs =>
          DomainError.InvalidAirlineIcaoCode(errs.toChunk.toList)
        )
      )
      .map(icao =>
        CreateAirlineCommand(
          icao = icao,
          name = req.name,
          alias = req.alias,
          callsign = req.callsign,
          countryCode = CountryCode.unsafeMake(req.countryCode),
          iata = req.iata
        )
      )

  given Schema[CreateAirlineRequest] = Schema.derived[CreateAirlineRequest]
    .modify(_.icao)(icaoSchema)
    .modify(_.name)(SchemaModifiers.requiredText("Full airline name.", "Iberia", Airline.NameMaxLength))
    .modify(_.alias)(SchemaModifiers.optionalText(
      "Alternative commercial name, if any.",
      "Vueling",
      Airline.AliasMaxLength
    ))
    .modify(_.callsign)(SchemaModifiers.optionalText(
      "Radiotelephony callsign, if any.",
      "IBERIA",
      Airline.CallsignMaxLength
    ))
    .modify(_.countryCode)(SchemaModifiers.countryCode)
    .modify(_.iata)(SchemaModifiers.optionalText("2-letter IATA designator, if any.", "IB", Airline.IataMaxLength))
}

case class UpdateAirlineRequest(
    name: String,
    alias: Option[String],
    callsign: Option[String],
    countryCode: String,
    iata: Option[String]
) derives Codec.AsObject

object UpdateAirlineRequest {
  def toCommand(icao: String, req: UpdateAirlineRequest): UpdateAirlineCommand =
    UpdateAirlineCommand(
      icao = AirlineIcaoCode.unsafeMake(icao),
      name = req.name,
      alias = req.alias,
      callsign = req.callsign,
      countryCode = CountryCode.unsafeMake(req.countryCode),
      iata = req.iata
    )

  given Schema[UpdateAirlineRequest] = Schema.derived[UpdateAirlineRequest]
    .modify(_.name)(SchemaModifiers.requiredText("Full airline name.", "Iberia", Airline.NameMaxLength))
    .modify(_.alias)(SchemaModifiers.optionalText(
      "Alternative commercial name, if any.",
      "Vueling",
      Airline.AliasMaxLength
    ))
    .modify(_.callsign)(SchemaModifiers.optionalText(
      "Radiotelephony callsign, if any.",
      "IBERIA",
      Airline.CallsignMaxLength
    ))
    .modify(_.countryCode)(SchemaModifiers.countryCode)
    .modify(_.iata)(SchemaModifiers.optionalText("2-letter IATA designator, if any.", "IB", Airline.IataMaxLength))
}
