# Синхронизация кода из C:\everlimetests и подготовка к публикации на GitHub.

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$src = Split-Path -Parent $root

Write-Host "Sync from $src ..."
robocopy $src $root /E /XD .gradle build app\build .idea node_modules .git everlime-github /XF gradle.properties local.properties .env .env1 ENV_VPS_SETUP.txt /NFL /NDL /NJH /NJS /nc /ns /np | Out-Null

& (Join-Path $root "scripts\fill-client-config.ps1")
& (Join-Path $root "scripts\check-secrets.ps1")

Write-Host ""
Write-Host "Ready. Review git status, then commit and push." -ForegroundColor Green
Write-Host "In repo: config/client.properties + app/google-services.json"
Write-Host "NOT in repo: config/private.properties, proxy-backend/.env"
