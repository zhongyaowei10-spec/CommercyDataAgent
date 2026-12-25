param(
    [Parameter(Mandatory)][string]$Database,
    [Parameter(Mandatory)][ValidateRange(1,16000)][int]$Dimensions,
    [string]$Container,
    [switch]$Apply
)
$ErrorActionPreference = 'Stop'
if ($Database -notmatch '^commerce(?:_[a-z0-9_]+)?$') { throw '目标必须为明确命名的本项目数据库。' }
if ($env:COMMERCE_PG_URL -notmatch '^jdbc:postgresql://([^/:?]+)(?::([0-9]+))?/([^?]+)$') {
    throw '需要无额外参数的 PostgreSQL JDBC URL。'
}
$pgHost = $Matches[1]
$pgPort = if ($Matches[2]) { $Matches[2] } else { '5432' }
if ($Matches[3] -cne $Database) { throw '显式数据库与 JDBC URL 不一致。' }
Write-Output "目标 $pgHost`:$pgPort/$Database，仅准备 knowledge.vectors_$Dimensions，不清理旧表或修改已有向量。"
if (-not $Apply) { return }
if (-not $env:COMMERCE_PG_MIGRATION_PASSWORD) { throw '需要独立迁移凭据。' }
$previousPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $env:COMMERCE_PG_MIGRATION_PASSWORD
    $sqlFile = Join-Path $PSScriptRoot 'postgresql/prepare-vector-dimension.sql'
    if ($Container) {
        $inspection = & docker inspect -- $Container
        if ($LASTEXITCODE -ne 0) { throw '指定容器不存在。' }
        $containerInfo = @($inspection | ConvertFrom-Json)[0]
        $taskLabel = $containerInfo.Config.Labels.'commerce.task'
        $composeProject = $containerInfo.Config.Labels.'com.docker.compose.project'
        if ($taskLabel -notmatch '^migrate-to-postgresql-pgvector-group-[1-7]$' -and $composeProject -notmatch '^commerce(?:[-_][a-z0-9_-]+)?$') {
            throw '容器不具备本项目标签，拒绝执行。'
        }
        $matchingPorts = @($containerInfo.NetworkSettings.Ports.'5432/tcp' | Where-Object { $_.HostPort -eq $pgPort -and $_.HostIp -in @('127.0.0.1','0.0.0.0') })
        if ($pgHost -notin @('127.0.0.1','localhost') -or $matchingPorts.Count -eq 0) { throw '容器映射与显式 JDBC 目标不一致。' }
        Get-Content -LiteralPath $sqlFile -Raw | & docker exec -i -e PGPASSWORD $Container psql -X -h 127.0.0.1 -p 5432 `
            -U commerce_migrator -d $Database -v ON_ERROR_STOP=1 -v "dimensions=$Dimensions"
    } else {
        $psql = Get-Command psql -ErrorAction Stop
        & $psql.Source -X -h $pgHost -p $pgPort -U commerce_migrator -d $Database `
            -v ON_ERROR_STOP=1 -v "dimensions=$Dimensions" -f $sqlFile
    }
    if ($LASTEXITCODE -ne 0) { throw '向量表初始化失败。' }
} finally { $env:PGPASSWORD = $previousPassword }
