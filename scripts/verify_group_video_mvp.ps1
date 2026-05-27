param(
    [switch]$SkipRerun,
    [string]$ReportPath
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$gradle = Join-Path $repoRoot "gradlew.bat"

if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    $ReportPath = Join-Path $repoRoot "build\reports\group-video-mvp-verification.txt"
}

if (-not (Test-Path -LiteralPath $gradle)) {
    throw "gradlew.bat was not found at $gradle"
}

$tasks = @(
    ":messaging-server:test",
    ":messaging-client-core:test",
    ":desktop-client:test",
    ":app:testDebugUnitTest",
    ":sip-core:test",
    ":rtp-core:test"
)

$gradleArgs = @()
if (-not $SkipRerun) {
    $gradleArgs += "--rerun-tasks"
}
$gradleArgs += $tasks

Push-Location $repoRoot
try {
    Write-Host "Running automated group video MVP verification..."
    Write-Host "Command: .\gradlew.bat $($gradleArgs -join ' ')"
    & $gradle @gradleArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle verification failed with exit code $LASTEXITCODE"
    }

    $reports = Get-ChildItem -Path $repoRoot -Recurse -Filter "TEST-*.xml" |
        Where-Object { $_.FullName -like "*\build\test-results\*" }

    $totalTests = 0
    $totalFailures = 0
    $totalErrors = 0
    $totalSkipped = 0

    foreach ($report in $reports) {
        [xml]$xml = Get-Content -LiteralPath $report.FullName
        $suite = $xml.testsuite
        if ($null -eq $suite) {
            continue
        }
        $totalTests += [int]$suite.tests
        $totalFailures += [int]$suite.failures
        $totalErrors += [int]$suite.errors
        $totalSkipped += [int]$suite.skipped
    }

    Write-Host "JUnit summary: reports=$($reports.Count) tests=$totalTests failures=$totalFailures errors=$totalErrors skipped=$totalSkipped"

    if ($totalFailures -ne 0 -or $totalErrors -ne 0) {
        throw "JUnit verification reported failures or errors"
    }

    $reportDir = Split-Path -Parent $ReportPath
    if (-not [string]::IsNullOrWhiteSpace($reportDir)) {
        New-Item -ItemType Directory -Force -Path $reportDir | Out-Null
    }

    $manualGate = "real Android A + Android B + PC C media validation"
    $report = @(
        "group-video-mvp-verification",
        "timestamp=$((Get-Date).ToString('s'))",
        "command=.\gradlew.bat $($gradleArgs -join ' ')",
        "gradleExitCode=$LASTEXITCODE",
        "reports=$($reports.Count)",
        "tests=$totalTests",
        "failures=$totalFailures",
        "errors=$totalErrors",
        "skipped=$totalSkipped",
        "automatedVerification=passed",
        "remainingGate=$manualGate",
        "manualRecord=docs\GROUP_VIDEO_CALL_MANUAL_VALIDATION.md"
    )
    Set-Content -LiteralPath $ReportPath -Value $report -Encoding UTF8

    Write-Host "Automated verification passed."
    Write-Host "Remaining required gate: real Android A + Android B + PC C media validation."
    Write-Host "Manual record: docs\GROUP_VIDEO_CALL_MANUAL_VALIDATION.md"
    Write-Host "Report: $ReportPath"
}
finally {
    Pop-Location
}
