ThisBuild / scalaVersion := "3.3.1"
ThisBuild / version := "1.0.0"
ThisBuild / organization := "com.attendance"

val ZIOVersion = "2.0.21"
val ZIOHttpVersion = "3.0.0-RC4"
val ZIOKafkaVersion = "2.7.4"
val ZIOJsonVersion = "0.6.2"
val ZIOLoggingV = "2.1.16"
val DoobieVersion = "1.0.0-RC4"
val FlywayVersion = "10.4.1"
val LogbackVersion = "1.4.14"

lazy val root = (project in file("."))
  .settings(
    name := "attendance-system",
    libraryDependencies ++= Seq(
      // ZIO Core
      "dev.zio" %% "zio" % ZIOVersion,
      "dev.zio" %% "zio-streams" % ZIOVersion,
      "dev.zio" %% "zio-json" % ZIOJsonVersion,
      "dev.zio" %% "zio-logging" % ZIOLoggingV,
      "dev.zio" %% "zio-logging-slf4j2" % ZIOLoggingV,
      "dev.zio" %% "zio-config" % "4.0.1",
      "dev.zio" %% "zio-config-typesafe" % "4.0.1",

      // ZIO HTTP
      "dev.zio" %% "zio-http" % ZIOHttpVersion,

      // ZIO Kafka
      "dev.zio" %% "zio-kafka" % ZIOKafkaVersion,

      // Database
      "org.tpolecat" %% "doobie-core" % DoobieVersion,
      "org.tpolecat" %% "doobie-postgres" % DoobieVersion,
      "org.tpolecat" %% "doobie-hikari" % DoobieVersion,
      "org.flywaydb" % "flyway-core" % FlywayVersion,
      "org.flywaydb" % "flyway-database-postgresql" % FlywayVersion,

      // Config & Logging
      "com.typesafe" % "config" % "1.4.3",
      "ch.qos.logback" % "logback-classic" % LogbackVersion,

      // Test
      "dev.zio" %% "zio-test" % ZIOVersion % Test,
      "dev.zio" %% "zio-test-sbt" % ZIOVersion % Test,
      "dev.zio" %% "zio-kafka-testkit" % ZIOKafkaVersion % Test
    ),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework"),
    scalacOptions ++= Seq("-deprecation", "-feature", "-Xfatal-warnings")
  )
enablePlugins(JavaAppPackaging)

Compile / mainClass := Some("com.attendance.Main")
