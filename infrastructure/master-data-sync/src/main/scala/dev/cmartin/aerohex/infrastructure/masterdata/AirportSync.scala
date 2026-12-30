package dev.cmartin.aerohex.infrastructure.masterdata

import dev.cmartin.aerohex.domain.airport.*
import dev.cmartin.aerohex.domain.country.CountryCode
import zio.*
import zio.nio.file.Path

object AirportSync:

  private def keyOf(entry: (Airport, CountryCode)): IataCode = entry._1.iataCode

  // CreateAirportCommand and UpdateAirportCommand take the same fields: `make` is either's `apply`.
  private def toCommand[C](
      make: (IataCode, AirportIcaoCode, String, String, CountryCode, Double, Double) => C
  )(entry: (Airport, CountryCode)): C = {
    val (airport, countryCode) = entry
    make(
      airport.iataCode,
      airport.icaoCode,
      airport.name,
      airport.city,
      countryCode,
      airport.latitude,
      airport.longitude
    )
  }

  /** Downloads-having-already-happened entry point: parses the given
    * OurAirports CSV file (already filtered to `large_airport`/`medium_airport`
    * rows with a valid IATA/ICAO shape, §9), validates each row the same way
    * the HTTP create path does, then reconciles the valid rows against whatever
    * is currently stored, calling the real Create/Update/Delete use cases for
    * every row that needs one. A row that fails parsing or validation is logged
    * and skipped, not allowed to abort the sync, and its stored counterpart is
    * kept. A file without a single valid row does abort it.
    *
    * `Airport`'s case class itself has no `countryCode` field — the
    * relationship is resolved separately (`AirportRepository.save`/`.update`'s
    * extra param) — so `EntitySync.reconcile`'s `==` diff runs over
    * `(Airport, CountryCode)` pairs instead of the bare entity, letting a
    * source row whose *only* change is its `iso_country` still be detected as
    * needing an update. The existing side of that pair comes from
    * `FindAirportUseCase.findAllUnboundedWithCountry`, a single joined query,
    * not one `findCountryByIata` call per existing row.
    */
  def sync(file: Path): ZIO[
    CreateAirportUseCase & UpdateAirportUseCase & DeleteAirportUseCase & FindAirportUseCase,
    Throwable,
    SyncReport
  ] =
    for
      parsed        <- AirportCsvParser.parse(file)
      validated     <- ZIO.foreach(parsed.rows)(row => AirportCsvParser.toCommand(row).either)
      _             <- ZIO.foreachDiscard(validated.collect { case Left(error) => error })(error =>
                         ZIO.logWarning(s"Skipped invalid Airport row: $error")
                       )
      commands       = validated.collect { case Right(command) => command }
      airports       = commands.map(c =>
                         (Airport(c.iataCode, c.icaoCode, c.name, c.city, c.latitude, c.longitude), c.countryCode)
                       )
      _             <- EntitySync.requireValidRows("Airport", airports)
      validKeys      = commands.map(_.iataCode.value).toSet
      skippedKeys    = (parsed.skippedKeys ++ parsed.rows.map(_.iataCode).filterNot(validKeys)).map(IataCode.unsafeMake)
      createUseCase <- ZIO.service[CreateAirportUseCase]
      updateUseCase <- ZIO.service[UpdateAirportUseCase]
      deleteUseCase <- ZIO.service[DeleteAirportUseCase]
      findUseCase   <- ZIO.service[FindAirportUseCase]
      existing      <-
        EntitySync.loadExisting(
          findUseCase.findAllUnboundedWithCountry,
          keyOf
        )
      plan           = EntitySync.reconcile(airports, existing, keyOf, skippedKeys.toSet)
      report        <- EntitySync.apply(
                         plan,
                         entry => createUseCase.create(toCommand(CreateAirportCommand.apply)(entry)).unit,
                         entry => updateUseCase.update(toCommand(UpdateAirportCommand.apply)(entry)).unit,
                         deleteUseCase.delete
                       )
    yield report.copy(skippedInvalid = validated.count(_.isLeft))
