const { execFileSync } = require('node:child_process');
const path = require('node:path');
module.exports = function pgSmokeSql(project, statement) {
  return execFileSync('pwsh', ['-NoProfile', '-File', path.resolve(__dirname, '../../../tests/pg-smoke-query.ps1'),
    '-ProjectName', project, '-Statement', statement],
  { cwd: path.resolve(__dirname, '../../..'), encoding: 'utf8' }).trim();
};
