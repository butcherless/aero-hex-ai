object Versions {
  val scala3         = "3.9.0"
  val zio            = "2.1.28"
  val zioPrelude     = "1.0.0-RC49" // no GA release yet
  val zioHttp        = "3.12.0"
  val tapir          = "1.14.5"
  val zioKafka       = "4.2.0"
  val zioNio         = "2.0.2"
  val scalaCsv       = "2.0.0"
  val flyway         = "13.15.0"
  val postgresql     = "42.7.15"
  val hikaricp       = "7.1.0"
  val circe          = "0.14.17"
  val zioLogging     = "2.5.5"
  val zioConfig      = "4.1.3"
  val logback        = "1.6.10"
  val sttpClient4    = "4.1.6"
  val protoQuill     = "4.8.6"
  val testcontainers = "2.0.5"
  val jwtScala       = "12.0.1"
  val password4j     = "1.8.4"

  // Overrides of zio-kafka's transitive dependencies for known vulnerabilities. Remove them when
  // kafka-clients brings these versions or newer ones.
  val lz4Java    = "1.15.0"    // GHSA-mcr4-qmvw-px4g, GHSA-gm45-99xc-r7wv, GHSA-343h-94h5-c4wr
  val snappyJava = "1.1.10.12" // GHSA-gwq9-9ffj-mvrv, GHSA-q233-g92q-qxp6, GHSA-xqrx-qh46-34m7

  // jwt-circe brings jawn-parser 1.6.0 (AsyncParser quadratic effort, unbounded nesting depth).
  // 1.8.0 is what the other modules, and so the shipped jar, already resolve.
  val jawn = "1.8.0"
}
