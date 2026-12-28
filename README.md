# PulseHealth • Member 01

EES6209 Case Study 2 | Patient & Device Management | Java 17 • Spring Boot • PostgreSQL 16

This independent repository contains one business service and a local Eureka test registry. Use synthetic data. The other four members maintain their own services and repositories.

## Windows launch

1. Extract the entire ZIP to a new folder. Start Docker Desktop in Linux container mode. Free ports 8081 and 8761. The first build needs internet access.
2. Double-click **Start-Demo.cmd**. It creates local secrets in .env on the first run, starts PostgreSQL, Eureka and the API, then runs checks. The last line of the checks should say “PASS  All 11 Member 01 routes exercised.”
3. Open http://localhost:8761 and find PULSEHEALTH-PATIENT-SERVICE with status UP. Open http://localhost:8081/actuator/health for the health response. API requests without a token return 401. This is a backend service.
4. Open PowerShell in this folder. Use `docker compose ps`, `docker compose logs --tail 60 patient`, `docker compose run --rm demo` to run another test or `docker compose down` to stop. Keep .env with the persistent database volume. Never commit it.

Linux/macOS equivalent with Compose v2 and OpenSSL (in the project root):

```bash
umask 077
test -f .env || printf 'DB_PASSWORD=%s\nJWT_SECRET=%s\n' "$(openssl rand -hex 32)" "$(openssl rand -hex 32)" >.env
docker compose up -d --build postgres discovery patient
docker compose run --rm demo
```

## Test the Member 02 handoff

The normal demo releases its synthetic device. To leave a fresh assignment active, run these in PowerShell. Use only fictitious data. The token lasts 15 minutes. The default registry advertises localhost to clients running on the host. Python 3.10+ on the host is only needed for the optional discovery client.

```powershell
docker compose run --rm demo --keep-assigned
$device = Read-Host 'Paste the deviceId UUID printed in Member 02 lookup data'
$env:LOOKUP_TOKEN = (docker compose run --rm -T demo --lookup-token).Trim()
Invoke-RestMethod "http://localhost:8081/api/v1/devices/$device/patient" -Headers @{Authorization="Bearer $env:LOOKUP_TOKEN"} | ConvertTo-Json
# Optional test via the registry, using Python on the host
python demo/discover.py $device
Remove-Item Env:LOOKUP_TOKEN
```

For Postman, import **demo/PulseHealth.postman_collection.json**. Locally set adminToken and lookupToken in your private Postman session using `docker compose run --rm demo --admin-token` and `docker compose run --rm demo --lookup-token`. Do not save tokens to Git or a shared workspace. Run the requests in order. They store the new UUIDs and check the response codes. Stop after the first lookup if you want to leave that assignment active.

The telemetry client should resolve **pulsehealth-patient-service** through the group's trusted Eureka server and send **GET /api/v1/devices/{deviceId}/patient** directly to the returned endpoint with Authorization Bearer and the **device.lookup** scope. Read data.deviceId, data.patientId, data.hospitalId and data.assignmentStatus. Reject missing or conflicting assignments. Do not attach a reading to a guessed patient. See evidence/client-run.txt for a real local response. An assignment released since the last lookup returns 404 DEVICE_NOT_ASSIGNED. The endpoint gives current state only. Late events need a time-aware mapping before clinical use.

## Run without Docker

Use Java 17 or 21, Maven 3.9 and an empty PostgreSQL 16 database. Provision a dedicated owner with schema creation rights. Set DB_URL (JDBC URL), DB_USER, DB_PASSWORD and JWT_SECRET (at least 32 random bytes, represented as hex). The API binds to 127.0.0.1 by default. Use a separate disposable database for tests. The test suite writes synthetic records.

```bash
# Set TEST_DB_URL, TEST_DB_USER, TEST_DB_PASSWORD first
mvn -B clean verify
mvn -B -f discovery/pom.xml package
# In separate terminals, with the same environment
java -jar discovery/target/discovery.jar
EUREKA_ENABLED=true java -jar target/patient-service.jar
python3 demo/check.py
```

For a standalone API omit EUREKA_ENABLED and run `VERIFY_REGISTRY='' python3 demo/check.py`. Flyway installs the schema on startup. See evidence/ for local results including a real PostgreSQL migration, HTTP checks, JaCoCo and registry screenshots. The Docker configuration and Actions syntax were checked. The recorded tests used Java processes, not Docker or AWS.

## Member 01 first deployment

See [the Sydney deployment guide](aws/README.md) for the read-only check, the zero-task bootstrap and the manual release. Run the check before creating any resources. The AWS image uses ci.Dockerfile, including its health probe and regional trust bundle.

## Shared deployment plan

- Use one trusted, network-reachable Eureka registry for the five applications. The included discovery project is a loopback demo with no login. Keep it private. Do not expose ports 8761 or 5432 to the internet. Configure cross-account connectivity, DNS and inbound rules before testing.
- For a deployed task set EUREKA_ENABLED=true, EUREKA_URL to the trusted HTTPS registry URL ending in /eureka/, SERVICE_HOST to the private DNS name reachable by members, SERVICE_HTTP=false, SERVICE_HTTPS=true and SERVICE_TLS_PORT=443 for a TLS endpoint. Terminate TLS on the load balancer and route to container port 8081. Use a unique service name for every business service. The Compose ports bind to localhost for development only.
- Give Member 02 the device UUID, service ID and read-only access through a trusted issuer. Never distribute JWT_SECRET, registry.admin tokens or database credentials. The local token generator is for testing. The API expects HS256 with issuer pulsehealth, audience pulsehealth-patient-service, exp and either device.lookup or registry.admin. Configure the team's issuer before shared operation.
- Use a new personal repository. The workflow in .github/workflows/member01.yml expects NVD_API_KEY as a secret for Dependency-Check. Set SONAR_PROJECT_KEY and SONAR_ORGANIZATION as variables plus SONAR_TOKEN as a secret for the optional SonarQube Cloud stage. The build stops on CVSS >= 7 or HIGH/CRITICAL Trivy findings.
- AWS deployment is manual from main after verification. Provision a private RDS PostgreSQL database, ECR repository, ECS Fargate service with its initial task definition, CloudWatch logs and a GitHub OIDC role. Supply DB_URL (TLS with certificate validation), DB_USER and secrets for DB_PASSWORD and JWT_SECRET. Configure GitHub environment member01 with AWS_REGION, AWS_ROLE_ARN, ECR_REPOSITORY, ECS_CLUSTER, ECS_SERVICE and ECS_CONTAINER. Restrict the role to that repository and deployment environment. Run the workflow with deploy selected only when these resources exist and costs have been approved. Verify the resulting revision, target health, Eureka resolution and read-only lookup from a second account.
