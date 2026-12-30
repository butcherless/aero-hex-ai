package dev.cmartin.aerohex.infrastructure.masterdata

import com.github.tototoshi.csv.CSVReader
import dev.cmartin.aerohex.domain.airline.{Airline, AirlineIcaoCode, CreateAirlineCommand}
import dev.cmartin.aerohex.domain.country.CountryCode
import dev.cmartin.aerohex.domain.error.DomainError
import zio.*
import zio.nio.file.Path

final case class AirlineRow(
    icao: String,
    name: String,
    alias: Option[String],
    callsign: Option[String],
    countryName: String,
    iata: Option[String]
)

object AirlineCsvParser:

  private val icaoShape = "^[A-Za-z]{3}$".r

  // OpenFlights' country names that differ, now or in the past, from `countries.name`. They point to
  // the ISO code, not to another name: the source of `countries.name` renames its countries. Not
  // exhaustive; any other name has to match `countries.name`, or its row is logged and skipped.
  private val countryNameAliases: Map[String, CountryCode] = Map(
    "United States"                         -> CountryCode("US"),
    "United Kingdom"                        -> CountryCode("GB"),
    "Russia"                                -> CountryCode("RU"),
    "South Korea"                           -> CountryCode("KR"),
    "Republic of Korea"                     -> CountryCode("KR"),
    "Democratic People's Republic of Korea" -> CountryCode("KP"),
    "Turkey"                                -> CountryCode("TR"),
    "Czech Republic"                        -> CountryCode("CZ"),
    "Ivory Coast"                           -> CountryCode("CI"),
    "Vietnam"                               -> CountryCode("VN"),
    "Iran"                                  -> CountryCode("IR"),
    "Syria"                                 -> CountryCode("SY"),
    "Syrian Arab Republic"                  -> CountryCode("SY"),
    "Taiwan"                                -> CountryCode("TW"),
    "United Arab Emirates"                  -> CountryCode("AE"),
    "Philippines"                           -> CountryCode("PH"),
    "Tanzania"                              -> CountryCode("TZ"),
    "Bahamas"                               -> CountryCode("BS"),
    "Bolivia"                               -> CountryCode("BO"),
    "Brunei"                                -> CountryCode("BN"),
    "Burma"                                 -> CountryCode("MM"),
    "Cape Verde"                            -> CountryCode("CV"),
    "Cayman Islands"                        -> CountryCode("KY"),
    "Comoros"                               -> CountryCode("KM"),
    "Cook Islands"                          -> CountryCode("CK"),
    "Dominican Republic"                    -> CountryCode("DO"),
    "Faroe Islands"                         -> CountryCode("FO"),
    "Hong Kong SAR of China"                -> CountryCode("HK"),
    "Lao Peoples Democratic Republic"       -> CountryCode("LA"),
    "Macedonia"                             -> CountryCode("MK"),
    "Marshall Islands"                      -> CountryCode("MH"),
    "Moldova"                               -> CountryCode("MD"),
    "Netherlands"                           -> CountryCode("NL"),
    "Niger"                                 -> CountryCode("NE"),
    "Reunion"                               -> CountryCode("RE"),
    "Sudan"                                 -> CountryCode("SD"),
    "Venezuela"                             -> CountryCode("VE"),
    "Congo (Kinshasa)"                      -> CountryCode("CD"),
    "Republic of the Congo"                 -> CountryCode("CG")
  )

  def parse(file: Path): Task[ParsedRows[AirlineRow]] =
    for
      allRows <- ZIO.attempt(CSVReader.open(file.toFile).all())
      rows    <- ZIO.foreach(allRows.filter(row => row.lift(7).contains("Y")))(parseRow)
    yield ParsedRows.from(rows)

  private def parseRow(row: List[String]): UIO[Either[Option[String], AirlineRow]] =
    val name     = row(1)
    val icao     = row(4)
    val alias    = optionalField(row(2))
    val iata     = optionalField(row(3))
    val callsign = optionalField(row(5))
    val country  = row(6)
    if !icaoShape.matches(icao) then
      ZIO.logWarning(s"Skipping Airline row with no valid ICAO code: $icao / $name").as(Left(None))
    else if name.length > Airline.NameMaxLength || alias.exists(_.length > Airline.AliasMaxLength) ||
      callsign.exists(_.length > Airline.CallsignMaxLength) || iata.exists(_.length > Airline.IataMaxLength)
    then ZIO.logWarning(s"Skipping Airline row with a too long text: $icao / $name").as(Left(Some(icao)))
    else ZIO.succeed(Right(AirlineRow(icao, name, alias, callsign, country, iata)))

  private def optionalField(value: String): Option[String] =
    if value.isEmpty || value == "\\N" then None else Some(value)

  def toCommand(row: AirlineRow, countryNameToCode: Map[String, CountryCode]): IO[DomainError, CreateAirlineCommand] =
    for
      icao        <- ZIO.fromEither(
                       AirlineIcaoCode
                         .validateAll(row.icao)
                         .toEitherWith(errs => DomainError.InvalidAirlineIcaoCode(errs.toChunk.toList))
                     )
      countryCode <-
        ZIO
          .fromOption(countryNameAliases.get(row.countryName).orElse(countryNameToCode.get(row.countryName)))
          .orElseFail(DomainError.CountryNotFound(row.countryName))
    yield CreateAirlineCommand(icao, row.name, row.alias, row.callsign, countryCode, row.iata)
