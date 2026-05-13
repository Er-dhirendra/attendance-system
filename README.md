# Attendance Management System


A production-grade **Office Employee Attendance Management System** built with a modern Scala stack. Features biometric simulation, shift management, leave workflow, payroll hours calculation, and real-time Kafka event streaming.

---

## Architecture

```
┌───────────────────────────────────────────────────────────────────┐
│               Biometric Devices / Web Client                      │
│          (Fingerprint Reader / Card Swipe / REST API)             │
└──────────────────────────┬────────────────────────────────────────┘
                           │ HTTP (JSON)
                           ▼
┌───────────────────────────────────────────────────────────────────┐
│                    ZIO HTTP Layer                                 │
│  POST /attendance/biometric  ← main device entry point            │
│  POST /attendance/checkin/:id                                     │
│  POST /attendance/checkout/:id                                    │
│  GET  /attendance/report/daily                                    │
│  POST /leave/apply  PUT /leave/approve                            │
│  GET  /payroll/:id  GET /payroll/report                           │
└───────────────┬───────────────────────────────────────────────────┘
                │ ZIO effects (typed errors)
                ▼
┌───────────────────────────────────────────────────────────────────┐
│                     Service Layer                                 │
│  AttendanceService  ← check-in/out, state machine, reports        │
│  LeaveService       ← apply, approve, reject, balance             │
│  PayrollService     ← monthly hours, OT calc, net pay             │
│  BiometricService   ← hardware sim, employee ↔ biometric link     │
└──────┬──────────────────────────────────────────┬────────────────-┘
       │                                          │
       ▼                                          ▼
┌──────────────┐                      ┌──────────────────────────┐
│  Repository  │                      │   Kafka Publisher        │
│  Layer       │                      │                          │
│  ├─ Employee │                      │  attendance-events topic │
│  ├─ Attend.  │                      │  leave-events topic      │
│  ├─ Shift    │                      │  absent-events topic     │
│  └─ Leave    │                      │                          │
│  (In-Memory  │                      │  Downstream consumers:   │
│   / Postgres)│                      │  ├─ Notification Service │
└──────┬───────┘                      │  ├─ HR Dashboard         │
       │                              │  └─ Payroll System       │
       ▼                              └──────────────────────────┘
┌──────────────┐
│  PostgreSQL  │
│  (Flyway     │
│   migrations)│
└──────────────┘
```

---

## Key Design Patterns

### 1. Biometric-First Check-In
The main entry point is a biometric scan — employee taps card or scans finger:
```
BiometricId("BIO-EMP001") → find employee → check in / check out
```
No employee ID needed at the device — just the biometric token.

### 2. Shift State Machine
Check-in status is computed automatically from shift config:
```
Check-in time ≤ shiftStart + graceMinutes  →  Present
Check-in time >  shiftStart + graceMinutes  →  Late
Working hours < 50% of shift hours          →  HalfDay
```

### 3. Typed Errors — No Hidden Failures
```scala
def checkIn(empId: EmployeeId, ...): ZIO[Any, AttendanceError, AttendanceRecord]
//                                               ↑
//               Compiler forces caller to handle every failure case
```

### 4. EOD Scheduler
A background fiber runs every minute, marks absents at 23:55 daily, and publishes `EmployeeMarkedAbsent` events to Kafka.

### 5. Swappable Layers
```scala
// Tests (no DB, no Kafka, runs in milliseconds)
InMemoryEmployeeRepository.layer
NoOpEventPublisher.layer

// Production (real Postgres + Kafka)
PostgresEmployeeRepository.layer
KafkaAttendanceEventPublisher.layer
```

---

## Tech Stack

| Component | Technology |
|---|---|
| Language | Scala 3.3.1 |
| Effects & DI | ZIO 2 + ZLayer |
| HTTP Server | ZIO HTTP 3 |
| Messaging | Apache Kafka + ZIO Kafka |
| Database | PostgreSQL + Doobie + Flyway |
| Build | SBT + sbt-assembly |
| Container | Docker + Docker Compose |
| CI | GitHub Actions |

---

## Running Locally

### Option A — Docker Compose (everything included)
```bash
docker-compose up
# App:       http://localhost:8080
# Kafka UI:  http://localhost:9090
```

### Option B — SBT only (in-memory, no external deps)
```bash
sbt run
```
### Docker Compose down/stop(everything included)
```bash
docker-compose down -v
```
---

## API Reference & curl Examples

### Health
```bash
curl http://localhost:8080/health
# {"status":"UP","service":"attendance-system","version":"1.0.0"}
```

### Biometric Scan (main device endpoint)
```bash
# Employee taps card at main gate → auto check-in
curl -X POST http://localhost:8080/api/v1/attendance/biometric \
  -H "Content-Type: application/json" \
  -d '{"biometricId":"BIO-EMP001","deviceId":"GATE-1","location":"Main Gate"}'
```

### Manual Check-In
```bash
curl -X POST http://localhost:8080/api/v1/attendance/checkin/bbbb0000-0000-0000-0000-000000000001 \
  -H "Content-Type: application/json" \
  -d '{"deviceId":"GATE-1","location":"Main Gate"}'
```

### Check-Out
```bash
curl -X POST http://localhost:8080/api/v1/attendance/checkout/bbbb0000-0000-0000-0000-000000000001 \
  -H "Content-Type: application/json" \
  -d '{"deviceId":"GATE-1"}'
```

### Today's Record
```bash
curl http://localhost:8080/api/v1/attendance/today/bbbb0000-0000-0000-0000-000000000001
```

### Monthly Attendance
```bash
curl "http://localhost:8080/api/v1/attendance/bbbb0000-0000-0000-0000-000000000001?from=2025-01-01&to=2025-01-31"
```

### Daily Report
```bash
curl "http://localhost:8080/api/v1/attendance/report/daily?date=2025-01-15"
# {"date":"2025-01-15","totalEmployees":3,"present":2,"absent":1,"late":0,"onLeave":0,"halfDay":0}
```

### Apply Leave
```bash
curl -X POST http://localhost:8080/api/v1/leave/apply/bbbb0000-0000-0000-0000-000000000001 \
  -H "Content-Type: application/json" \
  -d '{"leaveType":"Casual","fromDate":"2025-02-10","toDate":"2025-02-12","reason":"Vacation"}'
```

### Approve Leave
```bash
curl -X PUT http://localhost:8080/api/v1/leave/approve/{leaveId} \
  -H "Content-Type: application/json" \
  -d '{"approvedBy":"bbbb0000-0000-0000-0000-000000000002"}'
```

### Leave Balance
```bash
curl "http://localhost:8080/api/v1/leave/balance/bbbb0000-0000-0000-0000-000000000001?year=2025"
# {"Casual":12,"Sick":12,"Earned":15,"Maternity":180,...}
```

### Payroll Summary (one employee)
```bash
curl "http://localhost:8080/api/v1/payroll/bbbb0000-0000-0000-0000-000000000001?month=1&year=2025"
```

### Monthly Payroll Report (all employees)
```bash
curl "http://localhost:8080/api/v1/payroll/report?month=1&year=2025"
```

### Mark Absents (EOD job)
```bash
curl -X POST "http://localhost:8080/api/v1/attendance/mark-absents?date=2025-01-15"
# {"markedAbsent":2,"date":"2025-01-15"}
```

---

## Demo Employees (pre-loaded)

| Code | Name | Biometric | Department | Shift | Salary |
|---|---|---|---|---|---|
| EMP-001 | Dhirendra Kumar Kashyap | BIO-EMP001 | Engineering | Morning | ₹1,50,000 |
| EMP-002 | BHAskar Sharma | BIO-EMP002 | CEO | Morning | ₹10,20,000 |
| EMP-003 | Rahul | BIO-EMP003 | Engineering | Flexible | ₹1,00,000 |

## Shifts

| Shift | Start | End | Grace | Days |
|---|---|---|---|---|
| Morning | 09:00 | 18:00 | 15 min | Mon–Fri |
| Night | 21:00 | 06:00 | 15 min | Mon–Fri |
| Flexible | 08:00 | 20:00 | 60 min | Mon–Fri |

---

## Kafka Events

| Topic | Event | Trigger |
|---|---|---|
| `attendance-events` | `EmployeeCheckedIn` | Any check-in |
| `attendance-events` | `EmployeeCheckedOut` | Any check-out |
| `absent-events` | `EmployeeMarkedAbsent` | EOD job |
| `leave-events` | `LeaveApproved` | Manager approves leave |

---

## Running Tests
```bash
sbt test
# Runs 20+ tests covering:
# - Domain logic (shift hours, state transitions)
# - Check-in / check-out flows
# - Biometric-triggered attendance
# - Leave apply / approve / balance
# - Payroll calculation
# All tests run in-memory — no Docker needed
```

---

## Author

**Dhirendra Kumar Kashyap** — Lead Software Engineer  
GitHub: [@Er-dhirendra](https://github.com/Er-dhirendra)
