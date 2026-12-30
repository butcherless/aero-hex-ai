package dev.cmartin.aerohex.infrastructure.persistence.quill.airport

import dev.cmartin.aerohex.domain.airport.AirportRepository
import dev.cmartin.aerohex.domain.airport.{Airport, AirportIcaoCode, IataCode}
import dev.cmartin.aerohex.domain.country.{Country, CountryCode}
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.infrastructure.persistence.quill.common.{QuillSearch, QuillSqlState}
import dev.cmartin.aerohex.infrastructure.persistence.quill.country.QuillCountryIdResolver
import dev.cmartin.aerohex.shared.Pagination
import io.getquill.*
import io.getquill.jdbczio.Quill
import javax.sql.DataSource
import zio.{IO, UIO, URLayer, ZLayer}

final class QuillAirportRepository(dataSource: DataSource) extends AirportRepository with QuillCountryIdResolver {

  private case class AirportRow(
      id: Long,
      iataCode: String,
      icaoCode: String,
      name: String,
      city: String,
      countryId: Long,
      latitude: Double,
      longitude: Double
  )

  // Full country row, not QuillCountryIdResolver's CountryRef (id/code only) — findCountryByIata
  // needs to materialize a complete Country, including name.
  private case class CountryRow(id: Long, code: String, name: String)

  protected val ctx = new Quill.Postgres(SnakeCase, dataSource)

  import ctx.*

  private def toAirport(a: AirportRow): Airport =
    Airport(
      IataCode.unsafeMake(a.iataCode),
      AirportIcaoCode.unsafeMake(a.icaoCode),
      a.name,
      a.city,
      a.latitude,
      a.longitude
    )

  override def findByIata(iata: IataCode): IO[DomainError, Option[Airport]] =
    ctx
      .run(quote {
        querySchema[AirportRow]("airports").filter(_.iataCode == lift(iata.value))
      })
      .map(_.headOption.map(toAirport))
      .orDie

  override def findAll(pagination: Pagination): UIO[List[Airport]] = {
    val offset = pagination.offset
    val limit  = pagination.pageSize
    ctx
      .run(quote {
        querySchema[AirportRow]("airports")
          .sortBy(_.iataCode)
          .drop(lift(offset))
          .take(lift(limit))
      })
      .map(_.map(toAirport))
      .orDie
  }

  override def findAllUnbounded: UIO[List[Airport]] =
    ctx
      .run(quote {
        querySchema[AirportRow]("airports").sortBy(_.iataCode)
      })
      .map(_.map(toAirport))
      .orDie

  override def findAllUnboundedWithCountry: UIO[List[(Airport, CountryCode)]] =
    ctx
      .run(quote {
        (for {
          a <- querySchema[AirportRow]("airports")
          c <- querySchema[CountryRef]("countries").join(c => c.id == a.countryId)
        } yield (a, c))
          .sortBy(_._1.iataCode)
      })
      .map(_.map { case (a, c) => (toAirport(a), CountryCode.unsafeMake(c.code)) })
      .orDie

  override def searchByName(query: String, pagination: Pagination): UIO[List[Airport]] = {
    val pattern = QuillSearch.containsPattern(query)
    val offset  = pagination.offset
    val limit   = pagination.pageSize
    ctx
      .run(quote {
        querySchema[AirportRow]("airports")
          .filter(r => infix"${r.name} ILIKE ${lift(pattern)}".as[Boolean])
          .sortBy(r => (r.name, r.iataCode))
          .drop(lift(offset))
          .take(lift(limit))
      })
      .map(_.map(toAirport))
      .orDie
  }

  override def findByCountry(code: CountryCode, pagination: Pagination): IO[DomainError, List[Airport]] = {
    val offset = pagination.offset
    val limit  = pagination.pageSize
    ctx
      .run(quote {
        (for {
          a <- querySchema[AirportRow]("airports")
          c <- querySchema[CountryRef]("countries").join(c => c.id == a.countryId)
          if c.code == lift(code.value)
        } yield a)
          .sortBy(_.iataCode)
          .drop(lift(offset))
          .take(lift(limit))
      })
      .map(_.map(toAirport))
      .orDie
  }

  override def findCountryByIata(iata: IataCode): IO[DomainError, Option[Country]] =
    ctx
      .run(quote {
        for {
          a <- querySchema[AirportRow]("airports").filter(_.iataCode == lift(iata.value))
          c <- querySchema[CountryRow]("countries").join(c => c.id == a.countryId)
        } yield c
      })
      .map(_.headOption.map(c => Country(CountryCode.unsafeMake(c.code), c.name)))
      .orDie

  override def save(airport: Airport, countryCode: CountryCode): IO[DomainError, Airport] =
    resolveCountryId(countryCode).flatMap { countryId =>
      QuillSqlState.refineUniqueViolation(
        ctx
          .run(quote {
            querySchema[AirportRow]("airports").insert(
              _.iataCode  -> lift(airport.iataCode.value),
              _.icaoCode  -> lift(airport.icaoCode.value),
              _.name      -> lift(airport.name),
              _.city      -> lift(airport.city),
              _.countryId -> lift(countryId),
              _.latitude  -> lift(airport.latitude),
              _.longitude -> lift(airport.longitude)
            )
          })
          .as(airport)
      )(DomainError.AirportAlreadyExists(airport.iataCode.value))
    }

  override def update(airport: Airport, countryCode: CountryCode): IO[DomainError, Airport] =
    resolveCountryId(countryCode).flatMap { countryId =>
      QuillSqlState.refineZeroRows(
        ctx.run(quote {
          querySchema[AirportRow]("airports")
            .filter(_.iataCode == lift(airport.iataCode.value))
            .update(
              _.icaoCode  -> lift(airport.icaoCode.value),
              _.name      -> lift(airport.name),
              _.city      -> lift(airport.city),
              _.countryId -> lift(countryId),
              _.latitude  -> lift(airport.latitude),
              _.longitude -> lift(airport.longitude)
            )
        })
      )(DomainError.AirportNotFound(airport.iataCode.value), airport)
    }

  override def delete(iata: IataCode): IO[DomainError, Unit] =
    QuillSqlState.refineForeignKeyViolationOrZeroRows(
      ctx.run(quote {
        querySchema[AirportRow]("airports").filter(_.iataCode == lift(iata.value)).delete
      })
    )(DomainError.AirportInUse(iata.value), DomainError.AirportNotFound(iata.value), ())
}

object QuillAirportRepository {
  val layer: URLayer[DataSource, AirportRepository] =
    ZLayer.fromFunction(new QuillAirportRepository(_))
}
