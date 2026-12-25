param(
    [Parameter(Mandatory)][string]$ProjectName,
    [Parameter(Mandatory)][long]$DatasetVersionId,
    [Parameter(Mandatory)][string]$BaselineId,
    [Parameter(Mandatory)][ValidatePattern('^[a-f0-9]{64}$')][string]$ManifestHash,
    [Parameter(Mandatory)][string]$OutputFile,
    [ValidateSet('FULL_AGENT','RETRIEVAL_ONLY')][string]$Mode='FULL_AGENT',
    [ValidateRange(30,7200)][int]$TimeoutSeconds=1800,
    [ValidateRange(1,20)][int]$TopK=5,
    [datetimeoffset]$AsOf='2026-12-12T04:00:00Z'
)
$ErrorActionPreference='Stop'
if($ProjectName -cnotmatch '^commerce-[a-z0-9]+(?:-[a-z0-9]+)*-test$' -or $DatasetVersionId -le 0) { throw '真实评测必须使用明确的本项目隔离测试环境和已审核版本。' }
$repository=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$output=[IO.Path]::GetFullPath($OutputFile)
if((Test-Path -LiteralPath $output) -or !(Test-Path -LiteralPath (Split-Path -Parent $output) -PathType Container)) { throw '输出目录需已存在，禁止覆盖已有报告/标准。' }
Push-Location $repository
try {
    $id=docker compose -f compose.yaml -p $ProjectName ps -q app
    if($LASTEXITCODE -or !$id) { throw '隔离应用不可用。' }
    $info=@(docker inspect -- $id | ConvertFrom-Json)[0]
    if($LASTEXITCODE -or $info.Config.Labels.'com.docker.compose.project' -cne $ProjectName -or
        $info.Config.Labels.'com.docker.compose.service' -cne 'app' -or
        [IO.Path]::GetFullPath($info.Config.Labels.'com.docker.compose.project.working_dir') -cne $repository) { throw '应用归属不符。' }
    $profiles=@($info.Config.Env | Where-Object { $_.StartsWith('SPRING_PROFILES_ACTIVE=') }) -join ','
    if($profiles -match 'agent-model-test|knowledge-index-test') { throw '禁止将确定性测试profile作为真实模型成绩。' }
    $mapped=docker compose -f compose.yaml -p $ProjectName port app 8080
    if($LASTEXITCODE -or $mapped -notmatch '^127\.0\.0\.1:[0-9]+$') { throw '应用必须为明确的本机映射。' }
    $base="http://$mapped"
    $health=Invoke-RestMethod "$base/api/health" -TimeoutSec 10
    if($health.postgresql -ne 'UP' -or $health.embedding -ne 'READY' -or $health.pgvector -ne 'READY') { throw 'PG/向量空间/真实Embedding尚未就绪，不能开始质量验收。' }
    if(!$env:COMMERCE_EVAL_PASSWORD) { throw '需要通过环境变量提供评测管理员登录口令。' }
    $csrf=Invoke-RestMethod "$base/api/auth/csrf" -SessionVariable browser
    $null=Invoke-WebRequest "$base/api/auth/login" -Method Post -WebSession $browser -Body @{username='admin';password=$env:COMMERCE_EVAL_PASSWORD} -Headers @{$csrf.headerName=$csrf.token}
    function Api($path,$body=$null) {
        $args=@{Uri="$base$path";WebSession=$browser;TimeoutSec=60}
        if($null -ne $body) {
            $csrf=Invoke-RestMethod "$base/api/auth/csrf" -WebSession $browser
            $args.Method='POST';$args.Headers=@{$csrf.headerName=$csrf.token};$args.ContentType='application/json; charset=utf-8';$args.Body=ConvertTo-Json -InputObject $body -Depth 20
        }
        Invoke-RestMethod @args
    }
    $standard=Api "/api/admin/evaluation/versions/$DatasetVersionId"
    if($standard.status -ne 'PUBLISHED' -or !$standard.reviewedAt -or !$standard.reviewedBy) { throw '必须使用已审核发布的评测集，脚本不会修改题目、标准或复核标记。' }
    $run=Api '/api/admin/evaluation/runs' @{datasetVersionId=$DatasetVersionId;baselineId=$BaselineId;baselineHash=$ManifestHash;asOf=$AsOf.ToUniversalTime().ToString('o');topK=$TopK;mode=$Mode}
    $deadline=[datetimeoffset]::UtcNow.AddSeconds($TimeoutSeconds)
    do {
        $state=Api "/api/admin/evaluation/runs/$($run.id)"
        if($state.status -in @('COMPLETED','FAILED','CANCELLED','INTERRUPTED')) { break }
        Start-Sleep -Milliseconds 1000
    } while([datetimeoffset]::UtcNow -lt $deadline)
    if($state.status -notin @('COMPLETED','FAILED','CANCELLED','INTERRUPTED')) {
        $null=Api "/api/admin/evaluation/runs/$($run.id)/cancel" @{}
    }
    $report=Api "/api/admin/evaluation/runs/$($run.id)/report"
    $report | ConvertTo-Json -Depth 80 | Set-Content -LiteralPath $output -Encoding utf8
    if($report.context.databaseEngine -ne 'POSTGRESQL' -or $report.context.embeddingId -like 'test-*' -or $report.context.modelId -like 'test-*') { throw '报告身份不符，结果已保留供核查，不认定真实质量通过。' }
    Write-Output "已记录真实评测 run=$($run.id) mode=$Mode status=$($report.run.status) quality=$($report.qualityStatus) report=$output"
    # 完成不等于质量通过；FAIL/INCOMPLETE与逐题差异原样写入，禁止宣称固定金额全部正确。
} finally { Pop-Location }
