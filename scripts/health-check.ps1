param(
    [int]$AppPort = $(if ($env:APP_PORT) { [int]$env:APP_PORT } else { 8080 }),
    [int]$TimeoutSeconds = 120
)

$ErrorActionPreference = 'Stop'
$healthUrl = "http://127.0.0.1:$AppPort/actuator/health"

Write-Host "Checking backing infrastructure container health (paylink-mysql, paylink-rabbitmq)..."
foreach ($container in @('paylink-mysql', 'paylink-rabbitmq')) {
    $status = docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' $container 2>$null
    if ($LASTEXITCODE -ne 0 -or $status -ne 'healthy') {
        throw "Critical infrastructure container '$container' is not healthy (status='$status')."
    }
    Write-Host "  - ${container}: $status"
}

Write-Host "Verifying PayLink Actuator health at $healthUrl (timeout=${TimeoutSeconds}s)..."
$deadline = (Get-Date).AddSeconds($TimeoutSeconds)
while ((Get-Date) -lt $deadline) {
    $appState = docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' paylink-app 2>$null
    if ($LASTEXITCODE -ne 0 -or $appState -in @('unhealthy', 'exited', 'dead', 'missing')) {
        throw "Container 'paylink-app' entered unhealthy/stopped state (status='$appState')."
    }
    try {
        $resp = Invoke-RestMethod -Uri $healthUrl -Method Get -TimeoutSec 5
        $overall = $resp.status
        $dbStatus = $resp.components.db.status
        $rabbitStatus = $resp.components.rabbit.status
        if ($overall -eq 'UP' -and $dbStatus -eq 'UP' -and $rabbitStatus -eq 'UP') {
            Write-Host "  - paylink-app container state: $appState"
            Write-Host "Actuator health verified: status=$overall, db=$dbStatus, rabbit=$rabbitStatus"
            exit 0
        }
    } catch {
        # App may still be booting Flyway / Spring context
    }
    Start-Sleep -Seconds 3
}

throw "Health verification failed or timed out at $healthUrl (status/db/rabbit not all UP)."
