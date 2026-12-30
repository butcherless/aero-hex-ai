package dev.cmartin.aerohex.infrastructure.masterdata

import dev.cmartin.aerohex.domain.country.{Country, CountryCode, CreateCountryCommand}
import dev.cmartin.aerohex.domain.error.DomainError
import java.io.IOException
import zio.*
import zio.nio.file.{Files, Path}

final case class CountryRow(name: String, code: String)

object CountryCsvParser:

  private val rowPattern = """^(?:"([^"]+)"|([^,]+)),([A-Za-z]{2})$""".r

  def parse(file: Path): IO[IOException, ParsedRows[CountryRow]] =
    for
      lines <- Files.readAllLines(file)
      rows  <- ZIO.foreach(lines.drop(1))(parseLine)
    yield ParsedRows.from(rows)

  private def parseLine(line: String): UIO[Either[Option[String], CountryRow]] =
    line match
      case rowPattern(quotedName, plainName, code) =>
        val name = Option(quotedName).getOrElse(plainName)
        if name.length > Country.NameMaxLength then
          ZIO.logWarning(s"Skipping Country row with a too long name: $code / $name").as(Left(Some(code)))
        else ZIO.succeed(Right(CountryRow(name, code)))
      case _                                       =>
        ZIO.logWarning(s"Skipping malformed Country CSV line: $line").as(Left(None))

  def toCommand(row: CountryRow): IO[DomainError, CreateCountryCommand] =
    ZIO
      .fromEither(
        CountryCode.validateAll(row.code).toEitherWith(errs => DomainError.InvalidCountryCode(errs.toChunk.toList))
      )
      .map(CreateCountryCommand(_, row.name))
