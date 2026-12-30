package dev.cmartin.aerohex.infrastructure.persistence.quill.route

import dev.cmartin.aerohex.domain.airport.IataCode
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.domain.route.{Route, RouteRepository, RouteWithAirportNames}
import dev.cmartin.aerohex.infrastructure.persistence.quill.airport.QuillAirportIdResolver
import dev.cmartin.aerohex.infrastructure.persistence.quill.common.QuillSqlState
import dev.cmartin.aerohex.shared.Pagination
import io.getquill.*
import io.getquill.jdbczio.Quill
import javax.sql.DataSource
import zio.{IO, UIO, URLayer, ZLayer}

final class QuillRouteRepository(dataSource: DataSource) extends RouteRepository with QuillAirportIdResolver {

  private case class RouteRow(
      originAirportId: Long,
      destinationAirportId: Long,
      distanceKm: Int
  )

  // Local to this repository (unlike the shared AirportRef in QuillAirportIdResolver, also used by
  // QuillFlightRepository/resolveAirportId) so widening the join with `name` doesn't pull an unused
  // column into those other queries.
  private case class AirportNameRef(id: Long, iataCode: String, name: String)

  protected val ctx = new Quill.Postgres(SnakeCase, dataSource)

  import ctx.*

  private def toRoute(row: RouteRow, originIata: String, destinationIata: String): Route =
    Route(IataCode.unsafeMake(originIata), IataCode.unsafeMake(destinationIata), row.distanceKm)

  private def toRouteWithNames(
      row: RouteRow,
      originIata: String,
      originName: String,
      destinationIata: String,
      destinationName: String
  ): RouteWithAirportNames =
    RouteWithAirportNames(toRoute(row, originIata, destinationIata), originName, destinationName)

  private def toRoutesWithNames(rows: List[(RouteRow, String, String, String, String)]): List[RouteWithAirportNames] =
    rows.map { case (r, oIata, oName, dIata, dName) => toRouteWithNames(r, oIata, oName, dIata, dName) }

  // The join shared by every query that returns airport names, with the rows matching `where`
  // (given the origin and the destination). Both are `inline` so the queries stay static. The
  // condition goes inside the join: filtering its result makes ProtoQuill generate invalid SQL.
  private inline def routesWithNames(inline where: (AirportNameRef, AirportNameRef) => Boolean) = quote {
    for {
      r  <- querySchema[RouteRow]("routes")
      ao <- querySchema[AirportNameRef]("airports").join(a => a.id == r.originAirportId)
      ad <- querySchema[AirportNameRef]("airports").join(a => a.id == r.destinationAirportId)
      if where(ao, ad)
    } yield (r, ao.iataCode, ao.name, ad.iataCode, ad.name)
  }

  override def findBySegment(
      origin: IataCode,
      destination: IataCode
  ): IO[DomainError, Option[RouteWithAirportNames]] =
    ctx
      .run(quote {
        routesWithNames((ao, ad) => ao.iataCode == lift(origin.value) && ad.iataCode == lift(destination.value))
      })
      .map(rows => toRoutesWithNames(rows).headOption)
      .orDie

  override def findAll(pagination: Pagination): UIO[List[RouteWithAirportNames]] = {
    val offset = pagination.offset
    val limit  = pagination.pageSize
    ctx
      .run(quote {
        routesWithNames((_, _) => true).sortBy(r => (r._2, r._4)).drop(lift(offset)).take(lift(limit))
      })
      .map(toRoutesWithNames)
      .orDie
  }

  override def findAllUnbounded: UIO[List[Route]] =
    ctx
      .run(quote {
        (for {
          r  <- querySchema[RouteRow]("routes")
          ao <- querySchema[AirportRef]("airports").join(a => a.id == r.originAirportId)
          ad <- querySchema[AirportRef]("airports").join(a => a.id == r.destinationAirportId)
        } yield (r, ao.iataCode, ad.iataCode))
          .sortBy(r => (r._2, r._3))
      })
      .map(_.map { case (r, oIata, dIata) => toRoute(r, oIata, dIata) })
      .orDie

  override def findByOrigin(
      origin: IataCode,
      pagination: Pagination
  ): IO[DomainError, List[RouteWithAirportNames]] = {
    val offset = pagination.offset
    val limit  = pagination.pageSize
    ctx
      .run(quote {
        routesWithNames((ao, _) => ao.iataCode == lift(origin.value)).sortBy(_._4).drop(lift(offset)).take(lift(limit))
      })
      .map(toRoutesWithNames)
      .orDie
  }

  override def findByDestination(
      destination: IataCode,
      pagination: Pagination
  ): IO[DomainError, List[RouteWithAirportNames]] = {
    val offset = pagination.offset
    val limit  = pagination.pageSize
    ctx
      .run(quote {
        routesWithNames((_, ad) => ad.iataCode == lift(destination.value)).sortBy(_._2).drop(lift(offset)).take(lift(
          limit
        ))
      })
      .map(toRoutesWithNames)
      .orDie
  }

  override def save(route: Route): IO[DomainError, Route] =
    for {
      originId      <- resolveAirportId(route.origin)
      destinationId <- resolveAirportId(route.destination)
      result        <- QuillSqlState.refineUniqueViolation(
                         ctx
                           .run(quote {
                             querySchema[RouteRow]("routes").insert(
                               _.originAirportId      -> lift(originId),
                               _.destinationAirportId -> lift(destinationId),
                               _.distanceKm           -> lift(route.distanceKm)
                             )
                           })
                           .as(route)
                       )(DomainError.RouteAlreadyExists(route.origin.value, route.destination.value))
    } yield result

  override def update(route: Route): IO[DomainError, Route] =
    for {
      originId      <- resolveAirportId(route.origin)
      destinationId <- resolveAirportId(route.destination)
      result        <- QuillSqlState.refineZeroRows(
                         ctx.run(quote {
                           querySchema[RouteRow]("routes")
                             .filter(r =>
                               r.originAirportId == lift(originId) && r.destinationAirportId == lift(destinationId)
                             )
                             .update(_.distanceKm -> lift(route.distanceKm))
                         })
                       )(DomainError.RouteNotFound(route.origin.value, route.destination.value), route)
    } yield result

  override def delete(origin: IataCode, destination: IataCode): IO[DomainError, Unit] =
    for {
      originId      <- resolveAirportId(origin)
      destinationId <- resolveAirportId(destination)
      result        <- QuillSqlState.refineZeroRows(
                         ctx.run(quote {
                           querySchema[RouteRow]("routes")
                             .filter(r =>
                               r.originAirportId == lift(originId) && r.destinationAirportId == lift(destinationId)
                             )
                             .delete
                         })
                       )(DomainError.RouteNotFound(origin.value, destination.value), ())
    } yield result
}

object QuillRouteRepository {
  val layer: URLayer[DataSource, RouteRepository] =
    ZLayer.fromFunction(new QuillRouteRepository(_))
}
