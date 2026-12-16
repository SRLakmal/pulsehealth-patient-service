"""Simulate a read-only telemetry client using the address returned by a trusted registry."""
import json
import os
import sys
import uuid
from check import exchange, registry, service_id

if len(sys.argv) != 2:
    sys.exit('Usage: python demo/discover.py <device UUID> with LOOKUP_TOKEN and VERIFY_REGISTRY set')
device = uuid.UUID(sys.argv[1])
bearer = os.environ['LOOKUP_TOKEN']
status, body = exchange(registry + '/apps/' + service_id)
if status != 200:
    sys.exit('Registry returned ' + str(status))
for instance in body['application']['instance']:
    if instance['status'] != 'UP':
        continue
    tls = str(instance['securePort']['@enabled']).lower() == 'true'
    scheme = 'https' if tls else 'http'
    host = instance['hostName']
    if not tls and host not in ('localhost', '127.0.0.1'):
        sys.exit('Use a TLS endpoint for remote access')
    port = instance['securePort' if tls else 'port']['$']
    path = f'{scheme}://{host}:{port}/api/v1/devices/{device}/patient'
    print('Resolved', service_id, 'from Eureka.')
    print('GET', path)
    code, result = exchange(path, bearer=bearer)
    print(code, json.dumps(result, indent=2))
    if code != 200 or result['data']['deviceId'] != str(device) or result['data']['assignmentStatus'] != 'ACTIVE':
        sys.exit(1)
    break
else:
    sys.exit('No UP instance found')
