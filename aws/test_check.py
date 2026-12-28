import contextlib
import io
import json
import os
import tempfile
import unittest
from types import SimpleNamespace
from unittest.mock import MagicMock
from check import inspect, NAME, validate_db, public_pair

DB = dict(DBInstanceIdentifier='demo', Engine='postgres', DBInstanceStatus='available',
          DBName=NAME, DBSubnetGroup={'VpcId':'vpc-1'}, PubliclyAccessible=False,
          StorageEncrypted=True, Endpoint={'Port':5432, 'Address':'demo.ap-southeast-2.rds.amazonaws.com'},
          VpcSecurityGroups=[dict(Status='active',VpcSecurityGroupId='sg-1')])
SUBS = [dict(CidrBlock='10.10.%d.0/20' % n, SubnetId='subnet-'+z, AvailabilityZone=z)
        for n,z in [(0,'a'),(16,'b')]]
TABLES = [dict(Associations=[dict(Main=True)],Routes=[
    dict(DestinationCidrBlock='0.0.0.0/0',State='active',GatewayId='igw-1')])]


class Preflight(unittest.TestCase):
    def test_stopped(self):
        with self.assertRaises(ValueError):
            validate_db(dict(DB,DBInstanceStatus='stopped'),'vpc-1')

    def test_wrong_vpc(self):
        with self.assertRaises(ValueError):
            validate_db(DB,'vpc-2')

    def test_private(self):
        with self.assertRaises(ValueError):
            validate_db(dict(DB,PubliclyAccessible=True),'vpc-1')

    def test_distinct_zones(self):
        with self.assertRaises(ValueError):
            public_pair([SUBS[0],dict(SUBS[1],AvailabilityZone='a')],TABLES)

    def test_no_gateway(self):
        with self.assertRaises(ValueError):
            public_pair(SUBS, TABLES+[dict(Associations=[dict(SubnetId='subnet-b')], Routes=[])])

    def test_read_only_and_local_parameters(self):
        client=MagicMock()
        client.get_caller_identity.return_value=dict(Account='123456789012')
        client.describe_vpcs.return_value=dict(Vpcs=[dict(VpcId='vpc-1')])
        client.get_paginator.return_value.paginate.return_value=[dict(DBInstances=[DB])]
        client.describe_repositories.return_value=dict(repositories=[dict(imageTagMutability='IMMUTABLE')])
        client.list_images.return_value=dict(imageIds=[])
        client.describe_clusters.return_value=dict(clusters=[])
        client.describe_subnets.return_value=dict(Subnets=SUBS)
        client.describe_route_tables.return_value=dict(RouteTables=TABLES)
        client.describe_security_groups.return_value=dict(SecurityGroups=[dict(GroupName='db',IpPermissions=[])])
        client.list_open_id_connect_providers.return_value=dict(OpenIDConnectProviderList=[])
        client.describe_secret.return_value=dict(ARN='arn:aws:secretsmanager:ap-southeast-2:123456789012:secret:demo-x')
        session=SimpleNamespace(client=lambda svc:client)
        args=SimpleNamespace(db=None,app_secret=None)
        old=os.getcwd()
        with tempfile.TemporaryDirectory() as p, contextlib.redirect_stdout(io.StringIO()):
            try:
                os.chdir(p)
                inspect(session,args)
                self.assertEqual(os.listdir(),[])
                args.app_secret='demo'
                inspect(session,args)
                with open('member01-parameters.json') as f:
                    cfg={k['ParameterKey']:k['ParameterValue'] for k in json.load(f)}
                self.assertEqual(cfg['PublicSubnets'],'subnet-a,subnet-b')
                self.assertEqual(cfg['DatabaseGroup'],'sg-1')
                self.assertEqual(cfg['ExistingProvider'],'')
                client.get_secret_value.assert_not_called()
                with self.assertRaises(FileExistsError):
                    inspect(session,args)
            finally:
                os.chdir(old)


if __name__=='__main__':
    unittest.main()
