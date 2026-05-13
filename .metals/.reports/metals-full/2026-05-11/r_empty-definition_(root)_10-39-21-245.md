error id: file://<WORKSPACE>/src/main/scala/com/attendance/api/Routes.scala:`<none>`.
file://<WORKSPACE>/src/main/scala/com/attendance/api/Routes.scala
empty definition using pc, found symbol in pc: `<none>`.
semanticdb not found

found definition using fallback; symbol PayrollService
offset: 16440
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

// ─────────────────────────────────────────────────────────────
// JSON CODECS
// ─────────────────────────────────────────────────────────────
given JsonEncoder[UUID]       = JsonEncoder.string.contramap(_.toString)
given JsonDecoder[UUID]       = JsonDecoder.string.mapOrFail(s => scala.util.Try(UUID.fromString(s)).toEither.left.map(_.getMessage))
given JsonEncoder[LocalDate]  = JsonEncoder.string.contramap(_.toString)
given JsonDecoder[LocalDate]  = JsonDecoder.string.mapOrFail(s => scala.util.Try(LocalDate.parse(s)).toEither.left.map(_.getMessage))
given JsonEncoder[Instant]    = JsonEncoder.string.contramap(_.toString)
given JsonEncoder[BigDecimal] = JsonEncoder.string.contramap(_.toString)

// ─────────────────────────────────────────────────────────────
// REQUEST / RESPONSE DTOs
// ─────────────────────────────────────────────────────────────

// Employee
case class CreateEmployeeReq(
  employeeCode:   String,
  name:           String,
  email:          String,
  department:     String,
  designation:    String,
  employmentType: String,
  shiftId:        String,
  biometricId:    String,
  joiningDate:    String,
  baseSalary:     Double
) derives JsonDecoder

case class EmployeeResp(
  id:             String,
  employeeCode:   String,
  name:           String,
  email:          String,
  department:     String,
  designation:    String,
  employmentType: String,
  shiftId:        String,
  biometricId:    String,
  joiningDate:    String,
  isActive:       Boolean
) derives JsonEncoder

// Attendance
case class CheckInReq(deviceId: String, location: String)  derives JsonDecoder
case class CheckOutReq(deviceId: String)                   derives JsonDecoder
case class BiometricScanReq(biometricId: String, deviceId: String, location: String) derives JsonDecoder
case class OverrideReq(status: String, notes: String)      derives JsonDecoder

case class AttendanceResp(
  id:              String,
  employeeId:      String,
  date:            String,
  checkIn:         Option[String],
  checkOut:        Option[String],
  status:          String,
  workingMinutes:  Int,
  overtimeMinutes: Int,
  lateMinutes:     Int,
  workingHours:    Double,
  notes:           String
) derives JsonEncoder

// Leave
case class ApplyLeaveReq(leaveType: String, fromDate: String, toDate: String, reason: String) derives JsonDecoder
case class ApproveLeaveReq(approvedBy: String) derives JsonDecoder

case class LeaveResp(
  id:         String,
  employeeId: String,
  leaveType:  String,
  fromDate:   String,
  toDate:     String,
  reason:     String,
  status:     String,
  appliedAt:  String
) derives JsonEncoder

// Shift
case class CreateShiftReq(
  name:          String,
  startTime:     String,
  endTime:       String,
  graceMinutes:  Int,
  workingDays:   List[String],
  isFlexible:    Boolean
) derives JsonDecoder

// Payroll
case class PayrollResp(
  employeeCode:      String,
  employeeName:      String,
  month:             Int,
  year:              Int,
  totalWorkingDays:  Int,
  presentDays:       Int,
  absentDays:        Int,
  leaveDays:         Int,
  lateDays:          Int,
  totalHoursWorked:  Double,
  overtimeHours:     Double,
  expectedHours:     Double,
  attendancePercent: Double,
  basePay:           String,
  overtimePay:       String,
  deductions:        String,
  netPay:            String
) derives JsonEncoder

// Report
case class DailyReportResp(
  date:           String,
  totalEmployees: Int,
  present:        Int,
  absent:         Int,
  late:           Int,
  onLeave:        Int,
  halfDay:        Int
) derives JsonEncoder

// Error
case class ErrResp(code: String, message: String) derives JsonEncoder

// ─────────────────────────────────────────────────────────────
// MAPPERS
// ─────────────────────────────────────────────────────────────
object Mappers {
  def toAttendanceResp(r: AttendanceRecord): AttendanceResp = AttendanceResp(
    id              = r.id.show,
    employeeId      = r.employeeId.show,
    date            = r.date.toString,
    checkIn         = r.checkIn.map(_.toString),
    checkOut        = r.checkOut.map(_.toString),
    status          = r.status.toString,
    workingMinutes  = r.workingMinutes,
    overtimeMinutes = r.overtimeMinutes,
    lateMinutes     = r.lateMinutes,
    workingHours    = r.workingHours,
    notes           = r.notes
  )

  def toLeaveResp(l: LeaveRequest): LeaveResp = LeaveResp(
    id         = l.id.toString,
    employeeId = l.employeeId.show,
    leaveType  = l.leaveType.toString,
    fromDate   = l.fromDate.toString,
    toDate     = l.toDate.toString,
    reason     = l.reason,
    status     = l.status.toString,
    appliedAt  = l.appliedAt.toString
  )

  def toPayrollResp(p: PayrollSummary): PayrollResp = PayrollResp(
    employeeCode      = p.employeeCode,
    employeeName      = p.employeeName,
    month             = p.month,
    year              = p.year,
    totalWorkingDays  = p.totalWorkingDays,
    presentDays       = p.presentDays,
    absentDays        = p.absentDays,
    leaveDays         = p.leaveDays,
    lateDays          = p.lateDays,
    totalHoursWorked  = p.totalHoursWorked,
    overtimeHours     = p.overtimeHours,
    expectedHours     = p.expectedHours,
    attendancePercent = p.attendancePercent,
    basePay           = p.basePay.setScale(2).toString,
    overtimePay       = p.overtimePay.setScale(2).toString,
    deductions        = p.deductions.setScale(2).toString,
    netPay            = p.netPay.setScale(2).toString
  )

  def domainErrToHttp(e: AttendanceError): (Status, ErrResp) = e match {
    case AttendanceError.EmployeeNotFound(id)        => (Status.NotFound,            ErrResp("EMPLOYEE_NOT_FOUND",   s"Employee ${id.show} not found"))
    case AttendanceError.EmployeeNotActive(id)       => (Status.Forbidden,           ErrResp("EMPLOYEE_NOT_ACTIVE",  s"Employee ${id.show} is inactive"))
    case AttendanceError.AlreadyCheckedIn(id, d)     => (Status.Conflict,            ErrResp("ALREADY_CHECKED_IN",   s"Already checked in for $d"))
    case AttendanceError.NotCheckedIn(id, d)         => (Status.UnprocessableEntity, ErrResp("NOT_CHECKED_IN",       s"No check-in found for $d"))
    case AttendanceError.AlreadyCheckedOut(id, d)    => (Status.Conflict,            ErrResp("ALREADY_CHECKED_OUT",  s"Already checked out for $d"))
    case AttendanceError.BiometricNotLinked(bid)     => (Status.NotFound,            ErrResp("BIOMETRIC_NOT_LINKED", s"Biometric ${bid.value} not registered"))
    case AttendanceError.InvalidDateRange(f, t)      => (Status.BadRequest,          ErrResp("INVALID_DATE_RANGE",   s"$f must be before $t"))
    case AttendanceError.LeaveNotFound(id)           => (Status.NotFound,            ErrResp("LEAVE_NOT_FOUND",      s"Leave not found"))
    case AttendanceError.ShiftNotFound(id)           => (Status.NotFound,            ErrResp("SHIFT_NOT_FOUND",      s"Shift ${id.show} not found"))
    case AttendanceError.ValidationError(f, m)       => (Status.BadRequest,          ErrResp("VALIDATION_ERROR",     s"$f: $m"))
    case AttendanceError.Unauthorized(m)             => (Status.Unauthorized,        ErrResp("UNAUTHORIZED",         m))
    case AttendanceError.DatabaseError(e)            => (Status.InternalServerError, ErrResp("DATABASE_ERROR",       "Internal database error"))
    case AttendanceError.KafkaError(e)               => (Status.InternalServerError, ErrResp("KAFKA_ERROR",          "Event publish failed"))
  }
}

// ─────────────────────────────────────────────────────────────
// ROUTES
// ─────────────────────────────────────────────────────────────
object AttendanceRoutes {
  import Mappers.*

  // ── helpers that return ZIO[Any, Response, A] so .merge collapses to Response
  private def decodeBody[A: JsonDecoder](req: Request): ZIO[Any, Response, A] =
    req.body.asString.orDie.flatMap { raw =>
      ZIO.fromEither(raw.fromJson[A])
        .mapError(e => Response.json(ErrResp("BAD_REQUEST", e).toJson).status(Status.BadRequest))
    }

  private def parseEmpId(s: String): ZIO[Any, Response, EmployeeId] =
    ZIO.fromEither(EmployeeId.from(s))
      .mapError(e => Response.json(ErrResp("INVALID_ID", e).toJson).status(Status.BadRequest))

  private def parseLeaveId(s: String): ZIO[Any, Response, LeaveId] =
    ZIO.fromEither(LeaveId.from(s))
      .mapError(e => Response.json(ErrResp("INVALID_ID", e).toJson).status(Status.BadRequest))

  private def parseDate(s: String): ZIO[Any, Response, LocalDate] =
    ZIO.attempt(LocalDate.parse(s))
      .mapError(_ => Response.json(ErrResp("BAD_DATE", s"Invalid date: $s").toJson).status(Status.BadRequest))

  private def run[A](z: ZIO[Any, AttendanceError, A])(f: A => Response): ZIO[Any, Nothing, Response] =
    z.fold(domainErr, f)

  // ── ATTENDANCE ────────────────────────────────────────────
  private val attendanceRoutes: Routes[AttendanceService, Nothing] = Routes(

    Method.GET / "health" -> handler {
      ZIO.succeed(Response.json("""{"status":"UP","version":"1.0.0"}"""))
    },

    Method.POST / "api" / "v1" / "attendance" / "checkin" / string("id") ->
      handler { (s: String, req: Request) =>
        (for {
          b   <- decodeBody[CheckInReq](req)
          id  <- parseEmpId(s)
          res <- ZIO.serviceWithZIO[AttendanceService](_.checkIn(id, b.deviceId, b.location))
                   .mapError(domainErr)
        } yield Response.json(toAttendanceResp(res).toJson).status(Status.Created)).merge
      },

    Method.POST / "api" / "v1" / "attendance" / "checkout" / string("id") ->
      handler { (s: String, req: Request) =>
        (for {
          b   <- decodeBody[CheckOutReq](req)
          id  <- parseEmpId(s)
          res <- ZIO.serviceWithZIO[AttendanceService](_.checkOut(id, b.deviceId))
                   .mapError(domainErr)
        } yield Response.json(toAttendanceResp(res).toJson)).merge
      },

    Method.POST / "api" / "v1" / "attendance" / "biometric" ->
      handler { (req: Request) =>
        (for {
          b   <- decodeBody[BiometricScanReq](req)
          res <- ZIO.serviceWithZIO[AttendanceService](
                   _.checkInByBiometric(BiometricId(b.biometricId), b.deviceId, b.location)
                 ).mapError(domainErr)
        } yield Response.json(toAttendanceResp(res).toJson).status(Status.Created)).merge
      },

    Method.GET / "api" / "v1" / "attendance" / "today" / string("id") ->
      handler { (s: String, _: Request) =>
        (for {
          id  <- parseEmpId(s)
          res <- ZIO.serviceWithZIO[AttendanceService](_.getToday(id)).mapError(domainErr)
        } yield res.fold(Response.status(Status.NoContent))(r =>
          Response.json(toAttendanceResp(r).toJson)
        )).merge
      },

    Method.GET / "api" / "v1" / "attendance" / "report" / "daily" ->
      handler { (req: Request) =>
        val ds = req.url.queryParams.getOrElse("date", LocalDate.now().toString)
        (for {
          d   <- parseDate(ds)
          res <- ZIO.serviceWithZIO[AttendanceService](_.getDailyReport(d)).mapError(domainErr)
        } yield Response.json(
          DailyReportResp(res.date.toString, res.totalEmployees,
            res.present, res.absent, res.late, res.onLeave, res.halfDay).toJson
        )).merge
      },

    Method.GET / "api" / "v1" / "attendance" / string("id") ->
      handler { (s: String, req: Request) =>
        val fromS = req.url.queryParams.getOrElse("from", LocalDate.now().withDayOfMonth(1).toString)
        val toS   = req.url.queryParams.getOrElse("to",   LocalDate.now().toString)
        (for {
          id   <- parseEmpId(s)
          from <- parseDate(fromS)
          to   <- parseDate(toS)
          res  <- ZIO.serviceWithZIO[AttendanceService](_.getByDateRange(id, from, to)).mapError(domainErr)
        } yield Response.json(res.map(toAttendanceResp).toJson)).merge
      },

    Method.POST / "api" / "v1" / "attendance" / "mark-absents" ->
      handler { (req: Request) =>
        val ds = req.url.queryParams.getOrElse("date", LocalDate.now().toString)
        (for {
          d <- parseDate(ds)
          n <- ZIO.serviceWithZIO[AttendanceService](_.markAbsents(d)).mapError(domainErr)
        } yield Response.json(s"""{"markedAbsent":$n,"date":"$d"}""")).merge
      }
  )

  // ── LEAVE ─────────────────────────────────────────────────
  private val leaveRoutes: Routes[LeaveService, Nothing] = Routes(

    Method.POST / "api" / "v1" / "leave" / "apply" / string("id") ->
      handler { (s: String, req: Request) =>
        (for {
          b     <- decodeBody[ApplyLeaveReq](req)
          empId <- parseEmpId(s)
          lt    <- ZIO.attempt(LeaveType.valueOf(b.leaveType))
                     .mapError(_ => Response.json(ErrResp("INVALID_LEAVE_TYPE", b.leaveType).toJson).status(Status.BadRequest))
          from  <- parseDate(b.fromDate)
          to    <- parseDate(b.toDate)
          res   <- ZIO.serviceWithZIO[LeaveService](_.applyLeave(empId, lt, from, to, b.reason))
                     .mapError(domainErr)
        } yield Response.json(toLeaveResp(res).toJson).status(Status.Created)).merge
      },

    Method.PUT / "api" / "v1" / "leave" / "approve" / string("id") ->
      handler { (s: String, req: Request) =>
        (for {
          b   <- decodeBody[ApproveLeaveReq](req)
          lid <- parseLeaveId(s)
          aid <- parseEmpId(b.approvedBy)
          res <- ZIO.serviceWithZIO[LeaveService](_.approveLeave(lid, aid)).mapError(domainErr)
        } yield Response.json(toLeaveResp(res).toJson)).merge
      },

    Method.PUT / "api" / "v1" / "leave" / "reject" / string("id") ->
      handler { (s: String, req: Request) =>
        (for {
          b   <- decodeBody[ApproveLeaveReq](req)
          lid <- parseLeaveId(s)
          rid <- parseEmpId(b.approvedBy)
          res <- ZIO.serviceWithZIO[LeaveService](_.rejectLeave(lid, rid)).mapError(domainErr)
        } yield Response.json(toLeaveResp(res).toJson)).merge
      },

    Method.GET / "api" / "v1" / "leave" / "pending" ->
      handler { (_: Request) =>
        ZIO.serviceWithZIO[LeaveService](_.getPending())
          .fold(domainErr, ls => Response.json(ls.map(toLeaveResp).toJson))
      },

    Method.GET / "api" / "v1" / "leave" / "balance" / string("id") ->
      handler { (s: String, req: Request) =>
        val year = req.url.queryParams.getOrElse("year", LocalDate.now().getYear.toString).toInt
        (for {
          empId <- parseEmpId(s)
          res   <- ZIO.serviceWithZIO[LeaveService](_.getLeaveBalance(empId, year)).mapError(domainErr)
        } yield Response.json(res.map((k, v) => k.toString -> v).toJson)).merge
      },

    Method.GET / "api" / "v1" / "leave" / string("id") ->
      handler { (s: String, _: Request) =>
        (for {
          empId <- parseEmpId(s)
          res   <- ZIO.serviceWithZIO[LeaveService](_.getByEmployee(empId)).mapError(domainErr)
        } yield Response.json(res.map(toLeaveResp).toJson)).merge
      }
  )

  // ── PAYROLL ───────────────────────────────────────────────
  private val payrollRoutes: Routes[PayrollService, Nothing] = Routes(

    Method.GET / "api" / "v1" / "payroll" / "report" ->
      handler { (req: Request) =>
        val month = req.url.queryParams.getOrElse("month", LocalDate.now().getMonthValue.toString).toInt
        val year  = req.url.queryParams.getOrElse("year",  LocalDate.now().getYear.toString).toInt
        ZIO.serviceWithZIO[PayrollService](_.generateMonthlyReport(month, year))
          .fold(domainErr, rs => Response.json(rs.map(toPayrollResp).toJson))
      },

    Method.GET / "api" / "v1" / "payroll" / string("id") ->
      handler { (s: String, req: Request) =>
        val month = req.url.queryParams.getOrElse("month", LocalDate.now().getMonthValue.toString).toInt
        val year  = req.url.queryParams.getOrElse("year",  LocalDate.now().getYear.toString).toInt
        (for {
          empId <- parseEmpId(s)
          res   <- ZIO.serviceWithZIO[PayrollService](_.generateSummary(empId, month, year)).mapError(domainErr)
        } yield Response.json(toPayrollResp(res).toJson)).merge
      }
  )

  // ── ALL ROUTES COMBINED ───────────────────────────────────
  val routes: Routes[AttendanceService & LeaveService & @@PayrollService, Nothing] =
    attendanceRoutes ++ leaveRoutes ++ payrollRoutes
}
```


#### Short summary: 

empty definition using pc, found symbol in pc: `<none>`.