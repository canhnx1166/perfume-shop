# Chay perfume-shop (backend + frontend) bang Docker, khong can IntelliJ. Xem docker-compose.app.yml.
#   up    build lai image tu ma nguon hien tai va chay api + web (mac dinh)
#   down  tat api + web
#   ide   tat container api de IntelliJ dung cong 8080 (web 3000 van chay, goi sang IntelliJ)
#   api   bat lai container api sau khi tat backend IntelliJ
#   status / logs
param([string]$cmd = "up", [string]$svc = "")
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root
$app = @("compose", "-f", "docker-compose.app.yml")

function Get-PortOwner([int]$port) {
    $c = Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($c) { (Get-Process -Id $c.OwningProcess -ErrorAction SilentlyContinue).ProcessName }
}
# Cong bi chiem boi chuong trinh khac Docker (vd. IntelliJ java.exe, next dev node.exe)?
function Test-ForeignPort([int]$port) {
    $p = Get-PortOwner $port
    return ($p -and $p -notmatch '^(com\.docker\.backend|wslrelay|vpnkit|docker)')
}

function Start-Infra {
    $running = docker ps --filter "name=perfume-infra-redis" --format "{{.Names}}"
    if (-not $running) {
        Write-Host "Bat ha tang (Redis, MinIO, n8n, Grafana...)" -ForegroundColor Cyan
        docker compose -f docker-compose.infra.yml up -d
    }
}

switch ($cmd) {
    "up" {
        Start-Infra
        $targets = @("api", "web")
        if (Test-ForeignPort 8080) {
            Write-Host "Cong 8080 dang do $(Get-PortOwner 8080) giu (backend IntelliJ?). Chi chay web, web se goi backend do." -ForegroundColor Yellow
            $targets = @("web")
            docker @app stop api 2>$null | Out-Null
        }
        if (Test-ForeignPort 3000) {
            Write-Host "Cong 3000 dang do $(Get-PortOwner 3000) giu (next dev?). Tat no truoc roi chay lai: scripts\app.cmd up" -ForegroundColor Red
            exit 1
        }
        docker @app up -d --build @targets
        Write-Host ""
        Write-Host "Web:     http://localhost:3000" -ForegroundColor Green
        Write-Host "Swagger: http://localhost:8080/swagger-ui.html  (backend mat ~40 giay de khoi dong)" -ForegroundColor Green
    }
    "down"   { docker @app stop api web }
    "ide"    { docker @app stop api; Write-Host "Cong 8080 da trong. Chay 'PerfumeApi (dev)' trong IntelliJ." -ForegroundColor Green }
    "api"    {
        if (Test-ForeignPort 8080) { Write-Host "Cong 8080 dang do $(Get-PortOwner 8080) giu. Tat backend IntelliJ truoc." -ForegroundColor Red; exit 1 }
        Start-Infra; docker @app up -d api
    }
    "status" { docker @app ps; Write-Host "8080: $(Get-PortOwner 8080)   3000: $(Get-PortOwner 3000)" }
    "logs"   { if ($svc) { docker @app logs -f --tail 100 $svc } else { docker @app logs -f --tail 100 } }
    default  { Get-Content $PSCommandPath -TotalCount 6 }
}
