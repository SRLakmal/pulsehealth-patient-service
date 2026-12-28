"""Read-only Member 01 preflight for AWS CloudShell. Never fetches secret values."""
import argparse
import json
import sys

REGION = 'ap-southeast-2'
REPO = 'pulsehealth-patient-service'
VPC = 'pulsehealth-member01-vpc'
NAME = 'patient_management_db'
CLUSTER = 'pulsehealth-member01'


def check(ok, message):
    if not ok:
        raise ValueError(message)


def only(items, message):
    check(len(items) == 1, message)
    return items[0]


def public_pair(subnets, tables):
    main = next((t for t in tables if any(a.get('Main') for a in t['Associations'])), {})
    pair = []
    for cidr in ('10.10.0.0/20', '10.10.16.0/20'):
        subnet = only([s for s in subnets if s['CidrBlock'] == cidr], 'Check subnet ' + cidr)
        table = next((t for t in tables if any(a.get('SubnetId') == subnet['SubnetId']
                     for a in t['Associations'])), main)
        check(any(r.get('DestinationCidrBlock') == '0.0.0.0/0' and
                  r.get('GatewayId', '').startswith('igw-') and r.get('State') == 'active'
                  for r in table.get('Routes', [])), 'Missing Internet Gateway route for ' + cidr)
        pair.append(subnet)
    check(len({s['AvailabilityZone'] for s in pair}) == 2, 'Expected two availability zones')
    return [s['SubnetId'] for s in pair]


def validate_db(db, vpc):
    check(db['DBSubnetGroup']['VpcId'] == vpc, 'Wrong VPC')
    check(db['Engine'] == 'postgres', 'Expected PostgreSQL')
    check(db['DBInstanceStatus'] == 'available', 'Database must be available')
    check(not db['PubliclyAccessible'], 'Database should be private')
    check(db['StorageEncrypted'], 'Database storage encryption is required')
    check(db.get('Endpoint', {}).get('Port') == 5432, 'Expected port 5432')
    check(db.get('DBName') in (None, '', NAME), 'Different initial DB name. Check the selected instance.')
    if not db.get('DBName'):
        print('NOTE: No initial DB name. Verify patient_management_db exists before deployment.')
    return only([g['VpcSecurityGroupId'] for g in db['VpcSecurityGroups'] if g['Status'] == 'active'],
                'Expected one dedicated RDS security group. Check attached groups.')


def inspect(session, args):
    client = session.client
    acct = client('sts').get_caller_identity()['Account']
    print('Read-only  |  account ending', acct[-4:], '|', REGION)
    ec2 = client('ec2')
    vpc = only(ec2.describe_vpcs(Filters=[{'Name': 'tag:Name', 'Values': [VPC]},
                                          {'Name': 'cidr', 'Values': ['10.10.0.0/16']}])['Vpcs'],
               'Expected one Member 01 VPC by name and CIDR. Check the project and Sydney region.')['VpcId']
    print('VPC matched', VPC)
    dbs = [d for p in client('rds').get_paginator('describe_db_instances').paginate()
           for d in p['DBInstances'] if d.get('DBSubnetGroup', {}).get('VpcId') == vpc]
    for d in dbs:
        print('RDS:', d['DBInstanceIdentifier'], d['DBInstanceStatus'], d['Engine'],
              d.get('DBName') or '(no initial name)', 'public=' + str(d['PubliclyAccessible']),
              'managed-secret=' + d.get('MasterUserSecret', {}).get('SecretStatus', 'not listed'))
    if not dbs:
        print('RDS: no instance found in Member 01 VPC')
    ecr = client('ecr')
    repo = only(ecr.describe_repositories(repositoryNames=[REPO])['repositories'], 'Check ECR')
    print('ECR:', REPO, repo['imageTagMutability'], 'images present:',
          bool(ecr.list_images(repositoryName=REPO, maxResults=1)['imageIds']))
    ecs = client('ecs')
    clusters = ecs.describe_clusters(clusters=[CLUSTER]).get('clusters', [])
    active = any(c['status'] == 'ACTIVE' for c in clusters)
    print('ECS:', CLUSTER, 'exists' if active else 'not created')
    if active:
        services = ecs.describe_services(cluster=CLUSTER, services=['patient-service']).get('services', [])
        if not services:
            print('Service: patient-service not found')
        for srv in services:
            print('Service:', srv['status'], 'desired:', srv['desiredCount'], 'running:', srv['runningCount'])
            arns = ecs.list_tasks(cluster=CLUSTER, serviceName='patient-service')['taskArns']
            if arns:
                for task in ecs.describe_tasks(cluster=CLUSTER, tasks=arns)['tasks']:
                    print('Task:', task['lastStatus'], task.get('healthStatus'), 'revision:', task['taskDefinitionArn'].split(':')[-1])
    db = only([d for d in dbs if not args.db or d['DBInstanceIdentifier'] == args.db],
              'Select exactly one existing instance with --db IDENTIFIER. No resources changed.')
    group = validate_db(db, vpc)
    security = ec2.describe_security_groups(GroupIds=[group])['SecurityGroups'][0]
    check(security['GroupName'] != 'default', 'Attach a dedicated RDS group before deployment.')
    for rule in security['IpPermissions']:
        if rule['IpProtocol'] == '-1' or (rule['IpProtocol'] == 'tcp' and
                rule.get('FromPort', 0) <= 5432 <= rule.get('ToPort', 65535)):
            check(not (rule.get('IpRanges') or rule.get('Ipv6Ranges') or rule.get('PrefixListIds')),
                  'Review RDS ingress. Expected only a security group source on 5432.')
    vf = [{'Name': 'vpc-id', 'Values': [vpc]}]
    pair = public_pair(ec2.describe_subnets(Filters=vf)['Subnets'],
                       ec2.describe_route_tables(Filters=vf)['RouteTables'])
    print('Checked RDS settings and two public task subnets. SQL connectivity still requires a task.')
    if not args.app_secret:
        return
    check(not active, 'Cluster already exists. Do not bootstrap twice.')
    check(repo['imageTagMutability'] == 'IMMUTABLE', 'Expected immutable ECR tags')
    secret = client('secretsmanager').describe_secret(SecretId=args.app_secret)
    arn = secret['ARN']
    check(arn.startswith(f'arn:aws:secretsmanager:{REGION}:{acct}:secret:'), 'Wrong account or region')
    check(not secret.get('DeletedDate') and not secret.get('KmsKeyId'),
          'Use an active app secret with the AWS default Secrets Manager encryption key')
    check(arn != db.get('MasterUserSecret', {}).get('SecretArn'), 'Use a dedicated database login, not the RDS master')
    provider = f'arn:aws:iam::{acct}:oidc-provider/token.actions.githubusercontent.com'
    iam = client('iam')
    if not any(x['Arn'] == provider for x in iam.list_open_id_connect_providers()['OpenIDConnectProviderList']):
        provider = ''
    else:
        check('sts.amazonaws.com' in iam.get_open_id_connect_provider(OpenIDConnectProviderArn=provider)['ClientIDList'],
              'Existing GitHub provider is missing the STS audience')
    options = dict(Vpc=vpc, PublicSubnets=','.join(pair), DatabaseGroup=group,
                   DatabaseHost=db['Endpoint']['Address'], DatabaseSecret=arn, ExistingProvider=provider)
    with open('member01-parameters.json', 'x') as out:
        json.dump([dict(ParameterKey=k, ParameterValue=v) for k,v in options.items()], out, indent=2)
    print('Local member01-parameters.json created. Review identifiers before stack creation.')


if __name__ == '__main__':
    import boto3
    from botocore.exceptions import BotoCoreError, ClientError
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--db')
    parser.add_argument('--app-secret', help='Name of the app login secret. Also create a local parameters file.')
    try:
        inspect(boto3.Session(region_name=REGION), parser.parse_args())
    except ClientError as e:
        sys.exit('AWS returned ' + e.response['Error']['Code'] + ' for ' + e.operation_name)
    except (BotoCoreError, ValueError, FileExistsError) as e:
        sys.exit(str(e))
