package lk.ousl.pulsehealth;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static lk.ousl.pulsehealth.Api.*;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
class RegistryService {
    private final EntityManager db;

    RegistryService(EntityManager db) { this.db = db; }

    HospitalView register(NewHospital input) {
        Hospital hospital = new Hospital();
        hospital.hospitalName = input.hospitalName().strip();
        hospital.location = input.location().strip();
        db.persist(hospital);
        return new HospitalView(hospital);
    }

    private Hospital hospital(UUID id) {
        Hospital h = db.find(Hospital.class, id);
        if (h == null) throw new ApiProblem(NOT_FOUND, "HOSPITAL_NOT_FOUND", "Unknown hospital");
        return h;
    }

    private void requireActiveHospital(UUID id) {
        if (!"ACTIVE".equals(hospital(id).status))
            throw new ApiProblem(CONFLICT, "HOSPITAL_INACTIVE", "Hospital is inactive");
    }

    @Transactional(readOnly=true)
    HospitalView getHospital(UUID id) { return new HospitalView(hospital(id)); }

    PatientView register(NewPatient input) {
        requireActiveHospital(input.hospitalId());
        Patient p = new Patient();
        p.hospitalId = input.hospitalId();
        p.patientName = input.patientName().strip();
        p.dateOfBirth = input.dateOfBirth();
        p.gender = input.gender();
        db.persist(p);
        return new PatientView(p);
    }

    private Patient patient(UUID id) {
        Patient p = db.find(Patient.class, id);
        if (p == null) throw new ApiProblem(NOT_FOUND, "PATIENT_NOT_FOUND", "Unknown patient");
        return p;
    }

    @Transactional(readOnly=true)
    PatientView getPatient(UUID id) { return new PatientView(patient(id)); }

    @Transactional(readOnly=true)
    List<PatientView> listPatients() {
        return db.createQuery("from Patient order by patientId", Patient.class).getResultList()
                .stream().map(PatientView::new).toList();
    }

    PatientView update(UUID id, PatientUpdate input) {
        Patient p = patient(id);
        p.patientName = input.patientName().strip();
        p.dateOfBirth = input.dateOfBirth();
        p.gender = input.gender();
        return new PatientView(p);
    }

    @Transactional(readOnly=true)
    DeviceView getDevice(UUID id) { return new DeviceView(device(id, LockModeType.NONE)); }

    DeviceView register(NewDevice input) {
        requireActiveHospital(input.hospitalId());
        Device d = new Device();
        d.hospitalId = input.hospitalId();
        d.deviceType = input.deviceType().strip();
        d.serialNumber = input.canonicalSerial();
        if (db.createQuery("select count(d) from Device d where d.serialNumber=:serial", Long.class)
                .setParameter("serial", d.serialNumber).getSingleResult() > 0)
            throw new ApiProblem(CONFLICT, "DUPLICATE_SERIAL", "Serial number already registered");
        db.persist(d);
        return new DeviceView(d);
    }

    private Device device(UUID id, LockModeType lock) {
        Device d = db.find(Device.class, id, lock);
        if (d == null) throw new ApiProblem(NOT_FOUND, "DEVICE_NOT_FOUND", "Unknown device");
        return d;
    }

    private Assignment active(UUID id) {
        return db.createQuery("from Assignment where deviceId=:id and status='ACTIVE'", Assignment.class)
                .setParameter("id", id).getResultList().stream().findFirst().orElse(null);
    }

    private Assignment requireAssignment(UUID id) {
        Assignment a = active(id);
        if (a == null) throw new ApiProblem(NOT_FOUND, "DEVICE_NOT_ASSIGNED", "Device has no active assignment");
        return a;
    }

    AssignmentView assign(NewAssignment input) {
        // Serialize assignment changes for this device. Other devices remain independent.
        Device d = device(input.deviceId(), LockModeType.PESSIMISTIC_WRITE);
        Patient p = patient(input.patientId());
        if (!d.hospitalId.equals(p.hospitalId))
            throw new ApiProblem(CONFLICT, "HOSPITAL_MISMATCH", "Patient and device belong to different hospitals");
        requireActiveHospital(d.hospitalId);
        if (!"ACTIVE".equals(d.status) || !"ACTIVE".equals(p.status))
            throw new ApiProblem(CONFLICT, "INACTIVE_RECORD", "Patient and device must both be active");
        if (active(d.deviceId) != null)
            throw new ApiProblem(CONFLICT, "DEVICE_ALREADY_ASSIGNED", "Release the current assignment first");
        Assignment a = new Assignment();
        a.deviceId = d.deviceId;
        a.patientId = p.patientId;
        a.hospitalId = d.hospitalId;
        a.assignedAt = Instant.now();
        db.persist(a);
        return new AssignmentView(a);
    }

    @Transactional(readOnly=true)
    Lookup lookup(UUID id) {
        Device d = device(id, LockModeType.NONE);
        Assignment a = requireAssignment(id);
        requireActiveHospital(d.hospitalId);
        if (!"ACTIVE".equals(d.status) || !"ACTIVE".equals(patient(a.patientId).status))
            throw new ApiProblem(CONFLICT, "INACTIVE_RECORD", "Device or patient is inactive");
        return new Lookup(id, a.patientId, a.hospitalId, a.status);
    }

    AssignmentView release(UUID id, UUID expectedAssignment) {
        device(id, LockModeType.PESSIMISTIC_WRITE);
        Assignment a = requireAssignment(id);
        if (expectedAssignment != null && !expectedAssignment.equals(a.assignmentId))
            throw new ApiProblem(CONFLICT, "ASSIGNMENT_CHANGED", "The active assignment has changed");
        a.status = "RELEASED";
        a.unassignedAt = Instant.now();
        return new AssignmentView(a);
    }
}
