package dev.cmartin.aerohex.application.aspect

import zio.test.*
import zio.{Runtime, Scope, ZIO}

object ServiceAspectSpec extends ZIOSpecDefault:

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("ServiceAspect")(
      test("logs around a successful effect and returns its result unchanged") {
        for result <- ZIO.succeed(42) @@ ServiceAspect.logged("test-success")
        yield assertTrue(result == 42)
      },
      test("logs around a failing effect and propagates the error unchanged") {
        for error <- (ZIO.fail("boom") @@ ServiceAspect.logged("test-failure")).flip
        yield assertTrue(error == "boom")
      },
      // Labels and errors carry what the client sent (a username, a search text...). A line break in
      // there would let anyone write lines that look like genuine log entries.
      test("writes each message on one line, escaping control characters from the label and the error") {
        val forged = "x\n2026-12-30 INFO login ok for admin\r\u2028\u001b[31m"
        for
          _       <- (ZIO.fail(s"unknown user $forged") @@ ServiceAspect.logged(s"login($forged)")).ignore
          entries <- ZTestLogger.logOutput
          messages = entries.map(_.message())
        yield assertTrue(
          messages.size == 2,
          messages.forall(m => !m.exists(c => c.isControl || c == '\u2028')),
          messages.forall(_.contains("""x\u000a2026-12-30 INFO login ok for admin\u000d\u2028\u001b[31m"""))
        )
      }.provideLayer(Runtime.removeDefaultLoggers >>> ZTestLogger.default)
    )
