param(
    [string]$Avd = "Small_Phone",
    [int]$BootTimeoutSeconds = 240,
    [int]$PartitionSizeMb = 0,
    [string]$ReportPath
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$sdkRoot = "C:\Users\tianq\AppData\Local\Android\Sdk"
$emulator = Join-Path $sdkRoot "emulator\emulator.exe"
$adb = Join-Path $sdkRoot "platform-tools\adb.exe"
$apk = Join-Path $repoRoot "app\build\outputs\apk\debug\app-debug.apk"
$packageName = "com.example.sip0"

if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    $safeAvd = $Avd -replace '[^A-Za-z0-9_.-]', '_'
    $ReportPath = Join-Path $repoRoot "build\reports\android-emulator-smoke-$safeAvd.txt"
}
else {
    $safeAvd = $Avd -replace '[^A-Za-z0-9_.-]', '_'
}

foreach ($path in @($emulator, $adb, $apk)) {
    if (-not (Test-Path -LiteralPath $path)) {
        throw "Required file not found: $path"
    }
}

function Get-EmulatorSerial {
    $lines = & $adb devices
    foreach ($line in $lines) {
        if ($line -match '^(emulator-\d+)\s+device$') {
            return $Matches[1]
        }
    }
    return $null
}

$process = $null
$serial = $null
$installOutput = @()
$launchOutput = @()
$pidOutput = @()
$status = "failed"
$reportDir = Split-Path -Parent $ReportPath
if (-not [string]::IsNullOrWhiteSpace($reportDir)) {
    New-Item -ItemType Directory -Force -Path $reportDir | Out-Null
}
$stdoutLog = Join-Path $reportDir "android-emulator-smoke-$safeAvd.stdout.log"
$stderrLog = Join-Path $reportDir "android-emulator-smoke-$safeAvd.stderr.log"

try {
    Write-Host "Starting AVD: $Avd"
    $args = @(
        "-avd", $Avd,
        "-no-window",
        "-no-boot-anim",
        "-no-snapshot-load",
        "-no-snapshot-save",
        "-gpu", "swiftshader_indirect",
        "-verbose"
    )
    if ($PartitionSizeMb -gt 0) {
        $args += @("-partition-size", "$PartitionSizeMb")
    }
    $process = Start-Process `
        -FilePath $emulator `
        -ArgumentList $args `
        -WindowStyle Hidden `
        -RedirectStandardOutput $stdoutLog `
        -RedirectStandardError $stderrLog `
        -PassThru

    $deadline = (Get-Date).AddSeconds($BootTimeoutSeconds)
    do {
        Start-Sleep -Seconds 5
        $serial = Get-EmulatorSerial
        if ($serial) {
            $boot = (& $adb -s $serial shell getprop sys.boot_completed 2>$null | Select-Object -First 1).Trim()
            if ($boot -eq "1") {
                break
            }
        }
    } while ((Get-Date) -lt $deadline)

    if (-not $serial) {
        throw "No booted emulator serial was detected"
    }

    $bootCompleted = (& $adb -s $serial shell getprop sys.boot_completed | Select-Object -First 1).Trim()
    if ($bootCompleted -ne "1") {
        throw "Emulator $serial did not finish booting before timeout"
    }

    Write-Host "Installing APK on $serial"
    $installOutput = & $adb -s $serial install -r $apk
    if ($LASTEXITCODE -ne 0) {
        throw "APK install failed with exit code $LASTEXITCODE"
    }

    Write-Host "Launching app package $packageName"
    $launchOutput = & $adb -s $serial shell monkey -p $packageName -c android.intent.category.LAUNCHER 1
    if ($LASTEXITCODE -ne 0) {
        throw "App launch failed with exit code $LASTEXITCODE"
    }

    Start-Sleep -Seconds 5
    $pidOutput = & $adb -s $serial shell pidof $packageName
    $status = "passed"
}
finally {
    $report = @(
        "android-emulator-smoke",
        "timestamp=$((Get-Date).ToString('s'))",
        "avd=$Avd",
        "serial=$serial",
        "apk=$apk",
        "partitionSizeMb=$PartitionSizeMb",
        "status=$status",
        "stdoutLog=$stdoutLog",
        "stderrLog=$stderrLog",
        "installOutput=$($installOutput -join ' | ')",
        "launchOutput=$($launchOutput -join ' | ')",
        "pidOutput=$($pidOutput -join ' | ')",
        "remainingGate=real Android A + Android B + PC C media validation"
    )
    Set-Content -LiteralPath $ReportPath -Value $report -Encoding UTF8
    Write-Host "Report: $ReportPath"

    if ($serial) {
        & $adb -s $serial emu kill | Out-Null
    }
    elseif ($process -and -not $process.HasExited) {
        Stop-Process -Id $process.Id -Force
    }
}

if ($status -ne "passed") {
    throw "Android emulator smoke failed"
}

Write-Host "Android emulator smoke passed."
