# Nạp (hoặc nạp lại) workflow mẫu n8n/workflows/*.json vào container n8n rồi thử bật (publish) từng cái.
# Chạy: powershell -ExecutionPolicy Bypass -File scripts\n8n-import.ps1
# Lưu ý: nạp lại sẽ ghi đè chỉnh sửa trong giao diện n8n của workflow cùng id, kể cả credential đã chọn trong node.
# Workflow có node Telegram/Gmail chỉ bật được sau khi chọn credential trong giao diện; script báo lại và bỏ qua.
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

# Bật workflow con (không gọi workflow khác) trước: n8n từ chối bật workflow gọi tới workflow con chưa bật
$wfs = Get-ChildItem (Join-Path $root 'n8n\workflows') -Filter *.json | ForEach-Object {
    $wf = Get-Content $_.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
    [pscustomobject]@{ Id = $wf.id; Name = $wf.name; Caller = [bool]($wf.nodes | Where-Object { $_.type -eq 'n8n-nodes-base.executeWorkflow' }) }
} | Sort-Object Caller
$pending = @()
$ErrorActionPreference = 'Continue'   # PowerShell 5.1 coi stderr của lệnh ngoài là lỗi khi đang 'Stop'
foreach ($w in $wfs) {
    docker compose -f $compose exec -T n8n n8n publish:workflow --id=$($w.Id) 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { $pending += $w.Name }
}
if ($pending.Count) {
    Write-Warning ("Chưa bật được (cần chọn credential trong node rồi bấm Publish ở http://localhost:5678): " + ($pending -join '; '))
} else {
    Write-Host 'Đã bật tất cả workflow.'
}
