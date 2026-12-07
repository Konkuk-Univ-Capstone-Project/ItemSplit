"""RUN_DOCKER_TESTS=1 python3 -m unittest discover -s scripts/tests -p test_nginx_client_ip.py -v"""
import ipaddress
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import unittest
import uuid

ROOT = Path(__file__).resolve().parents[2]


@unittest.skipUnless(os.environ.get('RUN_DOCKER_TESTS') == '1', 'requires local Docker')
class NginxClientIpTest(unittest.TestCase):
    def test_all_api_locations_overwrite_untrusted_client_addresses(self):
        name = 'itemsplit-client-ip-test-' + uuid.uuid4().hex[:12]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            shutil.copy(ROOT / 'frontend/nginx/itemsplit-app.conf', root / 'itemsplit-app.conf')
            # Real application routing, with a local upstream that reports the received headers.
            (root / 'default.conf').write_text((ROOT / 'frontend/nginx.conf').read_text() + '''
server {
  listen 8080;
  location / {
    return 200 "$http_x_forwarded_for|$http_x_real_ip|$request_uri";
  }
}
''')
            try:
                subprocess.run(['docker', 'run', '-d', '--name', name, '--add-host', 'app:127.0.0.1',
                    '-p', '127.0.0.1::80',
                    '-v', str(root / 'default.conf') + ':/etc/nginx/conf.d/default.conf:ro',
                    '-v', str(root / 'itemsplit-app.conf') + ':/etc/nginx/snippets/itemsplit-app.conf:ro',
                    'nginx:1.27-alpine'], check=True, capture_output=True)
                port = subprocess.check_output(['docker', 'port', name, '80/tcp'], text=True).strip()
                for _ in range(30):
                    if subprocess.run(['curl', '-sf', '--max-time', '1', 'http://' + port + '/api/ping'],
                                      capture_output=True).returncode == 0:
                        break
                    time.sleep(.2)
                observed = set()
                for path in ['/api/ping', '/api/shared/settlements/dummy',
                             '/api/shared/rooms/dummy/settlements', '/api/storage/local/dummy',
                             '/%61pi/shared/settlements/dummy']:
                    for spoof in ['198.51.100.10', '203.0.113.20, 198.51.100.11']:
                        body = subprocess.check_output(['curl', '-sfS',
                            '-H', 'X-Forwarded-For: ' + spoof, '-H', 'X-Real-IP: 192.0.2.1',
                            '-H', 'Forwarded: for=192.0.2.2', 'http://' + port + path], text=True)
                        forwarded, real, _ = body.split('|')
                        ipaddress.ip_address(forwarded)
                        self.assertEqual(forwarded, real)
                        self.assertNotIn(forwarded, ['198.51.100.10', '198.51.100.11',
                                                     '203.0.113.20', '192.0.2.1', '192.0.2.2'])
                        observed.add(forwarded)
                self.assertEqual(len(observed), 1)
            finally:
                subprocess.run(['docker', 'rm', '-f', name], capture_output=True)
