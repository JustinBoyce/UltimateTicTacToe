<#
.SYNOPSIS
  Starts the full Ultimate Tic Tac Toe local stack (Postgres 16, Spring Boot API, Vite Web).

.DESCRIPTION
  1. Starts Docker Compose Postgres (unless -SkipDocker is set) and waits until it accepts connections.
  2. Launches the Spring Boot Socket.IO API (local profile, port 8085) in its own labeled window.
  3. Launches the React/Vite dev server (port 5173) in its own labeled window.
  4. Waits until both ports are ready, prints the local URL, and optionally opens the browser.
  5. Press Ctrl+C in this window to stop the API and Web process trees cleanly.

.PARAMETER SkipDocker
  Skip starting Docker Compose Postgres.

.PARAMETER OpenBrowser
  Automatically open http://localhost:5173/UltimateTicTacToe/ once services are ready.

.PARAMETER StopPostgresOnExit
  Also run `docker compose stop` when exiting this script.

.EXAMPLE
  .\start-local.ps1
  .\start-local.ps1 -OpenBrowser
  .\start-local.ps1 -OpenBrowser -StopPostgresOnExit
#>
[CmdletBinding()]
param(
    [switch]$SkipDocker,
    [switch]$OpenBrowser,
    [switch]$StopPostgresOnExit
)

$ErrorActionPreference = 'Stop'

$repoRoot = $PSScriptRoot
$apiDir = Join-Path $repoRoot 'API'
$webDir = Join-Path $repoRoot 'Web'
$webUrl = 'http://localhost:5173/UltimateTicTacToe/'
$apiPort = 8085
$webPort = 5173

function Test-TcpPort {
    param([int]$Port)
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect('127.0.0.1', $Port, $null, $null)
        if ($async.AsyncWaitHandle.WaitOne(250, $false) -and $client.Connected) {
            $client.EndConnect($async)
            return $true
        }
        return $false
    } catch {
        return $false
    } finally {
        $client.Close()
    }
}

function Wait-ForPort {
    param(
        [int]$Port,
        [string]$Label,
        [int]$TimeoutSeconds = 90
    )
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-TcpPort -Port $Port) {
            Write-Host "  [OK] $Label is listening on port $Port" -ForegroundColor Green
            return
        }
        Start-Sleep -Milliseconds 500
    }
    throw "Timed out waiting for $Label on port $Port after ${TimeoutSeconds}s."
}

function Stop-ProcessTree {
    param([System.Diagnostics.Process]$Process)
    if ($null -eq $Process) { return }
    try {
        if (-not $Process.HasExited) {
            & taskkill.exe /PID $Process.Id /T /F 2>$null | Out-Null
        }
    } catch {
        # Best-effort cleanup
    }
}

function ConvertTo-PsSingleQuoted {
    param([string]$Value)
    return "'" + ($Value -replace "'", "''") + "'"
}

if (-not (Test-Path (Join-Path $apiDir 'mvnw.cmd'))) {
    throw "Could not find API\mvnw.cmd under $repoRoot"
}
if (-not (Test-Path (Join-Path $webDir 'package.json'))) {
    throw "Could not find Web\package.json under $repoRoot"
}

if ((Test-TcpPort -Port $apiPort)) {
    throw "Port $apiPort is already in use. Stop the existing API server before running this script."
}
if ((Test-TcpPort -Port $webPort)) {
    throw "Port $webPort is already in use. Stop the existing Vite server before running this script."
}

if (-not $SkipDocker) {
    Write-Host 'Starting PostgreSQL (Docker Compose)...' -ForegroundColor Cyan
    Push-Location $repoRoot
    try {
        & docker compose up -d
        if ($LASTEXITCODE -ne 0) {
            throw 'docker compose up -d failed. Make sure Docker Desktop is running.'
        }

        Write-Host 'Waiting for PostgreSQL to accept connections...' -ForegroundColor Cyan
        $pgReady = $false
        $pgDeadline = (Get-Date).AddSeconds(60)
        while ((Get-Date) -lt $pgDeadline) {
            & docker compose exec -T postgres pg_isready -U uttt -d uttt *> $null
            if ($LASTEXITCODE -eq 0) {
                $pgReady = $true
                break
            }
            Start-Sleep -Milliseconds 500
        }
        if (-not $pgReady) {
            throw 'Timed out waiting for PostgreSQL to become ready.'
        }
        Write-Host '  [OK] PostgreSQL is ready on port 5432' -ForegroundColor Green
    } finally {
        Pop-Location
    }
}

$apiProcess = $null
$webProcess = $null

try {
    $quotedApiDir = ConvertTo-PsSingleQuoted $apiDir
    $apiCmd = "`$Host.UI.RawUI.WindowTitle = 'UTTT API (8085)'; Set-Location $quotedApiDir; .\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=local'"
    Write-Host 'Starting Spring Boot API (local profile)...' -ForegroundColor Cyan
    $apiProcess = Start-Process -FilePath 'powershell.exe' -ArgumentList @('-NoLogo', '-NoExit', '-Command', $apiCmd) -PassThru

    $quotedWebDir = ConvertTo-PsSingleQuoted $webDir
    $webCmd = "`$Host.UI.RawUI.WindowTitle = 'UTTT Web (5173)'; Set-Location $quotedWebDir; npm run dev"
    Write-Host 'Starting Vite dev server...' -ForegroundColor Cyan
    $webProcess = Start-Process -FilePath 'powershell.exe' -ArgumentList @('-NoLogo', '-NoExit', '-Command', $webCmd) -PassThru

    Wait-ForPort -Port $apiPort -Label 'API (Socket.IO)' -TimeoutSeconds 120
    Wait-ForPort -Port $webPort -Label 'Web (Vite)' -TimeoutSeconds 60

    Write-Host ''
    Write-Host 'UTTT local stack is ready!' -ForegroundColor Green
    Write-Host "  Web: $webUrl"
    Write-Host "  API: http://localhost:$apiPort (Socket.IO, local profile)"
    if (-not $SkipDocker) {
        Write-Host '  DB:  localhost:5432 (postgres / uttt)'
    }
    Write-Host ''
    Write-Host 'Press Ctrl+C to stop the API and Web servers.' -ForegroundColor Yellow

    if ($OpenBrowser) {
        Start-Process $webUrl | Out-Null
    }

    while ((-not $apiProcess.HasExited) -and (-not $webProcess.HasExited)) {
        Start-Sleep -Seconds 1
    }

    if ($apiProcess.HasExited) {
        Write-Host 'API window closed; shutting down remaining server...' -ForegroundColor Yellow
    } elseif ($webProcess.HasExited) {
        Write-Host 'Web window closed; shutting down remaining server...' -ForegroundColor Yellow
    }
} finally {
    Write-Host ''
    Write-Host 'Stopping API and Web servers...' -ForegroundColor Cyan
    Stop-ProcessTree -Process $apiProcess
    Stop-ProcessTree -Process $webProcess

    if ($StopPostgresOnExit -and -not $SkipDocker) {
        Write-Host 'Stopping PostgreSQL container...' -ForegroundColor Cyan
        Push-Location $repoRoot
        try {
            & docker compose stop | Out-Null
        } finally {
            Pop-Location
        }
    }
    Write-Host 'Stopped.' -ForegroundColor Green
}
