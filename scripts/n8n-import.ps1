# Nạp (hoặc nạp lại) workflow mẫu n8n/workflows/*.json vào container n8n, bật chạy rồi khởi động lại n8n.
# Chạy: powershell -ExecutionPolicy Bypass -File scripts\n8n-import.ps1
# Lưu ý: nạp lại sẽ ghi đè các chỉnh sửa trong giao diện n8n của workflow cùng id.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$compose = Join-Path $root 'docker-compose.infra.yml'

docker compose -f $compose up -d n8n
# Chờ n8n chạy xong migration (chạy CLI song song lúc migration sẽ hỏng DB)
$ok = $false
$deadline = (Get-Date).AddMinutes(3)
while (-not $ok -and (Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 3
    try { $ok = (Invoke-WebRequest -UseBasicParsing -TimeoutSec 3 http://localhost:5678/healthz/readiness).StatusCode -eq 200 } catch { }
}
if (-not $ok) { throw 'n8n chưa sẵn sàng sau 3 phút, xem: docker compose -f docker-compose.infra.yml logs n8n' }
docker compose -f $compose exec -T n8n n8n import:workflow --separate --input=/workflows
if ($LASTEXITCODE -ne 0) { throw 'Nạp workflow thất bại' }
foreach ($f in Get-ChildItem (Join-Path $root 'n8n\workflows') -Filter *.json) {
    $id = (Get-Content $f.FullName -Raw -Encoding UTF8 | ConvertFrom-Json).id
    docker compose -f $compose exec -T n8n n8n publish:workflow --id=$id
    if ($LASTEXITCODE -ne 0) { throw "Bật workflow $id thất bại" }
}
# Khởi động lại để chắc chắn webhook đã đăng ký (n8n đang chạy cũng tự áp dụng sau ít giây)
docker compose -f $compose restart n8n
Write-Host 'Xong. Webhook: http://localhost:5678/webhook/perfume-orders'
