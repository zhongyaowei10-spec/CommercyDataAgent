$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$env:JAVA_HOME = 'C:\Users\wodoux\.jdks\jdk-21.0.13.1+2'
Push-Location $root
try {
  $listener = Get-NetTCPConnection -LocalPort 18090 -State Listen -ErrorAction SilentlyContinue
  if ($listener) { Stop-Process -Id $listener.OwningProcess -Force; Start-Sleep 2 }
  pnpm --dir frontend build; if ($LASTEXITCODE -ne 0) { throw 'frontend build failed' }
  & .\backend\mvnw.cmd -f backend/pom.xml -q -DskipTests package; if ($LASTEXITCODE -ne 0) { throw 'package failed' }
  Start-Process -FilePath "$env:JAVA_HOME\bin\java.exe" -ArgumentList @(
    '-Duser.timezone=UTC',
    '-jar','backend/target/commerce-dataagent-0.1.0-SNAPSHOT.jar','--server.port=18090',
    '--spring.profiles.active=demo,knowledge-index-test,agent-model-test',
    '--spring.datasource.url=jdbc:mysql://127.0.0.1:13309/commerce',
    '--spring.datasource.username=commerce','--spring.datasource.password=commerce-local',
    '--commerce.milvus.host=127.0.0.1','--commerce.milvus.port=19539',
    '--commerce.milvus.health-url=http://127.0.0.1:19099/healthz'
  ) -RedirectStandardOutput "$env:TEMP\ui-preview.log" -RedirectStandardError "$env:TEMP\ui-preview.err" -WindowStyle Hidden
  for ($i = 0; $i -lt 90; $i++) {
    try { Invoke-WebRequest http://127.0.0.1:18090/api/health -TimeoutSec 2 -UseBasicParsing | Out-Null; 'preview UP'; exit 0 } catch {}
    Start-Sleep 1
  }
  throw 'preview did not start: see %TEMP%\ui-preview.log'
} finally {
  Pop-Location
}
