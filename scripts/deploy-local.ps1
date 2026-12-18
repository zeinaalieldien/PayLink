param(
    [string]$Tag = ""
)

$ErrorActionPreference = 'Stop'
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..")).Path
Set-Location $repoRoot

$appImage = if ($env:APP_IMAGE) { $env:APP_IMAGE } else { 'paylink-app' }
if ([string]::IsNullOrWhiteSpace($Tag)) {
    if (-not [string]::IsNullOrWhiteSpace($env:IMAGE_TAG)) {
        $Tag = $env:IMAGE_TAG
    } else {
        $sha = (git rev-parse --short HEAD 2>$null)
        $Tag = if ($LASTEXITCODE -eq 0 -and -not [string]::IsNullOrWhiteSpace($sha)) { $sha.Trim() } else { (Get-Date -Format 'yyyyMMddHHmmss') }
    }
}

$deployDir = Join-Path $repoRoot '.deploy'
New-Item -ItemType Directory -Force -Path $deployDir | Out-Null
$currentFile = Join-Path $deployDir 'current-version'
$previousFile = Join-Path $deployDir 'previous-version'
if (Test-Path $currentFile) {
    $prev = (Get-Content $currentFile -Raw).Trim()
    if (-not [string]::IsNullOrWhiteSpace($prev) -and $prev -ne $Tag) {
        Set-Content -Path $previousFile -Value $prev -NoNewline
    }
}

$env:APP_IMAGE = $appImage
$env:IMAGE_TAG = $Tag

Write-Host "Building image ${appImage}:${Tag}..."
docker compose build app
if ($LASTEXITCODE -ne 0) { throw "Docker build failed." }

docker tag "${appImage}:${Tag}" "${appImage}:latest"
if ($LASTEXITCODE -ne 0) { throw "Docker tag :latest failed." }

Write-Host "Starting MySQL, RabbitMQ, and PayLink app (IMAGE_TAG=$Tag)..."
docker compose up -d mysql rabbitmq
if ($LASTEXITCODE -ne 0) { throw "Failed to start backing services." }

docker compose up -d --no-build app
if ($LASTEXITCODE -ne 0) { throw "Failed to start app container." }

& (Join-Path $scriptDir 'health-check.ps1')
Set-Content -Path $currentFile -Value $Tag -NoNewline
Write-Host "Deployment succeeded. Active version: ${appImage}:${Tag}"
