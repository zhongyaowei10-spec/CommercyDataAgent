param(
    [Parameter(Mandatory)][string]$Database,
    [Parameter(Mandatory)][string]$Container,
    [ValidateSet('golden-v1','coverage-v1')][string]$Dataset='golden-v1',
    [ValidateSet('core','stock-edge','historical-gap','catalog-change','calendar','retry-race','governance')][string]$Module='core',
    [switch]$Apply
)
$ErrorActionPreference='Stop'
if($Database -notmatch '^commerce_eval_[a-z0-9_]+$') { throw '基线必须为本项目独立命名的commerce_eval_数据库。' }
if($env:COMMERCE_PG_URL -notmatch '^jdbc:postgresql://(127\.0\.0\.1|localhost):([0-9]+)/([^/?]+)$') { throw '需要显式本机PG地址与端口。' }
$expectedPort=$Matches[2]
if($Matches[3] -cne $Database) { throw '基线数据库与JDBC目标不一致。' }
$repository=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $repository "evaluation/postgresql-v1/fixtures/$Dataset-$Module-prepare.sql"
if(-not (Test-Path -LiteralPath $fixture)) { throw '未找到已生成的PG基线资产。' }
Write-Output "目标 $Database，装载 $Dataset/$Module 到空白 evaluation_facts，封存后只读；不清库、不覆盖已有基线。"
if(-not $Apply) { return }
if(-not $env:COMMERCE_PG_MIGRATION_PASSWORD) { throw '需要独立迁移凭据。' }
$inspection=docker inspect -- $Container
if($LASTEXITCODE -ne 0) { throw 'PG容器不存在。' }
$info=@($inspection | ConvertFrom-Json)[0]
if($info.Config.Labels.'commerce.task' -notmatch '^migrate-to-postgresql-pgvector-group-[1-7]$' -and $info.Config.Labels.'com.docker.compose.project' -notmatch '^commerce(?:[-_][a-z0-9_-]+)?$') { throw '容器标签不属于本项目。' }
$ports=@($info.NetworkSettings.Ports.'5432/tcp' | Where-Object { $_.HostPort -eq $expectedPort -and $_.HostIp -in @('127.0.0.1','0.0.0.0') })
if($ports.Count -eq 0) { throw 'PG容器端口与目标不一致。' }
$previousPassword=$env:PGPASSWORD
try {
    $env:PGPASSWORD=$env:COMMERCE_PG_MIGRATION_PASSWORD
    Get-Content -LiteralPath $fixture -Raw | docker exec -i -e PGPASSWORD $Container psql -X -h 127.0.0.1 -U commerce_migrator -d $Database -v ON_ERROR_STOP=1
    if($LASTEXITCODE -ne 0) { throw '基线初始化失败，禁止登记或覆盖旧基线。' }
} finally { $env:PGPASSWORD=$previousPassword }
