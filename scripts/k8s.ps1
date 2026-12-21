# Chay perfume-shop (api + web) tren Kubernetes bang minikube. Xem k8s/app.yaml.
#   up      tat ban Docker, bat minikube, deploy image hien co (mac dinh)
#   build   build lai image tu ma nguon roi deploy
#   down    tat minikube (quay ve ban Docker: scripts\app.cmd up)
#   status / logs [api|web]
param([string]$cmd = "up", [string]$svc = "api")
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root
$ctx = "--context=minikube"
$tmp = Join-Path $env:TEMP "perfume-k8s"

if (-not $env:MINIKUBE_HOME) { $env:MINIKUBE_HOME = [Environment]::GetEnvironmentVariable("MINIKUBE_HOME", "User") }
$mk = "minikube"
if (-not (Get-Command minikube -ErrorAction SilentlyContinue)) { $mk = "D:\minikube\minikube.exe" }

function Assert-Ok([string]$what) { if ($LASTEXITCODE -ne 0) { throw "$what that bai (ma loi $LASTEXITCODE)" } }
function Write-Utf8([string]$path, [string]$text) { [IO.File]::WriteAllText($path, $text, (New-Object Text.UTF8Encoding($false))) }
function Read-Utf8([string]$path) { [IO.File]::ReadAllText((Join-Path $root $path), [Text.Encoding]::UTF8) }

# Gan tag theo ma image: image doi thi Deployment tu cap nhat, khong bi dung lai ban cu
function Publish-Image([string]$name) {
    $id = docker image inspect "${name}:local" --format "{{.Id}}"
    Assert-Ok "Doc image ${name}:local (chua build? chay: scripts\k8s.cmd build)"
    $ref = "${name}:" + ($id -replace "^sha256:", "").Substring(0, 12)
    $loaded = & $mk image ls
    if (-not ($loaded | Where-Object { $_ -like "*/$ref" -or $_ -eq $ref })) {
        Write-Host "Dua $ref vao cum..." -ForegroundColor Cyan
        docker tag "${name}:local" $ref; Assert-Ok "docker tag"
        & $mk image load $ref; Assert-Ok "minikube image load"
    }
    return $ref
}

function Deploy {
    if (-not (Test-Path .env)) { throw "Thieu file .env (xem .env.example)" }
    # Redis, MinIO, n8n... dung chung voi ban Docker
    if (-not (docker ps --filter "name=perfume-infra-redis" --format "{{.Names}}")) {
        docker compose -f docker-compose.infra.yml up -d; Assert-Ok "Bat ha tang"
    }
    # Nhuong cong 3000 / 8080
    docker compose -f docker-compose.app.yml stop api web; Assert-Ok "Tat ban Docker"

    # Cong chi co tac dung luc tao cum lan dau
    & $mk start --driver=docker --cpus=2 --memory=3072 --interactive=false "--ports=127.0.0.1:3000:30300,127.0.0.1:8080:30080"
    Assert-Ok "minikube start"

    $api = Publish-Image "perfume-api"
    $web = Publish-Image "perfume-web"

    New-Item -ItemType Directory -Force $tmp | Out-Null
    $dns = kubectl $ctx -n kube-system get service kube-dns -o "jsonpath={.spec.clusterIP}"; Assert-Ok "Doc DNS cua cum"
    Write-Utf8 "$tmp\default.conf.template" ((Read-Utf8 "frontend\nginx.conf.template").Replace("127.0.0.11", $dns))
    # Ma hash cau hinh: .env hoac nginx doi thi pod tu khoi dong lai
    $hash = (Get-FileHash .env -Algorithm SHA256).Hash.Substring(0, 16) + (Get-FileHash "$tmp\default.conf.template" -Algorithm SHA256).Hash.Substring(0, 16)
    Write-Utf8 "$tmp\app.yaml" ((Read-Utf8 "k8s\app.yaml").Replace("__API_IMAGE__", $api).Replace("__WEB_IMAGE__", $web).Replace("__CONFIG_HASH__", $hash))

    # DB cua ban dev giong docker-compose.app.yml (APP_DB_USER / APP_DB_PASSWORD, mac dinh shop)
    $db = @{ APP_DB_USER = "shop"; APP_DB_PASSWORD = "shop" }
    Get-Content .env | ForEach-Object { if ($_ -match "^(APP_DB_USER|APP_DB_PASSWORD)=(.+)$") { $db[$Matches[1]] = $Matches[2] } }

    kubectl $ctx create secret generic perfume-env --from-env-file=.env --dry-run=client -o yaml | kubectl $ctx apply -f -; Assert-Ok "Tao Secret"
    kubectl $ctx create secret generic perfume-db "--from-literal=DB_USER=$($db.APP_DB_USER)" "--from-literal=DB_PASSWORD=$($db.APP_DB_PASSWORD)" --dry-run=client -o yaml | kubectl $ctx apply -f -; Assert-Ok "Tao Secret DB"
    kubectl $ctx create configmap web-nginx "--from-file=$tmp\default.conf.template" --dry-run=client -o yaml | kubectl $ctx apply -f -; Assert-Ok "Tao ConfigMap"
    kubectl $ctx apply -f "$tmp\app.yaml"; Assert-Ok "kubectl apply"
    kubectl $ctx rollout status deployment/api --timeout=240s; Assert-Ok "api"
    kubectl $ctx rollout status deployment/web --timeout=60s; Assert-Ok "web"
    Write-Host ""
    Write-Host "Web:     http://localhost:3000" -ForegroundColor Green
    Write-Host "Swagger: http://localhost:8080/swagger-ui.html" -ForegroundColor Green
}

switch ($cmd) {
    "up"     { Deploy }
    "build"  { docker compose -f docker-compose.app.yml build; Assert-Ok "Build image"; Deploy }
    "down"   { & $mk stop; Write-Host "Da tat. Quay ve ban Docker: scripts\app.cmd up" -ForegroundColor Green }
    "status" { & $mk status; kubectl $ctx get deployments,pods,services }
    "logs"   { kubectl $ctx logs -f --tail=100 "deployment/$svc" }
    default  { Get-Content $PSCommandPath -TotalCount 6 }
}
