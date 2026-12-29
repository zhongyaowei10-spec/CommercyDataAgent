param(
    [Parameter(Mandatory)][string]$ProjectName,
    [Parameter(Mandatory)][ValidateSet('Preflight','Expand','Contract','Reverse')][string]$Phase,
    [Parameter(Mandatory)][string]$AppVersion,
    [string]$Database = 'commerce',
    [string]$ExpectedVolume,
    [string]$MediaDirectory,
    [string]$PgUrl,
    [switch]$StopWriteConfirmed,
    [switch]$Apply
)
$ErrorActionPreference = 'Stop'
if ($ProjectName -cnotmatch '^commerce-[a-z0-9]+(?:-[a-z0-9]+)*$') { throw 'ProjectName must be an explicit commerce project.' }
if ($AppVersion -cnotmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$') { throw 'AppVersion must be explicit and format-safe.' }
if ($Database -cnotmatch '^commerce(?:_[a-z0-9_]+)?$') { throw 'Only owned commerce databases are allowed.' }
$repository = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
Push-Location $repository
try {
    $config = docker compose -f compose.yaml -p $ProjectName config --format json | ConvertFrom-Json
    if ($LASTEXITCODE) { throw 'Cannot parse project compose config.' }
    $volume = $config.volumes.'postgres-data'.name
    if ($volume -cne "${ProjectName}_postgres-data") { throw 'Refusing external or unowned PG volume.' }
    if ($ExpectedVolume -and $ExpectedVolume -cne $volume) { throw 'ExpectedVolume does not match current project.' }
    if ($config.services.postgres.environment.POSTGRES_DB -cne 'commerce') { throw 'Compose primary database mismatch.' }

    $postgresId = docker compose -f compose.yaml -p $ProjectName ps -aq postgres
    $appId = docker compose -f compose.yaml -p $ProjectName ps -aq app
    if ($LASTEXITCODE) { throw 'Cannot read project containers.' }
    $postgres = if ($postgresId) { (@($postgresId)[0]) } else { $null }
    $app = if ($appId) { (@($appId)[0]) } else { $null }
    if ($app) {
        $appInfo = @(docker inspect -- $app | ConvertFrom-Json)[0]
        if ($appInfo.State.Running -and $Phase -in @('Expand','Contract','Reverse')) {
            throw 'Old app is still running; stop writes before migration.'
        }
    }
    if (!$StopWriteConfirmed -and $Phase -in @('Expand','Contract','Reverse')) {
        throw 'Expand, Contract and Reverse require -StopWriteConfirmed.'
    }
    if ($Phase -eq 'Expand' -and $app) {
        $running = @(docker ps --filter "id=$app" --format '{{.ID}}')
        if ($running.Count -gt 0) { throw 'Old app instance is still serving; expand blocked.' }
    }
    $activeWrites = '0'
    if ($postgres) {
        # 由容器内的 shell 读取数据库账号和密码，避免 PowerShell 在宿主机提前展开。
        $activeWrites = docker exec -e "POSTGRES_DB=$Database" $postgres sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" psql -X -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND pid<>pg_backend_pid() AND state=''active''"'
        if ($LASTEXITCODE) { throw 'Cannot check active writes on target database.' }
    }
    if ($activeWrites.Trim() -ne '0' -and $Phase -in @('Expand','Contract','Reverse')) {
        throw 'Target database still has active writes; migration stopped.'
    }

    $target = switch ($Phase) { 'Preflight' { 'read-only preflight' } 'Expand' { '21 (expand, keep legacy columns)' } 'Contract' { '22 (contract, drop legacy table and column)' } 'Reverse' { '19 (reverse to legacy structure)' } }
    Write-Output "target project=$ProjectName database=$Database volume=$volume schema=commerce appVersion=$AppVersion phase=$Phase target=$target activeWrites=$activeWrites"
    if (!$Apply) { Write-Output 'DRY_RUN: no migration or reversal executed.'; return }

    if ($Phase -eq 'Preflight') {
        if (!$MediaDirectory) { throw 'Preflight requires MediaDirectory.' }
        python scripts/product-image-migration.py --phase preflight --media-directory $MediaDirectory
        return
    }
    if ($Phase -in @('Expand','Contract') -and !$PgUrl) { throw 'Expand/Contract requires PgUrl (JDBC URL).' }
    if ($Phase -eq 'Expand') {
        $env:COMMERCE_PG_URL = $PgUrl
        & .\backend\mvnw.cmd -f backend/pom.xml -Ppostgres-init flyway:migrate "-Dflyway.target=21"
        if ($LASTEXITCODE) { throw 'Expand failed; keep old app and maintenance write-stop, restore paired backup.' }
        Write-Output 'Expand completed; this entry never continues to Contract automatically.'
        return
    }
    if ($Phase -eq 'Contract') {
        $env:COMMERCE_PG_URL = $PgUrl
        & .\backend\mvnw.cmd -f backend/pom.xml -Ppostgres-init flyway:migrate "-Dflyway.target=22"
        if ($LASTEXITCODE) { throw 'Contract failed; rehearse reversal on isolated target.' }
        Write-Output 'Contract completed; run health and read-only smoke before opening writes.'
        return
    }
    if ($Phase -eq 'Reverse') {
        throw 'Run scripts/product-image-reverse.py --execute explicitly on an isolated post-release copy.'
    }
} finally {
    Pop-Location
}
