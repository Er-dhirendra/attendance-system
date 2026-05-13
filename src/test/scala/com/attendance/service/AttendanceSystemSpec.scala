package com.attendance.service

import com.attendance.domain.*
import com.attendance.kafka.NoOpEventPublisher
import com.attendance.repository.*
import zio.*
import zio.test.*
import zio.test.Assertion.*

import java.time.{LocalDate, LocalTime, DayOfWeek, Instant}
import java.util.UUID

object AttendanceSystemSpec extends ZIOSpecDefault {

  // ── Shared test fixtures ──────────────────────────────────
  private val morningShift = Shift(
    id           = ShiftId(UUID.randomUUID()),
    name         = "Morning",
    startTime    = LocalTime.of(9, 0),
    endTime      = LocalTime.of(18, 0),
    graceMinutes = 15,
    workingDays  = Set(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                       DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
  )

  private def makeEmployee(shiftId: ShiftId = morningShift.id): Employee = Employee(
    id             = EmployeeId.generate(),
    employeeCode   = s"EMP-${UUID.randomUUID().toString.take(4)}",
    name           = "Test Employee",
    email          = "test@company.com",
    department     = Department.Engineering,
    designation    = "Engineer",
    employmentType = EmploymentType.FullTime,
    shiftId        = shiftId,
    biometricId    = BiometricId(s"BIO-${UUID.randomUUID().toString.take(6)}"),
    joiningDate    = LocalDate.of(2023, 1, 1),
    baseSalary     = BigDecimal(80000)
  )

  // ── Test layer ─────────────────────────────────────────────
  private val testLayer =
    InMemoryEmployeeRepository.layer ++
    InMemoryAttendanceRepository.layer ++
    InMemoryShiftRepository.layer ++
    InMemoryLeaveRepository.layer ++
    NoOpEventPublisher.layer >+>
    AttendanceService.live ++
    LeaveService.live ++
    PayrollService.live

  def spec = suite("Attendance Management System")(

    // ════════════════════════════════════════════════════════
    // DOMAIN TESTS — pure, no IO
    // ════════════════════════════════════════════════════════
    suite("Domain — Shift")(
      test("morning shift total hours should be 9") {
        assertTrue(morningShift.totalHours == 9.0)
      },
      test("flexible shift should have isFlexible = true") {
        val flex = morningShift.copy(isFlexible = true)
        assertTrue(flex.isFlexible)
      }
    ),

    suite("Domain — Employee")(
      test("new employee should be active by default") {
        val emp = makeEmployee()
        assertTrue(emp.isActive)
      }
    ),

    // ════════════════════════════════════════════════════════
    // ATTENDANCE SERVICE TESTS
    // ════════════════════════════════════════════════════════
    suite("AttendanceService")(

      test("checkIn: should create attendance record for active employee") {
        for {
          shiftRepo  <- ZIO.service[ShiftRepository]
          empRepo    <- ZIO.service[EmployeeRepository]
          svc        <- ZIO.service[AttendanceService]
          _          <- shiftRepo.save(morningShift)
          emp         = makeEmployee()
          _          <- empRepo.save(emp)
          record     <- svc.checkIn(emp.id, "GATE-1", "Main Gate")
        } yield assertTrue(
          record.employeeId  == emp.id,
          record.checkIn.isDefined,
          record.checkOut.isEmpty,
          record.date        == LocalDate.now()
        )
      },

      test("checkIn: should fail for inactive employee") {
        for {
          shiftRepo <- ZIO.service[ShiftRepository]
          empRepo   <- ZIO.service[EmployeeRepository]
          svc       <- ZIO.service[AttendanceService]
          _         <- shiftRepo.save(morningShift)
          emp        = makeEmployee().copy(isActive = false)
          _         <- empRepo.save(emp)
          result    <- svc.checkIn(emp.id, "GATE-1", "Main Gate").either
        } yield assertTrue(result.isLeft)
      },

      test("checkIn: should fail if already checked in today") {
        for {
          shiftRepo <- ZIO.service[ShiftRepository]
          empRepo   <- ZIO.service[EmployeeRepository]
          svc       <- ZIO.service[AttendanceService]
          _         <- shiftRepo.save(morningShift)
          emp        = makeEmployee()
          _         <- empRepo.save(emp)
          _         <- svc.checkIn(emp.id, "GATE-1", "Main Gate")
          result    <- svc.checkIn(emp.id, "GATE-1", "Main Gate").either
        } yield assertTrue(
          result == Left(AttendanceError.AlreadyCheckedIn(emp.id, LocalDate.now()))
        )
      },

      test("checkOut: should update working minutes") {
        for {
          shiftRepo  <- ZIO.service[ShiftRepository]
          empRepo    <- ZIO.service[EmployeeRepository]
          svc        <- ZIO.service[AttendanceService]
          _          <- shiftRepo.save(morningShift)
          emp         = makeEmployee()
          _          <- empRepo.save(emp)
          _          <- svc.checkIn(emp.id, "GATE-1", "Main Gate")
          record     <- svc.checkOut(emp.id, "GATE-1")
        } yield assertTrue(
          record.checkOut.isDefined,
          record.workingMinutes >= 0
        )
      },

      test("checkOut: should fail if not checked in") {
        for {
          shiftRepo <- ZIO.service[ShiftRepository]
          empRepo   <- ZIO.service[EmployeeRepository]
          svc       <- ZIO.service[AttendanceService]
          _         <- shiftRepo.save(morningShift)
          emp        = makeEmployee()
          _         <- empRepo.save(emp)
          result    <- svc.checkOut(emp.id, "GATE-1").either
        } yield assertTrue(result.isLeft)
      },

      test("checkInByBiometric: should find employee by biometric ID") {
        for {
          shiftRepo <- ZIO.service[ShiftRepository]
          empRepo   <- ZIO.service[EmployeeRepository]
          svc       <- ZIO.service[AttendanceService]
          _         <- shiftRepo.save(morningShift)
          emp        = makeEmployee()
          _         <- empRepo.save(emp)
          record    <- svc.checkInByBiometric(emp.biometricId, "GATE-1", "Main Gate")
        } yield assertTrue(record.employeeId == emp.id)
      },

      test("checkInByBiometric: should fail for unknown biometric") {
        for {
          svc    <- ZIO.service[AttendanceService]
          fakeBio = BiometricId("UNKNOWN-BIO")
          result <- svc.checkInByBiometric(fakeBio, "GATE-1", "Main Gate").either
        } yield assertTrue(result == Left(AttendanceError.BiometricNotLinked(fakeBio)))
      },

      test("getDailyReport: should count present/absent correctly") {
        for {
          shiftRepo  <- ZIO.service[ShiftRepository]
          empRepo    <- ZIO.service[EmployeeRepository]
          svc        <- ZIO.service[AttendanceService]
          _          <- shiftRepo.save(morningShift)
          emp1        = makeEmployee()
          emp2        = makeEmployee()
          emp3        = makeEmployee()
          _          <- empRepo.save(emp1)
          _          <- empRepo.save(emp2)
          _          <- empRepo.save(emp3)
          _          <- svc.checkIn(emp1.id, "GATE-1", "Main Gate")
          _          <- svc.checkIn(emp2.id, "GATE-1", "Main Gate")
          report     <- svc.getDailyReport(LocalDate.now())
        } yield assertTrue(
          report.present >= 2,
          report.totalEmployees >= 3
        )
      },

      test("markAbsents: should mark employees with no check-in as absent") {
        for {
          shiftRepo  <- ZIO.service[ShiftRepository]
          empRepo    <- ZIO.service[EmployeeRepository]
          svc        <- ZIO.service[AttendanceService]
          _          <- shiftRepo.save(morningShift)
          emp1        = makeEmployee()
          emp2        = makeEmployee()
          _          <- empRepo.save(emp1)
          _          <- empRepo.save(emp2)
          _          <- svc.checkIn(emp1.id, "GATE-1", "Main Gate") // only emp1 checks in
          count      <- svc.markAbsents(LocalDate.now())
        } yield assertTrue(count >= 1) // emp2 (and possibly emp3) should be absent
      }
    ),

    // ════════════════════════════════════════════════════════
    // LEAVE SERVICE TESTS
    // ════════════════════════════════════════════════════════
    suite("LeaveService")(

      test("applyLeave: should create pending leave request") {
        for {
          shiftRepo <- ZIO.service[ShiftRepository]
          empRepo   <- ZIO.service[EmployeeRepository]
          leaveSvc  <- ZIO.service[LeaveService]
          _         <- shiftRepo.save(morningShift)
          emp        = makeEmployee()
          _         <- empRepo.save(emp)
          from       = LocalDate.now().plusDays(5)
          to         = LocalDate.now().plusDays(7)
          leave     <- leaveSvc.applyLeave(emp.id, LeaveType.Casual, from, to, "Vacation")
        } yield assertTrue(
          leave.employeeId == emp.id,
          leave.status     == LeaveStatus.Pending,
          leave.leaveType  == LeaveType.Casual
        )
      },

      test("applyLeave: should reject invalid date range") {
        for {
          shiftRepo <- ZIO.service[ShiftRepository]
          empRepo   <- ZIO.service[EmployeeRepository]
          leaveSvc  <- ZIO.service[LeaveService]
          _         <- shiftRepo.save(morningShift)
          emp        = makeEmployee()
          _         <- empRepo.save(emp)
          result    <- leaveSvc.applyLeave(emp.id, LeaveType.Casual,
                         LocalDate.now().plusDays(10),
                         LocalDate.now().plusDays(5),   // to < from!
                         "Bad dates"
                       ).either
        } yield assertTrue(result.isLeft)
      },

      test("approveLeave: should update status to Approved") {
        for {
          shiftRepo <- ZIO.service[ShiftRepository]
          empRepo   <- ZIO.service[EmployeeRepository]
          leaveSvc  <- ZIO.service[LeaveService]
          _         <- shiftRepo.save(morningShift)
          mgr        = makeEmployee()
          emp        = makeEmployee()
          _         <- empRepo.save(mgr)
          _         <- empRepo.save(emp)
          leave     <- leaveSvc.applyLeave(emp.id, LeaveType.Casual,
                         LocalDate.now().plusDays(5),
                         LocalDate.now().plusDays(6),
                         "Medical"
                       )
          approved  <- leaveSvc.approveLeave(leave.id, mgr.id)
        } yield assertTrue(
          approved.status     == LeaveStatus.Approved,
          approved.approvedBy == Some(mgr.id)
        )
      },

      test("getLeaveBalance: should return remaining quota") {
        for {
          shiftRepo <- ZIO.service[ShiftRepository]
          empRepo   <- ZIO.service[EmployeeRepository]
          leaveSvc  <- ZIO.service[LeaveService]
          _         <- shiftRepo.save(morningShift)
          emp        = makeEmployee()
          _         <- empRepo.save(emp)
          balance   <- leaveSvc.getLeaveBalance(emp.id, LocalDate.now().getYear)
        } yield assertTrue(
          balance(LeaveType.Casual) == 12,
          balance(LeaveType.Sick)   == 12,
          balance(LeaveType.Earned) == 15
        )
      }
    ),

    // ════════════════════════════════════════════════════════
    // PAYROLL SERVICE TESTS
    // ════════════════════════════════════════════════════════
    suite("PayrollService")(

      test("generateSummary: should compute net pay correctly") {
        for {
          shiftRepo   <- ZIO.service[ShiftRepository]
          empRepo     <- ZIO.service[EmployeeRepository]
          attSvc      <- ZIO.service[AttendanceService]
          payrollSvc  <- ZIO.service[PayrollService]
          _           <- shiftRepo.save(morningShift)
          emp          = makeEmployee()
          _           <- empRepo.save(emp)
          _           <- attSvc.checkIn(emp.id, "GATE-1", "Main Gate")
          _           <- attSvc.checkOut(emp.id, "GATE-1")
          now          = LocalDate.now()
          summary     <- payrollSvc.generateSummary(emp.id, now.getMonthValue, now.getYear)
        } yield assertTrue(
          summary.employeeId   == emp.id,
          summary.netPay       > BigDecimal(0),
          summary.basePay      > BigDecimal(0),
          summary.presentDays  >= 1
        )
      },

      test("generateSummary: should fail for unknown employee") {
        for {
          payrollSvc <- ZIO.service[PayrollService]
          fakeId      = EmployeeId.generate()
          result     <- payrollSvc.generateSummary(fakeId, 1, 2025).either
        } yield assertTrue(result == Left(AttendanceError.EmployeeNotFound(fakeId)))
      }
    )

  ).provide(testLayer)
}
