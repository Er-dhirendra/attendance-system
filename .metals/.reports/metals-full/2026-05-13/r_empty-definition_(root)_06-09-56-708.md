error id: file://<WORKSPACE>/src/main/scala/com/attendance/Main.scala:make.
file://<WORKSPACE>/src/main/scala/com/attendance/Main.scala
empty definition using pc, found symbol in pc: make.
empty definition using semanticdb
empty definition using fallback
non-local guesses:
	 -com/attendance/domain/Producer.make.
	 -com/attendance/domain/Producer.make#
	 -com/attendance/domain/Producer.make().
	 -com/attendance/repository/Producer.make.
	 -com/attendance/repository/Producer.make#
	 -com/attendance/repository/Producer.make().
	 -com/attendance/service/Producer.make.
	 -com/attendance/service/Producer.make#
	 -com/attendance/service/Producer.make().
	 -zio/Producer.make.
	 -zio/Producer.make#
	 -zio/Producer.make().
	 -zio/http/Producer.make.
	 -zio/http/Producer.make#
	 -zio/http/Producer.make().
	 -Producer.make.
	 -Producer.make#
	 -Producer.make().
	 -scala/Predef.Producer.make.
	 -scala/Predef.Producer.make#
	 -scala/Predef.Producer.make().
offset: 5029
uri: file://<WORKSPACE>/src/main/scala/com/attendance/Main.scala
text:
```scala
package com.attendance

import com.attendance.api.AttendanceRoutes
import com.attendance.domain.*
import com.attendance.kafka.KafkaAttendanceEventPublisher
import com.attendance.repository.*
import com.attendance.service.*
import zio.*
import zio.http.*
import zio.logging.backend.SLF4J

import java.time.{LocalDate, LocalTime, DayOfWeek}

object Main extends ZIOAppDefault {

  override val bootstrap: ZLayer[ZIOAppArgs, Any, Any] =
    Runtime.removeDefaultLoggers >>> SLF4J.slf4j

  // ── Seed Data — pre-load shifts and demo employees ──────
  private def seedData: ZIO[
    ShiftRepository & EmployeeRepository,
    AttendanceError,
    Unit
  ] =
    for {
      shiftRepo <- ZIO.service[ShiftRepository]
      empRepo <- ZIO.service[EmployeeRepository]

      // Create standard shifts
      morningShift = Shift(
        id = ShiftId(
          java.util.UUID.fromString("aaaa0000-0000-0000-0000-000000000001")
        ),
        name = "Morning",
        startTime = LocalTime.of(9, 0),
        endTime = LocalTime.of(18, 0),
        graceMinutes = 15,
        workingDays = Set(
          DayOfWeek.MONDAY,
          DayOfWeek.TUESDAY,
          DayOfWeek.WEDNESDAY,
          DayOfWeek.THURSDAY,
          DayOfWeek.FRIDAY
        )
      )
      nightShift = Shift(
        id = ShiftId(
          java.util.UUID.fromString("aaaa0000-0000-0000-0000-000000000002")
        ),
        name = "Night",
        startTime = LocalTime.of(21, 0),
        endTime = LocalTime.of(6, 0),
        graceMinutes = 15,
        workingDays = Set(
          DayOfWeek.MONDAY,
          DayOfWeek.TUESDAY,
          DayOfWeek.WEDNESDAY,
          DayOfWeek.THURSDAY,
          DayOfWeek.FRIDAY
        )
      )
      flexShift = Shift(
        id = ShiftId(
          java.util.UUID.fromString("aaaa0000-0000-0000-0000-000000000003")
        ),
        name = "Flexible",
        startTime = LocalTime.of(8, 0),
        endTime = LocalTime.of(20, 0),
        graceMinutes = 60,
        workingDays = Set(
          DayOfWeek.MONDAY,
          DayOfWeek.TUESDAY,
          DayOfWeek.WEDNESDAY,
          DayOfWeek.THURSDAY,
          DayOfWeek.FRIDAY
        ),
        isFlexible = true
      )
      _ <- shiftRepo.save(morningShift)
      _ <- shiftRepo.save(nightShift)
      _ <- shiftRepo.save(flexShift)

      // Create demo employees
      emp1 = Employee(
        id = EmployeeId(
          java.util.UUID.fromString("bbbb0000-0000-0000-0000-000000000001")
        ),
        employeeCode = "EMP-001",
        name = "Dhirendra Kumar Kashyap",
        email = "dhirendra@company.com",
        department = Department.Engineering,
        designation = "Lead Software Engineer",
        employmentType = EmploymentType.FullTime,
        shiftId = morningShift.id,
        biometricId = BiometricId("BIO-EMP001"),
        joiningDate = LocalDate.of(2020, 1, 15),
        baseSalary = BigDecimal(150000)
      )
      emp2 = Employee(
        id = EmployeeId(
          java.util.UUID.fromString("bbbb0000-0000-0000-0000-000000000002")
        ),
        employeeCode = "EMP-002",
        name = "Priya Sharma",
        email = "priya@company.com",
        department = Department.HR,
        designation = "HR Manager",
        employmentType = EmploymentType.FullTime,
        shiftId = morningShift.id,
        biometricId = BiometricId("BIO-EMP002"),
        joiningDate = LocalDate.of(2019, 6, 1),
        baseSalary = BigDecimal(120000)
      )
      emp3 = Employee(
        id = EmployeeId(
          java.util.UUID.fromString("bbbb0000-0000-0000-0000-000000000003")
        ),
        employeeCode = "EMP-003",
        name = "Rahul Verma",
        email = "rahul@company.com",
        department = Department.Engineering,
        designation = "Senior Developer",
        employmentType = EmploymentType.FullTime,
        shiftId = flexShift.id,
        biometricId = BiometricId("BIO-EMP003"),
        joiningDate = LocalDate.of(2021, 3, 10),
        baseSalary = BigDecimal(100000)
      )
      _ <- empRepo.save(emp1)
      _ <- empRepo.save(emp2)
      _ <- empRepo.save(emp3)
      _ <- ZIO.logInfo("Seed data loaded: 3 shifts, 3 employees")
    } yield ()

  // ── EOD Scheduler — mark absents at 23:55 daily ─────────
  private def eodScheduler: ZIO[AttendanceService, Nothing, Unit] =
    for {
      _ <- ZIO.logInfo(
        "🕐 Starting EOD scheduler (marks absents daily at 23:55)"
      )
      _ <- (for {
        now <- Clock.localDateTime
        // Run at 23:55 each day
        _ <-
          if now.getHour == 23 && now.getMinute == 55 then
            ZIO
              .serviceWithZIO[AttendanceService](_.markAbsents(now.toLocalDate))
              .tapError(e => ZIO.logError(s"EOD job failed: $e"))
              .ignore
          else ZIO.unit
      } yield ()).repeat(Schedule.fixed(1.minute)).fork
    } yield ()
    // ── Kafka Producer Layer ─────────────────────────────────
       val kafkaProducerLayer: ZLayer[Any, Throwable, Producer] =
        ZLayer.scoped {
          Producer.@@make(
            ProducerSettings(
              List(sys.env.getOrElse("KAFKA_BOOTSTRAP", "localhost:9092"))
            )
          )
        }

  override def run: ZIO[ZIOAppArgs & Scope, Any, Any] = {
    val app = for {
      _ <- ZIO.logInfo("🚀 Starting Attendance Management System...")
      _ <- seedData
      _ <- eodScheduler

      port = sys.env.getOrElse("HTTP_PORT", "8080").toInt
      host = sys.env.getOrElse("HTTP_HOST", "0.0.0.0")

      _ <- ZIO.logInfo(s"📡 Server starting on http://$host:$port")
      _ <- ZIO.logInfo("📋 Demo employees loaded:")
      _ <- ZIO.logInfo("   EMP-001 | Dhirendra | BIO-EMP001 | Morning shift")
      _ <- ZIO.logInfo("   EMP-002 | Priya     | BIO-EMP002 | Morning shift")
      _ <- ZIO.logInfo("   EMP-003 | Rahul     | BIO-EMP003 | Flex shift")
      _ <- ZIO.logInfo("")
      _ <- ZIO.logInfo(
        "🔗 Try: curl -X POST http://localhost:8080/api/v1/attendance/biometric"
      )
      _ <- ZIO.logInfo(
        """       -d '{"biometricId":"BIO-EMP001","deviceId":"GATE-1","location":"Main Gate"}'"""
      )

      _ <- Server.serve(
        (AttendanceRoutes.routes @@ Middleware.debug).toHttpApp
      )
    } yield ()

    app.provide(
      // ── HTTP Server ─────────────────────────────────────
      Server.defaultWithPort(8080),

      // ── Repositories (swap with Postgres for prod) ──────
      InMemoryEmployeeRepository.layer,
      InMemoryAttendanceRepository.layer,
      InMemoryShiftRepository.layer,
      InMemoryLeaveRepository.layer,

      // ── Kafka (swap with KafkaAttendanceEventPublisher) ──
      kafkaProducerLayer,
      KafkaAttendanceEventPublisher.layer,

      // ── Services ─────────────────────────────────────────
      AttendanceService.live,
      LeaveService.live,
      PayrollService.live
    )
  }
}

```


#### Short summary: 

empty definition using pc, found symbol in pc: make.
