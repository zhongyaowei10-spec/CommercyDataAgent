$ErrorActionPreference = 'Stop'
$script = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot 'product-image-migration.ps1'))

function Assert-Rejects([string]$Expected, [scriptblock]$Command) {
    try {
        & $Command | Out-Null
        throw "Expected rejection: $Expected"
    } catch {
        if ($_.Exception.Message -notmatch $Expected) { throw "Unexpected rejection: $($_.Exception.Message)" }
    }
}

Assert-Rejects 'ProjectName must be an explicit commerce project' {
    & $script -ProjectName 'other' -Phase Expand -AppVersion 'v1'
}
Assert-Rejects 'AppVersion must be explicit' {
    & $script -ProjectName 'commerce-test' -Phase Expand -AppVersion '../bad'
}
Assert-Rejects 'Only owned commerce databases are allowed' {
    & $script -ProjectName 'commerce-test' -Phase Expand -AppVersion 'v1' -Database 'postgres'
}
Write-Output 'PASS: maintenance entry parameter and phase guards'
