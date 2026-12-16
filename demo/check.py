"""Run the synthetic Member 01 flow. Only the local demo should have a signing secret."""
import base64
import hashlib
import hmac
import json
import os
import sys
import time
import uuid
from urllib import request, error

base = os.getenv('BASE_URL', 'http://127.0.0.1:8081').rstrip('/')
registry = os.getenv('VERIFY_REGISTRY', 'http://127.0.0.1:8761/eureka/').rstrip('/')
service_id = 'PULSEHEALTH-PATIENT-SERVICE'


def encode(raw):
    return base64.urlsafe_b64encode(raw).rstrip(b'=')


def token(scope):
    now = int(time.time())
    claims = dict(iss='pulsehealth', aud=service_id.lower(), sub='synthetic-demo',
                  scope=scope, iat=now, exp=now + 900)
    message = encode(b'{"alg":"HS256","typ":"JWT"}') + b'.' + encode(json.dumps(claims).encode())
    signature = hmac.digest(os.environ['JWT_SECRET'].encode(), message, hashlib.sha256)
    return (message + b'.' + encode(signature)).decode()


def exchange(url, method='GET', data=None, bearer=None):
    headers = {'Accept': 'application/json'}
    if bearer:
        headers['Authorization'] = 'Bearer ' + bearer
    if data is not None:
        headers['Content-Type'] = 'application/json'
    req = request.Request(url, headers=headers, method=method,
                          data=None if data is None else json.dumps(data).encode())
    try:
        with request.urlopen(req, timeout=8) as response:
            return response.status, json.load(response)
    except error.HTTPError as exc:
        body = exc.read()
        return exc.code, json.loads(body) if body else {}


def wait_for(url, ready):
    for _ in range(90):
        try:
            status, body = exchange(url)
            if status == 200 and ready(body):
                return body
        except (OSError, ValueError):
            pass
        time.sleep(2)
    raise RuntimeError('Timed out waiting for ' + url)


def main():
    if '--lookup-token' in sys.argv:
        print(token('device.lookup'))
        return
    if '--admin-token' in sys.argv:
        print(token('registry.admin'))
        return
    print('PulseHealth | Member 01 | synthetic HTTP checks', flush=True)
    wait_for(base + '/actuator/health', lambda b: b.get('status') == 'UP')
    print('PASS  GET /actuator/health   UP', flush=True)
    if registry:
        info = wait_for(registry + '/apps/' + service_id,
                        lambda b: any(v['status'] == 'UP' for v in b['application']['instance']))
        instance = next(v for v in info['application']['instance'] if v['status'] == 'UP')
        print('PASS  Eureka registry:', instance['app'], instance['hostName'], instance['port']['$'], 'UP')
    admin = os.getenv('ADMIN_TOKEN') or token('registry.admin')
    telemetry = os.getenv('LOOKUP_TOKEN') or token('device.lookup')

    def call(method, path, expected, data=None, bearer=admin, code=None):
        status, body = exchange(base + '/api/v1' + path, method, data, bearer)
        if status != expected or (code and body.get('errorCode') != code):
            raise RuntimeError(f'{method} {path} expected {expected} {code}, got {status} {body.get("errorCode")}')
        print(f'PASS  {status}  {method:4} {path}', code or '', flush=True)
        return body.get('data')

    call('GET', '/patients', 401, bearer=None)
    call('GET', '/patients', 403, bearer=telemetry)
    h = call('POST', '/hospitals', 201, dict(hospitalName='Synthetic Hospital', location='Colombo'))
    hid = h['hospitalId']
    call('GET', '/hospitals/' + hid, 200)
    patient = dict(patientName='Demo Case A', dateOfBirth='1998-05-14')
    p = call('POST', '/patients', 201, dict(patient, hospitalId=hid))
    pid = p['patientId']
    call('GET', '/patients/' + pid, 200)
    call('GET', '/patients', 200)
    call('PUT', '/patients/' + pid, 200, dict(patient, patientName='Demo Case B'))
    device = dict(hospitalId=hid, deviceType='Heart monitor', serialNumber='SIM-' + str(uuid.uuid4()))
    did = call('POST', '/devices', 201, device)['deviceId']
    details = call('GET', '/devices/' + did, 200)
    if details['deviceId'] != did or details['serialNumber'] != device['serialNumber'].upper():
        raise RuntimeError('Device detail mismatch')
    call('GET', '/devices/' + did, 403, bearer=telemetry)
    call('POST', '/devices', 409, device, code='DUPLICATE_SERIAL')
    payload = dict(deviceId=did, patientId=pid)
    assignment = call('POST', '/devices/assignments', 201, payload)
    url = '/devices/' + did
    link = call('GET', url + '/patient', 200, bearer=telemetry)
    if link != dict(payload, hospitalId=hid, assignmentStatus='ACTIVE'):
        raise RuntimeError('Lookup contract mismatch')
    print('Member 02 lookup data:', json.dumps(link))
    call('POST', '/devices/assignments', 409, payload, code='DEVICE_ALREADY_ASSIGNED')
    if '--keep-assigned' in sys.argv:
        print('KEPT ACTIVE for integration testing. Assignment ID:', assignment['assignmentId'])
        print('Lookup route: /api/v1' + url + '/patient')
        return
    call('PUT', url + '/unassign?assignmentId=' + assignment['assignmentId'], 200)
    call('GET', url + '/patient', 404, bearer=telemetry, code='DEVICE_NOT_ASSIGNED')
    print('PASS  All 11 Member 01 routes exercised.')


if __name__ == '__main__':
    main()
