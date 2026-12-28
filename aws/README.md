# Member 01 | Sydney deployment

The existing public repository is SRLakmal/pulsehealth-patient-service. This update assumes the 16 December Member 01 VPC and private ECR repository. All examples use AWS CloudShell (Bash), in the Member 01 project, region ap-southeast-2. Do not run in the Telemetry project. Use synthetic data.

## 1. Inspect the current deployment first

From the project root or the extracted deployment kit run the following. The script uses the signed-in AWS session. It makes read-only AWS calls and never reads secret values.

```bash
python3 aws/check.py
```

If no database appears, confirm the project, region and VPC tag before considering creation. If stopped, review charges before resuming the existing instance. If multiple instances appear, use --db IDENTIFIER. The script expects PostgreSQL on 5432, encryption, no public access, one dedicated database security group and two public subnets with routes through an Internet Gateway. A successful metadata check cannot prove that Flyway has connected.

## 2. Prepare a limited database account

Verify the private database patient_management_db exists. A database administrator can provision a dedicated application role through a SQL session inside the VPC. The example assumes a new database schema on PostgreSQL 16 and psql. Use a password manager to generate the password. Keep it out of the shell, Git and screenshots. Do not transfer ownership of an existing schema or reuse an admin credential.

```sql
\connect patient_management_db
CREATE ROLE ph_member01 LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
\password ph_member01
GRANT CONNECT ON DATABASE patient_management_db TO ph_member01;
GRANT USAGE, CREATE ON SCHEMA public TO ph_member01;
```

For an existing database, verify the migration history and ownership of application tables before proceeding. Store the dedicated username and password in Secrets Manager as JSON keys username and password, using the standard Secrets Manager encryption key. Example secret name pulsehealth/member01/app. Do not share the secret. The preflight rejects the RDS-managed master secret. It checks metadata only.

## 3. Prepare the deployment with no running tasks

In GitHub settings, create environment member01 and restrict deployments to main only. Protect the branch and review workflows. The stack trusts that repository and environment. On 28 December 2026 the repository reported immutable subject IDs. The role expects `repo:SRLakmal@72981652/pulsehealth-patient-service@1498973560:environment:member01`. If the repository is renamed, transferred or its OIDC settings change, recheck https://api.github.com/repos/SRLakmal/pulsehealth-patient-service/actions/oidc/customization/sub before deployment. The stack will reuse a matching OIDC provider or create one. Review the IAM permissions, the database security group rule and costs before the change. This task uses a public IPv4 address for outbound traffic in a VPC without NAT. Its new security group has no inbound rules. It does not inherit the old demo ingress rule.

```bash
export AWS_REGION=ap-southeast-2
umask 077
python3 aws/check.py --app-secret pulsehealth/member01/app
aws cloudformation validate-template --template-body file://aws/member01.yml --region "$AWS_REGION"
```

Review the generated member01-parameters.json locally. It contains resource identifiers. It is excluded from Git. The script refuses to overwrite a previous file. Only run the following for a new stack in an approved account. The command creates billable resources, IAM roles and a database ingress rule. It does not create another VPC, database or ECR repository.

```bash
stack=pulsehealth-member01-runtime
aws cloudformation create-stack --region "$AWS_REGION" --stack-name "$stack" \
  --template-body file://aws/member01.yml --parameters file://member01-parameters.json \
  --capabilities CAPABILITY_IAM
aws cloudformation wait stack-create-complete --region "$AWS_REGION" --stack-name "$stack"
aws cloudformation describe-stacks --region "$AWS_REGION" --stack-name "$stack" --query 'Stacks[0].Outputs' --output table
```

The initial service has desired count 0. Do not manually start the placeholder revision. The manual workflow replaces its image with a verified ECR digest before starting the first task. Subsequent releases are managed by GitHub Actions. Inspect changes before updating this bootstrap stack to avoid reverting the task revision or desired count.

## 4. Run CI and release

Configure repository secret NVD_API_KEY for Dependency-Check and SONAR_TOKEN for SonarQube Cloud. Set repository variables SONAR_PROJECT_KEY and SONAR_ORGANIZATION. Without the project variable the Sonar stage is skipped. A skipped stage is not evidence of passing it. Use the member01 environment for these release variables.

| Variable | Value |
|---|---|
| AWS_REGION | ap-southeast-2 |
| AWS_ROLE_ARN | Role output of the new stack |
| ECR_REPOSITORY | pulsehealth-patient-service |
| ECS_CLUSTER | pulsehealth-member01 |
| ECS_SERVICE | patient-service |
| ECS_CONTAINER | patient |

Merge the reviewed branch into main. Check Actions → PulseHealth Member 01. Run first with deploy disabled. Verify Maven, JaCoCo, Sonar, OWASP, Trivy and smoke logs. Resolve any failures before continuing. To start a paid Fargate task, run the workflow from main with deploy enabled. It publishes the image, registers a revision and starts the service if its desired count was zero. It preserves an existing nonzero count.

## 5. Check the outcome

Run python3 aws/check.py again. Verify the running revision and HEALTHY state, then inspect CloudWatch log group /ecs/pulsehealth-member01/patient for Flyway and startup. Retain the job URL, ECR digest, task status and migration evidence. Do not publish credentials or database hostnames. The check uses the service health endpoint on loopback. It does not prove that Member 02 can reach the API.

Shared Eureka integration requires a trusted registry URL and a private route from other accounts. Registration is disabled in the bootstrap template. Before enabling it, agree on the private HTTPS service address, trusted TLS termination and restricted network source. Set EUREKA_ENABLED=true, EUREKA_URL ending in /eureka/, SERVICE_HOST to the reachable DNS name, SERVICE_HTTP=false, SERVICE_HTTPS=true and SERVICE_TLS_PORT=443 when using that HTTPS endpoint. Permit only the required traffic. Test with device.lookup from Member 02. Never share the signing key.

To stop the demo after approval, scale the service back to zero. The database, secret, logs and stored images have separate costs. Confirm that the task count has fallen before leaving.

```bash
aws ecs update-service --region ap-southeast-2 --cluster pulsehealth-member01 \
  --service patient-service --desired-count 0 --query 'service.desiredCount'
```

The public RDS CA file aws/sydney-rds.crt was obtained from https://truststore.pki.rds.amazonaws.com/ap-southeast-2/ap-southeast-2-bundle.pem on 23 December 2026. Recheck the certificate chain when rotating it and update the workflow checksum after review.
