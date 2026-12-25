param(
    [Parameter(Mandatory)][string]$Database,
    [switch]$Apply
)
$ErrorActionPreference = 'Stop'
# 只执行增量初始化，不包含清库、修复 history 或删除旧卷。
if ($Database -notmatch '^commerce(?:_[a-z0-9_]+)?$') { throw '目标必须是明确命名的本项目数据库。' }
if (-not $env:COMMERCE_PG_URL -or $env:COMMERCE_PG_URL -notmatch '^jdbc:postgresql://[^/?]+/([^?]+)(?:\?.*)?$') {
    throw '需要设置标准 PostgreSQL JDBC URL。'
}
if ($Matches[1] -cne $Database) { throw '显式目标与 JDBC URL 数据库不一致。' }
Write-Output "目标数据库 $Database，操作为 Flyway migrate（禁止 clean）。"
if (-not $Apply) { return }
if (-not $env:COMMERCE_PG_MIGRATION_PASSWORD) { throw '需要通过环境变量设置独立迁移凭据。' }
$repository = Split-Path -Parent $PSScriptRoot
Push-Location $repository
try {
    & .\backend\mvnw.cmd -f backend/pom.xml -Ppostgres-init flyway:migrate
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL 初始化失败，禁止视为已就绪。' }
} finally { Pop-Location }
