CREATE TABLE hospitals (
    hospital_id uuid PRIMARY KEY,
    hospital_name varchar(150) NOT NULL,
    location varchar(200) NOT NULL,
    status varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE patients (
    patient_id uuid PRIMARY KEY,
    hospital_id uuid NOT NULL REFERENCES hospitals,
    patient_name varchar(150) NOT NULL,
    date_of_birth date NOT NULL,
    gender varchar(20),
    status varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (hospital_id, patient_id)
);
CREATE TABLE devices (
    device_id uuid PRIMARY KEY,
    hospital_id uuid NOT NULL REFERENCES hospitals,
    device_type varchar(80) NOT NULL,
    serial_number varchar(100) NOT NULL UNIQUE,
    status varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    UNIQUE (hospital_id, device_id)
);
CREATE TABLE device_assignments (
    assignment_id uuid PRIMARY KEY,
    hospital_id uuid NOT NULL,
    device_id uuid NOT NULL,
    patient_id uuid NOT NULL,
    assigned_at timestamptz NOT NULL,
    unassigned_at timestamptz,
    status varchar(10) NOT NULL CHECK (status IN ('ACTIVE','RELEASED')),
    FOREIGN KEY (hospital_id,device_id) REFERENCES devices (hospital_id,device_id),
    FOREIGN KEY (hospital_id,patient_id) REFERENCES patients (hospital_id,patient_id),
    CHECK ((status='ACTIVE' AND unassigned_at IS NULL) OR
           (status='RELEASED' AND unassigned_at IS NOT NULL AND unassigned_at >= assigned_at))
);
CREATE UNIQUE INDEX one_active_assignment_per_device
    ON device_assignments (device_id) WHERE status='ACTIVE';
CREATE INDEX patients_by_hospital ON patients (hospital_id,patient_id);
