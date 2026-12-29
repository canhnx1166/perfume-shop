# Chay perfume-shop (api + web) tren Kubernetes bang minikube. Xem k8s/app.yaml.
#   up      tat ban Docker, bat minikube, tao Secret tu .env (mac dinh)
#   build   nhu up, nhung build image tu ma nguon va ghi tag moi vao k8s/kustomization.yaml (commit + push de Argo CD deploy)
#   down    tat minikube (quay ve ban Docker: scripts\app.cmd up)
#   status / logs [api|web]
param([string]$cmd = "up", [string]$svc = "api")
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root
$ctx = "--context=minikube"

if (-not $env:MINIKUBE_HOME) { $env:MINIKUBE_HOME = [Environment]::GetEnvironmentVariable("MINIKUBE_HOME", "User") }
$mk = "minikube"
if (-not (Get-Command minikube -ErrorAction SilentlyContinue)) { $mk = "D:\minikube\minikube.exe" }

function Assert-Ok([string]$what) { if ($LASTEXITCODE -ne 0) { throw "$what that bai (ma loi $LASTEXITCODE)" } }
function Write-Utf8([string]$path, [string]$text) { [IO.File]::WriteAllText($path, $text, (New-Object Text.UTF8Encoding($false))) }
function Read-Utf8([string]$path) { [IO.File]::ReadAllText((Join-Path $root $path), [Text.Encoding]::UTF8) }

function Get-Tag([string]$name) {
    if ((Read-Utf8 "k8s\kustomization.yaml") -notmatch "name: $name\s+newTag: `"?([0-9a-f]+)") { throw "Khong thay tag cua $name trong k8s\kustomization.yaml" }
    return $Matches[1]
}

# Dua image dung phien ban ghi trong kustomization.yaml vao cum
function Publish-Image([string]$name) {
    $ref = "${name}:$(Get-Tag $name)"
    $loaded = & $mk image ls
    if (-not ($loaded | Where-Object { $_ -like "*/$ref" -or $_ -eq $ref })) {
        Write-Host "Dua $ref vao cum..." -ForegroundColor Cyan
        & $mk image load $ref; Assert-Ok "minikube image load $ref (chua co image? chay: scripts\k8s.cmd build)"
    }
}

# Build image, gan tag theo ma image, ghi tag vao kustomization.yaml
function Build {
    docker compose -f docker-compose.app.yml build; Assert-Ok "Build image"
    $k = Read-Utf8 "k8s\kustomization.yaml"
    foreach ($name in "perfume-api", "perfume-web") {
        $id = docker image inspect "${name}:local" --format "{{.Id}}"; Assert-Ok "Doc image ${name}:local"
        $tag = ($id -replace "^sha256:", "").Substring(0, 12)
        docker tag "${name}:local" "${name}:$tag"; Assert-Ok "docker tag"
        $k = $k -replace "(name: $name\s+newTag: )`"?[0-9a-f]+`"?", "`$1`"$tag`""
    }
    Write-Utf8 (Join-Path $root "k8s\kustomization.yaml") $k
    Write-Utf8 (Join-Path $root "k8s\web-nginx.conf.template") ((Read-Utf8 "frontend\nginx.conf.template").Replace("127.0.0.11", "10.96.0.10"))
}

function Test-ArgoApp { [bool](kubectl $ctx get crd applications.argoproj.io --ignore-not-found -o name) -and [bool](kubectl $ctx -n argocd get application perfume-shop --ignore-not-found -o name) }

function Start-Cluster {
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

    Publish-Image "perfume-api"
    Publish-Image "perfume-web"

    # DB cua ban dev giong docker-compose.app.yml (APP_DB_USER / APP_DB_PASSWORD, mac dinh shop)
    $db = @{ APP_DB_USER = "shop"; APP_DB_PASSWORD = "shop" }
    Get-Content .env | ForEach-Object { if ($_ -match "^(APP_DB_USER|APP_DB_PASSWORD)=(.+)$") { $db[$Matches[1]] = $Matches[2] } }

    $r1 = kubectl $ctx create secret generic perfume-env --from-env-file=.env --dry-run=client -o yaml | kubectl $ctx apply -f -; Assert-Ok "Tao Secret"
    $r2 = kubectl $ctx create secret generic perfume-db "--from-literal=DB_USER=$($db.APP_DB_USER)" "--from-literal=DB_PASSWORD=$($db.APP_DB_PASSWORD)" --dry-run=client -o yaml | kubectl $ctx apply -f -; Assert-Ok "Tao Secret DB"
    $script:secretChanged = "$r1 $r2" -match "configured"
}

function Deploy {
    Start-Cluster
    if (Test-ArgoApp) {
        Write-Host "Argo CD dang quan ly shop: deploy theo commit tren GitHub, khong theo file tren may." -ForegroundColor Cyan
    } else {
        kubectl $ctx apply -k k8s; Assert-Ok "kubectl apply"
    }
    if ($script:secretChanged) { kubectl $ctx rollout restart deployment/api; Assert-Ok "rollout restart" }
    kubectl $ctx rollout status deployment/api --timeout=240s; Assert-Ok "api"
    kubectl $ctx rollout status deployment/web --timeout=60s; Assert-Ok "web"
    Write-Host ""
    Write-Host "Web:     http://localhost:3000" -ForegroundColor Green
    Write-Host "Swagger: http://localhost:8080/swagger-ui.html" -ForegroundColor Green
}

switch ($cmd) {
    "up"     { Deploy }
    "build"  {
        Build; Deploy
        if (Test-ArgoApp) { Write-Host "Image moi da vao cum. Commit + push thu muc k8s de Argo CD deploy: git add k8s; git commit; git push" -ForegroundColor Yellow }
    }
    "down"   { & $mk stop; Write-Host "Da tat. Quay ve ban Docker: scripts\app.cmd up" -ForegroundColor Green }
    "status" { & $mk status; kubectl $ctx get deployments,pods,services }
    "logs"   { kubectl $ctx logs -f --tail=100 "deployment/$svc" }
    default  { Get-Content $PSCommandPath -TotalCount 6 }
}
