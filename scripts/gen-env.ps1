# Tạo .env từ .env.example, điền mật khẩu ngẫu nhiên cho các khóa đang trống. Không ghi đè .env đã có.
# Chạy: powershell -ExecutionPolicy Bypass -File scripts\gen-env.ps1
$root = Split-Path -Parent $PSScriptRoot
$example = Join-Path $root '.env.example'
$target = Join-Path $root '.env'
if (Test-Path $target) { Write-Host '.env đã tồn tại, giữ nguyên.'; exit 0 }

function New-Secret([int]$bytes = 24) {
    $buf = New-Object byte[] $bytes
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($buf)
    # base64 an toàn cho URL/YAML/shell: bỏ + / =
    ([Convert]::ToBase64String($buf)).Replace('+', 'A').Replace('/', 'B').TrimEnd('=')
}

$secretKeys = @{ 'DB_PASSWORD' = 24; 'JWT_SECRET' = 48; 'ADMIN_PASSWORD' = 18; 'REDIS_PASSWORD' = 24;
                 'MINIO_ROOT_PASSWORD' = 24; 'GRAFANA_ADMIN_PASSWORD' = 18; 'METRICS_PASSWORD' = 24; 'N8N_WEBHOOK_SECRET' = 24 }
$out = foreach ($line in Get-Content $example -Encoding UTF8) {
    if ($line -match '^([A-Z_]+)=(.*)$' -and $secretKeys.ContainsKey($Matches[1]) -and ($Matches[2] -eq '' -or $Matches[2] -eq 'doi-mat-khau-nay')) {
        "$($Matches[1])=$(New-Secret $secretKeys[$Matches[1]])"
    } else { $line }
}
[IO.File]::WriteAllLines($target, $out, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "Đã tạo $target (mật khẩu ngẫu nhiên). Xem mật khẩu Grafana/MinIO trong file này."
