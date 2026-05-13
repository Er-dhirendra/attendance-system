error id: file://<WORKSPACE>/src/main/scala/com/attendance/service/LeaveService.scala:scala/Any#
file://<WORKSPACE>/src/main/scala/com/attendance/service/LeaveService.scala
empty definition using pc, found symbol in pc: scala/Any#
semanticdb not found
empty definition using fallback
non-local guesses:
	 -com/attendance/domain/Any#
	 -com/attendance/repository/Any#
	 -zio/Any#
	 -Any#
	 -scala/Predef.Any#
offset: 1759
uri: file://<WORKSPACE>/src/main/scala/com/attendance/service/LeaveService.scala
text:
```scala
package com.attendance.service

import com.attendance.domain.*
import com.attendance.repository.*
import com.attendance.kafka.AttendanceEventPublisher
import zio.*
import java.time.{LocalDate, Instant}
import java.util.UUID
import com.attendance.domain.*

trait LeaveService {
  def applyLeave(
      empId: EmployeeId,
      leaveType: LeaveType,
      from: LocalDate,
      to: LocalDate,
      reason: String
  ): ZIO[Any, AttendanceError, LeaveRequest]
  def approveLeave(
      leaveId: LeaveId,
      approvedBy: EmployeeId
  ): ZIO[Any, AttendanceError, LeaveRequest]
  def rejectLeave(
      leaveId: LeaveId,
      rejectedBy: EmployeeId
  ): ZIO[Any, AttendanceError, LeaveRequest]
  def cancelLeave(
      leaveId: LeaveId,
      empId: EmployeeId
  ): ZIO[Any, AttendanceError, LeaveRequest]
  def getByEmployee(
      empId: EmployeeId
  ): ZIO[Any, AttendanceError, List[LeaveRequest]]
  def getPending(): ZIO[Any, AttendanceError, List[LeaveRequest]]
  def getLeaveBalance(
      empId: EmployeeId,
      year: Int
  ): ZIO[Any, AttendanceError, Map[LeaveType, Int]]
}

final class LeaveServiceLive(
    employeeRepo: EmployeeRepository,
    leaveRepo: LeaveRepository,
    attendanceRepo: AttendanceRepository,
    publisher: AttendanceEventPublisher
) extends LeaveService {

  // Leave quotas per year (can be DB-driven in production)
  private val annualQuota: Map[LeaveType, Int] = Map(
    LeaveType.Casual -> 12,
    LeaveType.Sick -> 12,
    LeaveType.Earned -> 15,
    LeaveType.Maternity -> 180,
    LeaveType.Paternity -> 15,
    LeaveType.Unpaid -> 999,
    LeaveType.CompOff -> 0
  )

  def applyLeave(
      empId: EmployeeId,
      leaveType: LeaveType,
      from: LocalDate,
      to: LocalDate,
      reason: String
  ): ZIO[@@Any, AttendanceError, LeaveRequest] =
    for {
      _ <- employeeRepo.findById(empId).flatMap {
        case Some(e) if e.isActive => ZIO.unit
        case Some(_) => ZIO.fail(AttendanceError.EmployeeNotActive(empId))
        case None    => ZIO.fail(AttendanceError.EmployeeNotFound(empId))
      }
      _ <-
        if from.isAfter(to) then
          ZIO.fail(AttendanceError.InvalidDateRange(from, to))
        else ZIO.unit
      // Check for overlapping leave
      existing <- leaveRepo.findByDateRange(empId, from, to)
      _ <-
        if existing.exists(l =>
            l.status == LeaveStatus.Pending || l.status == LeaveStatus.Approved
          )
        then
          ZIO.fail(
            AttendanceError
              .ValidationError("dateRange", "Overlapping leave exists")
          )
        else ZIO.unit
      leave = LeaveRequest(
        id = LeaveId.ge(),
        employeeId = empId,
        leaveType = leaveType,
        fromDate = from,
        toDate = to,
        reason = reason
      )
      saved <- leaveRepo.save(leave)
      _ <- ZIO.logInfo(
        s"Leave applied: emp=${empId.show} type=$leaveType $from to $to"
      )
    } yield saved

  def approveLeave(
      leaveId: LeaveId,
      approvedBy: EmployeeId
  ): ZIO[Any, AttendanceError, LeaveRequest] =
    for {
      leave <- getLeaveOrFail(leaveId)
      _ <-
        if leave.status != LeaveStatus.Pending
        then
          ZIO.fail(
            AttendanceError.ValidationError(
              "status",
              s"Cannot approve ${leave.status} leave"
            )
          )
        else ZIO.unit
      updated = leave.copy(
        status = LeaveStatus.Approved,
        approvedBy = Some(approvedBy),
        updatedAt = Instant.now()
      )
      saved <- leaveRepo.update(updated)
      // Mark attendance as OnLeave for each day
      _ <- markLeaveDays(leave.employeeId, leave.fromDate, leave.toDate)
      event = LeaveApproved(
        leave.employeeId,
        leaveId,
        leave.leaveType,
        leave.fromDate,
        leave.toDate
      )
      _ <- publisher.publish(event).ignore
    } yield saved

  def rejectLeave(
      leaveId: LeaveId,
      rejectedBy: EmployeeId
  ): ZIO[Any, AttendanceError, LeaveRequest] =
    for {
      leave <- getLeaveOrFail(leaveId)
      updated = leave.copy(
        status = LeaveStatus.Rejected,
        approvedBy = Some(rejectedBy),
        updatedAt = Instant.now()
      )
      saved <- leaveRepo.update(updated)
    } yield saved

  def cancelLeave(
      leaveId: LeaveId,
      empId: EmployeeId
  ): ZIO[Any, AttendanceError, LeaveRequest] =
    for {
      leave <- getLeaveOrFail(leaveId)
      _ <-
        if leave.employeeId != empId
        then
          ZIO.fail(
            AttendanceError.Unauthorized(
              "Cannot cancel another employee's leave"
            )
          )
        else ZIO.unit
      updated = leave.copy(
        status = LeaveStatus.Cancelled,
        updatedAt = Instant.now()
      )
      saved <- leaveRepo.update(updated)
    } yield saved

  def getByEmployee(empId: EmployeeId) = leaveRepo.findByEmployee(empId)

  def getPending() = leaveRepo.findPending()

  def getLeaveBalance(
      empId: EmployeeId,
      year: Int
  ): ZIO[Any, AttendanceError, Map[LeaveType, Int]] =
    for {
      from <- ZIO.succeed(LocalDate.of(year, 1, 1))
      to <- ZIO.succeed(LocalDate.of(year, 12, 31))
      leaves <- leaveRepo.findByDateRange(empId, from, to)
      approved = leaves.filter(_.status == LeaveStatus.Approved)
      used = approved.groupBy(_.leaveType).map { (t, ls) =>
        t -> ls.map(_.totalDays.toInt).sum
      }
    } yield annualQuota.map { (t, quota) =>
      t -> (quota - used.getOrElse(t, 0)).max(0)
    }

  private def getLeaveOrFail(
      id: LeaveId
  ): ZIO[Any, AttendanceError, LeaveRequest] =
    leaveRepo.findById(id).flatMap {
      case Some(l) => ZIO.succeed(l)
      case None    => ZIO.fail(AttendanceError.LeaveNotFound(id))
    }

  private def markLeaveDays(
      empId: EmployeeId,
      from: LocalDate,
      to: LocalDate
  ): ZIO[Any, AttendanceError, Unit] = {
    val days =
      (0L until from.until(to.plusDays(1), java.time.temporal.ChronoUnit.DAYS))
        .map(from.plusDays)
    ZIO
      .foreach(days) { day =>
        attendanceRepo.findByEmployeeAndDate(empId, day).flatMap {
          case Some(r) =>
            attendanceRepo
              .update(r.copy(status = AttendanceStatus.OnLeave))
              .unit
          case None =>
            val r = AttendanceRecord(
              id = AttendanceId.generate(),
              employeeId = empId,
              date = day,
              checkIn = None,
              checkOut = None,
              status = AttendanceStatus.OnLeave
            )
            attendanceRepo.save(r).unit
        }
      }
      .unit
  }
}

object LeaveService {
  val live: ZLayer[
    EmployeeRepository & LeaveRepository & AttendanceRepository &
      AttendanceEventPublisher,
    Nothing,
    LeaveService
  ] =
    ZLayer {
      for {
        er <- ZIO.service[EmployeeRepository]
        lr <- ZIO.service[LeaveRepository]
        ar <- ZIO.service[AttendanceRepository]
        pub <- ZIO.service[AttendanceEventPublisher]
      } yield LeaveServiceLive(er, lr, ar, pub)
    }

  def applyLeave(
      empId: EmployeeId,
      leaveType: LeaveType,
      from: LocalDate,
      to: LocalDate,
      reason: String
  ) =
    ZIO.serviceWithZIO[LeaveService](
      _.applyLeave(empId, leaveType, from, to, reason)
    )

  def approveLeave(leaveId: LeaveId, approvedBy: EmployeeId) =
    ZIO.serviceWithZIO[LeaveService](_.approveLeave(leaveId, approvedBy))

  def getLeaveBalance(empId: EmployeeId, year: Int) =
    ZIO.serviceWithZIO[LeaveService](_.getLeaveBalance(empId, year))
}

```


#### Short summary: 

empty definition using pc, found symbol in pc: scala/Any#