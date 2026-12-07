"""Local PostgreSQL integration; S3 download is replaced by a local dump fixture."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import unittest
import uuid

ROOT = Path(__file__).resolve().parents[2]


@unittest.skipUnless(os.environ.get('RUN_DOCKER_TESTS') == '1', 'set RUN_DOCKER_TESTS=1 for PostgreSQL integration')
class PostgresRestoreTest(unittest.TestCase):
    def test_restore_comparison_and_real_query_failure(self):
        name = 'itemsplit-restore-test-' + uuid.uuid4().hex[:12]
        docker = shutil.which('docker')
        def sql(query):
            subprocess.run([docker, 'exec', name, 'psql', '-U', 'review', '-d', 'review',
                            '-v', 'ON_ERROR_STOP=1', '-c', query], check=True, capture_output=True)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            try:
                subprocess.run([docker, 'run', '-d', '--name', name, '-e', 'POSTGRES_USER=review',
                    '-e', 'POSTGRES_DB=review', '-e', 'POSTGRES_PASSWORD=local-test-only',
                    'postgres:16-alpine'], check=True, capture_output=True)
                for attempt in range(60):
                    # The initialization server listens only on a Unix socket and is then stopped.
                    # Wait for the final TCP listener so fixture queries cannot race that restart.
                    ready = subprocess.run([docker, 'exec', name, 'pg_isready', '-h', '127.0.0.1',
                                            '-U', 'review', '-d', 'review'], capture_output=True)
                    if ready.returncode == 0:
                        break
                    time.sleep(.2)
                else:
                    self.fail('PostgreSQL TCP listener did not become ready')
                sql('CREATE TABLE common(id int); INSERT INTO common VALUES (1); CREATE TABLE backup_only(id int);')
                dump = subprocess.check_output([docker, 'exec', name, 'pg_dump', '-U', 'review', '-d', 'review', '-Fc'])
                (root / 'fixture.dump').write_bytes(dump)
                sql('INSERT INTO common VALUES (2); DROP TABLE backup_only; CREATE TABLE live_only(id int);')
                (root / 'scripts').mkdir()
                shutil.copy(ROOT / 'scripts/restore-db.sh', root / 'scripts/restore-db.sh')
                (root / '.env').write_text('S3_BUCKET=unused-test-bucket\n')
                (root / 'bin').mkdir()
                wrapper = root / 'bin/docker'
                wrapper.write_text('''#!/usr/bin/env python3
import os, sys
from pathlib import Path
args = sys.argv[1:]
if args[0] == 'run':
    sys.stdout.buffer.write(Path(os.environ['DUMP_FIXTURE']).read_bytes())
else:
    args = [os.environ['TEST_CONTAINER'] if a == 'itemsplit-postgres' else a for a in args]
    if os.environ.get('FAIL_LIVE_QUERY') == '1':
        args = [a.replace('-d $POSTGRES_DB', '-d nonexistent_review_db') for a in args]
    os.execv(os.environ['REAL_DOCKER'], [os.environ['REAL_DOCKER']] + args)
''')
                wrapper.chmod(0o755)
                env = dict(os.environ, PATH=str(root / 'bin') + os.pathsep + os.environ['PATH'],
                    REAL_DOCKER=docker, TEST_CONTAINER=name, DUMP_FIXTURE=str(root / 'fixture.dump'))
                command = ['bash', 'scripts/restore-db.sh', 'check', 'backups/fixture.dump']
                result = subprocess.run(command, cwd=root, env=env, text=True, capture_output=True)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertRegex(result.stdout, r'common\s+1\s+2')
                self.assertRegex(result.stdout, r'backup_only\s+0\s+MISSING')
                self.assertRegex(result.stdout, r'live_only\s+MISSING\s+0')
                failed = subprocess.run(command, cwd=root, env=dict(env, FAIL_LIVE_QUERY='1'), text=True, capture_output=True)
                self.assertNotEqual(failed.returncode, 0)
                self.assertNotIn('restore succeeded', failed.stdout)
                count = subprocess.check_output([docker, 'exec', name, 'psql', '-U', 'review', '-d', 'review', '-tAc',
                    "SELECT count(*) FROM pg_database WHERE datname = 'itemsplit_restore_check'"], text=True)
                self.assertEqual(count.strip(), '0')
                sql('SELECT * FROM common;')
            finally:
                subprocess.run([docker, 'rm', '-fv', name], capture_output=True)


if __name__ == '__main__':
    unittest.main()
