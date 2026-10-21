<#
.SYNOPSIS
    First-time setup for building and running My-Lecture on the Android emulator.

.DESCRIPTION
    Detects an Android SDK, a JDK that this project's Gradle can run on, the
    emulator, ADB, system images and AVDs, and reuses what is already installed.
    Build requirements (SDK levels, Gradle and AGP versions) are read from the
    repository; nothing in the build is changed or upgraded.

    Missing user-level tools are installed only after you confirm (or with -Yes):
      - JDK 17 (Eclipse Temurin) from api.adoptium.net into %USERPROFILE%\.jdks
      - Android command-line tools from dl.google.com into the SDK folder
      - SDK packages (platform-tools, emulator, platform, system image) via sdkmanager
    Android SDK licences are never accepted for you: sdkmanager shows them and you answer.
    Nothing needing administrator rights, BIOS changes or a reboot is done; the script
    explains those steps instead.

    The chosen paths are saved in .local\android.json and local.properties, both untracked.

.PARAMETER SdkPath
    Use this Android SDK folder instead of searching. It must already exist.
.PARAMETER JdkPath
    Use this JDK folder instead of searching. It must be a version Gradle supports.
.PARAMETER NewSdkPath
    Where to install the Android SDK if none is found (default %LOCALAPPDATA%\Android\Sdk).
.PARAMETER AvdName
    Name for the AVD to create if no suitable one exists (default MyLecture_API<targetSdk>).
.PARAMETER Yes
    Download and install missing tools without asking. Licences still need your answer.
.PARAMETER CheckOnly
    Report what is present and missing; install and create nothing.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts\setup-android.ps1
#>
[CmdletBinding()]
param(
    [string]$SdkPath,
    [string]$JdkPath,
    [string]$NewSdkPath,
    [string]$AvdName,
    [switch]$Yes,
    [switch]$CheckOnly
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'lib\AndroidTooling.ps1')
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$config = Read-LocalConfig
$hostAbi = Get-HostAbi
$missing = New-Object System.Collections.Generic.List[string]

function Get-Download([string]$Url, [string]$OutFile) {
    Write-Info "Downloading $Url"
    $ProgressPreference = 'SilentlyContinue'
    try {
        Invoke-WebRequest -Uri $Url -OutFile $OutFile -UseBasicParsing
    } catch {
        Stop-WithError "Download failed: $Url" @($_.Exception.Message, 'Check the internet connection or proxy, then rerun. Partial files are in ' + (Split-Path $OutFile))
    }
}

function Assert-Hash([string]$File, [string]$Algorithm, [string]$Expected) {
    $actual = (Get-FileHash -LiteralPath $File -Algorithm $Algorithm).Hash.ToLowerInvariant()
    if ($actual -ne $Expected.ToLowerInvariant()) {
        Remove-Item -LiteralPath $File -Force
        Stop-WithError "Checksum mismatch for $File ($Algorithm $actual, expected $Expected). The file was deleted; rerun to retry."
    }
    Write-Ok "$Algorithm checksum verified"
}

# ---------------------------------------------------------------------------
Write-Step 'Repository build requirements'
$req = Get-BuildRequirements
Write-Info "applicationId $($req.ApplicationId); compileSdk $($req.CompileSdk), targetSdk $($req.TargetSdk), minSdk $($req.MinSdk)"
Write-Info "Gradle $($req.GradleVersion) (wrapper), AGP $($req.Agp) -> JDK $($req.MinJdk) to $($req.MaxJdk)"
Write-Info "Host: Windows $([Environment]::OSVersion.Version), $hostAbi"
$limitation = Get-DesktopLimitation
if ($limitation) { Write-Warn "Setup can run here, but the emulator cannot be shown: $limitation." }

# ---------------------------------------------------------------------------
Write-Step 'JDK'
$jdk = Select-Jdk $JdkPath $config $req
if ($jdk) {
    Write-Ok "JDK $($jdk.Major) at $($jdk.Path)"
} elseif ($CheckOnly) {
    $missing.Add("JDK $($req.MinJdk)-$($req.MaxJdk)")
    Write-Warn "No compatible JDK found (needs $($req.MinJdk)-$($req.MaxJdk))."
} else {
    $feature = $req.MinJdk
    $arch = $(if ($hostAbi -eq 'arm64-v8a') { 'aarch64' } else { 'x64' })
    Write-Warn "No compatible JDK found. Android Studio's bundled JDK can be too new for Gradle $($req.GradleVersion)."
    if (-not (Confirm-Action "Download Eclipse Temurin JDK $feature (about 190 MB) from api.adoptium.net into $env:USERPROFILE\.jdks?" -AssumeYes:$Yes)) {
        Stop-WithError "A JDK $($req.MinJdk)-$($req.MaxJdk) is required." @('Install one (e.g. https://adoptium.net/temurin/releases/?version=17) and rerun, or pass -JdkPath <folder>.')
    }
    $meta = Invoke-RestMethod -UseBasicParsing -Uri "https://api.adoptium.net/v3/assets/latest/$feature/hotspot?os=windows&architecture=$arch&image_type=jdk&vendor=eclipse"
    $pkg = @($meta)[0].binary.package
    $release = @($meta)[0].release_name
    $jdksDir = Join-Path $env:USERPROFILE '.jdks'
    New-Item -ItemType Directory -Force -Path $jdksDir | Out-Null
    $zip = Join-Path $jdksDir $pkg.name
    Get-Download $pkg.link $zip
    Assert-Hash $zip 'SHA256' $pkg.checksum
    Expand-Archive -LiteralPath $zip -DestinationPath $jdksDir -Force
    Remove-Item -LiteralPath $zip -Force
    $jdk = Get-JdkInfo (Join-Path $jdksDir $release)
    if (-not $jdk) { Stop-WithError "The JDK was extracted but $jdksDir\$release\bin\java.exe was not found." }
    Write-Ok "Installed JDK $($jdk.Major) at $($jdk.Path)"
}

# ---------------------------------------------------------------------------
Write-Step 'Android SDK'
$sdk = Select-Sdk $SdkPath $config
if ($sdk) {
    Write-Ok "SDK at $sdk"
} else {
    $sdk = $(if ($NewSdkPath) { $NewSdkPath } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' })
    Write-Warn "No Android SDK found. It will be installed in $sdk"
    if ($CheckOnly) { $missing.Add('Android SDK') }
}
if (Test-NonAscii $sdk) {
    Write-Warn "The SDK path contains spaces or non-ASCII characters. Some Android tools fail on such paths;"
    Write-Warn 'if builds or the emulator fail, install the SDK in a plain path such as C:\Android\Sdk and pass -SdkPath.'
}

$tools = Get-SdkTools $sdk
if (-not $tools.SdkManager) {
    if ($CheckOnly) {
        $missing.Add('Android command-line tools (sdkmanager)')
    } else {
        if (-not $jdk) { Stop-WithError 'sdkmanager needs a JDK; see the JDK step above.' }
        if (-not (Confirm-Action "Download the Android command-line tools (about 150 MB) from dl.google.com into $sdk\cmdline-tools\latest?" -AssumeYes:$Yes)) {
            Stop-WithError 'The Android command-line tools are needed to install SDK packages.' @('Install them from Android Studio (SDK Manager > SDK Tools) or https://developer.android.com/studio#command-line-tools-only, then rerun.')
        }
        # The repository index names the current Windows archive and its SHA-1.
        [xml]$index = (Invoke-WebRequest -UseBasicParsing -Uri 'https://dl.google.com/android/repository/repository2-3.xml').Content
        $pkg = $index.SelectNodes('//remotePackage') | Where-Object { $_.path -eq 'cmdline-tools;latest' } | Select-Object -First 1
        $archive = $pkg.archives.archive | Where-Object { $_.'host-os' -eq 'windows' } | Select-Object -First 1
        if (-not $archive) { Stop-WithError 'Could not find the Windows command-line tools in the Android repository index.' }
        $temp = Join-Path $sdk '.download'
        New-Item -ItemType Directory -Force -Path $temp | Out-Null
        $zip = Join-Path $temp $archive.complete.url
        Get-Download ('https://dl.google.com/android/repository/' + $archive.complete.url) $zip
        Assert-Hash $zip 'SHA1' $archive.complete.checksum.'#text'
        $unpack = Join-Path $temp 'unpack'
        if (Test-Path -LiteralPath $unpack) { Remove-Item -LiteralPath $unpack -Recurse -Force }
        Expand-Archive -LiteralPath $zip -DestinationPath $unpack -Force
        $target = Join-Path $sdk 'cmdline-tools\latest'
        if (Test-Path -LiteralPath $target) { Stop-WithError "$target exists but has no sdkmanager.bat. Repair or remove it by hand, then rerun." }
        New-Item -ItemType Directory -Force -Path (Split-Path $target) | Out-Null
        Move-Item -LiteralPath (Join-Path $unpack 'cmdline-tools') -Destination $target
        Remove-Item -LiteralPath $temp -Recurse -Force
        $tools = Get-SdkTools $sdk
        Write-Ok "Installed command-line tools in $target"
    }
} else {
    Write-Ok "sdkmanager: $($tools.SdkManager)"
}
if ($jdk) { Use-Tooling $sdk $jdk }

# ---------------------------------------------------------------------------
Write-Step 'Virtualization (needed for a usable emulator)'
if ($tools.Emulator) {
    $accel = Invoke-Native $tools.Emulator @('-accel-check')
    $usable = $accel.Text -match 'is installed and usable'
    if ($usable) {
        Write-Ok (($accel.Output | Where-Object { $_ -match 'usable' } | Select-Object -First 1))
    } else {
        Write-Warn 'Hardware acceleration is not available. The emulator will not start or will be extremely slow.'
        Write-Info ($accel.Output -join ' | ')
        Write-Info 'Needs you (administrator rights and a reboot):'
        Write-Info '  1. Turn on virtualization (Intel VT-x / AMD-V / SVM) in the BIOS/UEFI firmware settings.'
        Write-Info '  2. Turn on "Windows Hypervisor Platform": Start > "Turn Windows features on or off", or in an'
        Write-Info '     administrator PowerShell: Enable-WindowsOptionalFeature -Online -FeatureName HypervisorPlatform'
        Write-Info '  3. Reboot, then rerun this script.'
        $missing.Add('hardware acceleration (WHPX)')
    }
} else {
    Write-Info 'Emulator not installed yet; checked after installation.'
}

# ---------------------------------------------------------------------------
Write-Step 'SDK packages'
$imagePackage = "system-images;android-$($req.TargetSdk);google_apis;$hostAbi"
$avds = @(Get-Avds $sdk)
$projectAvd = $null
$wanted = $(if ($AvdName) { $AvdName } elseif ($config.ContainsKey('avdName')) { [string]$config['avdName'] } else { $null })
if ($wanted) { $projectAvd = $avds | Where-Object { $_.Name -eq $wanted -and (Test-AvdSuitable $_ $req $hostAbi) } | Select-Object -First 1 }
if (-not $projectAvd) { $projectAvd = $avds | Where-Object { $_.Name -like 'MyLecture*' -and (Test-AvdSuitable $_ $req $hostAbi) } | Select-Object -First 1 }
if (-not $projectAvd -and -not $AvdName) {
    # Reuse any suitable existing AVD rather than creating another multi-GB one.
    $projectAvd = $avds | Where-Object { Test-AvdSuitable $_ $req $hostAbi } | Sort-Object @{ e = { $_.Tag -like 'google*' }; Descending = $true }, @{ e = 'Api'; Descending = $true } | Select-Object -First 1
}

$packages = [ordered]@{
    'platform-tools'                  = Join-Path $sdk 'platform-tools\adb.exe'
    'emulator'                        = Join-Path $sdk 'emulator\emulator.exe'
    "platforms;android-$($req.CompileSdk)" = Join-Path $sdk "platforms\android-$($req.CompileSdk)\android.jar"
}
if (-not $projectAvd) { $packages[$imagePackage] = Join-Path $sdk ("system-images\android-$($req.TargetSdk)\google_apis\$hostAbi\system.img") }
$toInstall = @($packages.Keys | Where-Object { -not (Test-Path -LiteralPath $packages[$_]) })
foreach ($k in $packages.Keys) {
    if ($toInstall -contains $k) { Write-Warn "missing: $k" } else { Write-Ok $k }
}
Write-Info 'Build tools are installed by Gradle on the first build if needed (same licences).'

$licenseFile = Join-Path $sdk 'licenses\android-sdk-license'
if ($toInstall.Count -gt 0) {
    if ($CheckOnly) {
        $toInstall | ForEach-Object { $missing.Add($_) }
    } else {
        if (-not $tools.SdkManager) { Stop-WithError 'sdkmanager is missing; see above.' }
        if (-not (Test-Path -LiteralPath $licenseFile)) {
            if (-not (Test-InteractiveConsole)) {
                Stop-WithError 'The Android SDK licences have not been accepted and this console cannot ask you.' @("Run in your own PowerShell window:  & '$($tools.SdkManager)' --licenses --sdk_root='$sdk'")
            }
            Write-Info 'You need to review and accept the Android SDK licences. sdkmanager will show each one; answer y to accept.'
            & $tools.SdkManager --licenses "--sdk_root=$sdk"
            if (-not (Test-Path -LiteralPath $licenseFile)) { Stop-WithError 'The licences were not accepted, so SDK packages cannot be installed.' }
        }
        $sizeNote = $(if ($toInstall -contains $imagePackage) { ' (the system image is about 1.5 GB)' } else { '' })
        if (-not (Confirm-Action ("Install " + ($toInstall -join ', ') + " with sdkmanager$sizeNote?") -AssumeYes:$Yes)) {
            Stop-WithError 'Required SDK packages are missing.' @('Rerun and answer y, or install them in Android Studio > SDK Manager.')
        }
        $log = New-LogFile 'sdkmanager'
        Write-Info "Installing; full output in $log"
        $r = Invoke-Native $tools.SdkManager (@("--sdk_root=$sdk", '--install') + $toInstall) -LogFile $log
        if ($r.ExitCode -ne 0) { Stop-WithError "sdkmanager failed (exit $($r.ExitCode))." @("See $log") }
        foreach ($k in $toInstall) { if (-not (Test-Path -LiteralPath $packages[$k])) { Stop-WithError "$k is still missing after installation." @("See $log") } }
        Write-Ok 'SDK packages installed'
        $tools = Get-SdkTools $sdk
    }
}

# ---------------------------------------------------------------------------
Write-Step 'Emulator (AVD)'
Write-Info "AVD folder: $(Get-AvdHome)"
if (Test-NonAscii (Get-AvdHome)) {
    Write-Warn 'The AVD folder path has spaces or non-ASCII characters (often the Windows user name).'
    Write-Warn 'If the emulator fails to start, set ANDROID_AVD_HOME to a plain folder (e.g. C:\Android\avd) and rerun.'
}
foreach ($a in $avds) {
    $why = $(if (Test-AvdSuitable $a $req $hostAbi) { 'suitable' } else { "not suitable (API $($a.Api), $($a.Abi), image present: $($a.ImageOk))" })
    Write-Info "found AVD $($a.Name): $why"
}
if ($projectAvd) {
    Write-Ok "Using existing AVD $($projectAvd.Name) (API $($projectAvd.Api), $($projectAvd.Abi))"
    if ($projectAvd.AudioIn -eq 'no') { Write-Warn "AVD $($projectAvd.Name) has hw.audioInput=no, so it has no microphone. Enable it in Android Studio > Device Manager > Edit." }
    $avdToUse = $projectAvd.Name
} elseif ($CheckOnly) {
    $missing.Add('a suitable AVD')
    $avdToUse = $null
} else {
    $avdToUse = $(if ($AvdName) { $AvdName } else { "MyLecture_API$($req.TargetSdk)" })
    if (-not $tools.AvdManager) { Stop-WithError 'avdmanager is missing (part of the command-line tools).' }
    Write-Info "Creating AVD $avdToUse from $imagePackage (Pixel 6 profile)."
    $log = New-LogFile 'avdmanager'
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    'no' | & $tools.AvdManager create avd --name $avdToUse --package $imagePackage --device pixel_6 2>&1 | Out-File -FilePath $log -Encoding utf8
    $code = $LASTEXITCODE
    $ErrorActionPreference = $previous
    $created = @(Get-Avds $sdk) | Where-Object { $_.Name -eq $avdToUse } | Select-Object -First 1
    if ($code -ne 0 -or -not $created) { Stop-WithError "Creating the AVD failed (exit $code)." @("See $log") }
    # Microphone on (host audio is passed through when run-android.ps1 starts the emulator).
    $cfgFile = Join-Path $created.Dir 'config.ini'
    $lines = @([System.IO.File]::ReadAllLines($cfgFile) | Where-Object { $_ -notmatch '^hw\.audioInput=' })
    $lines += 'hw.audioInput=yes'
    [System.IO.File]::WriteAllLines($cfgFile, [string[]]$lines, (New-Object System.Text.UTF8Encoding($false)))
    Write-Ok "Created AVD $avdToUse in $($created.Dir)"
}

# ---------------------------------------------------------------------------
Write-Step 'Saving local settings (not tracked by Git)'
if ($CheckOnly) {
    Write-Info 'Check only: nothing saved.'
} else {
    if (Test-Path -LiteralPath $sdk) { Set-LocalPropertiesSdk $sdk; Write-Ok "local.properties sdk.dir = $sdk" }
    $config['sdkPath'] = $sdk
    if ($jdk) { $config['jdkPath'] = $jdk.Path }
    if ($avdToUse) { $config['avdName'] = $avdToUse }
    Save-LocalConfig $config
    Write-Ok "Saved $script:ConfigFile"
}

Write-Step 'Summary'
if ($missing.Count -gt 0) {
    Write-Warn ('Still missing: ' + ($missing -join '; '))
    if ($CheckOnly) { Write-Info 'Rerun without -CheckOnly to install what can be installed.' }
    exit 2
}
Write-Ok 'Ready. Start the app with:'
Write-Info 'powershell -ExecutionPolicy Bypass -File scripts\run-android.ps1'
