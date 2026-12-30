package dev.cmartin.aerohex.infrastructure.masterdata

import dev.cmartin.aerohex.domain.airport.*
import dev.cmartin.aerohex.domain.country.CountryCode
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.infrastructure.masterdata.support.{CsvFixture, CsvFixtureSupport}
import dev.cmartin.aerohex.shared.Pagination
import zio.*
import zio.test.*

object AirportSyncSpec extends ZIOSpecDefault:

  private val header =
    "id,ident,type,name,latitude_deg,longitude_deg,elevation_ft,continent,iso_country,iso_region," +
      "municipality,scheduled_service,icao_code,iata_code,gps_code,local_code,home_link,wikipedia_link,keywords"

  private def row(iata: String, icao: String, name: String, city: String, country: String): String =
    s"""0,"$icao","large_airport","$name",0,0,0,"EU","$country","$country-X","$city","yes","$icao","$iata","$icao",,,,"""

  private final case class StubUseCases(
      create: CreateAirportUseCase,
      update: UpdateAirportUseCase,
      delete: DeleteAirportUseCase,
      find: FindAirportUseCase,
      currentState: UIO[List[(Airport, CountryCode)]]
  )

  private def stubUseCases(initial: List[(Airport, CountryCode)]): UIO[StubUseCases] =
    Ref.make(initial).map { state =>
      val create: CreateAirportUseCase = (command: CreateAirportCommand) =>
        val airport =
          Airport(command.iataCode, command.icaoCode, command.name, command.city, command.latitude, command.longitude)
        state.update((airport, command.countryCode) :: _).as(airport)

      val update: UpdateAirportUseCase = (command: UpdateAirportCommand) =>
        val airport =
          Airport(command.iataCode, command.icaoCode, command.name, command.city, command.latitude, command.longitude)
        state
          .update(_.map { case (a, c) =>
            if a.iataCode == command.iataCode then (airport, command.countryCode) else (a, c)
          })
          .as(airport)

      val delete: DeleteAirportUseCase = (iata: IataCode) => state.update(_.filterNot(_._1.iataCode == iata)).unit

      val find: FindAirportUseCase = new FindAirportUseCase:
        def findByIata(iata: String): IO[DomainError, Airport]             =
          ZIO.die(new NotImplementedError("findByIata"))
        def findAll(p: Pagination): UIO[List[Airport]]                     =
          ZIO.die(new NotImplementedError("findAll"))
        def findAllUnbounded: UIO[List[Airport]]                           = state.get.map(_.map(_._1))
        def findAllUnboundedWithCountry: UIO[List[(Airport, CountryCode)]] = state.get
        def searchByName(q: String, p: Pagination): UIO[List[Airport]]     =
          ZIO.die(new NotImplementedError("searchByName"))

      StubUseCases(create, update, delete, find, state.get)
    }

  private def writeCsv(rows: List[String]): IO[java.io.IOException, CsvFixture] =
    CsvFixtureSupport.writeCsv("airport-sync-spec-", "airports.csv", header :: rows)

  private def runSync(fixture: CsvFixture, useCases: StubUseCases): IO[Throwable, SyncReport] =
    AirportSync
      .sync(fixture.file)
      .provide(
        ZLayer.succeed(useCases.create),
        ZLayer.succeed(useCases.update),
        ZLayer.succeed(useCases.delete),
        ZLayer.succeed(useCases.find)
      )

  override def spec: Spec[TestEnvironment, Any] =
    suite("AirportSync")(
      test("creates a source-only airport not present in existing") {
        for
          fixture    <- writeCsv(List(row("MAD", "LEMD", "Adolfo Suárez Madrid-Barajas Airport", "Madrid", "ES")))
          useCases   <- stubUseCases(Nil)
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 1, updated = 0, deleted = 0, unchanged = 0, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List(
              (
                Airport(
                  IataCode("MAD"),
                  AirportIcaoCode("LEMD"),
                  "Adolfo Suárez Madrid-Barajas Airport",
                  "Madrid",
                  0,
                  0
                ),
                CountryCode("ES")
              )
            )
        )
      },
      test("updates an existing airport whose name changed") {
        for
          fixture    <- writeCsv(List(row("MAD", "LEMD", "Adolfo Suárez Madrid-Barajas Airport", "Madrid", "ES")))
          useCases   <-
            stubUseCases(List((
              Airport(IataCode("MAD"), AirportIcaoCode("LEMD"), "Old Name", "Madrid", 0, 0),
              CountryCode("ES")
            )))
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 0, updated = 1, deleted = 0, unchanged = 0, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List(
              (
                Airport(
                  IataCode("MAD"),
                  AirportIcaoCode("LEMD"),
                  "Adolfo Suárez Madrid-Barajas Airport",
                  "Madrid",
                  0,
                  0
                ),
                CountryCode("ES")
              )
            )
        )
      },
      // The airport's own fields (iata/icao/name/city) are identical to the source — only the
      // stored country differs. EntitySync.reconcile's `==` now runs over (Airport, CountryCode)
      // pairs (§9 of docs/todo/master-data/analysis.md), so this must still surface as an update.
      test("updates an existing airport whose country changed, with identical airport fields") {
        for
          fixture    <- writeCsv(List(row("MAD", "LEMD", "Adolfo Suárez Madrid-Barajas Airport", "Madrid", "ES")))
          useCases   <-
            stubUseCases(
              List(
                (
                  Airport(
                    IataCode("MAD"),
                    AirportIcaoCode("LEMD"),
                    "Adolfo Suárez Madrid-Barajas Airport",
                    "Madrid",
                    0,
                    0
                  ),
                  CountryCode("FR")
                )
              )
            )
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 0, updated = 1, deleted = 0, unchanged = 0, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List(
              (
                Airport(
                  IataCode("MAD"),
                  AirportIcaoCode("LEMD"),
                  "Adolfo Suárez Madrid-Barajas Airport",
                  "Madrid",
                  0,
                  0
                ),
                CountryCode("ES")
              )
            )
        )
      },
      test("deletes an existing airport absent from the source") {
        for
          fixture    <- writeCsv(List(row("MAD", "LEMD", "Adolfo Suárez Madrid-Barajas Airport", "Madrid", "ES")))
          useCases   <- stubUseCases(
                          List(
                            (
                              Airport(
                                IataCode("MAD"),
                                AirportIcaoCode("LEMD"),
                                "Adolfo Suárez Madrid-Barajas Airport",
                                "Madrid",
                                0,
                                0
                              ),
                              CountryCode("ES")
                            ),
                            (
                              Airport(
                                IataCode("BCN"),
                                AirportIcaoCode("LEBL"),
                                "Josep Tarradellas Barcelona-El Prat",
                                "Barcelona",
                                0,
                                0
                              ),
                              CountryCode("ES")
                            )
                          )
                        )
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 0, updated = 0, deleted = 1, unchanged = 1, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List(
              (
                Airport(
                  IataCode("MAD"),
                  AirportIcaoCode("LEMD"),
                  "Adolfo Suárez Madrid-Barajas Airport",
                  "Madrid",
                  0,
                  0
                ),
                CountryCode("ES")
              )
            )
        )
      },
      // A row filtered out by AirportCsvParser.parse's own type filter (§9) never becomes an
      // AirportRow, so it never reaches toCommand and AirportSync never sees it as a Left —
      // skippedInvalid stays 0 here, same nuance CountrySyncSpec's equivalent test documents.
      test("tolerates a filtered-out row without aborting the rest of the sync") {
        val heliport =
          """0,"00A","heliport","Total RF Heliport",0,0,0,"NA","US","US-X","Bensalem","no",,,"K00A","00A",,,"""
        for
          fixture    <-
            writeCsv(List(row("MAD", "LEMD", "Adolfo Suárez Madrid-Barajas Airport", "Madrid", "ES"), heliport))
          useCases   <- stubUseCases(
                          List(
                            (
                              Airport(
                                IataCode("MAD"),
                                AirportIcaoCode("LEMD"),
                                "Adolfo Suárez Madrid-Barajas Airport",
                                "Madrid",
                                0,
                                0
                              ),
                              CountryCode("ES")
                            )
                          )
                        )
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(
          report ==
            SyncReport(created = 0, updated = 0, deleted = 0, unchanged = 1, skippedInvalid = 0, skippedConflict = 0),
          finalState ==
            List(
              (
                Airport(
                  IataCode("MAD"),
                  AirportIcaoCode("LEMD"),
                  "Adolfo Suárez Madrid-Barajas Airport",
                  "Madrid",
                  0,
                  0
                ),
                CountryCode("ES")
              )
            )
        )
      },
      // Dropped by AirportCsvParser.parse itself, but its IATA code is known, so the stored airport
      // must survive: the source still lists it.
      test("keeps a stored airport whose source row was skipped because of invalid coordinates") {
        val barcelona      =
          (Airport(IataCode("BCN"), AirportIcaoCode("LEBL"), "El Prat", "Barcelona", 41, 2), CountryCode("ES"))
        val badCoordinates =
          """0,"LEBL","large_airport","El Prat",,2,0,"EU","ES","ES-X","Barcelona","yes","LEBL","BCN","LEBL",,,,"""
        for
          fixture    <- writeCsv(List(row("MAD", "LEMD", "Barajas", "Madrid", "ES"), badCoordinates))
          useCases   <- stubUseCases(List(barcelona))
          report     <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(report.created == 1, report.deleted == 0, finalState.contains(barcelona))
      },
      test("skips an airport whose name or city doesn't fit in its column") {
        for
          fixture    <- writeCsv(
                          List(
                            row("MAD", "LEMD", "Barajas", "Madrid", "ES"),
                            row("BCN", "LEBL", "x" * 201, "Barcelona", "ES"),
                            row("SVQ", "LEZL", "San Pablo", "x" * 101, "ES")
                          )
                        )
          useCases   <- stubUseCases(Nil)
          _          <- runSync(fixture, useCases)
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(finalState.map(_._1.iataCode.value) == List("MAD"))
      },
      test("aborts without deleting anything when the source yields no valid row") {
        val madrid = (Airport(IataCode("MAD"), AirportIcaoCode("LEMD"), "Barajas", "Madrid", 40, -3), CountryCode("ES"))
        for
          fixture    <- writeCsv(Nil)
          useCases   <- stubUseCases(List(madrid))
          result     <- runSync(fixture, useCases).either
          finalState <- useCases.currentState
          _          <- TempDirectory.delete(fixture.dir)
        yield assertTrue(result.isLeft, finalState == List(madrid))
      },
      // Unlike the filtered-out row above, a non-blank but malformed IATA code (§8) survives
      // AirportCsvParser.parse (which only checks blank/shape on ICAO, not IATA) and reaches
      // toCommand, where IataCode.validateAll fails it — this IS counted as skippedInvalid.
      test("tolerates a row whose IATA code fails toCommand validation without aborting the rest of the sync") {
        for
          fixture    <- writeCsv(
                          List(
                            row("MAD", "LEMD", "Adolfo Suárez Madrid-Barajas Airport", "Madrid", "ES"),
                            row("MA", "GHOI", "Ghost Airport", "Nowhere", "ES")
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
                Airport(
                  IataCode("MAD"),
                  AirportIcaoCode("LEMD"),
                  "Adolfo Suárez Madrid-Barajas Airport",
                  "Madrid",
                  0,
                  0
                ),
                CountryCode("ES")
              )
            )
        )
      }
    )
