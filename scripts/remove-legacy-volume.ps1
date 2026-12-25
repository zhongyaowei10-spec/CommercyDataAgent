param(
    [Parameter(Mandatory)][string]$ProjectName,
    [Parameter(Mandatory)][string]$VolumeName,
    [switch]$Apply
)
$ErrorActionPreference='Stop'
if($ProjectName -cnotmatch '^commerce-[a-z0-9]+(?:-[a-z0-9]+)*$' -or
   $VolumeName -cnotmatch ('^'+[regex]::Escape($ProjectName)+'_(mysql-data|milvus-data|etcd-data)$')) {
    throw '只允许明确命名的本项目旧mysql-data/milvus-data/etcd-data卷。'
}
$raw=docker volume inspect -- $VolumeName
if($LASTEXITCODE) { throw '旧卷不存在，未做修改。' }
$info=@($raw | ConvertFrom-Json)[0]
$kind=$VolumeName.Substring($ProjectName.Length+1)
if($info.Name -cne $VolumeName -or $info.Labels.'com.docker.compose.project' -cne $ProjectName -or
    $info.Labels.'com.docker.compose.volume' -cne $kind) { throw '卷归属标签不符。' }
$attached=@(docker ps -aq --filter "volume=$VolumeName")
if($LASTEXITCODE -or ($attached | Where-Object { $_ })) { throw '旧卷仍被容器引用，拒绝删除。' }
Write-Output "目标旧卷=$VolumeName project=$ProjectName；新PG卷与其他项目不在操作范围。"
if(!$Apply) { Write-Output 'DRY_RUN：未删除。'; return }
docker volume rm -- $VolumeName
if($LASTEXITCODE) { throw '旧卷删除失败。' }
