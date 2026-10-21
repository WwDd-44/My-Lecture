<#
.SYNOPSIS
    Copies a locally generated content pack (catalog.json + videos) to the app on the emulator.

.DESCRIPTION
    Optional. Without it the app runs with its bundled demo placeholders.

    The pack is NOT in this repository and is not shared by it. For the Isharah
    educational previews, each person downloads the dataset from its official page
    under its terms and generates the pack locally with tools\isharah_import.py
    (see docs\ISHARAH_INTEGRATION.md).

    Before anything is copied, the pack is checked: catalog.json must parse, use a
    supported schema, have unique well-formed IDs and safe relative media paths, and
    every referenced video must exist (and match processing.outputSha256 when given).
    Only catalog.json and the referenced videos are copied, into the app's content
    folder. No device file is deleted; memos live in the app database and are not touched.
    The app is then restarted (force-stop + start, which keeps its data) so it imports
    the catalog, exactly as the in-app "reload content" button would.

.PARAMETER ContentPath
    Folder containing catalog.json and the videos it references.
.PARAMETER Serial
    Target device when several are connected.
.PARAMETER Avd
    Target the running emulator of this AVD.
.PARAMETER SdkPath
    Override the Android SDK folder.
.PARAMETER NoRestart
    Copy only; tap the "reload content" button at the bottom of the app's main screen yourself.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts\load-local-content.ps1 -ContentPath "$env:USERPROFILE\Datasets\Isharah\app-content"
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ContentPath,
    [string]$Serial,
    [string]$Avd,
    [string]$SdkPath,
    [switch]$NoRestart
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'lib\AndroidTooling.ps1')

$config = Read-LocalConfig
$req = Get-BuildRequirements
$appId = $req.ApplicationId
$deviceRoot = "/sdcard/Android/data/$appId/files/content"

# ---------------------------------------------------------------------------
Write-Step 'Checking the content pack'
if (-not (Test-Path -LiteralPath $ContentPath -PathType Container)) { Stop-WithError "Folder not found: $ContentPath" }
$root = (Resolve-Path -LiteralPath $ContentPath).Path
$repoFull = [System.IO.Path]::GetFullPath($script:RepoRoot).TrimEnd('\') + '\'
if (([System.IO.Path]::GetFullPath($root).TrimEnd('\') + '\').StartsWith($repoFull, [StringComparison]::OrdinalIgnoreCase)) {
    Write-Warn 'This pack is inside the Git repository. Dataset content must stay outside Git; move it elsewhere.'
}
$catalogFile = Join-Path $root 'catalog.json'
if (-not (Test-Path -LiteralPath $catalogFile)) { Stop-WithError "No catalog.json in $root" @('Generate the pack with tools\isharah_import.py (docs\ISHARAH_INTEGRATION.md).') }

try {
    $catalog = [System.IO.File]::ReadAllText($catalogFile, [System.Text.Encoding]::UTF8) | ConvertFrom-Json
} catch {
    Stop-WithError "catalog.json is not valid JSON: $($_.Exception.Message)"
}
$problems = New-Object System.Collections.Generic.List[string]
if (@(1, 2) -notcontains $catalog.schemaVersion) { $problems.Add("unsupported schemaVersion '$($catalog.schemaVersion)' (app accepts 1 or 2)") }
$entries = @($catalog.entries)
if ($entries.Count -eq 0) { $problems.Add('no entries') }

$ids = @{}
$files = New-Object System.Collections.Generic.List[object]
foreach ($e in $entries) {
    $id = [string]$e.id
    if ($id -notmatch '^[a-z0-9]+([._-][a-z0-9]+)*$') { $problems.Add("malformed id '$id'") }
    if ($ids.ContainsKey($id)) { $problems.Add("duplicate id '$id'") }
    $ids[$id] = $true
    $media = $null
    if ($e.PSObject.Properties['mediaPath']) { $media = [string]$e.mediaPath }
    if (-not $media) { continue }
    $parts = $media -split '/'
    if ($media.StartsWith('/') -or $media -match '\\|^[A-Za-z]:' -or ($parts | Where-Object { $_ -in @('', '.', '..') })) {
        $problems.Add("$id`: unsafe mediaPath '$media'")
        continue
    }
    $local = Join-Path $root ($media -replace '/', '\')
    if (-not (Test-Path -LiteralPath $local -PathType Leaf)) { $problems.Add("$id`: file missing: $media"); continue }
    $size = (Get-Item -LiteralPath $local).Length
    if ($size -eq 0) { $problems.Add("$id`: empty file: $media"); continue }
    if ($e.PSObject.Properties['processing'] -and $e.processing -and $e.processing.PSObject.Properties['outputSha256']) {
        $hash = (Get-FileHash -LiteralPath $local -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($hash -ne [string]$e.processing.outputSha256) { $problems.Add("$id`: $media does not match processing.outputSha256") }
    }
    $files.Add([pscustomobject]@{ Local = $local; Remote = "$deviceRoot/$media"; Size = $size })
}
if ($problems.Count -gt 0) {
    Stop-WithError 'The content pack has problems; nothing was copied.' ($problems | Select-Object -First 15)
}
$statuses = $entries | Group-Object reviewStatus | ForEach-Object { "$($_.Count) $($_.Name)" }
Write-Ok ("catalog.json schema $($catalog.schemaVersion), version $($catalog.catalogVersion): " + ($statuses -join ', '))
Write-Ok ("$($files.Count) video file(s) present" + $(if ($files.Count) { ', checksums verified where recorded' } else { '' }))
Write-Info 'The app validates the catalog again on import and rejects it as a whole on any error.'

# ---------------------------------------------------------------------------
Write-Step 'Device'
$sdk = Select-Sdk $SdkPath $config
if (-not $sdk) { Stop-WithError 'No Android SDK found.' @('Run first:  powershell -ExecutionPolicy Bypass -File scripts\setup-android.ps1') }
$tools = Get-SdkTools $sdk
if (-not $tools.Adb) { Stop-WithError "ADB missing in $sdk\platform-tools." }
Use-Tooling $sdk $null
Start-AdbServer $tools.Adb
$preferred = $(if ($config.ContainsKey('avdName')) { [string]$config['avdName'] } else { $null })
$device = Select-Device $tools.Adb $Serial $Avd $preferred
if (-not $device) { Stop-WithError 'No running emulator or device.' @('Start it first:  powershell -ExecutionPolicy Bypass -File scripts\run-android.ps1') }
if (-not (Test-AppInstalled $tools.Adb $device.Serial $appId)) {
    Stop-WithError "$appId is not installed on $($device.Serial)." @('Install it first:  powershell -ExecutionPolicy Bypass -File scripts\run-android.ps1')
}
Write-Ok "Target $($device.Serial)"

# ---------------------------------------------------------------------------
Write-Step "Copying to $deviceRoot"
$log = New-LogFile 'load-content'
function Invoke-Adb([string[]]$Arguments) {
    $r = Invoke-Native $tools.Adb (@('-s', $device.Serial) + $Arguments) -LogFile $log
    if ($r.ExitCode -ne 0) { Stop-WithError ("adb " + ($Arguments -join ' ') + ' failed.') @(($r.Output | Select-Object -Last 3), "Log: $log") }
    return $r
}
$dirs = @($files | ForEach-Object { $_.Remote.Substring(0, $_.Remote.LastIndexOf('/')) }) + $deviceRoot | Select-Object -Unique
foreach ($d in $dirs) { Invoke-Adb @('shell', 'mkdir', '-p', $d) | Out-Null }
foreach ($f in $files) {
    Invoke-Adb @('push', $f.Local, $f.Remote) | Out-Null
    $remoteSize = (Invoke-Adb @('shell', 'stat', '-c', '%s', $f.Remote)).Text.Trim()
    if ($remoteSize -ne [string]$f.Size) { Stop-WithError "Size mismatch after copying $($f.Remote) ($remoteSize vs $($f.Size))." @("Log: $log") }
}
# Catalog last, under a temporary name then renamed, so the app never sees a catalog whose videos are not there yet.
Invoke-Adb @('push', $catalogFile, "$deviceRoot/catalog.json.tmp") | Out-Null
Invoke-Adb @('shell', 'mv', '-f', "$deviceRoot/catalog.json.tmp", "$deviceRoot/catalog.json") | Out-Null
Write-Ok "Copied catalog.json and $($files.Count) video(s); nothing on the device was deleted"

# ---------------------------------------------------------------------------
if ($NoRestart) {
    Write-Info 'Open the app and tap "reload content" (at the bottom of the main screen).'
} else {
    Write-Step 'Restarting the app so it imports the catalog (app data and memos are kept)'
    Invoke-Adb @('shell', 'am', 'force-stop', $appId) | Out-Null
    $component = Get-LaunchActivity $tools.Adb $device.Serial $appId
    if (-not $component) { Stop-WithError "Could not resolve the launcher activity of $appId." }
    Invoke-Adb @('shell', 'am', 'start', '-n', $component) | Out-Null
    Write-Ok "Restarted $component"
}
Write-Info 'In the app, the phrase list should now say the source is the device folder. If the catalog'
Write-Info 'is rejected, the app falls back to the bundled demo content and lists the errors on screen.'
Write-Info "To go back to the bundled demo content later, remove only the content folder:"
Write-Info "  adb -s $($device.Serial) shell rm -r $deviceRoot"
Write-Info 'Memos are stored in the app database, not in that folder, so they stay.'
