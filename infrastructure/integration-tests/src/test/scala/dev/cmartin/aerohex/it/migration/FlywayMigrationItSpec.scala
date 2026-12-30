package dev.cmartin.aerohex.it.migration

import dev.cmartin.aerohex.infrastructure.migration.FlywayMigration
import dev.cmartin.aerohex.it.support.PostgresContainerSupport
import java.sql.{Connection, DriverManager}
import org.flywaydb.core.Flyway
import org.testcontainers.postgresql.PostgreSQLContainer
import zio.*
import zio.test.*

object FlywayMigrationItSpec extends ZIOSpecDefault {

  private def withConnection[A](container: PostgreSQLContainer)(use: Connection => A): Task[A] =
    ZIO.attemptBlocking {
      val conn = DriverManager.getConnection(container.getJdbcUrl, container.getUsername, container.getPassword)
      try use(conn)
      finally conn.close()
    }

  private def queryString(container: PostgreSQLContainer, sql: String): Task[String] =
    withConnection(container) { conn =>
      val rs = conn.createStatement().executeQuery(sql)
      rs.next()
      rs.getString(1)
    }

  private def execute(container: PostgreSQLContainer, sql: String): Task[Unit] =
    withConnection(container)(_.createStatement().execute(sql)).unit

  private def latestSchemaVersion(container: PostgreSQLContainer): Task[String] =
    queryString(container, "SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1")

  private def migrate(container: PostgreSQLContainer): Task[Unit] =
    FlywayMigration.migrate(container.getJdbcUrl, container.getUsername, container.getPassword)

  // Leaves the database as it was just before the given migration, to seed the data it will find.
  private def migrateUpTo(container: PostgreSQLContainer, version: String): Task[Unit] =
    ZIO.attemptBlocking {
      Flyway
        .configure()
        .dataSource(container.getJdbcUrl, container.getUsername, container.getPassword)
        .locations("classpath:db/migration")
        .target(version)
        .load()
        .migrate()
    }.unit

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("FlywayMigration")(
      test("applies all migrations up to V21 against a fresh container") {
        for
          container <- ZIO.service[PostgreSQLContainer]
          _         <- migrate(container)
          version   <- latestSchemaVersion(container)
        yield assertTrue(version == "21")
      },
      test("V21 uppercases the natural keys stored before codes were normalized") {
        for
          container <- ZIO.service[PostgreSQLContainer]
          _         <- migrateUpTo(container, "20")
          _         <- execute(
                         container,
                         """INSERT INTO countries (code, name) VALUES ('ES', 'Spain');
                           |INSERT INTO airports (iata_code, icao_code, name, city, country_id)
                           |  SELECT 'mad', 'lemd', 'Barajas', 'Madrid', id FROM countries;
                           |INSERT INTO airports (iata_code, icao_code, name, city, country_id)
                           |  SELECT 'TFN', 'GCXO', 'Norte', 'Tenerife', id FROM countries;
                           |INSERT INTO airlines (icao_code, name, country_id) SELECT 'ibe', 'Iberia', id FROM countries;
                           |INSERT INTO aircraft (registration, type_code, description, airline_id)
                           |  SELECT 'ec-mig', 'B788', 'Dreamliner', id FROM airlines;
                           |INSERT INTO flights (code, sched_departure, sched_arrival, origin_airport_id,
                           |                     destination_airport_id, airline_id)
                           |  SELECT 'ib1', '07:00', '08:00', o.id, d.id, l.id
                           |  FROM airports o, airports d, airlines l
                           |  WHERE o.iata_code = 'mad' AND d.iata_code = 'TFN';""".stripMargin
                       )
          _         <- migrate(container)
          keys      <- queryString(
                         container,
                         """SELECT concat_ws(',', p.iata_code, p.icao_code, l.icao_code, a.registration, f.code)
                           |FROM flights f
                           |JOIN airports p ON p.id = f.origin_airport_id
                           |JOIN airlines l ON l.id = f.airline_id
                           |JOIN aircraft a ON a.airline_id = l.id""".stripMargin
                       )
        yield assertTrue(keys == "MAD,LEMD,IBE,EC-MIG,IB1")
      },
      // Which of the two rows is right, and what to do with the data hanging from the other one, is
      // a decision for a person: the migration must stop rather than merge or drop either.
      test("V21 fails, changing nothing, when two stored keys differ only in case") {
        for
          container <- ZIO.service[PostgreSQLContainer]
          _         <- migrateUpTo(container, "20")
          _         <- execute(
                         container,
                         """INSERT INTO countries (code, name) VALUES ('ES', 'Spain');
                           |INSERT INTO airlines (icao_code, name, country_id) SELECT 'IBE', 'Iberia', id FROM countries;
                           |INSERT INTO airlines (icao_code, name, country_id) SELECT 'ibe', 'Iberia', id FROM countries;""".stripMargin
                       )
          result    <- migrate(container).either
          keys      <- queryString(container, "SELECT string_agg(icao_code, ',' ORDER BY id) FROM airlines")
        yield assertTrue(result.isLeft, keys == "IBE,ibe")
      }
      // A container per test: each one needs the schema at a different starting version.
    ).provideLayer(PostgresContainerSupport.containerLayer)
}
