error id: file://<WORKSPACE>/src/main/scala/com/attendance/repository/Repositories.scala:`<none>`.
file://<WORKSPACE>/src/main/scala/com/attendance/repository/Repositories.scala
empty definition using pc, found symbol in pc: `<none>`.
semanticdb not found
empty definition using fallback
non-local guesses:
	 -com/attendance/domain/BiometricId#
	 -zio/BiometricId#
	 -BiometricId#
	 -scala/Predef.BiometricId#
offset: 498
uri: file://<WORKSPACE>/src/main/scala/com/attendance/repository/Repositories.scala
text:
```scala
package com.attendance.repository

import com.attendance.domain.*
import zio.*
import java.time.{LocalDate, Instant}

// ─────────────────────────────────────────────────────────────
// REPOSITORY TRAITS — program to interfaces
// ─────────────────────────────────────────────────────────────
trait EmployeeRepository {
  def save(employee: Employee): ZIO[Any, AttendanceError, Employee]
  def findById(id: EmployeeId): ZIO[Any, AttendanceError, Option[Employee]]
  def findByBiometricId(bid: Biome@@tricId): ZIO[Any, AttendanceError, Option[Employee]]
  def findByCode(code: String): ZIO[Any, AttendanceError, Option[Employee]]
  def findAll(active: Boolean = true): ZIO[Any, AttendanceError, List[Employee]]
  def findByDepartment(dept: Department): ZIO[Any, AttendanceError, List[Employee]]
  def update(employee: Employee): ZIO[Any, AttendanceError, Employee]
  def deactivate(id: EmployeeId): ZIO[Any, AttendanceError, Unit]
  def count(): ZIO[Any, AttendanceError, Long]
}

trait AttendanceRepository {
  def save(record: AttendanceRecord): ZIO[Any, AttendanceError, AttendanceRecord]
  def findById(id: AttendanceId): ZIO[Any, AttendanceError, Option[AttendanceRecord]]
  def findByEmployeeAndDate(empId: EmployeeId, date: LocalDate): ZIO[Any, AttendanceError, Option[AttendanceRecord]]
  def findByDate(date: LocalDate): ZIO[Any, AttendanceError, List[AttendanceRecord]]
  def findByEmployee(empId: EmployeeId, from: LocalDate, to: LocalDate): ZIO[Any, AttendanceError, List[AttendanceRecord]]
  def findByDateRange(from: LocalDate, to: LocalDate): ZIO[Any, AttendanceError, List[AttendanceRecord]]
  def update(record: AttendanceRecord): ZIO[Any, AttendanceError, AttendanceRecord]
  def findAbsentEmployees(date: LocalDate, allEmployeeIds: List[EmployeeId]): ZIO[Any, AttendanceError, List[EmployeeId]]
}

trait ShiftRepository {
  def save(shift: Shift): ZIO[Any, AttendanceError, Shift]
  def findById(id: ShiftId): ZIO[Any, AttendanceError, Option[Shift]]
  def findAll(): ZIO[Any, AttendanceError, List[Shift]]
}

trait LeaveRepository {
  def save(leave: LeaveRequest): ZIO[Any, AttendanceError, LeaveRequest]
  def findById(id: LeaveId): ZIO[Any, AttendanceError, Option[LeaveRequest]]
  def findByEmployee(empId: EmployeeId): ZIO[Any, AttendanceError, List[LeaveRequest]]
  def findPending(): ZIO[Any, AttendanceError, List[LeaveRequest]]
  def update(leave: LeaveRequest): ZIO[Any, AttendanceError, LeaveRequest]
  def findByDateRange(empId: EmployeeId, from: LocalDate, to: LocalDate): ZIO[Any, AttendanceError, List[LeaveRequest]]
}

// ─────────────────────────────────────────────────────────────
// IN-MEMORY IMPLEMENTATIONS — fast tests, no DB needed
// ─────────────────────────────────────────────────────────────
final class InMemoryEmployeeRepository(
  store: Ref[Map[EmployeeId, Employee]]
) extends EmployeeRepository {

  def save(e: Employee) = store.update(_ + (e.id -> e)).as(e)

  def findById(id: EmployeeId) = store.get.map(_.get(id))

  def findByBiometricId(bid: BiometricId) =
    store.get.map(_.values.find(_.biometricId == bid))

  def findByCode(code: String) =
    store.get.map(_.values.find(_.employeeCode == code))

  def findAll(active: Boolean = true) =
    store.get.map(_.values.filter(_.isActive == active).toList)

  def findByDepartment(dept: Department) =
    store.get.map(_.values.filter(_.department == dept).toList)

  def update(e: Employee) =
    store.get.flatMap { s =>
      if s.contains(e.id) then store.update(_ + (e.id -> e)).as(e)
      else ZIO.fail(AttendanceError.EmployeeNotFound(e.id))
    }

  def deactivate(id: EmployeeId) =
    store.get.flatMap {
      case s if s.contains(id) =>
        store.update(m => m + (id -> m(id).copy(isActive = false)))
      case _ => ZIO.fail(AttendanceError.EmployeeNotFound(id))
    }

  def count() = store.get.map(_.size.toLong)
}

object InMemoryEmployeeRepository {
  val layer: ZLayer[Any, Nothing, EmployeeRepository] = ZLayer {
    Ref.make(Map.empty[EmployeeId, Employee])
      .map(new InMemoryEmployeeRepository(_))
  }
}

final class InMemoryAttendanceRepository(
  store: Ref[Map[AttendanceId, AttendanceRecord]]
) extends AttendanceRepository {

  def save(r: AttendanceRecord) = store.update(_ + (r.id -> r)).as(r)

  def findById(id: AttendanceId) = store.get.map(_.get(id))

  def findByEmployeeAndDate(empId: EmployeeId, date: LocalDate) =
    store.get.map(_.values.find(r => r.employeeId == empId && r.date == date))

  def findByDate(date: LocalDate) =
    store.get.map(_.values.filter(_.date == date).toList)

  def findByEmployee(empId: EmployeeId, from: LocalDate, to: LocalDate) =
    store.get.map(_.values.filter { r =>
      r.employeeId == empId &&
      !r.date.isBefore(from) &&
      !r.date.isAfter(to)
    }.toList.sortBy(_.date.toEpochDay))

  def findByDateRange(from: LocalDate, to: LocalDate) =
    store.get.map(_.values.filter { r =>
      !r.date.isBefore(from) && !r.date.isAfter(to)
    }.toList)

  def update(r: AttendanceRecord) =
    store.get.flatMap { s =>
      if s.contains(r.id) then store.update(_ + (r.id -> r)).as(r)
      else ZIO.fail(AttendanceError.DatabaseError(new Exception(s"Record ${r.id.show} not found")))
    }

  def findAbsentEmployees(date: LocalDate, allIds: List[EmployeeId]) =
    store.get.map { s =>
      val presentIds = s.values.filter(_.date == date).map(_.employeeId).toSet
      allIds.filterNot(presentIds.contains)
    }
}

object InMemoryAttendanceRepository {
  val layer: ZLayer[Any, Nothing, AttendanceRepository] = ZLayer {
    Ref.make(Map.empty[AttendanceId, AttendanceRecord])
      .map(new InMemoryAttendanceRepository(_))
  }
}

final class InMemoryShiftRepository(
  store: Ref[Map[ShiftId, Shift]]
) extends ShiftRepository {
  def save(s: Shift)        = store.update(_ + (s.id -> s)).as(s)
  def findById(id: ShiftId) = store.get.map(_.get(id))
  def findAll()             = store.get.map(_.values.toList)
}

object InMemoryShiftRepository {
  val layer: ZLayer[Any, Nothing, ShiftRepository] = ZLayer {
    Ref.make(Map.empty[ShiftId, Shift])
      .map(new InMemoryShiftRepository(_))
  }
}

final class InMemoryLeaveRepository(
  store: Ref[Map[LeaveId, LeaveRequest]]
) extends LeaveRepository {
  def save(l: LeaveRequest)  = store.update(_ + (l.id -> l)).as(l)
  def findById(id: LeaveId)  = store.get.map(_.get(id))
  def findByEmployee(empId: EmployeeId) =
    store.get.map(_.values.filter(_.employeeId == empId).toList)
  def findPending() =
    store.get.map(_.values.filter(_.status == LeaveStatus.Pending).toList)
  def update(l: LeaveRequest) =
    store.get.flatMap { s =>
      if s.contains(l.id) then store.update(_ + (l.id -> l)).as(l)
      else ZIO.fail(AttendanceError.LeaveNotFound(l.id))
    }
  def findByDateRange(empId: EmployeeId, from: LocalDate, to: LocalDate) =
    store.get.map(_.values.filter { l =>
      l.employeeId == empId &&
      !l.fromDate.isAfter(to) &&
      !l.toDate.isBefore(from)
    }.toList)
}

object InMemoryLeaveRepository {
  val layer: ZLayer[Any, Nothing, LeaveRepository] = ZLayer {
    Ref.make(Map.empty[LeaveId, LeaveRequest])
      .map(new InMemoryLeaveRepository(_))
  }
}

```


#### Short summary: 

empty definition using pc, found symbol in pc: `<none>`.