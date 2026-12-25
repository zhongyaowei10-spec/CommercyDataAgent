param(
    [Parameter(Mandatory)][string]$ProjectName,
    [Parameter(Mandatory)][ValidateSet('Initialize','Backup','Restore','Reset')][string]$Action,
    [string]$ExpectedVolume,
    [string]$Database,
    [string]$BackupFile,
    [switch]$Apply
)
$ErrorActionPreference='Stop'
if($ProjectName -cnotmatch '^commerce-[a-z0-9]+(?:-[a-z0-9]+)*$') { throw 'ProjectName必须是明确的commerce-项目名。' }
$repository=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
Push-Location $repository
try {
    $configRaw=docker compose -f compose.yaml -p $ProjectName config --format json
    if($LASTEXITCODE) { throw '无法解析项目Compose配置。' }
    $config=$configRaw | ConvertFrom-Json
    $volume=$config.volumes.'postgres-data'.name
    if($volume -cne "${ProjectName}_postgres-data") { throw '拒绝外部或未明确归属的PG卷。' }
    if($ExpectedVolume -and $ExpectedVolume -cne $volume) { throw '显式卷名与当前项目不符。' }
    if($Action -eq 'Reset' -and $Apply -and !$ExpectedVolume) { throw 'Reset -Apply必须明确指定ExpectedVolume。' }
    if($config.services.postgres.environment.POSTGRES_DB -cne 'commerce') { throw 'Compose主数据库不符。' }
    $targetDatabase=if($Database) { $Database } else { 'commerce' }
    if($targetDatabase.Length -gt 63 -or $targetDatabase -cnotmatch '^commerce(?:_eval_[a-z0-9_]+)?$' -or
       ($Action -in @('Initialize','Reset') -and $targetDatabase -cne 'commerce')) { throw '只允许主库或明确命名的评测库；Initialize/Reset以整个主环境为范围。' }
    $file=$null
    if($Action -in @('Backup','Restore')) {
        if(!$BackupFile) { throw '备份或恢复必须明确BackupFile。' }
        $file=[IO.Path]::GetFullPath($BackupFile)
        if($Action -eq 'Backup' -and (Test-Path -LiteralPath $file)) { throw '备份目标已存在，禁止覆盖。' }
        if($Action -eq 'Restore' -and !(Test-Path -LiteralPath $file -PathType Leaf)) { throw '恢复文件不存在。' }
    }
    Write-Output "目标 project=$ProjectName database=$targetDatabase volume=$volume action=$Action file=$file"
    if(!$Apply) { Write-Output 'DRY_RUN：未启动、停止、删除或修改资源。'; return }

    function Get-ProjectContainer([string]$service) {
        $id=docker compose -f compose.yaml -p $ProjectName ps -aq $service
        if($LASTEXITCODE) { throw '读取项目容器失败。' }
        if(!$id) { return $null }
        $items=@($id)
        if($items.Count -ne 1) { throw '拒绝不唯一服务实例。' }
        $info=@(docker inspect -- $items[0] | ConvertFrom-Json)[0]
        if($LASTEXITCODE -or $info.Config.Labels.'com.docker.compose.project' -cne $ProjectName -or
           $info.Config.Labels.'com.docker.compose.service' -cne $service -or
           [IO.Path]::GetFullPath($info.Config.Labels.'com.docker.compose.project.working_dir') -cne $repository) {
            throw '容器标签或工作目录与本项目不符。'
        }
        return $info
    }
    $postgres=Get-ProjectContainer 'postgres'
    $app=Get-ProjectContainer 'app'
    if($Action -eq 'Reset') {
        if($postgres -and $postgres.State.Running) {
            $databases=docker exec -e "POSTGRES_DB=$targetDatabase" $postgres.Id sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" psql -X -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT datname FROM pg_database WHERE datistemplate=false AND datname<>''postgres'' ORDER BY datname"'
            if($LASTEXITCODE) { throw '无法核对卷内数据库范围。' }
            Write-Output ('此PG卷内数据库：'+($databases -join ',')+'；Reset删除整卷，备份需逐库执行。')
        }
        $existing=docker volume ls -q --filter "name=^${volume}$"
        if($LASTEXITCODE) { throw '读取卷失败。' }
        if($existing) {
            $owned=@(docker volume inspect -- $volume | ConvertFrom-Json)[0]
            if($LASTEXITCODE -or $owned.Labels.'com.docker.compose.project' -cne $ProjectName -or
                $owned.Labels.'com.docker.compose.volume' -cne 'postgres-data') { throw 'PG卷标签不符。' }
            $mounted=@(docker ps -aq --no-trunc --filter "volume=$volume")
            foreach($id in $mounted) {
                if($id -and (!$postgres -or $id -cne $postgres.Id)) { throw '目标卷仍被非目标容器引用。' }
            }
        }
        foreach($target in @($app,$postgres)) {
            if($target) {
                docker stop -- $target.Id | Out-Null
                if($LASTEXITCODE) { throw '停止精确目标失败。' }
                docker rm -- $target.Id | Out-Null
                if($LASTEXITCODE) { throw '删除精确目标容器失败。' }
            }
        }
        if($existing) { docker volume rm -- $volume; if($LASTEXITCODE) { throw '删除精确PG卷失败。' } }
        Write-Output 'RESET_COMPLETE：仅删除指定app/postgres容器和PG卷，下一步显式启动postgres后Initialize或Restore。'
        return
    }
    if(!$postgres -or !$postgres.State.Running) { throw '先显式启动该项目postgres并等待健康。' }
    if(@($postgres.Mounts | Where-Object { $_.Type -eq 'volume' -and $_.Name -ceq $volume -and $_.Destination -ceq '/var/lib/postgresql' }).Count -ne 1) { throw 'PG挂载与预期卷不符。' }
    if($postgres.State.Health.Status -cne 'healthy') { throw 'PG未健康就绪。' }
    if($app -and $app.State.Running) { throw '初始化/备份/恢复前先停止本项目app，避免任务或写入竞争。' }
    if($Action -eq 'Initialize') {
        $mapping=docker compose -f compose.yaml -p $ProjectName port postgres 5432
        if($LASTEXITCODE -or $mapping -notmatch '^127\.0\.0\.1:([0-9]+)$') { throw 'PG必须映射明确本机端口。' }
        $previousUrl=$env:COMMERCE_PG_URL
        try {
            $env:COMMERCE_PG_URL="jdbc:postgresql://$mapping/commerce"
            & "$PSScriptRoot/initialize-postgres.ps1" -Database commerce -Apply
        } finally { $env:COMMERCE_PG_URL=$previousUrl }
        return
    }
    # dump为本项目单数据库；不用PowerShell文本管道传二进制，不导出集群角色/口令。
    $temporary='/tmp/commerce-'+[guid]::NewGuid().ToString('N')+'.dump'
    try {
        if($Action -eq 'Backup') {
            if(!(Test-Path -LiteralPath (Split-Path -Parent $file) -PathType Container)) { throw '备份目录不存在。' }
            docker exec -e "POSTGRES_DB=$targetDatabase" $postgres.Id sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" pg_dump -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -f "$1"' -- $temporary
            if($LASTEXITCODE) { throw '备份失败。' }
            # docker cp容器文件到本机，不打印任何凭据。
            docker cp "$($postgres.Id):$temporary" $file
            if($LASTEXITCODE) { throw '复制备份失败。' }
        } else {
            $count=docker exec -e "POSTGRES_DB=$targetDatabase" $postgres.Id sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" psql -X -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname IN (''commerce'',''knowledge'',''evaluation'',''evaluation_facts'',''evaluation_query'',''analytics_query'') AND c.relkind IN (''r'',''p'',''v'',''m'',''S'')"'
            if($LASTEXITCODE -or "$count" -cne '0') { throw '恢复仅允许受控引导后的空库，禁止覆盖现有数据。' }
            docker cp $file "$($postgres.Id):$temporary"
            if($LASTEXITCODE) { throw '复制恢复文件失败。' }
            docker exec -e "POSTGRES_DB=$targetDatabase" $postgres.Id sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" pg_restore -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" --single-transaction --clean --if-exists --exit-on-error "$1"' -- $temporary
            if($LASTEXITCODE) { throw '恢复失败，事务已回滚；禁止启动app。' }
        }
        Write-Output "$Action 完成：$file"
    } finally { docker exec $postgres.Id rm -f -- $temporary | Out-Null }
} finally { Pop-Location }
