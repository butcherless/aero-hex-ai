package dev.cmartin.aerohex.it.support

import dev.cmartin.aerohex.domain.airport.{Airport, AirportIcaoCode, AirportRepository, IataCode}
import dev.cmartin.aerohex.domain.country.{Country, CountryCode, CountryRepository}
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.domain.route.{Route, RouteRepository}
import dev.cmartin.aerohex.shared.Pagination
import zio.ZIO
import zio.test.*

// Behavior contract for QuillAirportRepositoryItSpec, satisfying the AirportRepository port.
object AirportRepositoryContractSpec:

  private def seedCountry(code: String, name: String): ZIO[CountryRepository, DomainError, Unit] =
    ZIO.serviceWithZIO[CountryRepository](_.save(Country(CountryCode.unsafeMake(code), name)).unit)

  def tests: List[Spec[AirportRepository & CountryRepository & RouteRepository, Any]] = List(
    test("saves and finds an airport by iata code") {
      for
        _     <- seedCountry("ES", "Spain")
        repo  <- ZIO.service[AirportRepository]
        madrid =
          Airport(IataCode("MAD"), AirportIcaoCode("LEMD"), "Adolfo Suarez Madrid-Barajas", "Madrid", 40.4719, -3.5626)
        saved <- repo.save(madrid, CountryCode("ES"))
        found <- repo.findByIata(IataCode("MAD"))
      yield assertTrue(saved == madrid, found.contains(madrid))
    },
    test("findAll includes saved airports") {
      for
        _    <- seedCountry("FR", "France")
        repo <- ZIO.service[AirportRepository]
        _    <-
          repo.save(
            Airport(IataCode("CDG"), AirportIcaoCode("LFPG"), "Charles de Gaulle", "Paris", 49.0097, 2.5479),
            CountryCode("FR")
          )
        all  <- repo.findAll(Pagination(page = 1, pageSize = 100))
      yield assertTrue(all.exists(_.iataCode.value == "CDG"))
    },
    test("searchByName matches a case-insensitive substring") {
      for
        _       <- seedCountry("IT", "Italy")
        repo    <- ZIO.service[AirportRepository]
        _       <-
          repo.save(
            Airport(IataCode("FCO"), AirportIcaoCode("LIRF"), "Leonardo da Vinci-Fiumicino", "Rome", 41.8003, 12.2389),
            CountryCode("IT")
          )
        results <- repo.searchByName("fiumicino", Pagination(page = 1, pageSize = 20))
      yield assertTrue(results.exists(_.iataCode.value == "FCO"))
    },
    // Two of the names are the same: without a second sort key their order could change between pages.
    test("searchByName pages through every match, in a stable order") {
      val airports = List("QZC" -> "Pageville North", "QZB" -> "Pageville", "QZA" -> "Pageville")
      for
        _      <- seedCountry("FI", "Finland")
        repo   <- ZIO.service[AirportRepository]
        _      <- ZIO.foreachDiscard(airports) { (iata, name) =>
                    val airport =
                      Airport(IataCode.unsafeMake(iata), AirportIcaoCode.unsafeMake(s"L$iata"), name, "Pageville", 0, 0)
                    repo.save(airport, CountryCode("FI"))
                  }
        first  <- repo.searchByName("pageville", Pagination(page = 1, pageSize = 2))
        second <- repo.searchByName("pageville", Pagination(page = 2, pageSize = 2))
      yield assertTrue(
        first.map(_.iataCode.value) == List("QZA", "QZB"),
        second.map(_.iataCode.value) == List("QZC")
      )
    },
    test("findByCountry returns airports in that country") {
      for
        _    <- seedCountry("DE", "Germany")
        repo <- ZIO.service[AirportRepository]
        _    <- repo.save(
                  Airport(IataCode("FRA"), AirportIcaoCode("EDDF"), "Frankfurt am Main", "Frankfurt", 50.0379, 8.5622),
                  CountryCode("DE")
                )
        list <- repo.findByCountry(CountryCode("DE"), Pagination(page = 1, pageSize = 100))
      yield assertTrue(list.exists(_.iataCode.value == "FRA"))
    },
    test("findCountryByIata returns the country for that airport") {
      for
        _       <- seedCountry("JP", "Japan")
        repo    <- ZIO.service[AirportRepository]
        _       <- repo.save(
                     Airport(IataCode("NRT"), AirportIcaoCode("RJAA"), "Narita International", "Narita", 35.7647, 140.3864),
                     CountryCode("JP")
                   )
        country <- repo.findCountryByIata(IataCode("NRT"))
      yield assertTrue(country.contains(Country(CountryCode("JP"), "Japan")))
    },
    test("findCountryByIata returns None for an unknown iata code") {
      for
        repo    <- ZIO.service[AirportRepository]
        country <- repo.findCountryByIata(IataCode("ZZZ"))
      yield assertTrue(country.isEmpty)
    },
    test("update changes the name and city of an existing airport") {
      for
        _      <- seedCountry("PT", "Portugal")
        repo   <- ZIO.service[AirportRepository]
        _      <- repo.save(
                    Airport(IataCode("LIS"), AirportIcaoCode("LPPT"), "Lisbon Portela", "Lisbon", 38.7813, -9.1359),
                    CountryCode("PT")
                  )
        updated = Airport(IataCode("LIS"), AirportIcaoCode("LPPT"), "Humberto Delgado", "Lisboa", 38.7813, -9.1359)
        saved  <- repo.update(updated, CountryCode("PT"))
        found  <- repo.findByIata(IataCode("LIS"))
      yield assertTrue(saved == updated, found.contains(updated))
    },
    test("update fails with AirportNotFound for an unknown iata code") {
      for
        _     <- seedCountry("LU", "Luxembourg")
        repo  <- ZIO.service[AirportRepository]
        error <-
          repo.update(
            Airport(IataCode("ZZZ"), AirportIcaoCode("ZZZZ"), "Nowhere", "Nowhere", 0, 0),
            CountryCode("LU")
          ).flip
      yield assertTrue(error == DomainError.AirportNotFound("ZZZ"))
    },
    test("update fails with CountryNotFound when the new country code does not exist") {
      for
        _     <- seedCountry("BE", "Belgium")
        repo  <- ZIO.service[AirportRepository]
        _     <- repo.save(
                   Airport(IataCode("BRU"), AirportIcaoCode("EBBR"), "Brussels", "Brussels", 50.9014, 4.4844),
                   CountryCode("BE")
                 )
        error <-
          repo
            .update(
              Airport(IataCode("BRU"), AirportIcaoCode("EBBR"), "Brussels", "Brussels", 50.9014, 4.4844),
              CountryCode("YY")
            )
            .flip
      yield assertTrue(error == DomainError.CountryNotFound("YY"))
    },
    test("save fails with CountryNotFound for an unknown country code") {
      for
        repo  <- ZIO.service[AirportRepository]
        error <-
          repo.save(
            Airport(IataCode("XXX"), AirportIcaoCode("XXXX"), "Nowhere", "Nowhere", 0, 0),
            CountryCode("XX")
          ).flip
      yield assertTrue(error == DomainError.CountryNotFound("XX"))
    },
    test("save fails with AirportAlreadyExists on a duplicate iata code") {
      for
        _     <- seedCountry("NL", "Netherlands")
        repo  <- ZIO.service[AirportRepository]
        _     <- repo.save(
                   Airport(IataCode("AMS"), AirportIcaoCode("EHAM"), "Schiphol", "Amsterdam", 52.3086, 4.7639),
                   CountryCode("NL")
                 )
        error <-
          repo
            .save(
              Airport(IataCode("AMS"), AirportIcaoCode("EHAM"), "Schiphol", "Amsterdam", 52.3086, 4.7639),
              CountryCode("NL")
            )
            .flip
      yield assertTrue(error == DomainError.AirportAlreadyExists("AMS"))
    },
    test("delete removes an existing airport") {
      for
        _     <- seedCountry("CH", "Switzerland")
        repo  <- ZIO.service[AirportRepository]
        _     <- repo.save(
                   Airport(IataCode("ZRH"), AirportIcaoCode("LSZH"), "Zurich", "Zurich", 47.4647, 8.5492),
                   CountryCode("CH")
                 )
        _     <- repo.delete(IataCode("ZRH"))
        found <- repo.findByIata(IataCode("ZRH"))
      yield assertTrue(found.isEmpty)
    },
    test("delete fails with AirportNotFound for an unknown iata code") {
      for
        repo  <- ZIO.service[AirportRepository]
        error <- repo.delete(IataCode("ZZZ")).flip
      yield assertTrue(error == DomainError.AirportNotFound("ZZZ"))
    },
    test("delete fails with AirportInUse when a route still references the airport") {
      for
        _           <- seedCountry("KI", "Kiribati")
        airportRepo <- ZIO.service[AirportRepository]
        routeRepo   <- ZIO.service[RouteRepository]
        _           <- airportRepo.save(
                         Airport(IataCode("TRW"), AirportIcaoCode("NGTA"), "Bonriki International", "Tarawa", 1.3816, 173.1470),
                         CountryCode("KI")
                       )
        _           <-
          airportRepo.save(
            Airport(IataCode("TBF"), AirportIcaoCode("NGTE"), "Tabiteuea North", "Tabiteuea North", -1.2167, 174.7667),
            CountryCode("KI")
          )
        _           <- routeRepo.save(Route(IataCode("TRW"), IataCode("TBF"), 200))
        error       <- airportRepo.delete(IataCode("TRW")).flip
      yield assertTrue(error == DomainError.AirportInUse("TRW"))
    }
  )
