package dev.cmartin.aerohex.infrastructure.masterdata

import dev.cmartin.aerohex.domain.airline.*
import dev.cmartin.aerohex.domain.country.*
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.infrastructure.masterdata.support.{CsvFixture, CsvFixtureSupport}
import dev.cmartin.aerohex.shared.Pagination
import zio.*
import zio.test.*

object AirlineSyncSpec extends ZIOSpecDefault:

  private def row(icao: String, name: String, callsign: String, country: String): String =
    s""""0","$name","\\N","XX","$icao","$callsign","$country","Y""""

  private val countries = List(Country(CountryCode("ES"), "Spain"), Country(CountryCode("FR"), "France"))

  private final case class StubUseCases(
      create: CreateAirlineUseCase,
      update: UpdateAirlineUseCase,
      delete: DeleteAirlineUseCase,
      find: FindAirlineUseCase,
      findCountry: FindCountryUseCase,
      currentState: UIO[List[(Airline, CountryCode)]]
  )

  private def stubUseCases(initial: List[(Airline, CountryCode)]): UIO[StubUseCases] =
    Ref.make(initial).map { state =>
      val create: CreateAirlineUseCase = (command: CreateAirlineCommand) =>
        val airline = Airline(command.icao, command.name, command.alias, command.callsign, command.iata)
        state.update((airline, command.countryCode) :: _).as(airline)

      val update: UpdateAirlineUseCase = (command: UpdateAirlineCommand) =>
        val airline = Airline(command.icao, command.name, command.alias, command.callsign, command.iata)
        state
          .update(_.map { case (a, c) => if a.icao == command.icao then (airline, command.countryCode) else (a, c) })
          .as(airline)

      val delete: DeleteAirlineUseCase = (icao: AirlineIcaoCode) => state.update(_.filterNot(_._1.icao == icao)).unit

      val find: FindAirlineUseCase = new FindAirlineUseCase:
        def findByIcao(icao: String): IO[DomainError, Airline]             =
          ZIO.die(new NotImplementedError("findByIcao"))
        def findAll(p: Pagination): UIO[List[Airline]]                     =
          ZIO.die(new NotImplementedError("findAll"))
        def findAllUnbounded: UIO[List[Airline]]                           = state.get.map(_.map(_._1))
        def findAllUnboundedWithCountry: UIO[List[(Airline, CountryCode)]] = state.get
        def searchByName(query: String, p: Pagination): UIO[List[Airline]] =
          ZIO.die(new NotImplementedError("searchByName"))

      val findCountry: FindCountryUseCase = new FindCountryUseCase:
        def findByCode(code: CountryCode): IO[DomainError, Country]    =
          ZIO.die(new NotImplementedError("findByCode"))
        def findAll(p: Pagination): UIO[List[Country]]                 =
          ZIO.die(new NotImplementedError("findAll"))
        def findAllUnbounded: UIO[List[Country]]                       = ZIO.succeed(countries)
        def searchByName(q: String, p: Pagination): UIO[List[Country]] =
          ZIO.die(new NotImplementedError("searchByName"))

      StubUseCases(create, update, delete, find, findCountry, state.get)
    }

  private def writeDat(rows: List[String]): IO[java.io.IOException, CsvFixture] =
    CsvFixtureSupport.writeCsv("airline-sync-spec-", "airlines.dat", rows)

  private def runSync(fixture: CsvFixture, useCases: StubUseCases): IO[Throwable, SyncReport] =
    AirlineSync
      .sync(fixture.file)
      .provide(
        ZLayer.succeed(useCases.create),
        ZLayer.succeed(useCases.update),
        ZLayer.succeed(useCases.delete),
        ZLayer.succeed(useCases.find),
        ZLayer.succeed(useCases.findCountry)
      )

  override def spec: Spec[TestEnvironment, Any] =
    suite("AirlineSync")(
      test("creates a source-only airline not present in existing") {
        for
          fixture    <- writeDat(List(row("IBE", "Iberia", "IBERIA", "Spain")))
          useCases   <- stubUseCases(Nil)
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 1, updated = 0, deleted = 0, unchanged = 0, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List((Airline(AirlineIcaoCode("IBE"), "Iberia", None, Some("IBERIA"), Some("XX")), CountryCode("ES")))
        )
      },
      test("updates an existing airline whose name changed") {
        for
          fixture    <- writeDat(List(row("IBE", "Iberia", "IBERIA", "Spain")))
          useCases   <-
            stubUseCases(
              List(
                (Airline(AirlineIcaoCode("IBE"), "Old Name", None, Some("IBERIA"), Some("XX")), CountryCode("ES"))
              )
            )
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 0, updated = 1, deleted = 0, unchanged = 0, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List((Airline(AirlineIcaoCode("IBE"), "Iberia", None, Some("IBERIA"), Some("XX")), CountryCode("ES")))
        )
      },
      // The airline's own fields (icao/name/alias/callsign/iata) are identical to the source — only
      // the stored country differs. EntitySync.reconcile's `==` now runs over (Airline, CountryCode)
      // pairs (§9 of docs/todo/master-data/analysis.md), so this must still surface as an update.
      test("updates an existing airline whose country changed, with identical airline fields") {
        for
          fixture    <- writeDat(List(row("IBE", "Iberia", "IBERIA", "Spain")))
          useCases   <-
            stubUseCases(
              List(
                (Airline(AirlineIcaoCode("IBE"), "Iberia", None, Some("IBERIA"), Some("XX")), CountryCode("FR"))
              )
            )
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 0, updated = 1, deleted = 0, unchanged = 0, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List((Airline(AirlineIcaoCode("IBE"), "Iberia", None, Some("IBERIA"), Some("XX")), CountryCode("ES")))
        )
      },
      test("deletes an existing airline absent from the source") {
        for
          fixture    <- writeDat(List(row("IBE", "Iberia", "IBERIA", "Spain")))
          useCases   <-
            stubUseCases(
              List(
                (Airline(AirlineIcaoCode("IBE"), "Iberia", None, Some("IBERIA"), Some("XX")), CountryCode("ES")),
                (Airline(AirlineIcaoCode("AFR"), "Air France", None, Some("AIRFRANS"), Some("XX")), CountryCode("FR"))
              )
            )
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 0, updated = 0, deleted = 1, unchanged = 1, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List((Airline(AirlineIcaoCode("IBE"), "Iberia", None, Some("IBERIA"), Some("XX")), CountryCode("ES")))
        )
      },
      // A row whose country name doesn't resolve fails at AirlineCsvParser.toCommand, counted as
      // skippedInvalid — unlike Country/Airport's parse-level tolerance tests, this one IS reachable
      // as a Left since country resolution happens after parse succeeds.
      test("tolerates a row whose country name doesn't resolve without aborting the rest of the sync") {
        for
          fixture    <-
            writeDat(List(row("IBE", "Iberia", "IBERIA", "Spain"), row("GHO", "Ghost Air", "GHOST", "Nowhereland")))
          useCases   <- stubUseCases(Nil)
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 1, updated = 0, deleted = 0, unchanged = 0, skippedInvalid = 1, skippedConflict = 0),
          finalState ==
            List((Airline(AirlineIcaoCode("IBE"), "Iberia", None, Some("IBERIA"), Some("XX")), CountryCode("ES")))
        )
      },
      // The row is still in the source, so its airline still exists: being unable to resolve its
      // country is a reason not to update it, never a reason to delete it.
      test("keeps a stored airline whose source row was skipped because its country name doesn't resolve") {
        val stored =
          (Airline(AirlineIcaoCode("AFR"), "Air France", None, Some("AIRFRANS"), Some("XX")), CountryCode("FR"))
        for
          fixture    <-
            writeDat(
              List(row("IBE", "Iberia", "IBERIA", "Spain"), row("AFR", "Air France", "AIRFRANS", "Renamed France"))
            )
          useCases   <- stubUseCases(List(stored))
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 1, updated = 0, deleted = 0, unchanged = 0, skippedInvalid = 1, skippedConflict = 0),
          finalState.contains(stored)
        )
      },
      test("skips an airline with a text that doesn't fit in its column, keeping the stored one") {
        val stored  = (Airline(AirlineIcaoCode("AFR"), "Air France", None, None, None), CountryCode("FR"))
        val badIata = """"0","Long Iata","\\N","XXX","LIA","LONG","Spain","Y""""
        for
          fixture    <- writeDat(
                          List(
                            row("IBE", "Iberia", "IBERIA", "Spain"),
                            row("AFR", "x" * 201, "AIRFRANS", "France"),
                            row("VLG", "Vueling", "x" * 101, "Spain"),
                            badIata
                          )
                        )
          useCases   <- stubUseCases(List(stored))
          _          <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(finalState.map(_._1.icao.value).toSet == Set("IBE", "AFR"), finalState.contains(stored))
      },
      test("aborts without deleting anything when the source yields no valid row") {
        val stored = (Airline(AirlineIcaoCode("IBE"), "Iberia", None, Some("IBERIA"), Some("XX")), CountryCode("ES"))
        for
          fixture    <- writeDat(List("a completely different format"))
          useCases   <- stubUseCases(List(stored))
          result     <- runSync(fixture, useCases).either
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(result.isLeft, finalState == List(stored))
      },
      // OpenFlights occasionally lists two distinct airlines under the same ICAO code (§9 of
      // docs/todo/master-data/analysis.md) — the first occurrence wins, the rest are counted as
      // skippedInvalid rather than both racing against the one `existing` entry.
      test("keeps only the first row when the source has two entries for the same ICAO") {
        for
          fixture    <-
            writeDat(
              List(
                row("JAL", "Japan Airlines", "JAPANAIR", "Spain"),
                row("JAL", "Japan Air Lines Ltd", "JALLTD", "France")
              )
            )
          useCases   <- stubUseCases(Nil)
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 1, updated = 0, deleted = 0, unchanged = 0, skippedInvalid = 1, skippedConflict = 0),
          finalState ==
            List(
              (
                Airline(AirlineIcaoCode("JAL"), "Japan Airlines", None, Some("JAPANAIR"), Some("XX")),
                CountryCode("ES")
              )
            )
        )
      }
    )
