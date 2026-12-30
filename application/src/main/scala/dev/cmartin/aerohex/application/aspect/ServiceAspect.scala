package dev.cmartin.aerohex.application.aspect

import zio.{Trace, ZIO, ZIOAspect}

object ServiceAspect:

  // Labels and errors carry client input (a username, a search text...), and a line break in it would
  // forge a log entry. Escaping rather than removing keeps what was really sent visible.
  private def singleLine(text: String): String =
    text.flatMap { c =>
      if c.isControl || c == '\u2028' || c == '\u2029' then f"\\u${c.toInt}%04x" else c.toString
    }

  def logged(label: String): ZIOAspect[Nothing, Any, Nothing, Any, Nothing, Any] =
    new ZIOAspect[Nothing, Any, Nothing, Any, Nothing, Any]:
      override def apply[R, E, A](zio: ZIO[R, E, A])(implicit trace: Trace): ZIO[R, E, A] =
        val safeLabel = singleLine(label)
        ZIO.logDebug(s"$safeLabel - started") *>
          zio
            .tap(_ => ZIO.logDebug(s"$safeLabel - completed"))
            .tapError(e => ZIO.logDebug(s"$safeLabel - failed: ${singleLine(e.toString)}"))
