"""部署操作的目标范围回归；所有测试均不执行 -Apply。"""
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

class LifecycleGuardTest(unittest.TestCase):
    def run_script(self, *args):
        return subprocess.run(['pwsh','-NoProfile','-File',str(ROOT/'scripts/postgres-environment.ps1'),*args],
                              cwd=ROOT,capture_output=True,text=True,encoding='utf-8',timeout=25)

    def test_reset_dry_run_names_exact_volume_without_mutation(self):
        result=self.run_script('-ProjectName','commerce-pg-group6-test','-Action','Reset')
        self.assertEqual(0,result.returncode,result.stderr)
        self.assertIn('commerce-pg-group6-test_postgres-data',result.stdout)
        self.assertIn('DRY_RUN',result.stdout)

    def test_wrong_project_or_volume_is_rejected_before_mutation(self):
        for args in [('-ProjectName','dataagent','-Action','Reset'),
                     ('-ProjectName','commerce-pg-group6-test','-Action','Reset','-ExpectedVolume','other-data'),
                     ('-ProjectName','commerce-pg-group6-test','-Action','Restore','-BackupFile','C:/missing.dump'),
                     ('-ProjectName','commerce-pg-group6-test','-Action','Backup','-Database','commerce_eval_'+'a'*60,'-BackupFile','.superpowers/never-written.dump')]:
            result=self.run_script(*args)
            self.assertNotEqual(0,result.returncode)

if __name__=='__main__':
    unittest.main()
