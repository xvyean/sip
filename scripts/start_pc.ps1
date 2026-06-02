param(
    [int]$MessagingPort = 8081,
    [switch]$NoDesktop
)

$ErrorActionPreference = "Stop"

function Write-Step {
    param([string]$Message)
    Write-Host ""
    Write-Host "==> $Message"
}

function Get-PortListeners {
    param([int]$Port)
    @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
}

function Test-TcpPort {
    param(
        [string]$HostName = "127.0.0.1",
        [int]$Port,
        [int]$TimeoutMilliseconds = 1000
    )
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect($HostName, $Port, $null, $null)
        if (-not $async.AsyncWaitHandle.WaitOne($TimeoutMilliseconds)) {
            return $false
        }
        $client.EndConnect($async)
        return $true
    } catch {
        return $false
    } finally {
        $client.Close()
    }
}

function Format-PortListeners {
    param([int]$Port)
    $listeners = Get-PortListeners -Port $Port
    if ($listeners.Count -eq 0) {
        Write-Host "Port $Port has no listeners."
        return
    }
    Write-Host "Port $Port listeners:"
    foreach ($listener in $listeners) {
        $process = Get-Process -Id $listener.OwningProcess -ErrorAction SilentlyContinue
        $name = if ($process) { $process.ProcessName } else { "unknown" }
        Write-Host ("  {0}:{1} pid={2} process={3}" -f $listener.LocalAddress, $listener.LocalPort, $listener.OwningProcess, $name)
    }
}

function Test-HttpHealth {
    param(
        [string]$Url,
        [int]$TimeoutSeconds = 3
    )
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec $TimeoutSeconds
        return ($response.StatusCode -ge 200 -and $response.StatusCode -lt 300)
    } catch {
        return $false
    }
}

function Wait-HttpHealth {
    param(
        [string]$Url,
        [int]$TimeoutSeconds = 120
    )
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-HttpHealth -Url $Url -TimeoutSeconds 3) {
            return $true
        }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Start-MessagingIfNeeded {
    param(
        [string]$RepoRoot,
        [string]$LogsDir,
        [int]$Port
    )

    Write-Step "Checking messaging backend on port $Port"
    $healthUrl = "http://127.0.0.1:$Port/health"
    if (Test-HttpHealth -Url $healthUrl -TimeoutSeconds 3) {
        Write-Host "Messaging backend is already available at $healthUrl"
        Format-PortListeners -Port $Port
        return
    }

    $gradlew = Join-Path $RepoRoot "gradlew.bat"
    if (-not (Test-Path -LiteralPath $gradlew)) {
        throw "gradlew.bat was not found at $gradlew"
    }

    $stdoutLogPath = Join-Path $LogsDir "messaging-server.out.log"
    $stderrLogPath = Join-Path $LogsDir "messaging-server.err.log"
    Write-Host "Starting messaging-server in a hidden PowerShell window..."
    Start-Process `
        -FilePath $gradlew `
        -ArgumentList @(":messaging-server:run") `
        -WorkingDirectory $RepoRoot `
        -RedirectStandardOutput $stdoutLogPath `
        -RedirectStandardError $stderrLogPath `
        -WindowStyle Hidden

    Write-Host "Waiting up to 120 seconds for $healthUrl ..."
    if (-not (Wait-HttpHealth -Url $healthUrl -TimeoutSeconds 120)) {
        throw "Timed out waiting for messaging backend. Logs: $stdoutLogPath ; $stderrLogPath"
    }

    Write-Host "Messaging backend is ready."
    Format-PortListeners -Port $Port
}

function Test-LanMessagingAccess {
    param([int]$Port)

    Write-Step "Checking LAN access for phone clients"
    $addresses = @(
        Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
            Where-Object {
                $_.IPAddress -notlike "127.*" -and
                $_.IPAddress -notlike "169.254.*" -and
                $_.PrefixOrigin -ne "WellKnown"
            } |
            Select-Object -ExpandProperty IPAddress
    ) | Sort-Object -Unique

    $working = New-Object System.Collections.Generic.List[string]
    foreach ($address in $addresses) {
        $url = "http://$address`:$Port/health"
        if (Test-HttpHealth -Url $url -TimeoutSeconds 2) {
            $working.Add($url)
        }
    }

    if ($working.Count -eq 0) {
        Write-Host "No LAN health endpoint responded. Check Windows Firewall or bind address."
        return
    }

    Write-Host "Messaging backend responded on:"
    foreach ($url in $working) {
        Write-Host "  $url"
    }
}

function Start-DesktopClient {
    param(
        [string]$RepoRoot,
        [string]$LogsDir
    )

    Write-Step "Starting desktop-client"
    $gradlew = Join-Path $RepoRoot "gradlew.bat"
    $logPath = Join-Path $LogsDir "desktop-client.log"
    $command = "& '$gradlew' :desktop-client:run *> '$logPath'"
    Start-Process `
        -FilePath "powershell.exe" `
        -ArgumentList @("-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", $command) `
        -WorkingDirectory $RepoRoot `
        -WindowStyle Normal
    Write-Host "desktop-client is starting in a new PowerShell window."
    Write-Host "Desktop log: $logPath"
}

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$logsDir = Join-Path $repoRoot "build\logs\pc-start"
New-Item -ItemType Directory -Force -Path $logsDir | Out-Null

Write-Step "Checking project"
Write-Host "Repo: $repoRoot"
Write-Host "Logs: $logsDir"

Start-MessagingIfNeeded `
    -RepoRoot $repoRoot `
    -LogsDir $logsDir `
    -Port $MessagingPort

Test-LanMessagingAccess -Port $MessagingPort

if (-not $NoDesktop) {
    Start-DesktopClient -RepoRoot $repoRoot -LogsDir $logsDir
} else {
    Write-Step "Skipping desktop-client because -NoDesktop was supplied"
}

Write-Host ""
Write-Host "PC startup command completed."
