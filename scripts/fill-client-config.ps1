# Copies ALL app keys from dev gradle.properties into config/client.properties
# so clone + build works with full features (same as production APK).

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$devProps = Join-Path (Split-Path -Parent $root) "gradle.properties"
if (-not (Test-Path $devProps)) {
    $devProps = Join-Path $root "gradle.properties"
}
if (-not (Test-Path $devProps)) {
    Write-Host "gradle.properties not found."
    exit 1
}

$allKeys = @(
    "PROXY_BASE_URL", "PROXY_API_SECRET",
    "FIREBASE_DB_URL",
    "SUPABASE_URL", "SUPABASE_ANON_KEY",
    "RESEND_API_KEY",
    "METERED_TURN_USER", "METERED_TURN_CREDENTIAL"
)

$lines = Get-Content $devProps -Encoding UTF8
$map = @{}
foreach ($line in $lines) {
    if ($line -match '^\s*#' -or $line -notmatch '=') { continue }
    $idx = $line.IndexOf('=')
    if ($idx -lt 1) { continue }
    $k = $line.Substring(0, $idx).Trim()
    $v = $line.Substring($idx + 1).Trim()
    $map[$k] = $v
}

$clientOut = Join-Path $root "config\client.properties"
$clientLines = @(
    "# Official EverLime client config - full app features.",
    ""
)
foreach ($k in $allKeys) {
    if ($map.ContainsKey($k) -and $map[$k]) {
        $clientLines += "$k=$($map[$k])"
    }
}

$gsSrc = Join-Path (Split-Path -Parent $root) "app\google-services.json"
if (-not ($map.ContainsKey("FIREBASE_DB_URL") -and $map["FIREBASE_DB_URL"]) -and (Test-Path $gsSrc)) {
    try {
        $gs = Get-Content $gsSrc -Raw -Encoding UTF8 | ConvertFrom-Json
        $fbUrl = $gs.project_info.firebase_url
        if ($fbUrl) { $clientLines += "FIREBASE_DB_URL=$fbUrl" }
    } catch { }
}

Set-Content -Path $clientOut -Value $clientLines -Encoding UTF8

$gsDst = Join-Path $root "app\google-services.json"
if (Test-Path $gsSrc) {
    Copy-Item $gsSrc $gsDst -Force
    Write-Host "Copied google-services.json"
}

Write-Host "OK: config/client.properties (full)"
