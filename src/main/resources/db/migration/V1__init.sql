-- V1__init.sql — Flyway migration, runs automatically on startup

CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- ── Shifts ──────────────────────────────────────────────────────────────
CREATE TABLE shifts (
  id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
  name            VARCHAR(100) NOT NULL,
  start_time      TIME NOT NULL,
  end_time        TIME NOT NULL,
  grace_minutes   INT NOT NULL DEFAULT 15,
  working_days    VARCHAR(100) NOT NULL,  -- comma-separated: MONDAY,TUESDAY,...
  is_flexible     BOOLEAN NOT NULL DEFAULT FALSE,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ── Employees ────────────────────────────────────────────────────────────
CREATE TABLE employees (
  id               UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
  employee_code    VARCHAR(20) UNIQUE NOT NULL,
  name             VARCHAR(200) NOT NULL,
  email            VARCHAR(200) UNIQUE NOT NULL,
  department       VARCHAR(50) NOT NULL,
  designation      VARCHAR(100) NOT NULL,
  employment_type  VARCHAR(20) NOT NULL,
  shift_id         UUID NOT NULL REFERENCES shifts(id),
  biometric_id     VARCHAR(100) UNIQUE NOT NULL,
  joining_date     DATE NOT NULL,
  base_salary      NUMERIC(12,2) NOT NULL,
  is_active        BOOLEAN NOT NULL DEFAULT TRUE,
  created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_employees_biometric ON employees(biometric_id);
CREATE INDEX idx_employees_department ON employees(department);

-- ── Attendance ────────────────────────────────────────────────────────────
CREATE TABLE attendance (
  id                UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
  employee_id       UUID NOT NULL REFERENCES employees(id),
  date              DATE NOT NULL,
  check_in          TIMESTAMPTZ,
  check_out         TIMESTAMPTZ,
  break_minutes     INT NOT NULL DEFAULT 0,
  status            VARCHAR(20) NOT NULL,
  working_minutes   INT NOT NULL DEFAULT 0,
  overtime_minutes  INT NOT NULL DEFAULT 0,
  late_minutes      INT NOT NULL DEFAULT 0,
  notes             TEXT NOT NULL DEFAULT '',
  created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  UNIQUE(employee_id, date)   -- one record per employee per day
);

CREATE INDEX idx_attendance_date        ON attendance(date);
CREATE INDEX idx_attendance_employee    ON attendance(employee_id);
CREATE INDEX idx_attendance_status      ON attendance(status);
CREATE INDEX idx_attendance_emp_date    ON attendance(employee_id, date);

-- ── Leave Requests ─────────────────────────────────────────────────────────
CREATE TABLE leave_requests (
  id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
  employee_id   UUID NOT NULL REFERENCES employees(id),
  leave_type    VARCHAR(20) NOT NULL,
  from_date     DATE NOT NULL,
  to_date       DATE NOT NULL,
  reason        TEXT NOT NULL,
  status        VARCHAR(20) NOT NULL DEFAULT 'Pending',
  approved_by   UUID REFERENCES employees(id),
  applied_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_leave_employee ON leave_requests(employee_id);
CREATE INDEX idx_leave_status   ON leave_requests(status);
CREATE INDEX idx_leave_dates    ON leave_requests(from_date, to_date);

-- ── Biometric Log ──────────────────────────────────────────────────────────
CREATE TABLE biometric_logs (
  id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
  biometric_id  VARCHAR(100) NOT NULL,
  event         VARCHAR(20) NOT NULL,
  timestamp     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  device_id     VARCHAR(50) NOT NULL,
  location      VARCHAR(100) NOT NULL
);

CREATE INDEX idx_bio_timestamp   ON biometric_logs(timestamp);
CREATE INDEX idx_bio_biometric   ON biometric_logs(biometric_id);

-- ── Seed shifts ────────────────────────────────────────────────────────────
INSERT INTO shifts (id, name, start_time, end_time, grace_minutes, working_days, is_flexible) VALUES
  ('aaaa0000-0000-0000-0000-000000000001', 'Morning',  '09:00', '18:00', 15, 'MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY', FALSE),
  ('aaaa0000-0000-0000-0000-000000000002', 'Night',    '21:00', '06:00', 15, 'MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY', FALSE),
  ('aaaa0000-0000-0000-0000-000000000003', 'Flexible', '08:00', '20:00', 60, 'MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY', TRUE);
