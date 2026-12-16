package lk.ousl.pulsehealth;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

final class Api {
    private Api() {}

    record NewHospital(@NotBlank @Size(max=150) String hospitalName,
                       @NotBlank @Size(max=200) String location) {}
    record NewPatient(@NotNull UUID hospitalId, @NotBlank @Size(max=150) String patientName,
                      @NotNull @PastOrPresent LocalDate dateOfBirth, @Size(max=20) String gender) {}
    record PatientUpdate(@NotBlank @Size(max=150) String patientName,
                         @NotNull @PastOrPresent LocalDate dateOfBirth, @Size(max=20) String gender) {}
    record NewDevice(@NotNull UUID hospitalId, @NotBlank @Size(max=80) String deviceType,
                     @NotBlank @Size(max=100) String serialNumber) {
        String canonicalSerial() { return serialNumber.strip().toUpperCase(java.util.Locale.ROOT); }
    }
    record NewAssignment(@NotNull UUID deviceId, @NotNull UUID patientId) {}

    record HospitalView(UUID hospitalId, String hospitalName, String location, String status) {
        HospitalView(Hospital h) { this(h.hospitalId, h.hospitalName, h.location, h.status); }
    }
    record PatientView(UUID patientId, UUID hospitalId, String patientName, LocalDate dateOfBirth,
                       String gender, String status) {
        PatientView(Patient p) {
            this(p.patientId, p.hospitalId, p.patientName, p.dateOfBirth, p.gender, p.status);
        }
    }
    record DeviceView(UUID deviceId, UUID hospitalId, String deviceType, String serialNumber, String status) {
        DeviceView(Device d) { this(d.deviceId, d.hospitalId, d.deviceType, d.serialNumber, d.status); }
    }
    record AssignmentView(UUID assignmentId, UUID deviceId, UUID patientId, UUID hospitalId,
                          String assignmentStatus, Instant assignedAt, Instant unassignedAt) {
        AssignmentView(Assignment a) {
            this(a.assignmentId, a.deviceId, a.patientId, a.hospitalId, a.status, a.assignedAt, a.unassignedAt);
        }
    }
    record Lookup(UUID deviceId, UUID patientId, UUID hospitalId, String assignmentStatus) {}
    record Result<T>(boolean success, String message, T data) {
        static <T> Result<T> ok(T data) { return new Result<>(true, "Operation completed successfully", data); }
    }
    record ErrorBody(boolean success, String message, String errorCode) {}
}
