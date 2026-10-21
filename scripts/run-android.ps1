<#
.SYNOPSIS
    Builds My-Lecture, installs it on the emulator and opens it. Use after every git pull.

.DESCRIPTION
    1. Finds the SDK and JDK (saved by setup-android.ps1, or overridden here).
    2. Reuses a running emulator, or starts the project AVD in a normal, visible window
       with host microphone input allowed. The window stays open after this script ends.
    3. Waits (bounded) for Android to finish booting.
    4. Builds with the checked-in Gradle wrapper and installs with "adb install -r",
       which keeps the app's data (memos, imported content). Nothing is wiped or uninstalled.
    5. Starts the app's launcher activity.

    Logs: .local\logs\ (Gradle, emulator, install, logcat on failure).

.PARAMETER Avd
    AVD to use or start (default: the one chosen by setup-android.ps1).
.PARAMETER Serial
    Use this connected device or emulator (e.g. emulator-5556) when several are connected.
.PARAMETER SdkPath
    Override the Android SDK folder.
.PARAMETER JdkPath
    Override the JDK folder.
.PARAMETER BootTimeoutSec
    How long to wait for the emulator to boot (default 300).
.PARAMETER SkipBuild
    Install the last built APK without running Gradle.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts\run-android.ps1
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts\run-android.ps1 -Serial emulator-5556
#>
[CmdletBinding()]
param(
    [string]$Avd,
    [string]$Serial,
    [string]$SdkPath,
    [string]$JdkPath,
    [int]$BootTimeoutSec = 300,
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'lib\AndroidTooling.ps1')

$setupCommand = 'powershell -ExecutionPolicy Bypass -File scripts\setup-android.ps1'
$config = Read-LocalConfig
$req = Get-BuildRequirements

# ---------------------------------------------------------------------------
Write-Step 'Tooling'
$sdk = Select-Sdk $SdkPath $config
if (-not $sdk) { Stop-WithError 'No Android SDK found.' @("Run first:  $setupCommand", 'or pass -SdkPath <folder>.') }
$tools = Get-SdkTools $sdk
if (-not $tools.Adb) { Stop-WithError "ADB is missing from $sdk\platform-tools." @("Run:  $setupCommand") }
$jdk = $null
if (-not $SkipBuild) {
    $jdk = Select-Jdk $JdkPath $config $req
    if (-not $jdk) { Stop-WithError "No JDK $($req.MinJdk)-$($req.MaxJdk) found for Gradle $($req.GradleVersion)." @("Run:  $setupCommand", 'or pass -JdkPath <folder>.') }
}
Use-Tooling $sdk $jdk
Write-Ok "SDK $sdk"
if ($jdk) { Write-Ok "JDK $($jdk.Major) at $($jdk.Path)" }

# ---------------------------------------------------------------------------
Write-Step 'Device'
Start-AdbServer $tools.Adb
$wantedAvd = $(if ($Avd) { $Avd } elseif ($config.ContainsKey('avdName')) { [string]$config['avdName'] } else { $null })
$device = Select-Device $tools.Adb $Serial $Avd $wantedAvd
$startedEmulator = $false
$emuArgs = @()
if ($device) {
    $label = $(if ($device.Avd) { "AVD $($device.Avd)" } else { 'physical device' })
    Write-Ok "Using running $($device.Serial) ($label)"
} else {
    if (-not $wantedAvd) { Stop-WithError 'No device is running and no project AVD is configured.' @("Run:  $setupCommand", 'or pass -Avd <name> (list: emulator -list-avds).') }
    if (-not $tools.Emulator) { Stop-WithError "The emulator is not installed in $sdk." @("Run:  $setupCommand") }
    $known = @(Get-Avds $sdk | ForEach-Object { $_.Name })
    if ($known -notcontains $wantedAvd) { Stop-WithError "AVD '$wantedAvd' does not exist in $(Get-AvdHome)." @('Existing: ' + ($known -join ', '), "Run:  $setupCommand") }

    $limitation = Get-DesktopLimitation
    if ($limitation) {
        Stop-WithError "Cannot open the emulator window: $limitation." @(
            'Run this in PowerShell on the Windows desktop of the computer itself:',
            "  cd `"$script:RepoRoot`"",
            '  powershell -ExecutionPolicy Bypass -File scripts\run-android.ps1')
    }

    $before = @(Get-AdbDevices $tools.Adb | ForEach-Object { $_.Serial })
    $emuArgs = @('-avd', $wantedAvd)
    $help = Invoke-Native $tools.Emulator @('-help')
    if ($help.Text -match '-allow-host-audio') { $emuArgs += '-allow-host-audio' }
    $emuLog = New-LogFile 'emulator'
    Write-Info ("Starting: emulator " + ($emuArgs -join ' '))
    Write-Info "Emulator log: $emuLog"
    # A separate process with a visible phone window that keeps running after this script
    # exits. Its output goes only to the log files; it holds no handle to this script's
    # output, so capturing or piping this script never waits for the emulator to close.
    try {
        $emuPid = Start-DetachedProcess $tools.Emulator $emuArgs (Split-Path $tools.Emulator) $emuLog "$emuLog.err"
    } catch {
        Stop-WithError "Could not start the emulator: $($_.Exception.Message)" @("Emulator: $($tools.Emulator)")
    }
    $startedEmulator = $true

    $deadline = (Get-Date).AddSeconds([Math]::Min(120, $BootTimeoutSec))
    while (-not $device -and (Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 3
        if (-not (Get-Process -Id $emuPid -ErrorAction SilentlyContinue)) {
            Stop-WithError 'The emulator exited during startup.' @("Emulator log: $emuLog (and $emuLog.err)")
        }
        $device = Get-AdbDevices $tools.Adb | Where-Object { $_.IsEmulator -and $before -notcontains $_.Serial -and $_.State -eq 'device' } | Select-Object -First 1
    }
    if (-not $device) {
        Stop-WithError 'The emulator did not appear in adb in time.' @(
            "Emulator log: $emuLog (and $emuLog.err)",
            'Common causes: virtualization off (rerun setup-android.ps1 to check), the AVD is already open',
            'in Android Studio, or not enough free disk space/RAM.')
    }
    Write-Ok "Emulator $($device.Serial) started (window stays open after this script)"
}

if ($device.IsEmulator) {
    Write-Info "Waiting for Android to finish booting (up to $BootTimeoutSec s)..."
    if (-not (Wait-DeviceBoot $tools.Adb $device.Serial $BootTimeoutSec)) {
        Stop-WithError "$($device.Serial) did not finish booting within $BootTimeoutSec s." @('Wait and rerun, or increase -BootTimeoutSec.', 'Emulator logs are in .local\logs\.')
    }
    Write-Ok 'Boot completed'
}

# ---------------------------------------------------------------------------
$apk = $null
if (-not $SkipBuild) {
    Write-Step 'Build (Gradle wrapper)'
    $gradleLog = New-LogFile 'gradle'
    Write-Info "Log: $gradleLog"
    Push-Location $script:RepoRoot
    try {
        $r = Invoke-Native (Join-Path $script:RepoRoot 'gradlew.bat') @('--console=plain', 'assembleDebug') -LogFile $gradleLog
    } finally {
        Pop-Location
    }
    if ($r.ExitCode -ne 0) {
        $r.Output | Select-Object -Last 25 | ForEach-Object { Write-Host "    $_" }
        Stop-WithError "Gradle build failed (exit $($r.ExitCode))." @("Full log: $gradleLog", "If it mentions the Java version, rerun $setupCommand or pass -JdkPath (JDK $($req.MinJdk)-$($req.MaxJdk)).")
    }
    Write-Ok 'Built'
}
$metadata = Join-Path $script:RepoRoot 'app\build\outputs\apk\debug\output-metadata.json'
if (-not (Test-Path -LiteralPath $metadata)) { Stop-WithError 'No debug APK found.' @('Run without -SkipBuild.') }
$meta = [System.IO.File]::ReadAllText($metadata) | ConvertFrom-Json
$apk = Join-Path (Split-Path $metadata) (@($meta.elements)[0].outputFile)
if (-not (Test-Path -LiteralPath $apk)) { Stop-WithError "APK listed in $metadata is missing." }

# ---------------------------------------------------------------------------
Write-Step "Install on $($device.Serial)"
$installLog = New-LogFile 'install'
# -r replaces the app and keeps its data. The app is never uninstalled here.
$r = Invoke-Native $tools.Adb @('-s', $device.Serial, 'install', '-r', $apk) -LogFile $installLog
if ($r.Text -notmatch '(?m)^Success') {
    $text = $r.Text
    if ($text -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match') {
        Stop-WithError 'The installed copy of the app was signed with a different key (usually built on another computer).' @(
            'Android only accepts updates signed with the same key. Updating requires uninstalling first,',
            'which DELETES the app data on this device: memos and imported content settings.',
            'This script will not do that for you. If you accept losing that data, run:',
            "  adb -s $($device.Serial) uninstall $($req.ApplicationId)",
            'then rerun this script. (Content files pushed with load-local-content.ps1 are also removed.)',
            "Log: $installLog")
    }
    if ($text -match 'INSTALL_FAILED_VERSION_DOWNGRADE') {
        Stop-WithError 'The device has a newer versionCode of the app than this build.' @('Pull the latest code, or uninstall manually if you accept losing app data.', "Log: $installLog")
    }
    if ($text -match 'INSUFFICIENT_STORAGE') {
        Stop-WithError 'Not enough storage on the device.' @('Free space in the emulator (Settings > Storage), or increase its storage in Device Manager.', "Log: $installLog")
    }
    Stop-WithError 'Installation failed.' @(($r.Output | Select-Object -Last 5), "Log: $installLog")
}
Write-Ok 'Installed (app data kept)'

# ---------------------------------------------------------------------------
Write-Step 'Launch'
$component = Get-LaunchActivity $tools.Adb $device.Serial $req.ApplicationId
if (-not $component) { Stop-WithError "Could not resolve the launcher activity of $($req.ApplicationId)." }
$r = Invoke-Native $tools.Adb @('-s', $device.Serial, 'shell', 'am', 'start', '-W', '-n', $component)
if ($r.Text -match 'Error') { Stop-WithError "Starting $component failed." @($r.Output) }
Start-Sleep -Seconds 2
$pid_ = (Invoke-Native $tools.Adb @('-s', $device.Serial, 'shell', 'pidof', $req.ApplicationId)).Text.Trim()
if (-not $pid_) {
    $crashLog = New-LogFile 'logcat-crash'
    Invoke-Native $tools.Adb @('-s', $device.Serial, 'logcat', '-d', '-b', 'crash') -LogFile $crashLog | Out-Null
    Stop-WithError 'The app did not stay running.' @("Crash log: $crashLog")
}
Write-Ok "$component is running (pid $pid_)"

# ---------------------------------------------------------------------------
Write-Step 'Microphone and speech'
if ($startedEmulator -and $emuArgs -contains '-allow-host-audio') {
    Write-Info 'Host microphone input is allowed for this emulator session (-allow-host-audio).'
} elseif ($device.IsEmulator) {
    Write-Info 'This emulator was already running, so this script did not choose its audio settings.'
    Write-Info 'If the app hears nothing: emulator toolbar "..." > Microphone > turn on "Virtual microphone uses host audio input",'
    Write-Info 'or close the emulator window and rerun this script.'
}
$svc = Invoke-Native $tools.Adb @('-s', $device.Serial, 'shell', 'cmd', 'package', 'query-services', '-a', 'android.speech.RecognitionService')
$services = @($svc.Output | Where-Object { $_ -match 'packageName=' } | ForEach-Object { ($_ -split '=')[-1].Trim() } | Select-Object -Unique)
if ($services.Count -gt 0) {
    Write-Info ('Speech recognition services on the device: ' + ($services -join ', '))
} else {
    Write-Warn 'No speech recognition service found on the device; typed input still works.'
}
Write-Info 'Whether Arabic speech is transcribed has NOT been checked by this script: test it by speaking in the app.'

Write-Host ''
Write-Ok 'Done. The emulator window stays open; rerun this script after every git pull.'
Write-Info 'Optional real content: scripts\load-local-content.ps1 -ContentPath <folder> (see README).'
