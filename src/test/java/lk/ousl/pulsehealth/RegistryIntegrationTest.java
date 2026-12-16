package lk.ousl.pulsehealth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@SpringBootTest(properties = {
    "spring.datasource.url=${TEST_DB_URL:jdbc:postgresql://localhost:5432/pulsehealth_test}",
    "spring.datasource.username=${TEST_DB_USER:pulsehealth}",
    "spring.datasource.password=${TEST_DB_PASSWORD:test-only}",
    "security.jwt-secret=test-only-synthetic-signing-material-never-deploy",
    "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
class RegistryIntegrationTest {
    private static final String BASE = "/api/v1";
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    String hospitalId;
    String patientId;
    String deviceId;
    String serial;
    String lookup;

    private ResultActions admin(MockHttpServletRequestBuilder req) throws Exception {
        return api.perform(req.with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_registry.admin"))));
    }

    private MockHttpServletRequestBuilder payload(MockHttpServletRequestBuilder req, Object value) throws Exception {
        return req.contentType("application/json").content(json.writeValueAsBytes(value));
    }

    private JsonNode create(String path, Object data) throws Exception {
        var response = admin(payload(post(BASE + path), data)).andExpect(status().isCreated()).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).get("data");
    }

    private String hospital() throws Exception {
        return create("/hospitals", Map.of("hospitalName","Demo Hospital","location","Colombo")).get("hospitalId").asText();
    }

    private String patient(String hospital) throws Exception {
        return create("/patients", Map.of("hospitalId",hospital,"patientName","Synthetic Case",
                "dateOfBirth","1995-05-20")).get("patientId").asText();
    }

    private Map<String,String> newDevice() {
        return Map.of("hospitalId",hospitalId,"deviceType","Monitor","serialNumber",serial);
    }

    private Map<String,String> assignment(String patient) {
        return Map.of("deviceId",deviceId,"patientId",patient);
    }

    @BeforeEach
    void setup() throws Exception {
        hospitalId = hospital();
        patientId = patient(hospitalId);
        serial = "SIM-" + UUID.randomUUID();
        deviceId = create("/devices", newDevice()).get("deviceId").asText();
        lookup = BASE + "/devices/" + deviceId + "/patient";
    }

    @Test
    void hospitalAndPatientReadUpdate() throws Exception {
        admin(get(BASE+"/hospitals/"+hospitalId)).andExpect(jsonPath("$.data.hospitalId").value(hospitalId));
        admin(get(BASE+"/patients/"+patientId)).andExpect(jsonPath("$.data.hospitalId").value(hospitalId));
        admin(get(BASE+"/patients")).andExpect(jsonPath("$.data").isArray());
        admin(payload(put(BASE+"/patients/"+patientId),
                Map.of("patientName","Updated Case","dateOfBirth","2000-02-29")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.patientName").value("Updated Case"));
        admin(get(BASE+"/patients/"+patientId)).andExpect(jsonPath("$.data.dateOfBirth").value("2000-02-29"));
    }

    @Test
    void lookupExposesOnlyIdentifiersAndState() throws Exception {
        create("/devices/assignments", assignment(patientId));
        api.perform(get(lookup).with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_device.lookup"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.patientId").value(patientId))
                .andExpect(jsonPath("$.data.deviceId").value(deviceId))
                .andExpect(jsonPath("$.data.hospitalId").value(hospitalId))
                .andExpect(jsonPath("$.data.assignmentStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.patientName").doesNotExist())
                .andExpect(jsonPath("$.data.dateOfBirth").doesNotExist());
    }

    @Test
    void duplicateAndStaleReleaseAreRejected() throws Exception {
        var original = create("/devices/assignments", assignment(patientId)).get("assignmentId").asText();
        admin(payload(post(BASE+"/devices/assignments"), assignment(patientId)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DEVICE_ALREADY_ASSIGNED"));
        String release = BASE+"/devices/"+deviceId+"/unassign?assignmentId="+original;
        admin(put(release)).andExpect(status().isOk()).andExpect(jsonPath("$.data.assignmentStatus").value("RELEASED"));
        admin(get(lookup)).andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("DEVICE_NOT_ASSIGNED"));
        String next = patient(hospitalId);
        create("/devices/assignments", assignment(next));
        admin(put(release)).andExpect(status().isConflict());
        admin(get(lookup)).andExpect(jsonPath("$.data.patientId").value(next));
        assertEquals(2, jdbc.queryForObject("select count(*) from device_assignments where device_id=?",
                Integer.class, UUID.fromString(deviceId)));
    }

    @Test
    void concurrentRequestsProduceOneActiveAssignment() throws Exception {
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (String id : List.of(patientId, patient(hospitalId))) {
                results.add(pool.submit(() -> {
                    var request = payload(post(BASE+"/devices/assignments"), assignment(id));
                    barrier.await(10, TimeUnit.SECONDS);
                    return admin(request).andReturn().getResponse().getStatus();
                }));
            }
            assertEquals(Set.of(201,409), Set.of(results.get(0).get(15, TimeUnit.SECONDS),
                    results.get(1).get(15, TimeUnit.SECONDS)));
            assertEquals(1, jdbc.queryForObject(
                    "select count(*) from device_assignments where device_id=? and status='ACTIVE'",
                    Integer.class, UUID.fromString(deviceId)));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void cannotLinkDifferentHospitals() throws Exception {
        admin(payload(post(BASE+"/devices/assignments"), assignment(patient(hospital()))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("HOSPITAL_MISMATCH"));
    }

    @Test
    void deviceDetailsRequireAdmin() throws Exception {
        String path = BASE+"/devices/"+deviceId;
        admin(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deviceId").value(deviceId))
                .andExpect(jsonPath("$.data.hospitalId").value(hospitalId))
                .andExpect(jsonPath("$.data.serialNumber").value(serial.toUpperCase(Locale.ROOT)));
        api.perform(get(path).with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_device.lookup"))))
                .andExpect(status().isForbidden());
        admin(get(BASE+"/devices/"+UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void refusesDuplicateSerial() throws Exception {
        admin(payload(post(BASE+"/devices"), newDevice())).andExpect(status().isConflict());
    }

    @Test
    void rejectsBadInputAndUnknownRecords() throws Exception {
        admin(get(BASE+"/devices/bad-id/patient")).andExpect(status().isBadRequest());
        admin(get(BASE+"/devices/"+UUID.randomUUID()+"/patient")).andExpect(status().isNotFound());
        admin(payload(post(BASE+"/patients"), Map.of("hospitalId",hospitalId,"patientName","Test",
                "dateOfBirth","2999-10-10"))).andExpect(status().isBadRequest());
        admin(payload(post(BASE+"/hospitals"), Map.of("hospitalName","  ","location","Test")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void checksReadAndWritePermissions() throws Exception {
        api.perform(get(lookup)).andExpect(status().isUnauthorized());
        api.perform(get(BASE+"/patients").with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_device.lookup"))))
                .andExpect(status().isForbidden());
        api.perform(post(BASE+"/devices/assignments").with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_device.lookup"))))
                .andExpect(status().isForbidden());
        api.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
