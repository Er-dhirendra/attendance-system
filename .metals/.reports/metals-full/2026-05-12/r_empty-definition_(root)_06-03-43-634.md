error id: file://<WORKSPACE>/src/main/scala/com/attendance/kafka/EventPublisher.scala:scala/Nothing#
file://<WORKSPACE>/src/main/scala/com/attendance/kafka/EventPublisher.scala
empty definition using pc, found symbol in pc: scala/Nothing#
empty definition using semanticdb
empty definition using fallback
non-local guesses:
	 -com/attendance/domain/Nothing#
	 -zio/Nothing#
	 -zio/kafka/producer/Nothing#
	 -zio/kafka/serde/Nothing#
	 -Nothing#
	 -scala/Predef.Nothing#
offset: 3686
uri: file://<WORKSPACE>/src/main/scala/com/attendance/kafka/EventPublisher.scala
text:
```scala
package com.attendance.kafka

import com.attendance.domain.*
import zio.*
import zio.kafka.producer.*
import zio.kafka.serde.*
import org.apache.kafka.clients.producer.ProducerRecord
import zio.kafka.consumer.diagnostics.Diagnostics
// ─────────────────────────────────────────────────────────────
// TOPICS
// ─────────────────────────────────────────────────────────────
object KafkaTopics {
  val AttendanceEvents = "attendance-events" // check-in / check-out
  val LeaveEvents = "leave-events" // leave approved / rejected
  val AbsentEvents = "absent-events" // daily absent marking
  val PayrollEvents = "payroll-events" // month-end payroll
}

// ─────────────────────────────────────────────────────────────
// PUBLISHER TRAIT
// ─────────────────────────────────────────────────────────────
trait AttendanceEventPublisher {
  def publish(event: AttendanceEvent): ZIO[Any, AttendanceError, Unit]
}

// ─────────────────────────────────────────────────────────────
// KAFKA IMPLEMENTATION
// ─────────────────────────────────────────────────────────────
final class KafkaAttendanceEventPublisher(producer: Producer)
    extends AttendanceEventPublisher {

  def publish(event: AttendanceEvent): ZIO[Any, AttendanceError, Unit] = {
    val (topic, key, payload) = event match {
      case e: EmployeeCheckedIn =>
        (
          KafkaTopics.AttendanceEvents,
          e.employeeId.show,
          s"""{"type":"CheckIn","employeeId":"${e.employeeId.show}","attendanceId":"${e.attendanceId.show}","checkInTime":"${e.checkInTime}","deviceId":"${e.deviceId}","location":"${e.location}","timestamp":"${e.timestamp}"}"""
        )

      case e: EmployeeCheckedOut =>
        (
          KafkaTopics.AttendanceEvents,
          e.employeeId.show,
          s"""{"type":"CheckOut","employeeId":"${e.employeeId.show}","attendanceId":"${e.attendanceId.show}","checkOutTime":"${e.checkOutTime}","workingMinutes":${e.workingMinutes},"overtimeMinutes":${e.overtimeMinutes},"timestamp":"${e.timestamp}"}"""
        )

      case e: EmployeeMarkedAbsent =>
        (
          KafkaTopics.AbsentEvents,
          e.employeeId.show,
          s"""{"type":"MarkedAbsent","employeeId":"${e.employeeId.show}","date":"${e.date}","timestamp":"${e.timestamp}"}"""
        )

      case e: LeaveApproved =>
        (
          KafkaTopics.LeaveEvents,
          e.employeeId.show,
          s"""{"type":"LeaveApproved","employeeId":"${e.employeeId.show}","leaveId":"${e.leaveId}","leaveType":"${e.leaveType}","fromDate":"${e.fromDate}","toDate":"${e.toDate}","timestamp":"${e.timestamp}"}"""
        )
    }

    val record = ProducerRecord[String, String](key, payload)

    producer
      .produce(record, Serde.string, Serde.string)
      .mapError(e => AttendanceError.KafkaError(e))
      .tapBoth(
        e =>
          ZIO.logError(
            s"Kafka publish failed for ${event.employeeId.show}: $e"
          ),
        _ => ZIO.logDebug(s"Published ${event.getClass.getSimpleName} → $topic")
      )
      .unit
  }
}

object KafkaAttendanceEventPublisher {
  val layer: ZLayer[Producer, Nothing, AttendanceEventPublisher] =
    ZLayer {
      ZIO.service[Producer].map(new KafkaAttendanceEventPublisher(_))
    }
}

// ─────────────────────────────────────────────────────────────
// NO-OP — used in tests, no Kafka needed
// ─────────────────────────────────────────────────────────────
final class NoOpEventPublisher extends AttendanceEventPublisher {
  def publish(event: AttendanceEvent): ZIO[Any, AttendanceError, Unit] =
    ZIO.logDebug(
      s"[NoOp] ${event.getClass.getSimpleName} for ${event.employeeId.show}"
    )
}

object NoOpEventPublisher {
  val layer: ZLayer[Any, @@Nothing, AttendanceEventPublisher] =
    ZLayer.succeed(new NoOpEventPublisher())
}

// ─────────────────────────────────────────────────────────────
// CONSUMER — downstream services read these events
// e.g. Notification Service, HR Dashboard, Payroll System
// ─────────────────────────────────────────────────────────────
object AttendanceEventConsumer {

  import zio.kafka.consumer.*

  def consumeAttendanceEvents(
      bootstrapServers: String,
      groupId: String
  ): ZIO[Any, Throwable, Unit] = {
    val settings = ConsumerSettings(List(bootstrapServers))
      .withGroupId(groupId)
      .withClientId("attendance-consumer")
    ZIO
      .scoped {
        Consumer
          .plainStream(
            Subscription.topics(
              KafkaTopics.AttendanceEvents,
              KafkaTopics.LeaveEvents,
              KafkaTopics.AbsentEvents
            ),
            Serde.string,
            Serde.string
          )
          .tap { record =>
            processRecord(record.key, record.value, record.record.topic())
              .tapError(e => ZIO.logError(s"Failed processing record: $e"))
              .ignore
          }
          .map(_.offset)
          .aggregateAsync(Consumer.offsetBatches)
          .mapZIO(_.commit)
          .runDrain
      }
      .provide(
        ZLayer.succeed(settings),
        ZLayer.succeed(Diagnostics.NoOp),
        Consumer.live
      )
  }
  private def processRecord(
      key: String,
      value: String,
      topic: String
  ): ZIO[Any, Throwable, Unit] =
    ZIO.logInfo(s"[$topic] key=$key payload=${value.take(120)}")
    // In real system: parse, route to notification / HR / payroll service
}

```


#### Short summary: 

empty definition using pc, found symbol in pc: scala/Nothing#