<#
EDUAI - upload the site to the VPS from this computer (Windows PowerShell).

First time (sets up the server, once):
  .\deploy\update.ps1 -Server root@203.0.113.10 -Setup -Domain eduai.uz

Every update after that (runs the tests, builds, uploads, restarts, checks):
  .\deploy\update.ps1 -Server root@203.0.113.10

Uses the ssh/scp that come with Windows 10/11. The server asks for its password
(or uses your SSH key) - type it into the terminal yourself.
#>
param(
    [Parameter(Mandatory = $true)][string]$Server,
    [switch]$Setup,
    [string]$Domain,
    [switch]$SkipTests
)
$ErrorActionPreference = "Stop"

# Catch the example values from the guide before trying to connect.
# 203.0.113.x / 198.51.100.x / 192.0.2.x are reserved "example" addresses (and 185.74.5.12 was an example in an earlier guide).
if ($Server -match "VPS-IP|<|>|@203\.0\.113\.|@198\.51\.100\.|@192\.0\.2\.|@185\.74\.5\.12$" -or $Server -notmatch "^[^@\s]+@[^@\s]+$") {
    Write-Host "-Server noto'g'ri: '$Server' - bu namuna manzil, haqiqiy server emas." -ForegroundColor Red
    Write-Host "Avval VPS sotib oling. Provayder sizga o'z serveringizning IP manzilini beradi (kabinetda yoki emailda)," -ForegroundColor Yellow
    Write-Host "o'shani yozing:  -Server root@<sizning-IP>" -ForegroundColor Yellow
    exit 1
}
if ($Setup -and $Domain -and $Domain -notmatch "^[a-z0-9.-]+\.[a-z]{2,}$") {
    Write-Host "-Domain noto'g'ri: '$Domain'. Masalan: -Domain eduai.uz (https:// va / belgisisiz)" -ForegroundColor Red
    exit 1
}
$root = Split-Path -Parent $PSScriptRoot
$serverDir = Join-Path $root "server"

function Invoke-Checked([string]$what, [scriptblock]$block) {
    Write-Host "==> $what" -ForegroundColor Cyan
    & $block
    if ($LASTEXITCODE -ne 0) { throw "$what failed (exit code $LASTEXITCODE)" }
}

if ($Setup) {
    if (-not $Domain) { throw "-Setup needs -Domain, for example: -Domain eduai.uz" }
    Invoke-Checked "Uploading setup files" { scp "$PSScriptRoot\setup.sh" "$PSScriptRoot\eduai.env.example" "$PSScriptRoot\eduai.service" "$PSScriptRoot\Caddyfile" "$PSScriptRoot\backup.sh" "${Server}:/root/" }
    # Windows may save files with CRLF line endings; bash needs LF.
    Invoke-Checked "Running setup on the server (takes a few minutes)" { ssh $Server "cd /root && sed -i 's/\r$//' setup.sh backup.sh eduai.env.example eduai.service Caddyfile && DOMAIN=$Domain bash setup.sh" }
    Write-Host ""
    Write-Host "Server is ready. Now put the keys in /etc/eduai/eduai.env (ssh $Server, then: nano /etc/eduai/eduai.env)," -ForegroundColor Green
    Write-Host "then run this script again without -Setup to upload the site." -ForegroundColor Green
    exit 0
}

Push-Location $serverDir
try {
    if (-not $SkipTests) {
        Invoke-Checked "Running tests" { .\mvnw.cmd -q test }
    }
    Invoke-Checked "Building eduai.jar" { .\mvnw.cmd -q -DskipTests package }
} finally {
    Pop-Location
}

$jar = Join-Path $serverDir "target\eduai.jar"
Invoke-Checked "Uploading eduai.jar" { scp $jar "${Server}:/opt/eduai/eduai.jar.new" }
Invoke-Checked "Restarting the site" { ssh $Server "chown eduai:eduai /opt/eduai/eduai.jar.new && (test -f /opt/eduai/eduai.jar && cp /opt/eduai/eduai.jar /opt/eduai/eduai.jar.previous || true) && mv /opt/eduai/eduai.jar.new /opt/eduai/eduai.jar && systemctl restart eduai" }

Write-Host "==> Waiting for the site to answer" -ForegroundColor Cyan
ssh $Server "for i in `$(seq 1 40); do curl -fsS http://127.0.0.1:8080/api/config && exit 0; sleep 3; done; echo; echo 'Site did not start. Last log lines:'; journalctl -u eduai -n 40 --no-pager; exit 1"
if ($LASTEXITCODE -ne 0) {
    Write-Host ""
    Write-Host "The new version did not start. To go back to the previous one:" -ForegroundColor Yellow
    Write-Host "  ssh $Server `"cp /opt/eduai/eduai.jar.previous /opt/eduai/eduai.jar && systemctl restart eduai`"" -ForegroundColor Yellow
    exit 1
}
Write-Host ""
Write-Host "Done: the new version is live." -ForegroundColor Green
