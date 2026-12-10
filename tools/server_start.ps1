# Start a local EO Verity server for the online capture: hidden, below-normal priority, process id in server.pid.
#   pwsh tools/server_start.ps1 -Root C:/path/to/server-root
# The server root is your own copy (verity-server.exe, config/, data/, maps/, pub/) with config/verity.ini set to
# tcp_bind = 127.0.0.1 and a free high port. Never point the capture at a public server.
param([Parameter(Mandatory = $true)][string]$Root)
$exe = Join-Path $Root 'verity-server.exe'
if (-not (Test-Path $exe)) { throw "no verity-server.exe in $Root" }
$p = Start-Process -FilePath $exe -WorkingDirectory $Root -WindowStyle Hidden -PassThru `
    -RedirectStandardOutput (Join-Path $Root 'server.out.log') -RedirectStandardError (Join-Path $Root 'server.err.log')
$p.PriorityClass = 'BelowNormal'
Set-Content -Path (Join-Path $Root 'server.pid') -Value $p.Id
"server pid $($p.Id)"
