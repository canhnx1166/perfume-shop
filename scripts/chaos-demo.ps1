# Giả lập sự cố trên CHÍNH hệ thống đang chạy (backend 8080 + web 3000 + DB perfume + Redis/MinIO) để xem trên Grafana.
# Tải: k6 (Docker, image grafana/k6) gọi đúng các API/trang web thật. Sự cố: bật qua API /api/v1/admin/chaos (profile chaos)
# và qua chức năng thật (xuất báo cáo Excel/PDF, đặt đơn + thanh toán PayOS qua stub).
# Yêu cầu: backend chạy cấu hình "PerfumeApi (dev, chaos)" (SPRING_PROFILES_ACTIVE=dev,chaos, PAYMENT_PROVIDER=payos,
#          PAYOS_ENDPOINT=http://localhost:9099), web 3000 đang chạy, docker-compose.infra.yml đã up.
# Chạy: scripts\chaos-demo.cmd   hoặc   powershell -ExecutionPolicy Bypass -File scripts\chaos-demo.ps1 [-Scale 0.5]
# Dữ liệu tạo ra: đơn "LOADTEST k6 ..." (ghi chú LOADTEST) — tự hủy + xóa ở cuối, không đụng đơn thật.
param(
    [string]$Api = "http://localhost:8080",
    [int]$WebPort = 3000,
    [string]$AdminEmail = "admin@shop.local",
    [string]$AdminPassword = "admin-password-123",
    [double]$Scale = 1.0,        # 1.0 = khoảng 13 phút; 0.5 = nhanh gấp đôi
    [int]$Rate = 15              # lượt xem hàng/giây
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$compose = @("compose", "-f", "$root\docker-compose.infra.yml", "--profile", "chaos")
$apiPort = ([Uri]$Api).Port

# docker ghi thông báo ra stderr; trong PowerShell 5.1 điều đó không được làm dừng script
function Invoke-Docker { $ErrorActionPreference = "Continue"; & docker @args 2>&1 | Out-Null }
function Wait-Phase([int]$seconds) { Start-Sleep -Seconds ([Math]::Max(5, [int]($seconds * $Scale))) }
function Say([string]$msg) { Write-Host ("[{0:HH:mm:ss}] {1}" -f (Get-Date), $msg) -ForegroundColor Cyan }

$login = Invoke-RestMethod -Method Post -Uri "$Api/api/v1/auth/login" -ContentType "application/json" `
    -Headers @{ "X-Forwarded-For" = "192.0.2.1" } -Body (@{ email = $AdminEmail; password = $AdminPassword } | ConvertTo-Json)
$h = @{ Authorization = "Bearer $($login.accessToken)" }
function Chaos([string]$method, [string]$path, $body = $null) {
    $p = @{ Method = $method; Uri = "$Api/api/v1/admin/chaos$path"; Headers = $h }
    if ($null -ne $body) { $p.ContentType = "application/json"; $p.Body = ($body | ConvertTo-Json -Compress) }
    Invoke-RestMethod @p
}
function Set-PaymentStub([string]$mode) {
    if ($mode -eq "down") { Invoke-Docker @compose stop payment-stub; return }
    Invoke-Docker @compose up -d payment-stub
    Invoke-Docker @compose exec -T payment-stub sh -c "cp /etc/nginx/stub/$mode.conf /etc/nginx/conf.d/default.conf && nginx -s reload"
}
function Start-K6([string]$name, [string]$scenarios, [int]$seconds, [int]$rate = $Rate) {
    Invoke-Docker rm -f $name
    Invoke-Docker run -d --name $name -v "$root\loadtest:/scripts" `
        -e "API_URL=http://host.docker.internal:$apiPort" -e "WEB_URL=http://host.docker.internal:$WebPort" `
        -e "SCENARIOS=$scenarios" -e "DURATION=$($seconds)s" -e "RATE=$rate" `
        -e "ADMIN_EMAIL=$AdminEmail" -e "ADMIN_PASSWORD=$AdminPassword" grafana/k6 run --quiet /scripts/traffic.js
}

try { $null = Chaos Get "/status" }
catch {
    Write-Host "Backend $Api chưa chạy profile chaos. Chạy cấu hình 'PerfumeApi (dev, chaos)' (xem README)." -ForegroundColor Red
    exit 1
}
$provider = (Invoke-RestMethod "$Api/api/v1/payments/provider").provider
if ($provider -ne "payos") { Write-Host "Cảnh báo: cổng thanh toán là '$provider', bước 8 sẽ không thấy circuit breaker." -ForegroundColor Yellow }

$total = [int](780 * $Scale) + 60
Chaos Post "/reset" | Out-Null
Set-PaymentStub ok
Say "Chạy tải k6 trên API + web thật ($([int]($total/60)) phút): xem hàng, tìm kiếm, mở trang, request sai, dò mật khẩu, đặt đơn LOADTEST + thanh toán"
Start-K6 "perfume-k6" "browse,web,bad,loginSpam,orders" $total

try {
    Say "1/8 Bình thường (mốc so sánh) — 429 đã xuất hiện do dò mật khẩu bị rate limit"; Wait-Phase 90

    Say "2/8 Độ trễ trên API thật: /api/v1/products/** và /api/v1/orders/quote chậm 800-3000 ms -> 'Độ trễ p95 theo endpoint'"
    Chaos Put "/latency" @{ patterns = @("/api/v1/products/**", "/api/v1/orders/quote"); minMs = 800; maxMs = 3000 } | Out-Null
    Wait-Phase 90; Chaos Delete "/latency" | Out-Null

    Say "3/8 Lỗi 500 trên API thật: 30% /api/v1/products và /api/v1/orders -> 'Tỉ lệ 5xx'"
    Chaos Put "/error" @{ patterns = @("/api/v1/products", "/api/v1/orders"); percent = 30; status = 500 } | Out-Null
    Wait-Phase 75; Chaos Delete "/error" | Out-Null

    $rep = [int](150 * $Scale)
    Say "4/8 Admin xuất báo cáo Excel/PDF khoảng ngày lớn liên tục (3/giây) -> 'GC', 'heap', 'Kết nối DB'"
    Start-K6 "perfume-k6-reports" "reports" $rep
    Wait-Phase 75

    Say "5/8 Rò rỉ bộ nhớ (có trần 60% Xmx): giữ thêm 60 MB mỗi 10 giây -> 'Bộ nhớ heap' tăng không giảm"
    $steps = [Math]::Max(3, [int](8 * $Scale))
    for ($i = 0; $i -lt $steps; $i++) { $s = Chaos Post "/memory/leak?mb=60"; Start-Sleep 10 }
    Say "   đang giữ $($s.leakedMb) MB (trần $($s.leakCapMb) MB) -> giải phóng"
    Chaos Delete "/memory/leak" | Out-Null
    Invoke-Docker rm -f perfume-k6-reports
    Wait-Phase 20

    Say "6/8 Luồng: 300 luồng bị treo -> 'Luồng JVM'"
    Chaos Post "/threads?count=300&seconds=$([int](60*$Scale))" | Out-Null; Wait-Phase 70

    $pool = (Chaos Get "/status").dbPoolMax
    Say "7/8 Database: chiếm hết $pool kết nối của pool Hikari trong 45 giây -> 'Kết nối DB' đang chờ > 0, web treo"
    Chaos Post "/db/hold?connections=$pool&seconds=45" | Out-Null; Start-Sleep 60

    Say "8/8 Cổng thanh toán PayOS lỗi 500 -> circuit breaker 'payment' MỞ (khách bấm thanh toán nhận 502/503)"
    Set-PaymentStub error; Wait-Phase 75
    Say "   cổng mất kết nối hẳn (container dừng)"
    Set-PaymentStub down; Wait-Phase 30
    Say "   cổng hồi phục -> HALF_OPEN -> CLOSED khi các lần gọi thử thành công"
    Set-PaymentStub ok; Start-Sleep ([Math]::Max(60, [int](90 * $Scale)))
    Say "   circuit breaker hiện: $((Chaos Get '/status').paymentCircuit)"
}
finally {
    Say "Reset sự cố, dừng tải, trả stub thanh toán về bình thường, dọn đơn LOADTEST"
    try { Chaos Post "/reset" | Out-Null } catch { }
    Invoke-Docker rm -f perfume-k6 perfume-k6-reports
    Set-PaymentStub ok
    Start-Sleep 3
    try { $c = Chaos Post "/cleanup-loadtest"; Say "   đã hủy $($c.cancelled), xóa $($c.deleted) đơn LOADTEST" } catch { Say "   dọn đơn lỗi: $_" }
    Say "Xong. Grafana http://localhost:3002 -> dashboard 'Perfume API – JVM & HTTP', chọn 30 phút gần nhất"
}
