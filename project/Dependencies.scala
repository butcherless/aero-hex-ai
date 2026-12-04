import sbt.*

object Dependencies {

  // ZIO
  val zio        = "dev.zio" %% "zio"         % Versions.zio
  val zioPrelude = "dev.zio" %% "zio-prelude" % Versions.zioPrelude
  val zioStreams = "dev.zio" %% "zio-streams" % Versions.zio
  val zioNio     = "dev.zio" %% "zio-nio"     % Versions.zioNio

  // CSV parsing (Airport/Airline sources — Country parses via regex instead, see analysis doc §2.1)
  val scalaCsv   = "com.github.tototoshi" %% "scala-csv"    % Versions.scalaCsv
  val zioTest    = "dev.zio"              %% "zio-test"     % Versions.zio % Test
  val zioTestSbt = "dev.zio"              %% "zio-test-sbt" % Versions.zio % Test

  // ZIO HTTP + Tapir
  val zioHttp        = "dev.zio"                     %% "zio-http"                % Versions.zioHttp
  val tapirCore      = "com.softwaremill.sttp.tapir" %% "tapir-core"              % Versions.tapir
  val tapirZioHttp   = "com.softwaremill.sttp.tapir" %% "tapir-zio-http-server"   % Versions.tapir
  val tapirJsonCirce = "com.softwaremill.sttp.tapir" %% "tapir-json-circe"        % Versions.tapir
  val tapirSwaggerUi = "com.softwaremill.sttp.tapir" %% "tapir-swagger-ui-bundle" % Versions.tapir

  // ZIO Kafka
  val zioKafka = "dev.zio" %% "zio-kafka" % Versions.zioKafka

  // Transitive dependencies of zio-kafka forced for known vulnerabilities (dependencyOverrides)
  val kafkaOverrides: Seq[ModuleID] = Seq(
    "at.yawk.lz4"     % "lz4-java"    % Versions.lz4Java,
    "org.xerial.snappy" % "snappy-java" % Versions.snappyJava
  )

  // Transitive dependency of jwt-circe forced for known vulnerabilities (dependencyOverrides)
  val jwtOverrides: Seq[ModuleID] = Seq("org.typelevel" %% "jawn-parser" % Versions.jawn)

  // Flyway
  val flywayCore     = "org.flywaydb" % "flyway-core"                % Versions.flyway
  val flywayPostgres = "org.flywaydb" % "flyway-database-postgresql" % Versions.flyway

  // Database drivers / pool
  val postgresql = "org.postgresql" % "postgresql" % Versions.postgresql
  val hikaricp   = "com.zaxxer"     % "HikariCP"   % Versions.hikaricp

  // Circe JSON
  val circeCore    = "io.circe" %% "circe-core"    % Versions.circe
  val circeGeneric = "io.circe" %% "circe-generic" % Versions.circe
  val circeParser  = "io.circe" %% "circe-parser"  % Versions.circe

  // Logging
  val zioLogging      = "dev.zio"       %% "zio-logging"        % Versions.zioLogging
  val zioConfigTypesafe = "dev.zio" %% "zio-config-typesafe" % Versions.zioConfig
  val zioLoggingSlf4j = "dev.zio"       %% "zio-logging-slf4j"  % Versions.zioLogging
  val logback         = "ch.qos.logback" % "logback-classic"    % Versions.logback

  // Test — HTTP adapter
  val tapirStubServer = "com.softwaremill.sttp.tapir"   %% "tapir-sttp-stub4-server" % Versions.tapir       % Test
  val sttpClientZio   = "com.softwaremill.sttp.client4" %% "zio"                     % Versions.sttpClient4 % Test
  val sttpClientCirce = "com.softwaremill.sttp.client4" %% "circe"                   % Versions.sttpClient4 % Test

  // ProtoQuill (ZIO JDBC)
  val quillJdbcZio = "io.getquill" %% "quill-jdbc-zio" % Versions.protoQuill

  // JWT + password hashing (infrastructure/security)
  val jwtCirce = "com.github.jwt-scala" %% "jwt-circe" % Versions.jwtScala
  val password4j = "com.password4j" % "password4j" % Versions.password4j

  // Test — integration tests (real Postgres via Testcontainers)
  val testcontainersCore     = "org.testcontainers" % "testcontainers"            % Versions.testcontainers % Test
  val testcontainersPostgres = "org.testcontainers" % "testcontainers-postgresql" % Versions.testcontainers % Test

  val commonTest: Seq[ModuleID] = Seq(zioTest, zioTestSbt)
}
