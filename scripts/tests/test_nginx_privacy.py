"""Opt in: RUN_DOCKER_TESTS=1 python3 -m unittest discover -s scripts/tests -v.
Uses disposable local nginx; no AWS access or real tokens.
"""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import unittest
import uuid

ROOT = Path(__file__).resolve().parents[2]


@unittest.skipUnless(os.environ.get('RUN_DOCKER_TESTS') == '1', 'set RUN_DOCKER_TESTS=1 for nginx integration')
class NginxPrivacyTest(unittest.TestCase):
    def test_http_redirect_and_https_proxy_errors_do_not_log_tokens(self):
        name = 'itemsplit-privacy-test-' + uuid.uuid4().hex[:12]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            cert = root / 'certs/live/review.example'
            cert.mkdir(parents=True)
            subprocess.run(['openssl', 'req', '-x509', '-nodes', '-newkey', 'rsa:2048', '-days', '1',
                '-subj', '/CN=review.example', '-keyout', str(cert / 'privkey.pem'),
                '-out', str(cert / 'fullchain.pem')], check=True, capture_output=True)
            shutil.copy(ROOT / 'frontend/nginx/itemsplit-app.conf', root / 'itemsplit-app.conf')
            config = (ROOT / 'frontend/nginx/templates/https.conf.template').read_text()
            (root / 'default.conf').write_text(config.replace('${ITEMSPLIT_DOMAIN}', 'review.example'))
            try:
                subprocess.run(['docker', 'run', '-d', '--name', name, '--add-host', 'app:127.0.0.1',
                    '-p', '127.0.0.1::80', '-p', '127.0.0.1::443',
                    '-v', str(root / 'default.conf') + ':/etc/nginx/conf.d/default.conf:ro',
                    '-v', str(root / 'itemsplit-app.conf') + ':/etc/nginx/snippets/itemsplit-app.conf:ro',
                    '-v', str(root / 'certs') + ':/etc/letsencrypt:ro',
                    'nginx:1.27-alpine'], check=True, capture_output=True)
                port = subprocess.check_output(['docker', 'port', name, '80/tcp'], text=True).strip()
                for attempt in range(30):
                    probe = subprocess.run(['curl', '-s', '--max-time', '1', 'http://' + port], capture_output=True)
                    if probe.returncode == 0:
                        break
                    time.sleep(.2)
                token = 'dummy-private-token-' + uuid.uuid4().hex
                for path in ['/share/settlements/', '/api/shared/settlements/']:
                    url_path = path + token + '?check=1'
                    response = subprocess.check_output(['curl', '-sS', '-D', '-', '-o', '/dev/null',
                        'http://' + port + url_path], text=True)
                    self.assertIn('301', response)
                    self.assertIn('Location: https://review.example' + url_path, response)
                tls_port = subprocess.check_output(['docker', 'port', name, '443/tcp'], text=True).strip()
                for path in ['/api/shared/settlements/' + token,
                             '/api/shared/rooms/' + token + '/settlements']:
                    # The upstream is deliberately unavailable: error logs must also hide bearer URLs.
                    response = subprocess.check_output(['curl', '-ksS', '-D', '-', '-o', '/dev/null',
                        'https://' + tls_port + path], text=True)
                    self.assertIn('502', response)
                logs = subprocess.run(['docker', 'logs', name], check=True, capture_output=True, text=True)
                self.assertNotIn(token, logs.stdout + logs.stderr)
                subprocess.run(['docker', 'exec', name, 'nginx', '-t'], check=True, capture_output=True)
            finally:
                subprocess.run(['docker', 'rm', '-f', name], capture_output=True)


if __name__ == '__main__':
    unittest.main()
