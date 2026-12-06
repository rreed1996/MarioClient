# Builds MarioDiscord and puts it on the server, then restarts it.
# Usage: powershell -File etc\mariodiscord\deploy.ps1 [-Setup]   (-Setup also runs the one-time server setup)
param([switch]$Setup, [string]$Server = "root@134.199.198.127")
$ErrorActionPreference = "Stop"
$ssh = "$env:SystemRoot\System32\OpenSSH\ssh.exe"
$scp = "$env:SystemRoot\System32\OpenSSH\scp.exe"
$key = "$env:USERPROFILE\.ssh\mariodiscord"
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Set-Location $root
$ant = Get-ChildItem "tools\*\bin\ant.bat" -ErrorAction SilentlyContinue | Select-Object -First 1
if ($ant) { & $ant.FullName community } else { ant community }
if ($LASTEXITCODE -ne 0) { throw "Build failed" }
function Check($what) { if ($LASTEXITCODE -ne 0) { throw "$what failed; nothing more was done" } }
if ($Setup) {
    & $scp -i $key etc\mariodiscord\setup-vps.sh etc\mariodiscord\mariodiscord.service etc\mariodiscord\mariodiscord-token "${Server}:/root/"
    Check "Copying the setup files"
    & $ssh -i $key $Server "sh /root/setup-vps.sh"
    Check "The server setup"
}
& $scp -i $key bin\mariodiscord.jar "${Server}:/opt/mariodiscord/mariodiscord.jar.new"
Check "Copying the bot"
& $ssh -i $key $Server "mv /opt/mariodiscord/mariodiscord.jar.new /opt/mariodiscord/mariodiscord.jar && chmod 644 /opt/mariodiscord/mariodiscord.jar && (test -s /opt/mariodiscord/mariodiscord.properties && systemctl restart mariodiscord && echo Restarted || echo 'No token yet: run mariodiscord-token on the server')"
