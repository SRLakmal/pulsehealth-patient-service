package lk.ousl.pulsehealth;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import static lk.ousl.pulsehealth.Api.*;
import static lk.ousl.pulsehealth.Api.Result.ok;
import static org.springframework.http.HttpStatus.CREATED;

@RestController
@RequestMapping("/api/v1")
class RegistryController {
    private final RegistryService service;

    RegistryController(RegistryService service) { this.service = service; }

    @PostMapping("/hospitals")
    @ResponseStatus(CREATED)
    Result<HospitalView> registerHospital(@Valid @RequestBody NewHospital input) {
        return ok(service.register(input));
    }

    @GetMapping("/hospitals/{id}")
    Result<HospitalView> hospital(@PathVariable UUID id) {
        return ok(service.getHospital(id));
    }

    @PostMapping("/patients")
    @ResponseStatus(CREATED)
    Result<PatientView> registerPatient(@Valid @RequestBody NewPatient input) {
        return ok(service.register(input));
    }

    @GetMapping("/patients/{id}")
    Result<PatientView> patient(@PathVariable UUID id) {
        return ok(service.getPatient(id));
    }

    @GetMapping("/patients")
    Result<List<PatientView>> patients() {
        return ok(service.listPatients());
    }

    @PutMapping("/patients/{id}")
    Result<PatientView> update(@PathVariable UUID id, @Valid @RequestBody PatientUpdate input) {
        return ok(service.update(id, input));
    }

    @PostMapping("/devices")
    @ResponseStatus(CREATED)
    Result<DeviceView> registerDevice(@Valid @RequestBody NewDevice input) {
        return ok(service.register(input));
    }

    @GetMapping("/devices/{id}")
    Result<DeviceView> device(@PathVariable UUID id) {
        return ok(service.getDevice(id));
    }

    @PostMapping("/devices/assignments")
    @ResponseStatus(CREATED)
    Result<AssignmentView> assign(@Valid @RequestBody NewAssignment input) {
        return ok(service.assign(input));
    }

    @GetMapping("/devices/{id}/patient")
    Result<Lookup> lookup(@PathVariable UUID id) {
        return ok(service.lookup(id));
    }

    @PutMapping("/devices/{id}/unassign")
    Result<AssignmentView> release(@PathVariable UUID id, @RequestParam(required=false) UUID assignmentId) {
        return ok(service.release(id, assignmentId));
    }
}
