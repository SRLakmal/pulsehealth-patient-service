package lk.ousl.pulsehealth;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "hospitals")
class Hospital {
    @Id UUID hospitalId = UUID.randomUUID();
    String hospitalName;
    String location;
    String status = "ACTIVE";
}

@Entity
@Table(name = "patients")
class Patient {
    @Id UUID patientId = UUID.randomUUID();
    UUID hospitalId;
    String patientName;
    LocalDate dateOfBirth;
    String gender;
    String status = "ACTIVE";
}

@Entity
@Table(name = "devices")
class Device {
    @Id UUID deviceId = UUID.randomUUID();
    UUID hospitalId;
    String deviceType;
    String serialNumber;
    String status = "ACTIVE";
}

@Entity
@Table(name = "device_assignments")
class Assignment {
    @Id UUID assignmentId = UUID.randomUUID();
    UUID hospitalId;
    UUID deviceId;
    UUID patientId;
    Instant assignedAt;
    Instant unassignedAt;
    String status = "ACTIVE";
}
