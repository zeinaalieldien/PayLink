param(
    [string]$Tag = ""
)

$ErrorActionPreference = 'Stop'
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..")).Path
Set-Location $repoRoot

$appImage = if ($env:APP_IMAGE) { $env:APP_IMAGE } else { 'paylink-app' }
$deployDir = Join-Path $repoRoot '.deploy'
$previousFile = Join-Path $deployDir 'previous-version'
$currentFile = Join-Path $deployDir 'current-version'

if ([string]::IsNullOrWhiteSpace($Tag) -and (Test-Path $previousFile)) {
    $Tag = (Get-Content $previousFile -Raw).Trim()
}

if ([string]::IsNullOrWhiteSpace($Tag)) {
    throw "No rollback tag provided and .deploy/previous-version is empty. Usage: .\scripts\rollback-local.ps1 -Tag <previous-tag>"
}

docker image inspect "${appImage}:${Tag}" >$null 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "Image '${appImage}:${Tag}' was not found locally."
}

Write-Host "Stopping current app container (preserving MySQL and RabbitMQ volumes)..."
docker compose stop app
docker compose rm -f app

Write-Host "Starting previous app image ${appImage}:${Tag}..."
$env:APP_IMAGE = $appImage
$env:IMAGE_TAG = $Tag
docker compose up -d --no-build --no-deps app
if ($LASTEXITCODE -ne 0) { throw "Failed to start rolled-back app container." }

docker tag "${appImage}:${Tag}" "${appImage}:latest"
if ($LASTEXITCODE -ne 0) { throw "Failed to re-tag :latest." }

Write-Host "Verifying health of rolled-back deployment..."
& (Join-Path $scriptDir 'health-check.ps1')

New-Item -ItemType Directory -Force -Path $deployDir | Out-Null
if (Test-Path $currentFile) {
    $prev = (Get-Content $currentFile -Raw).Trim()
    if (-not [string]::IsNullOrWhiteSpace($prev) -and $prev -ne $Tag) {
        Set-Content -Path (Join-Path $deployDir 'rolled-back-from') -Value $prev -NoNewline
    }
}
Set-Content -Path $currentFile -Value $Tag -NoNewline
Write-Host "Rollback succeeded. Active version: ${appImage}:${Tag}"
