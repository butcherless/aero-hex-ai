import Dependencies.*

addCommandAlias("xdup", "dependencyUpdates")
addCommandAlias("integrationTest", "integrationTests/test")
addCommandAlias("fmt", "scalafmtAll")
addCommandAlias("fmtCheck", "scalafmtCheckAll")

// Reload the build automatically when project/*.scala or build.sbt change, instead of
// just warning and requiring a manual `reload`.
Global / onChangedBuildSource := ReloadOnSourceChanges

// quill-jdbc-zio pulls zio-schema-json → zio-json 0.9.1 while zio-kafka/http want 0.7.1.
// Declare always-compatible so SBT silently selects the higher version.
ThisBuild / libraryDependencySchemes += "dev.zio" %% "zio-json" % "always"

ThisBuild / organization  := "dev.cmartin.aerohex"
ThisBuild / scalaVersion  := Versions.scala3  // 3.9.0 LTS
ThisBuild / version       := "0.1.0-SNAPSHOT"

ThisBuild / scalacOptions := Seq(
  "-encoding", "utf8",
  "-deprecation",
  "-feature",
  "-unchecked",
  "-Wunused:all",
  "-Wvalue-discard",
  "-Wnonunit-statement",
  // Scala 3.9.0's bundled scoverage stopped instrumenting value initializers above a 3000-tree-node
  // threshold (scala/scala3#25629) and warns once per skipped one. The only things over the limit
  // here are the auto-derived Tapir `Schema.derived[...]` givens in adapter-http's *Dto files —
  // generated builders where line coverage carries no signal. Silence the noise; instrumentation
  // of real logic is unaffected.
  "-Wconf:msg=Skipping coverage instrumentation for large value initializer:s"
)

ThisBuild / testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework")
ThisBuild / libraryDependencies ++= commonTest

// coverageDataDir outside target/ so sbt clean never deletes the statement catalog
//
// coverageEnabled defaults to true (unchanged local/CI test behavior) but can be forced off with
// `-Dcoverage=false` — needed for `bootstrap/assembly`: coverageEnabled is set at *project* scope
// here, which wins over the session-level `coverageOff` command's ThisBuild-scoped override under
// sbt's scope-delegation rules, so `coverageOff` alone cannot produce an uninstrumented assembly.
// Left instrumented, every business-logic call site is rewritten to call
// `scala.runtime.coverage.Invoker.invoked(...)` with this build machine's absolute
// `.coverage-data` path hardcoded into the bytecode — never appropriate for a shipped artifact.
// (Unrelated: the assembly also bundles the ~34 MB scala3-compiler artifact regardless of this
// setting — that's zio-http's own compiler-plugin dependency, excluded separately below.)
val coverageSettings: Seq[Setting[?]] = Seq(
  coverageEnabled := sys.props.get("coverage").forall(_.toBoolean),
  coverageDataDir := baseDirectory.value / ".coverage-data",
  // No build-wide gate yet — flip coverageFailOnMinimum to true once the current
  // baseline is measured with `sbt coverageAggregate` (thresholds below are a
  // starting guess, not a measured floor).
  coverageFailOnMinimum      := false,
  coverageMinimumStmtTotal   := 70,
  coverageMinimumBranchTotal := 60
)

def instrumented(p: Project): Project =
  p.settings(coverageSettings*).disablePlugins(AssemblyPlugin)

// Shared by every project that assembles a runnable fat jar (bootstrap, masterDataSync) — both
// pull in zio-http/quill-jdbc-zio, the libraries whose duplicate-file merge conflicts and
// unroll-plugin scala3-compiler bloat these settings exist to work around.
val assemblySettings: Seq[Setting[?]] = Seq(
  // zio-http depends on com.lihaoyi:unroll-plugin (a Scala 3 compiler plugin it uses on its own
  // source, confirmed via `sbt bootstrap/dependencyTree`), which transitively drags in the full
  // scala3-compiler artifact (~34 MB) onto the runtime classpath — needed only to compile
  // zio-http itself, already done when it was published; never needed to run this app. Drop it
  // from the assembled jar specifically; it stays on the compile classpath.
  //
  // The same unroll-plugin dependency also drags in com.lihaoyi:unroll-annotation, which carries
  // `scala.annotation.unroll`. As of Scala 3.9.0 the standard library bundles that same class
  // (scala-library-3.9.0.jar → scala/annotation/unroll.{class,tasty}), so the two collide with
  // different bytes and break the assembly dedupe. The stdlib copy is authoritative at runtime;
  // drop the standalone jar from the fat jar only — it stays on the compile classpath.
  assembly / assemblyExcludedJars := {
    val cp = (assembly / fullClasspath).value
    cp.filter { entry =>
      val n = entry.data.getName
      n.startsWith("scala3-compiler") || n.startsWith("unroll-annotation")
    }
  },
  assembly / assemblyMergeStrategy := {
    case PathList("module-info.class")                             => MergeStrategy.discard
    case PathList("META-INF", "versions", _, "module-info.class") => MergeStrategy.discard
    case PathList("META-INF", "services", _*)                     => MergeStrategy.concat
    case PathList("META-INF", "resources", _*)                    => MergeStrategy.first
    case PathList("META-INF", "maven", "org.webjars", _*)         => MergeStrategy.first
    case PathList("META-INF", xs @ _*)                            => MergeStrategy.discard
    case PathList("org", "jline", _*)                             => MergeStrategy.first
    case PathList("scala", "tools", _*)                           => MergeStrategy.first
    case PathList("io", "getquill", _*)                           => MergeStrategy.first
    case "compiler.properties"                                     => MergeStrategy.first
    case "deriving.conf"                                           => MergeStrategy.concat
    case "reference.conf"                                          => MergeStrategy.concat
    case x =>
      val old = (assembly / assemblyMergeStrategy).value
      old(x)
  }
)

// ─── Modules ────────────────────────────────────────────────────────────────

// Single source of truth for "modules aggregated at root". Also drives the local
// `mkdir -p .coverage-data/scoverage-data` recipe in the `coverage-report` skill via
// printCoverageProjects below — that task only prints each module's directory (not its id, which
// differs: persistenceQuill lives in infrastructure/persistence-quill); the skill's shell loop
// creates the data directories.
lazy val coverageProjects: Seq[Project] = Seq(
  sharedKernel,
  domain,
  application,
  persistenceQuill,
  messagingKafka,
  migration,
  adapterHttp,
  security,
  bootstrap
)

lazy val printCoverageProjects = taskKey[Unit](
  "Prints each coverageProjects module directory on its own line, for the local " +
    "mkdir -p .coverage-data/scoverage-data recipe of the coverage-report skill."
)

lazy val root = (project in file("."))
  .aggregate(coverageProjects.map(p => p: ProjectReference)*)
  .settings(
    name                     := "aero-hex-ai",
    publish / skip           := true,
    printCoverageProjects := coverageProjects.foreach(p => println(p.base))
  )
  .disablePlugins(AssemblyPlugin)

lazy val sharedKernel = instrumented(
  project
    .in(file("shared-kernel"))
    .settings(
      name := "shared-kernel",
      libraryDependencies ++= Seq(zio)
    )
)

lazy val domain = instrumented(
  project
    .in(file("domain"))
    .dependsOn(sharedKernel)
    .settings(
      name := "domain",
      libraryDependencies ++= Seq(zio, zioPrelude)
    )
)

lazy val application = instrumented(
  project
    .in(file("application"))
    .dependsOn(domain)
    .settings(
      name := "application",
      libraryDependencies ++= Seq(zio)
    )
)

lazy val persistenceQuill = instrumented(
  project
    .in(file("infrastructure/persistence-quill"))
    .dependsOn(domain)
    .settings(
      name := "persistence-quill",
      libraryDependencies ++= Seq(
        quillJdbcZio,
        postgresql,
        hikaricp
      )
    )
)

lazy val messagingKafka = instrumented(
  project
    .in(file("infrastructure/messaging-kafka"))
    .dependsOn(domain)
    .settings(
      name := "messaging-kafka",
      libraryDependencies ++= Seq(
        zioKafka,
        circeCore,
        circeGeneric,
        circeParser
      ),
      dependencyOverrides ++= kafkaOverrides
    )
)

// JWT issuance/validation + password hashing (TokenService/PasswordHasher port implementations).
// Depends only on domain, mirroring persistenceQuill/messagingKafka — see
// plans/security/login.md decision 3.
lazy val security = instrumented(
  project
    .in(file("infrastructure/security"))
    .dependsOn(domain)
    .settings(
      name := "security",
      libraryDependencies ++= Seq(jwtCirce, password4j),
      dependencyOverrides ++= jwtOverrides
    )
)

lazy val migration = instrumented(
  project
    .in(file("infrastructure/migration"))
    .settings(
      name := "migration",
      libraryDependencies ++= Seq(
        flywayCore,
        flywayPostgres,
        postgresql,
        zio
      )
    )
)

lazy val adapterHttp = instrumented(
  project
    .in(file("adapter-http"))
    .dependsOn(domain, application)
    .settings(
      name := "adapter-http",
      libraryDependencies ++= Seq(
        tapirCore,
        tapirZioHttp,
        tapirJsonCirce,
        tapirSwaggerUi,
        zioHttp,
        circeCore,
        circeGeneric,
        circeParser,
        tapirStubServer,
        sttpClientZio,
        sttpClientCirce
      )
    )
)

lazy val bootstrap = project
  .in(file("bootstrap"))
  .dependsOn(domain, application, adapterHttp, persistenceQuill, migration, security)
  .settings(
    name := "bootstrap",
    libraryDependencies ++= Seq(
      zio,
      zioLogging,
      zioLoggingSlf4j,
      zioConfigTypesafe,
      logback
    ),
    Compile / mainClass  := Some("dev.cmartin.aerohex.bootstrap.Main"),
    assembly / mainClass := Some("dev.cmartin.aerohex.bootstrap.OpenApiGenerator")
  )
  .settings(assemblySettings*)
  .settings(coverageSettings*)

// Opt-in integration tests against a real Postgres (Testcontainers). Deliberately NOT
// added to `root`'s .aggregate(...) below, so `sbt compile`, `sbt "testOnly *"`, and
// `sbt coverageAggregate` at the root never reach it — see
// plans/add-persistence-integration-tests.md. Invoke directly with
// `sbt integrationTests/test` or the `integrationTest` alias.
lazy val integrationTests = project
  .in(file("infrastructure/integration-tests"))
  .dependsOn(migration, persistenceQuill)
  .settings(
    name           := "integration-tests",
    publish / skip := true,
    Test / fork    := true,
    // Testcontainers 1.21.x's Docker environment probe falls back to a hardcoded API
    // version (1.32) when none is negotiated; recent Docker Desktop releases reject
    // that as below their MinAPIVersion (400 Bad Request), so container startup fails
    // with a misleading "Could not find a valid Docker environment". Pinning a modern
    // api.version sidesteps the probe's stale default.
    Test / javaOptions += "-Dapi.version=1.41",
    libraryDependencies ++= Seq(testcontainersCore, testcontainersPostgres, logback % Test)
  )
  .disablePlugins(AssemblyPlugin)

// Standalone entry point for the master-data sync tool (docs/todo/master-data/analysis.md).
// Depends on domain (CountryCode/CreateCountryCommand/DomainError, CountryCsvParser.toCommand),
// application (CreateCountryService/UpdateCountryService/DeleteCountryService/FindCountryService,
// CountrySync), and persistenceQuill (QuillDataSourceLayer/QuillCountryRepository, Main's real
// wiring) — no new libraryDependencies needed for any of the three: Quill/Postgres JDBC/HikariCP all
// arrive transitively through persistenceQuill, the same convention already noted for bootstrap.
// CSV parsing for Airport/Airline (needing scala-csv, per the analysis doc's §3.1/§4.2) lands in a
// later increment. Deliberately NOT in root's .aggregate(...) / coverageProjects — same rationale as
// integrationTests: a cron-triggered, externally-invoked lifecycle, not "always compiled/tested with
// the HTTP server". sbt-assembly stays enabled (like bootstrap) since this needs a runnable fat jar
// for eventual OS-cron use.
lazy val masterDataSync = project
  .in(file("infrastructure/master-data-sync"))
  .dependsOn(domain, application, persistenceQuill)
  .settings(
    name := "master-data-sync",
    libraryDependencies ++= Seq(
      zio,
      zioNio,
      zioHttp,
      zioStreams,
      scalaCsv,
      zioLogging,
      zioLoggingSlf4j,
      logback
    ),
    Compile / mainClass := Some("dev.cmartin.aerohex.infrastructure.masterdata.Main")
  )
  .settings(assemblySettings*)
  .settings(coverageSettings*)
