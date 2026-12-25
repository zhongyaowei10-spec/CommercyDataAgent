param(
    [Parameter(Mandatory)][string]$ProjectName,
    [Parameter(Mandatory)][string]$Database,
    [switch]$Apply
)
$ErrorActionPreference='Stop'
if($ProjectName -cnotmatch '^commerce-[a-z0-9]+(?:-[a-z0-9]+)*$' -or $Database.Length -gt 63 -or $Database -cnotmatch '^commerce_eval_[a-z0-9_]+$') { throw '只允许明确的本项目及独立commerce_eval_数据库。' }
$repository=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
Push-Location $repository
try {
    Write-Output "目标project=$ProjectName database=$Database；只新建空白评测库与权限边界，不装载事实、不清库。"
    if(!$Apply) { Write-Output 'DRY_RUN：未修改。'; return }
    $id=docker compose -f compose.yaml -p $ProjectName ps -q postgres
    if($LASTEXITCODE -or !$id) { throw '目标PG不可用。' }
    $info=@(docker inspect -- $id | ConvertFrom-Json)[0]
    if($LASTEXITCODE -or $info.Config.Labels.'com.docker.compose.project' -cne $ProjectName -or
       $info.Config.Labels.'com.docker.compose.service' -cne 'postgres' -or
       [IO.Path]::GetFullPath($info.Config.Labels.'com.docker.compose.project.working_dir') -cne $repository -or
       $info.State.Health.Status -cne 'healthy') { throw '目标PG归属或健康不符。' }
    function AdminSql([string]$sql,[string]$target='commerce') {
        $sql | docker exec -i -e "POSTGRES_DB=$target" $id sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" psql -X -qAt -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1'
        if($LASTEXITCODE) { throw '评测库引导失败；未就绪，保留目标供核查，不自动覆盖或清库。' }
    }
    $exists=AdminSql "SELECT count(*) FROM pg_database WHERE datname='$Database'"
    if("$exists" -cne '0') { throw '数据库已存在，拒绝覆盖。' }
    $null=AdminSql "CREATE DATABASE $Database"
    # 全局角色由主PG首次引导创建；新库仅重放库内schema、扩展和授权。
    $bootstrap=Get-Content -LiteralPath "$PSScriptRoot/postgresql/001-bootstrap.sql"
    $lines=@($bootstrap | Where-Object { !($_.StartsWith('CREATE ROLE ')) })
    $null=AdminSql ("BEGIN;`n"+($lines -join "`n")+"`nCOMMIT;") $Database
    Write-Output '空评测库就绪：下一步显式Flyway/种子+事实封存，或从匹配备份Restore。'
} finally { Pop-Location }
