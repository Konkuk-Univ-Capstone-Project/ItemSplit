"""Run with python3 -m unittest discover -s scripts/tests -v. No Docker/AWS calls."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


class RestoreSafetyTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / 'scripts').mkdir()
        shutil.copy(ROOT / 'scripts/restore-db.sh', self.root / 'scripts/restore-db.sh')
        (self.root / '.env').write_text('S3_BUCKET=dummy\nAWS_REGION=ap-northeast-2\n')
        (self.root / 'bin').mkdir()
        docker = self.root / 'bin/docker'
        docker.write_text('''#!/usr/bin/env python3
import os, sys
s = ' '.join(sys.argv[1:])
with open(os.environ['CALL_LOG'], 'a') as f: f.write(s + '\\n')
fail = os.environ.get('FAIL_AT', '')
if fail and fail in s: sys.exit(1)
if 'psql' in s:
    if 'itemsplit_restore_check' in s: print('common 1\\nbackup_only 2')
    else: print('common 3\\nlive_only 4')
elif sys.argv[1] == 'run': print('dummy dump')
''')
        docker.chmod(0o755)
        self.env = dict(os.environ, PATH=str(self.root / 'bin') + os.pathsep + os.environ['PATH'],
                        CALL_LOG=str(self.root / 'calls'))

    def run_check(self, fail=''):
        return subprocess.run(['bash', 'scripts/restore-db.sh', 'check', 'backups/test.dump'],
                              cwd=self.root, env=dict(self.env, FAIL_AT=fail), capture_output=True, text=True)

    def test_count_query_failure_is_not_success(self):
        result = self.run_check('psql')
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn('restore succeeded', result.stdout)

    def test_missing_tables_are_visible_and_differences_are_informational(self):
        result = self.run_check()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('backup_only', result.stdout)
        self.assertIn('live_only', result.stdout)
        self.assertIn('MISSING', result.stdout)

    def documented_restore(self):
        section = (ROOT / 'docs/deployment.md').read_text().split('### 운영 DB를 백업으로 되돌리기')[1]
        block = re.search(r'```bash\n(.*?)```', section, re.S).group(1)
        return block.replace('backups/itemsplit-<시각>.dump', 'backups/test.dump')

    def test_restore_failure_preserves_dump_and_does_not_restart_app(self):
        backup = self.root / 'scripts/backup-db.sh'
        backup.write_text('#!/bin/sh\nexit 0\n')
        backup.chmod(0o755)
        result = subprocess.run(['bash', '-c', self.documented_restore()], cwd=self.root,
            env=dict(self.env, FAIL_AT='--no-owner --exit-on-error'), capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn('start app', (self.root / 'calls').read_text())
        self.assertTrue((self.root / 'restore.dump').exists())

    def test_documented_restore_stops_before_destructive_steps(self):
        section = (ROOT / 'docs/deployment.md').read_text().split('### 운영 DB를 백업으로 되돌리기')[1]
        block = re.search(r'```bash\n(.*?)```', section, re.S).group(1)
        block = block.replace('backups/itemsplit-<시각>.dump', 'backups/test.dump')
        backup = self.root / 'scripts/backup-db.sh'
        backup.write_text('#!/bin/sh\nexit "${BACKUP_EXIT:-0}"\n')
        backup.chmod(0o755)
        for fail, backup_exit in [('s3 cp', '0'), ('pg_restore --list', '0'), ('pg_restore --file=/dev/null', '0'), ('', '1')]:
            with self.subTest(fail=fail, backup_exit=backup_exit):
                (self.root / 'calls').write_text('')
                result = subprocess.run(['bash', '-c', block], cwd=self.root,
                    env=dict(self.env, FAIL_AT=fail, BACKUP_EXIT=backup_exit), capture_output=True, text=True)
                self.assertNotEqual(result.returncode, 0)
                calls = (self.root / 'calls').read_text()
                self.assertNotIn('dropdb', calls)
                self.assertNotIn('stop app', calls)


if __name__ == '__main__':
    unittest.main()
