package dev.cmartin.aerohex.it.support

import dev.cmartin.aerohex.domain.airport.{Airport, AirportIcaoCode, AirportRepository, IataCode}
import dev.cmartin.aerohex.domain.country.{Country, CountryCode, CountryRepository}
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.shared.Pagination
import zio.ZIO
import zio.test.*

// Behavior contract for QuillCountryRepositoryItSpec. The duplicate-save test
// (Quill's save fails on a duplicate code) stays adapter-specific rather than living here.
object CountryRepositoryContractSpec:

  def tests: List[Spec[CountryRepository & AirportRepository, Any]] = List(
    test("saves and finds a country by code") {
      for
        repo  <- ZIO.service[CountryRepository]
        spain  = Country(CountryCode("ES"), "Spain")
        saved <- repo.save(spain)
        found <- repo.findByCode(CountryCode("ES"))
      yield assertTrue(saved == spain, found.contains(spain))
    },
    test("findAll includes saved countries") {
      for
        repo <- ZIO.service[CountryRepository]
        _    <- repo.save(Country(CountryCode("FR"), "France"))
        all  <- repo.findAll(Pagination(page = 1, pageSize = 100))
      yield assertTrue(all.exists(_.code.value == "FR"))
    },
    test("searchByName matches a case-insensitive substring") {
      for
        repo    <- ZIO.service[CountryRepository]
        _       <- repo.save(Country(CountryCode("IT"), "Italy"))
        results <- repo.searchByName("ital", Pagination(page = 1, pageSize = 20))
      yield assertTrue(results.exists(_.code.value == "IT"))
    },
    test("searchByName pages through every match, in a stable order") {
      for
        repo   <- ZIO.service[CountryRepository]
        _      <- repo.save(Country(CountryCode("VC"), "Pageland North"))
        _      <- repo.save(Country(CountryCode("VU"), "Pageland"))
        _      <- repo.save(Country(CountryCode("VA"), "Pageland"))
        first  <- repo.searchByName("pageland", Pagination(page = 1, pageSize = 2))
        second <- repo.searchByName("pageland", Pagination(page = 2, pageSize = 2))
      yield assertTrue(first.map(_.code.value) == List("VA", "VU"), second.map(_.code.value) == List("VC"))
    },
    test("searchByName treats % and _ in the query as literal characters, not wildcards") {
      for
        repo       <- ZIO.service[CountryRepository]
        _          <- repo.save(Country(CountryCode("SE"), "Snake_case 100% Land"))
        _          <- repo.save(Country(CountryCode("NO"), "Norway"))
        underscore <- repo.searchByName("_", Pagination(page = 1, pageSize = 20))
        percent    <- repo.searchByName("%", Pagination(page = 1, pageSize = 20))
      yield assertTrue(
        underscore.map(_.code.value) == List("SE"),
        percent.map(_.code.value) == List("SE")
      )
    },
    test("update changes the name of an existing country") {
      for
        repo    <- ZIO.service[CountryRepository]
        _       <- repo.save(Country(CountryCode("PT"), "Portugal"))
        updated <- repo.update(Country(CountryCode("PT"), "Republica Portuguesa"))
        found   <- repo.findByCode(CountryCode("PT"))
      yield assertTrue(updated.name == "Republica Portuguesa", found.map(_.name).contains("Republica Portuguesa"))
    },
    test("update fails with CountryNotFound for an unknown code") {
      for
        repo  <- ZIO.service[CountryRepository]
        error <- repo.update(Country(CountryCode("ZZ"), "Nowhere")).flip
      yield assertTrue(error == DomainError.CountryNotFound("ZZ"))
    },
    test("delete removes an existing country") {
      for
        repo  <- ZIO.service[CountryRepository]
        _     <- repo.save(Country(CountryCode("NL"), "Netherlands"))
        _     <- repo.delete(CountryCode("NL"))
        found <- repo.findByCode(CountryCode("NL"))
      yield assertTrue(found.isEmpty)
    },
    test("delete fails with CountryNotFound for an unknown code") {
      for
        repo  <- ZIO.service[CountryRepository]
        error <- repo.delete(CountryCode("YY")).flip
      yield assertTrue(error == DomainError.CountryNotFound("YY"))
    },
    test("delete fails with CountryInUse when an airport still references the country") {
      for
        countryRepo <- ZIO.service[CountryRepository]
        airportRepo <- ZIO.service[AirportRepository]
        _           <- countryRepo.save(Country(CountryCode("KI"), "Kiribati"))
        _           <- airportRepo.save(
                         Airport(IataCode("TRW"), AirportIcaoCode("NGTA"), "Bonriki International", "Tarawa", 1.3816, 173.1470),
                         CountryCode("KI")
                       )
        error       <- countryRepo.delete(CountryCode("KI")).flip
      yield assertTrue(error == DomainError.CountryInUse("KI"))
    }
  )
