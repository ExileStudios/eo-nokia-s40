# Stop the server started by server_start.ps1: only the process recorded in server.pid, and only if it is that
# root's verity-server.exe.
param([Parameter(Mandatory = $true)][string]$Root)
$pidFile = Join-Path $Root 'server.pid'
if (-not (Test-Path $pidFile)) { 'no server.pid'; exit 0 }
$id = [int](Get-Content $pidFile)
$proc = Get-CimInstance Win32_Process -Filter "ProcessId = $id"
$want = (Resolve-Path (Join-Path $Root 'verity-server.exe')).Path
if ($proc -and $proc.ExecutablePath -eq $want) {
    Stop-Process -Id $id
    "stopped $id"
} else {
    "pid $id is not this root's server; left alone"
}
Remove-Item $pidFile
