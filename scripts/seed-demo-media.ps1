param(
    [Parameter(Mandatory, Position=0)][string] $MediaDirectory,
    [switch] $Apply,
    [string] $ManifestPath = (Join-Path (Split-Path -Parent $PSScriptRoot) 'demo/media/manifest.json')
)

$ErrorActionPreference = 'Stop'
$source = Join-Path (Split-Path -Parent $PSScriptRoot) 'demo/media'
$expected = @(Get-Content -LiteralPath $ManifestPath -Raw -Encoding UTF8 | ConvertFrom-Json)

if (-not (Test-Path -LiteralPath $source -PathType Container)) { throw "演示图片目录不存在：$source" }
$names = @{}
# 全部校验通过后才复制，避免清单后半段出错导致只装入部分图片。
foreach ($entry in $expected) {
    if ($entry.file -notmatch '^[a-zA-Z0-9][a-zA-Z0-9_-]*\.(png|jpg|jpeg|webp)$' -or
        $entry.sha256 -notmatch '^[a-f0-9]{64}$' -or $names.ContainsKey($entry.file)) {
        throw "演示图片清单无效或文件名重复：$($entry.file)"
    }
    $names[$entry.file] = $true
    $from = Join-Path $source $entry.file
    $hash = (Get-FileHash -LiteralPath $from -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($hash -ne $entry.sha256) { throw "演示图片摘要不符：$($entry.file)" }
    $to = Join-Path $MediaDirectory $entry.file
    if (Test-Path -LiteralPath $to) {
        if ((Get-FileHash -LiteralPath $to -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256) {
            throw "目标已有不同内容，拒绝覆盖：$to"
        }
    }
}
foreach ($entry in $expected) {
    $from = Join-Path $source $entry.file
    $to = Join-Path $MediaDirectory $entry.file
    if (-not $Apply) {
        Write-Output "演练：将复制 $($entry.file) 到 $to"
        continue
    }
    if (-not (Test-Path -LiteralPath $MediaDirectory -PathType Container)) {
        New-Item -ItemType Directory -Path $MediaDirectory -Force | Out-Null
    }
    if (-not (Test-Path -LiteralPath $to)) {
        Copy-Item -LiteralPath $from -Destination $to
    }
    $copied = (Get-FileHash -LiteralPath $to -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($copied -ne $entry.sha256) { throw "复制后摘要不符：$($entry.file)" }
    Write-Output "已装入：$to"
}
