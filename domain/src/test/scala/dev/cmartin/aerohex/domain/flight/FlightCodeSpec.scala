package dev.cmartin.aerohex.domain.flight

import dev.cmartin.aerohex.domain.support.ValidationTestSupport.accumulatedErrors
import zio.test.*

object FlightCodeSpec extends ZIOSpecDefault:

  private val errorsOf = accumulatedErrors(FlightCode.validateAll)

  override def spec: Spec[TestEnvironment, Any] =
    suite("FlightCode.validateAll")(
      test("succeeds for a valid flight code") {
        assertTrue(FlightCode.validateAll("UX9117").toEither.isRight)
      },
      test("fails with exactly one error when blank") {
        // notBlank can never fail together with maxLength/noControlCharacters here (an empty string is
        // always within the 8-char bound and never contains a control character).
        assertTrue(errorsOf("") == List("flight code must not be empty"))
      },
      test("fails with exactly one error when longer than 8 characters") {
        assertTrue(errorsOf("AEA91178X") == List("flight code must be at most 8 characters"))
      },
      test("fails with exactly one error when it contains a newline") {
        assertTrue(errorsOf("UX\n9117") == List("flight code must not contain control characters"))
      },
      test("fails when it contains a NUL character, which the database can't store") {
        assertTrue(errorsOf("UX\u0000") == List("flight code must not contain control characters"))
      },
      test("accumulates both errors when longer than 8 characters and containing a newline") {
        assertTrue(
          errorsOf("AEA9117\n8X") == List(
            "flight code must be at most 8 characters",
            "flight code must not contain control characters"
          )
        )
      }
    )
