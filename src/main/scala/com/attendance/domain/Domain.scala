package com.attendance.domain

import java.time.{Instant, LocalDate, LocalTime, DayOfWeek}
import java.util.UUID
import zio.json.*

// ─────────────────────────────────────────────────────────────
// OPAQUE TYPES — compile-time type safety, zero runtime cost
// ─────────────────────────────────────────────────────────────
opaque type EmployeeId = UUID
opaque type AttendanceId = UUID
opaque type ShiftId = UUID
opaque type LeaveId = UUID
opaque type BiometricId = String // e.g. fingerprint hash / card UID

object EmployeeId {
  def apply(v: UUID): EmployeeId = v
  def generate(): EmployeeId = UUID.randomUUID()
  def from(s: String): Either[String, EmployeeId] =
    scala.util
      .Try(UUID.fromString(s))
      .toEither
      .left
      .map(_ => s"Invalid EmployeeId: $s")
  extension (id: EmployeeId) def value: UUID = id
  extension (id: EmployeeId) def show: String = id.toString
}

object AttendanceId {
  def apply(v: UUID): AttendanceId = v
  def generate(): AttendanceId = UUID.randomUUID()
  def from(s: String): Either[String, AttendanceId] =
    scala.util
      .Try(UUID.fromString(s))
      .toEither
      .left
      .map(_ => s"Invalid AttendanceId: $s")
  extension (id: AttendanceId) def value: UUID = id
  extension (id: AttendanceId) def show: String = id.toString
}

object ShiftId {
  def apply(v: UUID): ShiftId = v
  def generate(): ShiftId = UUID.randomUUID()
  extension (id: ShiftId) def value: UUID = id
  extension (id: ShiftId) def show: String = id.toString
}

object LeaveId {
  def apply(v: UUID): LeaveId = v
  def generate(): LeaveId = UUID.randomUUID()
  def from(s: String): Either[String, LeaveId] =
    scala.util
      .Try(UUID.fromString(s))
      .toEither
      .left
      .map(_ => s"Invalid LeaveId: $s")
  extension (id: LeaveId) def value: UUID = id
  extension (id: LeaveId) def show: String = id.toString
}
object BiometricId {
  def apply(v: String): BiometricId = v
  extension (id: BiometricId) def value: String = id
}

// ─────────────────────────────────────────────────────────────
// ENUMS
// ─────────────────────────────────────────────────────────────
enum Department:
  case Engineering, HR, Finance, Sales, Operations, Management

enum EmploymentType:
  case FullTime, PartTime, Contract, Intern

enum AttendanceStatus:
  case Present // checked in on time
  case Late // checked in late
  case HalfDay // checked in for < 4 hours
  case Absent // never checked in
  case OnLeave // approved leave
  case Holiday // public holiday
  case WeekOff // weekend / off day

enum LeaveType:
  case Casual, Sick, Earned, Maternity, Paternity, Unpaid, CompOff

enum LeaveStatus:
  case Pending, Approved, Rejected, Cancelled

enum BiometricEvent:
  case CheckIn, CheckOut, BreakStart, BreakEnd

// ─────────────────────────────────────────────────────────────
// ENTITIES
// ─────────────────────────────────────────────────────────────
case class Employee(
    id: EmployeeId,
    employeeCode: String, // e.g. "EMP-001"
    name: String,
    email: String,
    department: Department,
    designation: String,
    employmentType: EmploymentType,
    shiftId: ShiftId,
    biometricId: BiometricId, // linked to fingerprint / card
    joiningDate: LocalDate,
    baseSalary: BigDecimal, // monthly base (for payroll hours calc)
    isActive: Boolean = true,
    createdAt: Instant = Instant.now()
)

case class Shift(
    id: ShiftId,
    name: String, // "Morning", "Night", "Flexible"
    startTime: LocalTime, // 09:00
    endTime: LocalTime, // 18:00
    graceMinutes: Int, // allowed late minutes before marked Late
    workingDays: Set[DayOfWeek], // Mon-Fri typically
    isFlexible: Boolean = false // flexible shift = no fixed time
) {
  def totalHours: Double =
    val start = startTime.toSecondOfDay
    val end =
      if endTime.toSecondOfDay < start
      then endTime.toSecondOfDay + 86400 // overnight shift
      else endTime.toSecondOfDay
    (end - start) / 3600.0
}

case class BiometricLog(
    id: UUID = UUID.randomUUID(),
    biometricId: BiometricId,
    event: BiometricEvent,
    timestamp: Instant,
    deviceId: String, // which terminal/door
    location: String // "Main Gate", "Floor 2"
)

case class AttendanceRecord(
    id: AttendanceId,
    employeeId: EmployeeId,
    date: LocalDate,
    checkIn: Option[Instant],
    checkOut: Option[Instant],
    breakMinutes: Int = 0,
    status: AttendanceStatus,
    workingMinutes: Int = 0, // actual time worked
    overtimeMinutes: Int = 0, // minutes beyond shift end
    lateMinutes: Int = 0, // minutes past grace period
    notes: String = "",
    createdAt: Instant = Instant.now(),
    updatedAt: Instant = Instant.now()
) {
  def workingHours: Double = workingMinutes / 60.0
  def overtimeHours: Double = overtimeMinutes / 60.0
}

case class LeaveRequest(
    id: LeaveId,
    employeeId: EmployeeId,
    leaveType: LeaveType,
    fromDate: LocalDate,
    toDate: LocalDate,
    reason: String,
    status: LeaveStatus = LeaveStatus.Pending,
    approvedBy: Option[EmployeeId] = None,
    appliedAt: Instant = Instant.now(),
    updatedAt: Instant = Instant.now()
) {
  def totalDays: Long =
    fromDate.toEpochDay - toDate.toEpochDay.abs + 1
}

// Payroll hours summary per employee per month
case class PayrollSummary(
    employeeId: EmployeeId,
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
    hourlyRate: BigDecimal,
    basePay: BigDecimal,
    overtimePay: BigDecimal, // 1.5x rate
    deductions: BigDecimal, // late / absent deductions
    netPay: BigDecimal
)

// Attendance report per day
case class DailyReport(
    date: LocalDate,
    totalEmployees: Int,
    present: Int,
    absent: Int,
    late: Int,
    onLeave: Int,
    halfDay: Int,
    records: List[AttendanceRecord]
)

// ─────────────────────────────────────────────────────────────
// DOMAIN ERRORS
// ─────────────────────────────────────────────────────────────
enum AttendanceError:
  case EmployeeNotFound(id: EmployeeId)
  case EmployeeNotActive(id: EmployeeId)
  case AlreadyCheckedIn(employeeId: EmployeeId, date: LocalDate)
  case NotCheckedIn(employeeId: EmployeeId, date: LocalDate)
  case AlreadyCheckedOut(employeeId: EmployeeId, date: LocalDate)
  case BiometricNotLinked(biometricId: BiometricId)
  case InvalidDateRange(from: LocalDate, to: LocalDate)
  case LeaveNotFound(id: LeaveId)
  case ShiftNotFound(id: ShiftId)
  case DatabaseError(cause: Throwable)
  case KafkaError(cause: Throwable)
  case ValidationError(field: String, message: String)
  case Unauthorized(message: String)

// ─────────────────────────────────────────────────────────────
// DOMAIN EVENTS — published to Kafka
// ─────────────────────────────────────────────────────────────
sealed trait AttendanceEvent {
  def employeeId: EmployeeId
  def timestamp: Instant
}

case class EmployeeCheckedIn(
    employeeId: EmployeeId,
    attendanceId: AttendanceId,
    checkInTime: Instant,
    deviceId: String,
    location: String,
    timestamp: Instant = Instant.now()
) extends AttendanceEvent

case class EmployeeCheckedOut(
    employeeId: EmployeeId,
    attendanceId: AttendanceId,
    checkOutTime: Instant,
    workingMinutes: Int,
    overtimeMinutes: Int,
    timestamp: Instant = Instant.now()
) extends AttendanceEvent

case class EmployeeMarkedAbsent(
    employeeId: EmployeeId,
    date: LocalDate,
    timestamp: Instant = Instant.now()
) extends AttendanceEvent

case class LeaveApproved(
    employeeId: EmployeeId,
    leaveId: LeaveId,
    leaveType: LeaveType,
    fromDate: LocalDate,
    toDate: LocalDate,
    timestamp: Instant = Instant.now()
) extends AttendanceEvent
