# Проверка перед git push: ищет типичные утечки секретов.
$ErrorActionPreference = "Continue"
$root = $PSScriptRoot
if ((Split-Path -Leaf $root) -eq 'scripts') {
    $root = Split-Path -Parent $root
}
$patterns = @(
    're_[a-zA-Z0-9]{10,}',
    'sk_live_[a-zA-Z0-9]+',
    'sk_test_[a-zA-Z0-9]+',
    'whsec_[a-zA-Z0-9]+',
    'EverLimeProxy',
    'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9\.[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+',
    '45\.144\.\d+\.\d+',
    'dasgame-00ff8863',
    'pooqgjcokaqqwlximzwv'
)
Write-Host "Scanning $root ..."
$hits = @()
Get-ChildItem -Path $root -Recurse -File | Where-Object {
    $rel = $_.FullName.Substring($root.Length)
    if ($rel -match '[\\/]config[\\/]') { return $false }
    if ($rel -match '[\\/]app[\\/]google-services\.json$') { return $false }
    -not ($rel -match '\\build\\|\\\.gradle\\|node_modules\\|\.git\\|\\docs\\')
    -not ($_.Name -match '\.(md|example)$')
    -not ($_.Name -in @('gradle.properties', '.env', '.env1'))
    -not ($_.FullName -like '*\scripts\*')
} | ForEach-Object {
    if ($_.Name -eq 'check-secrets.ps1') { return }
    foreach ($pat in $patterns) {
        if (Select-String -Path $_.FullName -Pattern $pat -Quiet) {
            $hits += "$($_.FullName) -> $pat"
        }
    }
}

if ($hits.Count -eq 0) {
    Write-Host "OK: no obvious secrets found." -ForegroundColor Green
    exit 0
}

Write-Host "POSSIBLE SECRETS:" -ForegroundColor Red
$hits | ForEach-Object { Write-Host $_ }
exit 1
