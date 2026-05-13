error id: file://<WORKSPACE>/src/main/scala/com/attendance/service/PayrollService.scala:`<none>`.
file://<WORKSPACE>/src/main/scala/com/attendance/service/PayrollService.scala
empty definition using pc, found symbol in pc: `<none>`.
empty definition using semanticdb
empty definition using fallback
non-local guesses:
	 -com/attendance/domain/`==`.
	 -com/attendance/domain/`==`#
	 -com/attendance/domain/`==`().
	 -com/attendance/repository/`==`.
	 -com/attendance/repository/`==`#
	 -com/attendance/repository/`==`().
	 -zio/`==`.
	 -zio/`==`#
	 -zio/`==`().
	 -`==`.
	 -`==`#
	 -`==`().
	 -scala/Predef.`==`.
	 -scala/Predef.`==`#
	 -scala/Predef.`==`().
offset: 1585
uri: file://<WORKSPACE>/src/main/scala/com/attendance/service/PayrollService.scala
text:
```scala
package com.attendance.service

import com.attendance.domain.*
import com.attendance.repository.*
import zio.*
import java.time.{LocalDate, DayOfWeek}

trait PayrollService {
  def generateSummary(empId: EmployeeId, month: Int, year: Int): ZIO[Any, AttendanceError, PayrollSummary]
  def generateMonthlyReport(month: Int, year: Int): ZIO[Any, AttendanceError, List[PayrollSummary]]
}

final class PayrollServiceLive(
  employeeRepo:  EmployeeRepository,
  attendanceRepo: AttendanceRepository,
  shiftRepo:     ShiftRepository,
  leaveRepo:     LeaveRepository
) extends PayrollService {

  def generateSummary(empId: EmployeeId, month: Int, year: Int): ZIO[Any, AttendanceError, PayrollSummary] =
    for {
      emp       <- employeeRepo.findById(empId).flatMap {
                     case Some(e) => ZIO.succeed(e)
                     case None    => ZIO.fail(AttendanceError.EmployeeNotFound(empId))
                   }
      shift     <- shiftRepo.findById(emp.shiftId).flatMap {
                     case Some(s) => ZIO.succeed(s)
                     case None    => ZIO.fail(AttendanceError.ShiftNotFound(emp.shiftId))
                   }
      from       = LocalDate.of(year, month, 1)
      to         = from.plusMonths(1).minusDays(1)
      records   <- attendanceRepo.findByEmployee(empId, from, to)
      leaves    <- leaveRepo.findByDateRange(empId, from, to)

      // Working days in month (exclude weekends based on shift)
      workingDays = countWorkingDays(from, to, shift.workingDays)

      // Attendance stats
      presentDays  = records.count(r => r.status @@== AttendanceStatus.Present || r.status == AttendanceStatus.Late)
      absentDays   = records.count(_.status == AttendanceStatus.Absent)
      leaveDays    = leaves.filter(_.status == LeaveStatus.Approved).map(_.totalDays).sum.toInt
      lateDays     = records.count(_.status == AttendanceStatus.Late)
      halfDays     = records.count(_.status == AttendanceStatus.HalfDay)

      // Hours
      totalWorked  = records.map(_.workingMinutes).sum / 60.0
      overtimeHrs  = records.map(_.overtimeMinutes).sum / 60.0
      expectedHrs  = workingDays * shift.totalHours

      // Payroll calculation
      hourlyRate   = emp.baseSalary / (workingDays * shift.totalHours)
      basePay      = emp.baseSalary * BigDecimal(presentDays + halfDays * 0.5) / workingDays
      overtimePay  = hourlyRate * BigDecimal(overtimeHrs) * BigDecimal("1.5")
      // Deduction: 1 day salary per absent (excluding approved leave)
      deductions   = emp.baseSalary / workingDays * absentDays
      netPay       = basePay + overtimePay - deductions

      pct          = if workingDays > 0 then (presentDays + leaveDays).toDouble / workingDays * 100 else 0.0

    } yield PayrollSummary(
      employeeId        = empId,
      employeeCode      = emp.employeeCode,
      employeeName      = emp.name,
      month             = month,
      year              = year,
      totalWorkingDays  = workingDays,
      presentDays       = presentDays,
      absentDays        = absentDays,
      leaveDays         = leaveDays,
      lateDays          = lateDays,
      totalHoursWorked  = totalWorked,
      overtimeHours     = overtimeHrs,
      expectedHours     = expectedHrs,
      attendancePercent = pct,
      hourlyRate        = hourlyRate,
      basePay           = basePay,
      overtimePay       = overtimePay,
      deductions        = deductions,
      netPay            = netPay
    )

  def generateMonthlyReport(month: Int, year: Int): ZIO[Any, AttendanceError, List[PayrollSummary]] =
    for {
      employees <- employeeRepo.findAll(active = true)
      summaries <- ZIO.foreach(employees)(e => generateSummary(e.id, month, year))
    } yield summaries

  private def countWorkingDays(from: LocalDate, to: LocalDate, workingDays: Set[DayOfWeek]): Int =
    (0L until from.until(to.plusDays(1), java.time.temporal.ChronoUnit.DAYS))
      .map(from.plusDays)
      .count(d => workingDays.contains(d.getDayOfWeek))
}

object PayrollService {
  val live: ZLayer[EmployeeRepository & AttendanceRepository & ShiftRepository & LeaveRepository, Nothing, PayrollService] =
    ZLayer {
      for {
        er  <- ZIO.service[EmployeeRepository]
        ar  <- ZIO.service[AttendanceRepository]
        sr  <- ZIO.service[ShiftRepository]
        lr  <- ZIO.service[LeaveRepository]
      } yield PayrollServiceLive(er, ar, sr, lr)
    }

  def generateSummary(empId: EmployeeId, month: Int, year: Int) =
    ZIO.serviceWithZIO[PayrollService](_.generateSummary(empId, month, year))

  def generateMonthlyReport(month: Int, year: Int) =
    ZIO.serviceWithZIO[PayrollService](_.generateMonthlyReport(month, year))
}

```


#### Short summary: 

empty definition using pc, found symbol in pc: `<none>`.