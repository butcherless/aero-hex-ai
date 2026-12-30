package dev.cmartin.aerohex.adapter.http.server

import dev.cmartin.aerohex.adapter.http.country.CountryRoutes
import dev.cmartin.aerohex.adapter.http.error.HttpErrorResponse
import dev.cmartin.aerohex.adapter.http.support.AuthTestFixtures
import dev.cmartin.aerohex.domain.country.*
import dev.cmartin.aerohex.domain.error.DomainError
import dev.cmartin.aerohex.shared.Pagination
import io.circe.parser.decode
import zio.*
import zio.http.*
import zio.test.*

// The errors Tapir answers by itself, before (or instead of) any endpoint logic. The
// XxxEndpointsSpecs run on a stub interpreter with its own options, so only here do requests go
// through the routes the server really serves.
object HttpServerErrorsSpec extends ZIOSpecDefault with AuthTestFixtures:

  private val find: FindCountryUseCase = new FindCountryUseCase:
    def findByCode(code: CountryCode): IO[DomainError, Country]    = ZIO.die(new RuntimeException("secret detail"))
    def findAll(p: Pagination): UIO[List[Country]]                 = ZIO.succeed(Nil)
    def findAllUnbounded: UIO[List[Country]]                       = ZIO.succeed(Nil)
    def searchByName(q: String, p: Pagination): UIO[List[Country]] = ZIO.succeed(Nil)

  private val routes = HttpServer.toRoutes(
    new CountryRoutes(
      find,
      command => ZIO.succeed(Country(command.code, command.name)),
      command => ZIO.succeed(Country(command.code, command.name)),
      _ => ZIO.unit,
      validToken
    ).serverEndpoints
  )

  private val countries = "/api/v1/countries"

  private def send(request: Request, authenticated: Boolean = true): UIO[(Response, Option[HttpErrorResponse])] =
    ZIO.scoped {
      for
        response <- routes.runZIO(if authenticated then request.addHeader("Authorization", "Bearer t") else request)
        body     <- response.body.asString.orDie
      yield (response, decode[HttpErrorResponse](body).toOption)
    }

  private def isJson(response: Response): Boolean =
    response.header(Header.ContentType).exists(_.mediaType == MediaType.application.json)

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("HttpServer: errors answered by Tapir are HttpErrorResponse JSON too")(
      test("an invalid path parameter (400)") {
        for (response, error) <- send(Request.get(s"$countries/E1"))
        yield assertTrue(
          response.status == Status.BadRequest,
          isJson(response),
          error.exists(e => e.message.contains("path parameter code") && e.errors == List(e.message))
        )
      },
      test("an invalid query parameter (400)") {
        for (response, error) <- send(Request.get(url"/api/v1/countries?pageSize=0"))
        yield assertTrue(response.status == Status.BadRequest, isJson(response), error.isDefined)
      },
      test("a malformed body (400)") {
        for (response, error) <- send(Request.post(countries, Body.fromString("{not json")))
        yield assertTrue(response.status == Status.BadRequest, isJson(response), error.isDefined)
      },
      test("a missing token (401), still with its WWW-Authenticate challenge") {
        for (response, error) <- send(Request.get(countries), authenticated = false)
        yield assertTrue(
          response.status == Status.Unauthorized,
          isJson(response),
          error.isDefined,
          response.rawHeader("WWW-Authenticate").contains("Bearer")
        )
      },
      test("a method the path doesn't have (405)") {
        for (response, error) <- send(Request(method = Method.PATCH, url = URL(Path(countries))))
        yield assertTrue(response.status == Status.MethodNotAllowed, isJson(response), error.isDefined)
      },
      test("a path that doesn't exist (404), at any depth") {
        for results <- ZIO.foreach(List("/", "/nope", "/api/v1/nope", s"$countries/ES/nope"))(p => send(Request.get(p)))
        yield assertTrue(results.forall { (response, error) =>
          response.status == Status.NotFound && isJson(response) && error.isDefined
        })
      },
      test("an unexpected failure (500), without leaking its cause") {
        for (response, error) <- send(Request.get(s"$countries/ES"))
        yield assertTrue(
          response.status == Status.InternalServerError,
          isJson(response),
          error.exists(!_.message.contains("secret"))
        )
      }
    )
