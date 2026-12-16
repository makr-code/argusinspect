param(
    [string]$OutputDirectory = (Join-Path $PSScriptRoot "dist")
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$root = Split-Path $PSScriptRoot -Parent
$source = Join-Path $root "app\src\main\assets\demo_working"
$output = [System.IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Force -Path $output | Out-Null

$variants = @(
    @{
        FileName = "argus-agent-skills-1.0.arguspkg.zip"
        PackageId = "argus_agent_skills"
        Title = "ARGUS Agent Skills - Biogas"
        RemoveKnowledge = $false
        RemoveSkills = $false
    },
    @{
        FileName = "argus-bimschg-law-1.0.arguspkg.zip"
        PackageId = "argus_bimschg_law"
        Title = "ARGUS BImSchG Rechts- und Regelwerk"
        RemoveKnowledge = $false
        RemoveSkills = $true
    }
)

foreach ($variant in $variants) {
    $target = Join-Path $output $variant.FileName
    $staging = Join-Path $output (".argus-staging-" + [guid]::NewGuid().ToString("N"))
    Copy-Item -Recurse $source $staging
    try {
        $manifestPath = Join-Path $staging "manifest.yaml"
        $manifest = Get-Content -Raw $manifestPath
        if ($variant.RemoveKnowledge) {
            $manifest = $manifest -replace "(?m)^\s*knowledge:\s*knowledge\.yaml\r?\n", ""
            Remove-Item (Join-Path $staging "knowledge.yaml")
        }
        if ($variant.RemoveSkills) {
            $manifest = $manifest -replace "(?m)^\s*skills:\s*skills\.yaml\r?\n", ""
            Remove-Item (Join-Path $staging "skills.yaml")
        }
        Set-Content -NoNewline -Encoding utf8 $manifestPath $manifest

        $dataPath = Join-Path $staging "data.sql"
        $data = Get-Content -Raw $dataPath
        $data = [regex]::Replace(
            $data,
            "\(?'package_id',\s*'[^']*'\)",
            "('package_id', '$($variant.PackageId)')"
        )
        $data = [regex]::Replace(
            $data,
            "\(?'package_version',\s*'[^']*'\)",
            "('package_version', '1.0')"
        )
        $data = [regex]::Replace(
            $data,
            "\(?'title',\s*'[^']*'\)",
            "('title', '$($variant.Title)')"
        )
        Set-Content -NoNewline -Encoding utf8 $dataPath $data

        if (Test-Path $target) { Remove-Item $target }
        $zip = [System.IO.Compression.ZipFile]::Open(
            $target,
            [System.IO.Compression.ZipArchiveMode]::Create
        )
        try {
            Get-ChildItem -Recurse -File $staging | Sort-Object FullName | ForEach-Object {
                $relative = $_.FullName.Substring($staging.Length).TrimStart('\', '/')
                $entryName = $relative.Replace('\', '/')
                $entry = $zip.CreateEntry($entryName, [System.IO.Compression.CompressionLevel]::Optimal)
                $entry.LastWriteTime = [DateTimeOffset]::new(1980, 1, 1, 0, 0, 0, [TimeSpan]::Zero)
                $input = [System.IO.File]::OpenRead($_.FullName)
                try {
                    $stream = $entry.Open()
                    try { $input.CopyTo($stream) } finally { $stream.Dispose() }
                } finally {
                    $input.Dispose()
                }
            }
        } finally {
            $zip.Dispose()
        }
        $hash = (Get-FileHash -Algorithm SHA256 $target).Hash.ToLowerInvariant()
        Set-Content -NoNewline -Encoding ascii "$target.sha256" "$hash  $($variant.FileName)"
        Write-Output "$target $hash"
    } finally {
        Remove-Item -Recurse -Force $staging
    }
}
