package dev.cmartin.aerohex.it.support

import dev.cmartin.aerohex.domain.airport.{Airport, AirportIcaoCode, AirportRepository, IataCode}
import dev.cmartin.aerohex.domain.country.{Country, CountryCode, CountryRepository}
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.domain.route.{Route, RouteRepository}
import dev.cmartin.aerohex.shared.Pagination
import zio.ZIO
import zio.test.*

// Behavior contract for QuillRouteRepositoryItSpec, satisfying the RouteRepository port. Route
// depends on two Airports (origin + destination), each of which itself depends on Country, so
// every test seeds the full chain first.
object RouteRepositoryContractSpec:

  private def seedCountry(code: String, name: String): ZIO[CountryRepository, DomainError, Unit] =
    ZIO.serviceWithZIO[CountryRepository](_.save(Country(CountryCode.unsafeMake(code), name)).unit)

  private def seedAirport(
      iata: String,
      icao: String,
      name: String,
      city: String,
      countryCode: String
  ): ZIO[AirportRepository, DomainError, Unit] =
    ZIO.serviceWithZIO[AirportRepository](
      _.save(
        Airport(IataCode.unsafeMake(iata), AirportIcaoCode.unsafeMake(icao), name, city, 0, 0),
        CountryCode.unsafeMake(countryCode)
      ).unit
    )

  def tests: List[Spec[RouteRepository & AirportRepository & CountryRepository, Any]] = List(
    test("saves and finds a route by segment, including origin/destination airport names") {
      for
        _     <- seedCountry("ES", "Spain")
        _     <- seedAirport("MAD", "LEMD", "Barajas", "Madrid", "ES")
        _     <- seedAirport("TFN", "GCXO", "Norte", "Tenerife", "ES")
        repo  <- ZIO.service[RouteRepository]
        route  = Route(IataCode("MAD"), IataCode("TFN"), 1740)
        saved <- repo.save(route)
        found <- repo.findBySegment(IataCode("MAD"), IataCode("TFN"))
      yield assertTrue(
        saved == route,
        found.map(_.route).contains(route),
        found.map(_.originAirportName).contains("Barajas"),
        found.map(_.destinationAirportName).contains("Norte")
      )
    },
    test("findBySegment returns None for an unknown segment") {
      for
        _     <- seedCountry("PT", "Portugal")
        _     <- seedAirport("LIS", "LPPT", "Humberto Delgado", "Lisbon", "PT")
        _     <- seedAirport("OPO", "LPPR", "Sa Carneiro", "Porto", "PT")
        repo  <- ZIO.service[RouteRepository]
        found <- repo.findBySegment(IataCode("LIS"), IataCode("OPO"))
      yield assertTrue(found.isEmpty)
    },
    test("findAll includes saved routes") {
      for
        _    <- seedCountry("FR", "France")
        _    <- seedAirport("CDG", "LFPG", "Charles de Gaulle", "Paris", "FR")
        _    <- seedAirport("ORY", "LFPO", "Orly", "Paris", "FR")
        repo <- ZIO.service[RouteRepository]
        _    <- repo.save(Route(IataCode("CDG"), IataCode("ORY"), 15))
        all  <- repo.findAll(Pagination(page = 1, pageSize = 100))
      yield assertTrue(
        all.exists(r => r.route.origin.value == "CDG" && r.route.destination.value == "ORY"),
        all.exists(r => r.originAirportName == "Charles de Gaulle" && r.destinationAirportName == "Orly")
      )
    },
    // Pages are separate queries: unless the order is total, Postgres may break the ties between
    // routes with the same origin differently in each one, repeating some and never showing others.
    test("findAll and findAllUnbounded order the routes with the same origin by destination") {
      val destinations = List("KTW", "GDN", "KRK")
      for
        _         <- seedCountry("PL", "Poland")
        _         <- seedAirport("WAW", "EPWA", "Chopin", "Warsaw", "PL")
        _         <- seedAirport("KTW", "EPKT", "Pyrzowice", "Katowice", "PL")
        _         <- seedAirport("GDN", "EPGD", "Lech Walesa", "Gdansk", "PL")
        _         <- seedAirport("KRK", "EPKK", "Balice", "Krakow", "PL")
        repo      <- ZIO.service[RouteRepository]
        _         <- ZIO.foreachDiscard(destinations)(d =>
                       repo.save(Route(IataCode("WAW"), IataCode.unsafeMake(d), 300))
                     )
        page      <- repo.findAll(Pagination(page = 1, pageSize = 100))
        unbounded <- repo.findAllUnbounded
      yield assertTrue(
        page.map(_.route).filter(_.origin.value == "WAW").map(_.destination.value) == destinations.sorted,
        unbounded.filter(_.origin.value == "WAW").map(_.destination.value) == destinations.sorted
      )
    },
    test("findAllUnbounded includes saved routes without pagination") {
      for
        _    <- seedCountry("DE", "Germany")
        _    <- seedAirport("FRA", "EDDF", "Frankfurt am Main", "Frankfurt", "DE")
        _    <- seedAirport("MUC", "EDDM", "Franz Josef Strauss", "Munich", "DE")
        repo <- ZIO.service[RouteRepository]
        _    <- repo.save(Route(IataCode("FRA"), IataCode("MUC"), 300))
        all  <- repo.findAllUnbounded
      yield assertTrue(all.exists(r => r.origin.value == "FRA" && r.destination.value == "MUC"))
    },
    test("update changes the distance of an existing route") {
      for
        _      <- seedCountry("IT", "Italy")
        _      <- seedAirport("FCO", "LIRF", "Fiumicino", "Rome", "IT")
        _      <- seedAirport("MXP", "LIMC", "Malpensa", "Milan", "IT")
        repo   <- ZIO.service[RouteRepository]
        _      <- repo.save(Route(IataCode("FCO"), IataCode("MXP"), 500))
        updated = Route(IataCode("FCO"), IataCode("MXP"), 477)
        saved  <- repo.update(updated)
        found  <- repo.findBySegment(IataCode("FCO"), IataCode("MXP"))
      yield assertTrue(saved == updated, found.map(_.route).contains(updated))
    },
    test("update fails with RouteNotFound for an unknown segment") {
      for
        _     <- seedCountry("GR", "Greece")
        _     <- seedAirport("ATH", "LGAV", "Eleftherios Venizelos", "Athens", "GR")
        _     <- seedAirport("SKG", "LGTS", "Macedonia", "Thessaloniki", "GR")
        repo  <- ZIO.service[RouteRepository]
        error <- repo.update(Route(IataCode("ATH"), IataCode("SKG"), 400)).flip
      yield assertTrue(error == DomainError.RouteNotFound("ATH", "SKG"))
    },
    test("save fails with RouteAlreadyExists on a duplicate segment") {
      for
        _     <- seedCountry("NL", "Netherlands")
        _     <- seedAirport("AMS", "EHAM", "Schiphol", "Amsterdam", "NL")
        _     <- seedAirport("RTM", "EHRD", "Rotterdam The Hague", "Rotterdam", "NL")
        repo  <- ZIO.service[RouteRepository]
        _     <- repo.save(Route(IataCode("AMS"), IataCode("RTM"), 60))
        error <- repo.save(Route(IataCode("AMS"), IataCode("RTM"), 60)).flip
      yield assertTrue(error == DomainError.RouteAlreadyExists("AMS", "RTM"))
    },
    test("delete removes an existing route") {
      for
        _     <- seedCountry("CH", "Switzerland")
        _     <- seedAirport("ZRH", "LSZH", "Zurich", "Zurich", "CH")
        _     <- seedAirport("GVA", "LSGG", "Geneva", "Geneva", "CH")
        repo  <- ZIO.service[RouteRepository]
        _     <- repo.save(Route(IataCode("ZRH"), IataCode("GVA"), 210))
        _     <- repo.delete(IataCode("ZRH"), IataCode("GVA"))
        found <- repo.findBySegment(IataCode("ZRH"), IataCode("GVA"))
      yield assertTrue(found.isEmpty)
    },
    test("delete fails with RouteNotFound for an unknown segment") {
      for
        _     <- seedCountry("BE", "Belgium")
        _     <- seedAirport("BRU", "EBBR", "Brussels", "Brussels", "BE")
        _     <- seedAirport("LGG", "EBLG", "Liege", "Liege", "BE")
        repo  <- ZIO.service[RouteRepository]
        error <- repo.delete(IataCode("BRU"), IataCode("LGG")).flip
      yield assertTrue(error == DomainError.RouteNotFound("BRU", "LGG"))
    },
    test("findByOrigin returns only routes departing from the given airport") {
      for
        _     <- seedCountry("SE", "Sweden")
        _     <- seedAirport("ARN", "ESSA", "Arlanda", "Stockholm", "SE")
        _     <- seedAirport("GOT", "ESGG", "Landvetter", "Gothenburg", "SE")
        _     <- seedAirport("MMX", "ESMS", "Malmo", "Malmo", "SE")
        repo  <- ZIO.service[RouteRepository]
        _     <- repo.save(Route(IataCode("ARN"), IataCode("GOT"), 400))
        _     <- repo.save(Route(IataCode("MMX"), IataCode("ARN"), 500))
        found <- repo.findByOrigin(IataCode("ARN"), Pagination(page = 1, pageSize = 100))
      yield assertTrue(
        found.exists(r => r.route.origin.value == "ARN" && r.route.destination.value == "GOT"),
        found.exists(r => r.originAirportName == "Arlanda" && r.destinationAirportName == "Landvetter"),
        !found.exists(_.route.origin.value == "MMX")
      )
    },
    test("findByDestination returns only routes arriving at the given airport") {
      for
        _     <- seedCountry("NO", "Norway")
        _     <- seedAirport("OSL", "ENGM", "Gardermoen", "Oslo", "NO")
        _     <- seedAirport("BGO", "ENBR", "Flesland", "Bergen", "NO")
        _     <- seedAirport("TRD", "ENVA", "Vaernes", "Trondheim", "NO")
        repo  <- ZIO.service[RouteRepository]
        _     <- repo.save(Route(IataCode("OSL"), IataCode("BGO"), 300))
        _     <- repo.save(Route(IataCode("TRD"), IataCode("OSL"), 350))
        found <- repo.findByDestination(IataCode("BGO"), Pagination(page = 1, pageSize = 100))
      yield assertTrue(
        found.exists(r => r.route.origin.value == "OSL" && r.route.destination.value == "BGO"),
        found.exists(r => r.originAirportName == "Gardermoen" && r.destinationAirportName == "Flesland"),
        !found.exists(_.route.destination.value == "OSL")
      )
    }
  )
