error id: file://<WORKSPACE>/src/main/scala/com/attendance/api/Routes.scala:scala/Nothing#
file://<WORKSPACE>/src/main/scala/com/attendance/api/Routes.scala
empty definition using pc, found symbol in pc: scala/Nothing#
semanticdb not found
empty definition using fallback
non-local guesses:
	 -com/attendance/domain/Nothing#
	 -com/attendance/service/Nothing#
	 -zio/Nothing#
	 -zio/http/Nothing#
	 -zio/json/Nothing#
	 -Mappers.Nothing#
	 -Nothing#
	 -scala/Predef.Nothing#
offset: 8155
uri: file://<WORKSPACE>/src/main/scala/com/attendance/api/Routes.scala
text:
```scala
package com.attendance.api

import com.attendance.domain.*
import com.attendance.service.*
import zio.*
import zio.http.*
import zio.json.*
import java.time.{LocalDate, Instant}
import java.util.UUID
import com.attendance.repository.EmployeeRepository
import com.attendance.repository.ShiftRepository
// ─────────────────────────────────────────────────────────────
// JSON CODECS
// ─────────────────────────────────────────────────────────────
given JsonEncoder[UUID] = JsonEncoder.string.contramap(_.toString)
given JsonDecoder[UUID] = JsonDecoder.string.mapOrFail(s =>
  scala.util.Try(UUID.fromString(s)).toEither.left.map(_.getMessage)
)
given JsonEncoder[LocalDate] = JsonEncoder.string.contramap(_.toString)
given JsonDecoder[LocalDate] = JsonDecoder.string.mapOrFail(s =>
  scala.util.Try(LocalDate.parse(s)).toEither.left.map(_.getMessage)
)
given JsonEncoder[Instant] = JsonEncoder.string.contramap(_.toString)
given JsonEncoder[BigDecimal] = JsonEncoder.string.contramap(_.toString)

// ─────────────────────────────────────────────────────────────
// REQUEST / RESPONSE DTOs
// ─────────────────────────────────────────────────────────────

// Employee
case class CreateEmployeeReq(
    employeeCode: String,
    name: String,
    email: String,
    department: String,
    designation: String,
    employmentType: String,
    shiftId: String,
    biometricId: String,
    joiningDate: String,
    baseSalary: Double
) derives JsonDecoder

case class EmployeeResp(
    id: String,
    employeeCode: String,
    name: String,
    email: String,
    department: String,
    designation: String,
    employmentType: String,
    shiftId: String,
    biometricId: String,
    joiningDate: String,
    isActive: Boolean
) derives JsonEncoder

// Attendance
case class CheckInReq(deviceId: String, location: String) derives JsonDecoder
case class CheckOutReq(deviceId: String) derives JsonDecoder
case class BiometricScanReq(
    biometricId: String,
    deviceId: String,
    location: String
) derives JsonDecoder
case class OverrideReq(status: String, notes: String) derives JsonDecoder

case class AttendanceResp(
    id: String,
    employeeId: String,
    date: String,
    checkIn: Option[String],
    checkOut: Option[String],
    status: String,
    workingMinutes: Int,
    overtimeMinutes: Int,
    lateMinutes: Int,
    workingHours: Double,
    notes: String
) derives JsonEncoder

// Leave
case class ApplyLeaveReq(
    leaveType: String,
    fromDate: String,
    toDate: String,
    reason: String
) derives JsonDecoder
case class ApproveLeaveReq(approvedBy: String) derives JsonDecoder

case class LeaveResp(
    id: String,
    employeeId: String,
    leaveType: String,
    fromDate: String,
    toDate: String,
    reason: String,
    status: String,
    appliedAt: String
) derives JsonEncoder

// Shift
case class CreateShiftReq(
    name: String,
    startTime: String,
    endTime: String,
    graceMinutes: Int,
    workingDays: List[String],
    isFlexible: Boolean
) derives JsonDecoder

// Payroll
case class PayrollResp(
    employeeCode: String,
    employeeName: String,
    month: Int,
    year: Int,
    totalWorkingDays: Int,
    presentDays: Int,
    absentDays: Int,
    leaveDays: Int,
    lateDays: Int,
    totalHoursWorked: Double,
    overtimeHours: Double,
    expectedHours: Double,
    attendancePercent: Double,
    basePay: String,
    overtimePay: String,
    deductions: String,
    netPay: String
) derives JsonEncoder

// Report
case class DailyReportResp(
    date: String,
    totalEmployees: Int,
    present: Int,
    absent: Int,
    late: Int,
    onLeave: Int,
    halfDay: Int
) derives JsonEncoder

// Error
case class ErrResp(code: String, message: String) derives JsonEncoder

// ─────────────────────────────────────────────────────────────
// MAPPERS
// ─────────────────────────────────────────────────────────────
object Mappers {
  def toAttendanceResp(r: AttendanceRecord): AttendanceResp = AttendanceResp(
    id = r.id.show,
    employeeId = r.employeeId.show,
    date = r.date.toString,
    checkIn = r.checkIn.map(_.toString),
    checkOut = r.checkOut.map(_.toString),
    status = r.status.toString,
    workingMinutes = r.workingMinutes,
    overtimeMinutes = r.overtimeMinutes,
    lateMinutes = r.lateMinutes,
    workingHours = r.workingHours,
    notes = r.notes
  )

  def toLeaveResp(l: LeaveRequest): LeaveResp = LeaveResp(
    id = l.id.toString,
    employeeId = l.employeeId.show,
    leaveType = l.leaveType.toString,
    fromDate = l.fromDate.toString,
    toDate = l.toDate.toString,
    reason = l.reason,
    status = l.status.toString,
    appliedAt = l.appliedAt.toString
  )

  def toPayrollResp(p: PayrollSummary): PayrollResp = PayrollResp(
    employeeCode = p.employeeCode,
    employeeName = p.employeeName,
    month = p.month,
    year = p.year,
    totalWorkingDays = p.totalWorkingDays,
    presentDays = p.presentDays,
    absentDays = p.absentDays,
    leaveDays = p.leaveDays,
    lateDays = p.lateDays,
    totalHoursWorked = p.totalHoursWorked,
    overtimeHours = p.overtimeHours,
    expectedHours = p.expectedHours,
    attendancePercent = p.attendancePercent,
    basePay = p.basePay.setScale(2).toString,
    overtimePay = p.overtimePay.setScale(2).toString,
    deductions = p.deductions.setScale(2).toString,
    netPay = p.netPay.setScale(2).toString
  )

  def domainErrToHttp(e: AttendanceError): (Status, ErrResp) = e match {
    case AttendanceError.EmployeeNotFound(id) =>
      (
        Status.NotFound,
        ErrResp("EMPLOYEE_NOT_FOUND", s"Employee ${id.show} not found")
      )
    case AttendanceError.EmployeeNotActive(id) =>
      (
        Status.Forbidden,
        ErrResp("EMPLOYEE_NOT_ACTIVE", s"Employee ${id.show} is inactive")
      )
    case AttendanceError.AlreadyCheckedIn(id, d) =>
      (
        Status.Conflict,
        ErrResp("ALREADY_CHECKED_IN", s"Already checked in for $d")
      )
    case AttendanceError.NotCheckedIn(id, d) =>
      (
        Status.UnprocessableEntity,
        ErrResp("NOT_CHECKED_IN", s"No check-in found for $d")
      )
    case AttendanceError.AlreadyCheckedOut(id, d) =>
      (
        Status.Conflict,
        ErrResp("ALREADY_CHECKED_OUT", s"Already checked out for $d")
      )
    case AttendanceError.BiometricNotLinked(bid) =>
      (
        Status.NotFound,
        ErrResp(
          "BIOMETRIC_NOT_LINKED",
          s"Biometric ${bid.value} not registered"
        )
      )
    case AttendanceError.InvalidDateRange(f, t) =>
      (
        Status.BadRequest,
        ErrResp("INVALID_DATE_RANGE", s"$f must be before $t")
      )
    case AttendanceError.LeaveNotFound(id) =>
      (Status.NotFound, ErrResp("LEAVE_NOT_FOUND", s"Leave not found"))
    case AttendanceError.ShiftNotFound(id) =>
      (
        Status.NotFound,
        ErrResp("SHIFT_NOT_FOUND", s"Shift ${id.show} not found")
      )
    case AttendanceError.ValidationError(f, m) =>
      (Status.BadRequest, ErrResp("VALIDATION_ERROR", s"$f: $m"))
    case AttendanceError.Unauthorized(m) =>
      (Status.Unauthorized, ErrResp("UNAUTHORIZED", m))
    case AttendanceError.DatabaseError(e) =>
      (
        Status.InternalServerError,
        ErrResp("DATABASE_ERROR", "Internal database error")
      )
    case AttendanceError.KafkaError(e) =>
      (
        Status.InternalServerError,
        ErrResp("KAFKA_ERROR", "Event publish failed")
      )
  }
}

// ─────────────────────────────────────────────────────────────
// ROUTES
// ─────────────────────────────────────────────────────────────
object AttendanceRoutes {
  import Mappers.*

  type AppEnv = AttendanceService & LeaveService & PayrollService &
    EmployeeServiceApi & ShiftServiceApi

  private def ok[A: JsonEncoder](a: A) = Response.json(a.toJson)
  private def created[A: JsonEncoder](a: A) =
    Response.json(a.toJson).status(Status.Created)
  private def err(e: AttendanceError) = {
    val (s, b) = domainErrToHttp(e); Response.json(b.toJson).status(s)
  }
  private def badRequest(msg: String) =
    Response.json(ErrResp("BAD_REQUEST", msg).toJson).status(Status.BadRequest)

  val routes: Routes[AppEnv, @@Nothing] = Routes(
    // ── Health ─────────────────────────────────────────────
    Method.GET / "health" -> handler {
      ZIO.succeed(
        Response.json(
          """{"status":"UP","service":"attendance-system","version":"1.0.0"}"""
        )
      )
    },

    // ════════════════════════════════════════════════════════
    // ATTENDANCE ENDPOINTS
    // ════════════════════════════════════════════════════════

    // POST /api/v1/attendance/checkin/:employeeId
    Method.POST / "api" / "v1" / "attendance" / "checkin" / string(
      "employeeId"
    ) ->
      handler { (empIdStr: String, req: Request) =>
        (for {
          body <- req.body.asString.orDie
          input <- ZIO
            .fromEither(body.fromJson[CheckInReq])
            .mapError(e =>
              Response
                .json(ErrResp("BAD_REQUEST", e).toJson)
                .status(Status.BadRequest)
            )
          empId <- ZIO
            .fromEither(EmployeeId.from(empIdStr))
            .mapError(e =>
              Response
                .json(ErrResp("INVALID_ID", e).toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[AttendanceService](
              _.checkIn(empId, input.deviceId, input.location)
            )
            .mapBoth(err, r => created(toAttendanceResp(r)))
        } yield result)..catchAll(ZIO.succeed(_))
      },

    // POST /api/v1/attendance/checkout/:employeeId
    Method.POST / "api" / "v1" / "attendance" / "checkout" / string(
      "employeeId"
    ) ->
      handler { (empIdStr: String, req: Request) =>
        for {
          body <- req.body.asString.orDie
          input <- ZIO
            .fromEither(body.fromJson[CheckOutReq])
            .mapError(e =>
              Response
                .json(ErrResp("BAD_REQUEST", e).toJson)
                .status(Status.BadRequest)
            )
          empId <- ZIO
            .fromEither(EmployeeId.from(empIdStr))
            .mapError(e =>
              Response
                .json(ErrResp("INVALID_ID", e).toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[AttendanceService](
              _.checkOut(empId, input.deviceId)
            )
            .mapBoth(err, r => ok(toAttendanceResp(r)))
        } yield result
      },

    // POST /api/v1/attendance/biometric  ← main entry point from hardware device
    Method.POST / "api" / "v1" / "attendance" / "biometric" ->
      handler { (req: Request) =>
        for {
          body <- req.body.asString.orDie
          input <- ZIO
            .fromEither(body.fromJson[BiometricScanReq])
            .mapError(e =>
              Response
                .json(ErrResp("BAD_REQUEST", e).toJson)
                .status(Status.BadRequest)
            )
          bid = BiometricId(input.biometricId)
          // Smart scan: check if employee has checked in today → route to checkout, else checkin
          result <- ZIO
            .serviceWithZIO[AttendanceService](
              _.checkInByBiometric(bid, input.deviceId, input.location)
            )
            .mapBoth(err, r => created(toAttendanceResp(r)))
        } yield result
      },

    // GET /api/v1/attendance/today/:employeeId
    Method.GET / "api" / "v1" / "attendance" / "today" / string("employeeId") ->
      handler { (empIdStr: String, _: Request) =>
        for {
          empId <- ZIO
            .fromEither(EmployeeId.from(empIdStr))
            .mapError(e =>
              Response
                .json(ErrResp("INVALID_ID", e).toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[AttendanceService](_.getToday(empId))
            .mapBoth(
              err,
              opt =>
                opt.fold(Response.status(Status.NoContent))(r =>
                  ok(toAttendanceResp(r))
                )
            )
        } yield result
      },

    // GET /api/v1/attendance/:employeeId?from=2025-01-01&to=2025-01-31
    Method.GET / "api" / "v1" / "attendance" / string("employeeId") ->
      handler { (empIdStr: String, req: Request) =>
        val fromStr = req.url.queryParams
          .getOrElse("from", LocalDate.now().withDayOfMonth(1).toString)
        val toStr =
          req.url.queryParams.getOrElse("to", LocalDate.now().toString)
        for {
          empId <- ZIO
            .fromEither(EmployeeId.from(empIdStr))
            .mapError(e =>
              Response
                .json(ErrResp("INVALID_ID", e).toJson)
                .status(Status.BadRequest)
            )
          from <- ZIO
            .attempt(LocalDate.parse(fromStr))
            .mapError(_ =>
              Response
                .json(ErrResp("BAD_DATE", "Invalid from date").toJson)
                .status(Status.BadRequest)
            )
          to <- ZIO
            .attempt(LocalDate.parse(toStr))
            .mapError(_ =>
              Response
                .json(ErrResp("BAD_DATE", "Invalid to date").toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[AttendanceService](
              _.getByDateRange(empId, from, to)
            )
            .mapBoth(err, rs => ok(rs.map(toAttendanceResp).toJson))
        } yield result
      },

    // GET /api/v1/attendance/report/daily?date=2025-01-15
    Method.GET / "api" / "v1" / "attendance" / "report" / "daily" ->
      handler { (req: Request) =>
        val dateStr =
          req.url.queryParams.getOrElse("date", LocalDate.now().toString)
        for {
          date <- ZIO
            .attempt(LocalDate.parse(dateStr))
            .mapError(_ =>
              Response
                .json(ErrResp("BAD_DATE", "Invalid date").toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[AttendanceService](_.getDailyReport(date))
            .mapBoth(
              err,
              r =>
                ok(
                  DailyReportResp(
                    r.date.toString,
                    r.totalEmployees,
                    r.present,
                    r.absent,
                    r.late,
                    r.onLeave,
                    r.halfDay
                  )
                )
            )
        } yield result
      },

    // POST /api/v1/attendance/mark-absents?date=2025-01-15  ← run by scheduler at EOD
    Method.POST / "api" / "v1" / "attendance" / "mark-absents" ->
      handler { (req: Request) =>
        val dateStr =
          req.url.queryParams.getOrElse("date", LocalDate.now().toString)
        for {
          date <- ZIO
            .attempt(LocalDate.parse(dateStr))
            .mapError(_ =>
              Response
                .json(ErrResp("BAD_DATE", "Invalid date").toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[AttendanceService](_.markAbsents(date))
            .mapBoth(err, n => ok(s"""{"markedAbsent":$n,"date":"$date"}"""))
        } yield result
      },

    // ════════════════════════════════════════════════════════
    // LEAVE ENDPOINTS
    // ════════════════════════════════════════════════════════

    // POST /api/v1/leave/apply/:employeeId
    Method.POST / "api" / "v1" / "leave" / "apply" / string("empId") ->
      handler { (empIdStr: String, req: Request) =>
        for {
          body <- req.body.asString.orDie
          input <- ZIO
            .fromEither(body.fromJson[ApplyLeaveReq])
            .mapError(e =>
              Response
                .json(ErrResp("BAD_REQUEST", e).toJson)
                .status(Status.BadRequest)
            )
          empId <- ZIO
            .fromEither(EmployeeId.from(empIdStr))
            .mapError(e =>
              Response
                .json(ErrResp("INVALID_ID", e).toJson)
                .status(Status.BadRequest)
            )
          lt <- ZIO
            .attempt(LeaveType.valueOf(input.leaveType))
            .mapError(_ =>
              Response
                .json(
                  ErrResp(
                    "INVALID_LEAVE_TYPE",
                    s"Unknown: ${input.leaveType}"
                  ).toJson
                )
                .status(Status.BadRequest)
            )
          from <- ZIO.attempt(LocalDate.parse(input.fromDate)).orDie
          to <- ZIO.attempt(LocalDate.parse(input.toDate)).orDie
          result <- ZIO
            .serviceWithZIO[LeaveService](
              _.applyLeave(empId, lt, from, to, input.reason)
            )
            .mapBoth(err, l => created(toLeaveResp(l)))
        } yield result
      },

    // PUT /api/v1/leave/approve/:leaveId
    Method.PUT / "api" / "v1" / "leave" / "approve" / string("leaveId") ->
      handler { (leaveIdStr: String, req: Request) =>
        for {
          body <- req.body.asString.orDie
          input <- ZIO
            .fromEither(body.fromJson[ApproveLeaveReq])
            .mapError(e =>
              Response
                .json(ErrResp("BAD_REQUEST", e).toJson)
                .status(Status.BadRequest)
            )
          leaveId <- ZIO
            .attempt(LeaveId(UUID.fromString(leaveIdStr)))
            .mapError(_ =>
              Response
                .json(ErrResp("INVALID_ID", "Bad leave ID").toJson)
                .status(Status.BadRequest)
            )
          approverId <- ZIO
            .fromEither(EmployeeId.from(input.approvedBy))
            .mapError(e =>
              Response
                .json(ErrResp("INVALID_ID", e).toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[LeaveService](_.approveLeave(leaveId, approverId))
            .mapBoth(err, l => ok(toLeaveResp(l)))
        } yield result
      },

    // GET /api/v1/leave/pending
    Method.GET / "api" / "v1" / "leave" / "pending" ->
      handler { (_: Request) =>
        ZIO
          .serviceWithZIO[LeaveService](_.getPending())
          .mapBoth(err, ls => ok(ls.map(toLeaveResp).toJson))
      },

    // GET /api/v1/leave/balance/:employeeId?year=2025
    Method.GET / "api" / "v1" / "leave" / "balance" / string("empId") ->
      handler { (empIdStr: String, req: Request) =>
        val year = req.url.queryParams
          .getOrElse("year", java.time.Year.now().getValue.toString)
          .toInt
        for {
          empId <- ZIO
            .fromEither(EmployeeId.from(empIdStr))
            .mapError(e =>
              Response
                .json(ErrResp("INVALID_ID", e).toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[LeaveService](_.getLeaveBalance(empId, year))
            .mapBoth(err, b => ok(b.map((k, v) => k.toString -> v).toJson))
        } yield result
      },

    // ════════════════════════════════════════════════════════
    // PAYROLL ENDPOINTS
    // ════════════════════════════════════════════════════════

    // GET /api/v1/payroll/:employeeId?month=1&year=2025
    Method.GET / "api" / "v1" / "payroll" / string("empId") ->
      handler { (empIdStr: String, req: Request) =>
        val month = req.url.queryParams
          .getOrElse("month", java.time.LocalDate.now().getMonthValue.toString)
          .toInt
        val year = req.url.queryParams
          .getOrElse("year", java.time.LocalDate.now().getYear.toString)
          .toInt
        for {
          empId <- ZIO
            .fromEither(EmployeeId.from(empIdStr))
            .mapError(e =>
              Response
                .json(ErrResp("INVALID_ID", e).toJson)
                .status(Status.BadRequest)
            )
          result <- ZIO
            .serviceWithZIO[PayrollService](
              _.generateSummary(empId, month, year)
            )
            .mapBoth(err, s => ok(toPayrollResp(s)))
        } yield result
      },

    // GET /api/v1/payroll/report?month=1&year=2025
    Method.GET / "api" / "v1" / "payroll" / "report" ->
      handler { (req: Request) =>
        val month = req.url.queryParams
          .getOrElse("month", java.time.LocalDate.now().getMonthValue.toString)
          .toInt
        val year = req.url.queryParams
          .getOrElse("year", java.time.LocalDate.now().getYear.toString)
          .toInt
        ZIO
          .serviceWithZIO[PayrollService](_.generateMonthlyReport(month, year))
          .mapBoth(err, rs => ok(rs.map(toPayrollResp).toJson))
      }
  )
}

// Type aliases for cleaner service types in routes
type EmployeeServiceApi = EmployeeRepository
type ShiftServiceApi = ShiftRepository

```


#### Short summary: 

empty definition using pc, found symbol in pc: scala/Nothing#