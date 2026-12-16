$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
function New-PulseHealthSecret {
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $bytes = New-Object byte[] 32
        $random.GetBytes($bytes)
        return [BitConverter]::ToString($bytes).Replace('-', '')
    } finally { $random.Dispose() }
}
docker info --format '{{.ServerVersion}}'
if ($LASTEXITCODE -ne 0) { throw 'Start Docker Desktop with Linux containers, then retry.' }
if (-not (Test-Path -LiteralPath '.env')) {
    @("DB_PASSWORD=$(New-PulseHealthSecret)", "JWT_SECRET=$(New-PulseHealthSecret)") |
        Set-Content -LiteralPath '.env' -Encoding ASCII
}
docker compose up -d --build postgres discovery patient
if ($LASTEXITCODE -ne 0) { throw 'Compose failed. Check Docker Desktop and ports 8081 and 8761.' }
docker compose run --rm demo
if ($LASTEXITCODE -ne 0) {
    docker compose logs --tail 40 patient discovery
    throw 'Demo failed. See the service logs above.'
}
Write-Host 'Health: http://localhost:8081/actuator/health'
Write-Host 'Eureka: http://localhost:8761'
Write-Host 'Stop the demo with docker compose down'
