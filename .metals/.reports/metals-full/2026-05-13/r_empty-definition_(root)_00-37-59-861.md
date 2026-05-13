error id: file://<WORKSPACE>/src/main/scala/com/attendance/service/AttendanceService.scala:scala/Any#
file://<WORKSPACE>/src/main/scala/com/attendance/service/AttendanceService.scala
empty definition using pc, found symbol in pc: scala/Any#
empty definition using semanticdb
empty definition using fallback
non-local guesses:

offset: 4053
uri: file://<WORKSPACE>/src/main/scala/com/attendance/service/AttendanceService.scala
text:
```scala
package com.attendance.service

import com.attendance.domain.*
import com.attendance.repository.*
import com.attendance.kafka.AttendanceEventPublisher
import zio.*
import zio.logging.*
import java.time.{LocalDate, LocalTime, Instant, Duration, DayOfWeek}
import java.util.UUID

// ─────────────────────────────────────────────────────────────
// BIOMETRIC SERVICE — simulates fingerprint / card reader
// In production: replace with actual hardware SDK calls
// ─────────────────────────────────────────────────────────────
trait BiometricService {
  def scan(biometricId: BiometricId, deviceId: String, location: String): ZIO[Any, AttendanceError, BiometricLog]
  def linkEmployee(employeeId: EmployeeId, biometricId: BiometricId): ZIO[Any, AttendanceError, Unit]
}

final class BiometricServiceLive(
  employeeRepo: EmployeeRepository,
  eventBus:     Ref[List[BiometricLog]]
) extends BiometricService {

  def scan(bid: BiometricId, deviceId: String, location: String): ZIO[Any, AttendanceError, BiometricLog] =
    for {
      emp  <- employeeRepo.findByBiometricId(bid)
                .flatMap {
                  case Some(e) if e.isActive => ZIO.succeed(e)
                  case Some(_) => ZIO.fail(AttendanceError.EmployeeNotActive(EmployeeId(UUID.randomUUID())))
                  case None    => ZIO.fail(AttendanceError.BiometricNotLinked(bid))
                }
      now   = Instant.now()
      // Determine if this is check-in or check-out based on last event
      event = BiometricEvent.CheckIn   // simplified; real system tracks state
      log   = BiometricLog(UUID.randomUUID(), bid, event, now, deviceId, location)
      _    <- eventBus.update(log :: _)
      _    <- ZIO.logInfo(s"Biometric scan: ${emp.name} [${bid.value}] at $location")
    } yield log

  def linkEmployee(empId: EmployeeId, bid: BiometricId): ZIO[Any, AttendanceError, Unit] =
    employeeRepo.findById(empId).flatMap {
      case Some(emp) => employeeRepo.update(emp.copy(biometricId = bid)).unit
      case None      => ZIO.fail(AttendanceError.EmployeeNotFound(empId))
    }
}

object BiometricService {
  val live: ZLayer[EmployeeRepository, Nothing, BiometricService] = ZLayer {
    for {
      repo <- ZIO.service[EmployeeRepository]
      bus  <- Ref.make(List.empty[BiometricLog])
    } yield BiometricServiceLive(repo, bus)
  }

  def scan(bid: BiometricId, deviceId: String, location: String): ZIO[BiometricService, AttendanceError, BiometricLog] =
    ZIO.serviceWithZIO[BiometricService](_.scan(bid, deviceId, location))
}

// ─────────────────────────────────────────────────────────────
// ATTENDANCE SERVICE — core business logic
// ─────────────────────────────────────────────────────────────
trait AttendanceService {
  def checkIn(employeeId: EmployeeId, deviceId: String, location: String): ZIO[Any, AttendanceError, AttendanceRecord]
  def checkOut(employeeId: EmployeeId, deviceId: String): ZIO[Any, AttendanceError, AttendanceRecord]
  def checkInByBiometric(biometricId: BiometricId, deviceId: String, location: String): ZIO[Any, AttendanceError, AttendanceRecord]
  def checkOutByBiometric(biometricId: BiometricId, deviceId: String): ZIO[Any, AttendanceError, AttendanceRecord]
  def getToday(employeeId: EmployeeId): ZIO[Any, AttendanceError, Option[AttendanceRecord]]
  def getByDateRange(employeeId: EmployeeId, from: LocalDate, to: LocalDate): ZIO[Any, AttendanceError, List[AttendanceRecord]]
  def getDailyReport(date: LocalDate): ZIO[Any, AttendanceError, DailyReport]
  def markAbsents(date: LocalDate): ZIO[Any, AttendanceError, Int]
  def overrideAttendance(id: AttendanceId, status: AttendanceStatus, notes: String): ZIO[Any, AttendanceError, AttendanceRecord]
}

final class AttendanceServiceLive(
  employeeRepo:  EmployeeRepository,
  attendanceRepo: AttendanceRepository,
  shiftRepo:     ShiftRepository,
  publisher:     AttendanceEventPublisher
) extends AttendanceService {

  // ── Core check-in logic ──────────────────────────────────
  def checkIn(empId: EmployeeId, deviceId: String, location: String): ZIO[@@Any, AttendanceError, AttendanceRecord] =
    for {
      emp   <- requireActiveEmployee(empId)
      today  = LocalDate.now()
      _     <- attendanceRepo.findByEmployeeAndDate(empId, today).flatMap {
                 case Some(_) => ZIO.fail(AttendanceError.AlreadyCheckedIn(empId, today))
                 case None    => ZIO.unit
               }
      shift <- shiftRepo.findById(emp.shiftId).flatMap {
                 case Some(s) => ZIO.succeed(s)
                 case None    => ZIO.fail(AttendanceError.ShiftNotFound(emp.shiftId))
               }
      now    = Instant.now()
      status = computeCheckInStatus(now, shift, today)
      late   = computeLateMinutes(now, shift, today)
      record = AttendanceRecord(
                 id           = AttendanceId.generate(),
                 employeeId   = empId,
                 date         = today,
                 checkIn      = Some(now),
                 checkOut     = None,
                 status       = status,
                 lateMinutes  = late
               )
      saved <- attendanceRepo.save(record)
      event  = EmployeeCheckedIn(empId, saved.id, now, deviceId, location)
      _     <- publisher.publish(event).
      _     <- ZIO.logInfo(s"Check-in: ${emp.name} | Status: $status | Late: ${late}min")
    } yield saved

  // ── Core check-out logic ─────────────────────────────────
  def checkOut(empId: EmployeeId, deviceId: String): ZIO[Any, AttendanceError, AttendanceRecord] =
    for {
      emp    <- requireActiveEmployee(empId)
      today   = LocalDate.now()
      record <- attendanceRepo.findByEmployeeAndDate(empId, today).flatMap {
                  case Some(r) if r.checkOut.isDefined =>
                    ZIO.fail(AttendanceError.AlreadyCheckedOut(empId, today))
                  case Some(r) => ZIO.succeed(r)
                  case None    => ZIO.fail(AttendanceError.NotCheckedIn(empId, today))
                }
      shift  <- shiftRepo.findById(emp.shiftId).flatMap {
                  case Some(s) => ZIO.succeed(s)
                  case None    => ZIO.fail(AttendanceError.ShiftNotFound(emp.shiftId))
                }
      now     = Instant.now()
      checkIn = record.checkIn.get
      worked  = Duration.between(checkIn, now).toMinutes.toInt - record.breakMinutes
      overtime= computeOvertime(now, shift, today)
      status  = computeFinalStatus(worked, shift, record.status)
      updated = record.copy(
                  checkOut        = Some(now),
                  workingMinutes  = worked.max(0),
                  overtimeMinutes = overtime,
                  status          = status,
                  updatedAt       = Instant.now()
                )
      saved  <- attendanceRepo.update(updated)
      event   = EmployeeCheckedOut(empId, saved.id, now, worked, overtime)
      _      <- publisher.publish(event).ignore
      _      <- ZIO.logInfo(s"Check-out: ${emp.name} | Worked: ${worked}min | OT: ${overtime}min")
    } yield saved

  // ── Biometric-triggered check-in ─────────────────────────
  def checkInByBiometric(bid: BiometricId, deviceId: String, location: String): ZIO[Any, AttendanceError, AttendanceRecord] =
    employeeRepo.findByBiometricId(bid).flatMap {
      case Some(emp) => checkIn(emp.id, deviceId, location)
      case None      => ZIO.fail(AttendanceError.BiometricNotLinked(bid))
    }

  // ── Biometric-triggered check-out ────────────────────────
  def checkOutByBiometric(bid: BiometricId, deviceId: String): ZIO[Any, AttendanceError, AttendanceRecord] =
    employeeRepo.findByBiometricId(bid).flatMap {
      case Some(emp) => checkOut(emp.id, deviceId)
      case None      => ZIO.fail(AttendanceError.BiometricNotLinked(bid))
    }

  def getToday(empId: EmployeeId): ZIO[Any, AttendanceError, Option[AttendanceRecord]] =
    attendanceRepo.findByEmployeeAndDate(empId, LocalDate.now())

  def getByDateRange(empId: EmployeeId, from: LocalDate, to: LocalDate): ZIO[Any, AttendanceError, List[AttendanceRecord]] =
    if from.isAfter(to) then ZIO.fail(AttendanceError.InvalidDateRange(from, to))
    else attendanceRepo.findByEmployee(empId, from, to)

  // ── Daily report ─────────────────────────────────────────
  def getDailyReport(date: LocalDate): ZIO[Any, AttendanceError, DailyReport] =
    for {
      records  <- attendanceRepo.findByDate(date)
      total    <- employeeRepo.count()
    } yield DailyReport(
      date           = date,
      totalEmployees = total.toInt,
      present        = records.count(r => r.status == AttendanceStatus.Present || r.status == AttendanceStatus.Late),
      absent         = records.count(_.status == AttendanceStatus.Absent),
      late           = records.count(_.status == AttendanceStatus.Late),
      onLeave        = records.count(_.status == AttendanceStatus.OnLeave),
      halfDay        = records.count(_.status == AttendanceStatus.HalfDay),
      records        = records
    )

  // ── Mark absents — run as a scheduled job at end of day ──
  def markAbsents(date: LocalDate): ZIO[Any, AttendanceError, Int] =
    for {
      allEmps  <- employeeRepo.findAll(active = true)
      allIds    = allEmps.map(_.id)
      absentIds <- attendanceRepo.findAbsentEmployees(date, allIds)
      _        <- ZIO.foreach(absentIds) { empId =>
                    val record = AttendanceRecord(
                      id         = AttendanceId.generate(),
                      employeeId = empId,
                      date       = date,
                      checkIn    = None,
                      checkOut   = None,
                      status     = AttendanceStatus.Absent
                    )
                    attendanceRepo.save(record) *>
                    publisher.publish(EmployeeMarkedAbsent(empId, date)).ignore
                  }
      _        <- ZIO.logInfo(s"Marked ${absentIds.length} employees absent for $date")
    } yield absentIds.length

  // ── Admin override ────────────────────────────────────────
  def overrideAttendance(id: AttendanceId, status: AttendanceStatus, notes: String): ZIO[Any, AttendanceError, AttendanceRecord] =
    attendanceRepo.findById(id).flatMap {
      case Some(r) =>
        val updated = r.copy(status = status, notes = notes, updatedAt = Instant.now())
        attendanceRepo.update(updated)
      case None =>
        ZIO.fail(AttendanceError.DatabaseError(new Exception(s"Record $id not found")))
    }

  // ── Private helpers ───────────────────────────────────────
  private def requireActiveEmployee(id: EmployeeId): ZIO[Any, AttendanceError, Employee] =
    employeeRepo.findById(id).flatMap {
      case Some(e) if e.isActive => ZIO.succeed(e)
      case Some(_)               => ZIO.fail(AttendanceError.EmployeeNotActive(id))
      case None                  => ZIO.fail(AttendanceError.EmployeeNotFound(id))
    }

  private def computeCheckInStatus(now: Instant, shift: Shift, date: LocalDate): AttendanceStatus = {
    if shift.isFlexible then AttendanceStatus.Present
    else {
      val shiftStart  = date.atTime(shift.startTime).toInstant(java.time.ZoneOffset.UTC)
      val graceEnd    = shiftStart.plusSeconds(shift.graceMinutes * 60L)
      if now.isBefore(graceEnd) then AttendanceStatus.Present
      else AttendanceStatus.Late
    }
  }

  private def computeLateMinutes(now: Instant, shift: Shift, date: LocalDate): Int = {
    if shift.isFlexible then 0
    else {
      val shiftStart = date.atTime(shift.startTime).toInstant(java.time.ZoneOffset.UTC)
      val graceEnd   = shiftStart.plusSeconds(shift.graceMinutes * 60L)
      if now.isBefore(graceEnd) then 0
      else Duration.between(graceEnd, now).toMinutes.toInt.max(0)
    }
  }

  private def computeOvertime(now: Instant, shift: Shift, date: LocalDate): Int = {
    if shift.isFlexible then 0
    else {
      val shiftEnd = date.atTime(shift.endTime).toInstant(java.time.ZoneOffset.UTC)
      if now.isAfter(shiftEnd) then Duration.between(shiftEnd, now).toMinutes.toInt.max(0)
      else 0
    }
  }

  private def computeFinalStatus(workedMinutes: Int, shift: Shift, current: AttendanceStatus): AttendanceStatus = {
    val halfDayThreshold = (shift.totalHours * 60 * 0.5).toInt
    if workedMinutes < halfDayThreshold then AttendanceStatus.HalfDay
    else current
  }
}

object AttendanceService {
  val live: ZLayer[EmployeeRepository & AttendanceRepository & ShiftRepository & AttendanceEventPublisher, Nothing, AttendanceService] =
    ZLayer {
      for {
        er  <- ZIO.service[EmployeeRepository]
        ar  <- ZIO.service[AttendanceRepository]
        sr  <- ZIO.service[ShiftRepository]
        pub <- ZIO.service[AttendanceEventPublisher]
      } yield AttendanceServiceLive(er, ar, sr, pub)
    }

  def checkIn(empId: EmployeeId, deviceId: String, location: String) =
    ZIO.serviceWithZIO[AttendanceService](_.checkIn(empId, deviceId, location))

  def checkOut(empId: EmployeeId, deviceId: String) =
    ZIO.serviceWithZIO[AttendanceService](_.checkOut(empId, deviceId))

  def checkInByBiometric(bid: BiometricId, deviceId: String, location: String) =
    ZIO.serviceWithZIO[AttendanceService](_.checkInByBiometric(bid, deviceId, location))

  def getDailyReport(date: LocalDate) =
    ZIO.serviceWithZIO[AttendanceService](_.getDailyReport(date))

  def markAbsents(date: LocalDate) =
    ZIO.serviceWithZIO[AttendanceService](_.markAbsents(date))
}

```


#### Short summary: 

empty definition using pc, found symbol in pc: scala/Any#
