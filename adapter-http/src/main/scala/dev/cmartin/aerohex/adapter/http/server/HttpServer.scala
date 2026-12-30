package dev.cmartin.aerohex.adapter.http.server

import dev.cmartin.aerohex.adapter.http.ApiSpec
import dev.cmartin.aerohex.adapter.http.aircraft.AircraftRoutes
import dev.cmartin.aerohex.adapter.http.airline.AirlineRoutes
import dev.cmartin.aerohex.adapter.http.airport.AirportRoutes
import dev.cmartin.aerohex.adapter.http.auth.AuthRoutes
import dev.cmartin.aerohex.adapter.http.country.CountryRoutes
import dev.cmartin.aerohex.adapter.http.error.HttpErrorResponse
import dev.cmartin.aerohex.adapter.http.flight.{FlightInstanceRoutes, FlightRoutes}
import dev.cmartin.aerohex.adapter.http.health.HealthRoutes
import dev.cmartin.aerohex.adapter.http.middleware.TraceIdMiddleware
import dev.cmartin.aerohex.adapter.http.route.RouteRoutes
import sttp.tapir.json.circe.*
import sttp.tapir.server.model.ValuedEndpointOutput
import sttp.tapir.server.ziohttp.{ZioHttpInterpreter, ZioHttpServerOptions}
import sttp.tapir.swagger.bundle.SwaggerInterpreter
import sttp.tapir.ztapir.ZServerEndpoint
import zio.*
import zio.http.{Response, Routes, Server}

object HttpServer {

  type AppRoutes =
    CountryRoutes & AirportRoutes & AirlineRoutes & RouteRoutes &
      AircraftRoutes & FlightRoutes & FlightInstanceRoutes & HealthRoutes & AuthRoutes

  // Tapir answers some requests by itself (failed validation, malformed body, missing token, wrong
  // method, unexpected failure), in plain text by default. This gives them the same body as the
  // errors that come from the endpoints, so clients have one error format to parse.
  private val serverOptions: ZioHttpServerOptions[Any] =
    ZioHttpServerOptions.customiseInterceptors
      .defaultHandlers(message =>
        ValuedEndpointOutput(jsonBody[HttpErrorResponse], HttpErrorResponse(message, List(message)))
      )
      .options

  private[server] def toRoutes(endpoints: List[ZServerEndpoint[Any, Any]]): Routes[Any, Response] =
    (ZioHttpInterpreter(serverOptions).toHttp(endpoints) @@ TraceIdMiddleware.live).handleError(identity)

  val serve: ZIO[AppRoutes, Throwable, Nothing] =
    for {
      countries       <- ZIO.service[CountryRoutes]
      airports        <- ZIO.service[AirportRoutes]
      airlines        <- ZIO.service[AirlineRoutes]
      routes          <- ZIO.service[RouteRoutes]
      aircraft        <- ZIO.service[AircraftRoutes]
      flights         <- ZIO.service[FlightRoutes]
      flightInstances <- ZIO.service[FlightInstanceRoutes]
      health          <- ZIO.service[HealthRoutes]
      auth            <- ZIO.service[AuthRoutes]
      business         = countries.serverEndpoints ++
                           airports.serverEndpoints ++
                           airlines.serverEndpoints ++
                           routes.serverEndpoints ++
                           aircraft.serverEndpoints ++
                           flights.serverEndpoints ++
                           flightInstances.serverEndpoints ++
                           health.serverEndpoints ++
                           auth.serverEndpoints
      swagger          = SwaggerInterpreter(customiseDocsModel = _.tags(ApiSpec.topLevelTags))
                           .fromServerEndpoints[Task](business, ApiSpec.info)
      port            <- ZIO.config(HttpConfig.config).map(_.port)
      _               <- ZIO.logInfo(s"HTTP server starting on port $port")
      result          <- Server
                           .serve(toRoutes(business ++ swagger))
                           .provide(Server.defaultWithPort(port))
    } yield result
}
