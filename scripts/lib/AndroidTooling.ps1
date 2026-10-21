# Shared helpers for setup-android.ps1, run-android.ps1 and load-local-content.ps1.
# Windows PowerShell 5.1 compatible. Kept ASCII-only so it parses the same on every
# Windows code page. Dot-source it:  . "$PSScriptRoot\lib\AndroidTooling.ps1"
#
# Machine-specific state lives in <repo>\.local\ (ignored by Git):
#   .local\android.json   chosen SDK, JDK and AVD
#   .local\logs\          Gradle, emulator, install and logcat logs

Set-StrictMode -Version 2.0

$script:RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$script:LocalDir = Join-Path $script:RepoRoot '.local'
$script:LogDir = Join-Path $script:LocalDir 'logs'
$script:ConfigFile = Join-Path $script:LocalDir 'android.json'

# ---------------------------------------------------------------------------
# Output
# ---------------------------------------------------------------------------

function Write-Step([string]$Text) { Write-Host ''; Write-Host "==> $Text" -ForegroundColor Cyan }
function Write-Ok([string]$Text) { Write-Host "    [ok]   $Text" -ForegroundColor Green }
function Write-Info([string]$Text) { Write-Host "    $Text" }
function Write-Warn([string]$Text) { Write-Host "    [warn] $Text" -ForegroundColor Yellow }

# Stops the script with an actionable message. Callers catch nothing: the message is the diagnosis.
function Stop-WithError([string]$Text, [string[]]$Hints = @()) {
    Write-Host ''
    Write-Host "[error] $Text" -ForegroundColor Red
    foreach ($h in $Hints) { Write-Host "        $h" -ForegroundColor Red }
    exit 1
}

function Confirm-Action([string]$Question, [switch]$AssumeYes) {
    if ($AssumeYes) { return $true }
    if (-not (Test-InteractiveConsole)) { return $false }
    $answer = Read-Host "$Question [y/N]"
    return $answer -match '^(y|yes)$'
}

function New-LogFile([string]$Prefix) {
    New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
    return Join-Path $script:LogDir ("{0}-{1}.log" -f $Prefix, (Get-Date -Format 'yyyyMMdd-HHmmss'))
}

# ---------------------------------------------------------------------------
# Native commands: capture output and exit code without PowerShell 5.1 turning
# stderr lines into terminating errors.
# ---------------------------------------------------------------------------

function Invoke-Native {
    param([Parameter(Mandatory)][string]$FilePath, [string[]]$Arguments = @(), [string]$LogFile, [int]$TimeoutSec = 0)
    if ($TimeoutSec -gt 0) { return Invoke-NativeWithTimeout $FilePath $Arguments $TimeoutSec $LogFile }
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $lines = & $FilePath @Arguments 2>&1 | ForEach-Object { $_.ToString() }
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    if ($null -eq $lines) { $lines = @() }
    $lines = @($lines)
    if ($LogFile) { $lines | Out-File -FilePath $LogFile -Append -Encoding utf8 }
    return [pscustomobject]@{ ExitCode = $code; Output = $lines; Text = ($lines -join "`n") }
}

# Same result shape as Invoke-Native, but the process is killed after $TimeoutSec
# (ExitCode -1, TimedOut true). Used for probes such as "adb shell getprop" that can
# block on a frozen device, so every wait in the scripts stays bounded.
function Invoke-NativeWithTimeout([string]$FilePath, [string[]]$Arguments, [int]$TimeoutSec, [string]$LogFile) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $FilePath
    $psi.Arguments = ConvertTo-CommandLine $Arguments
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.CreateNoWindow = $true
    $proc = [System.Diagnostics.Process]::Start($psi)
    $stdout = $proc.StandardOutput.ReadToEndAsync()
    $stderr = $proc.StandardError.ReadToEndAsync()
    $timedOut = -not $proc.WaitForExit($TimeoutSec * 1000)
    if ($timedOut) {
        try { $proc.Kill() } catch { }
        $proc.WaitForExit(5000) | Out-Null
    }
    $text = ''
    if ($stdout.Wait(2000)) { $text += $stdout.Result }
    if ($stderr.Wait(2000)) { $text += $stderr.Result }
    $lines = @($text -split "`r?`n" | Where-Object { $_ -ne '' })
    if ($LogFile) { $lines | Out-File -FilePath $LogFile -Append -Encoding utf8 }
    $code = $(if ($timedOut) { -1 } else { $proc.ExitCode })
    return [pscustomobject]@{ ExitCode = $code; Output = $lines; Text = ($lines -join "`n"); TimedOut = $timedOut }
}

# Quotes arguments for a Windows command line (CommandLineToArgvW rules).
function ConvertTo-CommandLine([string[]]$Arguments) {
    $parts = foreach ($a in $Arguments) {
        if ($a -ne '' -and $a -notmatch '[\s"]') { $a; continue }
        '"' + ($a -replace '(\\*)"', '$1$1\"' -replace '(\\+)$', '$1$1') + '"'
    }
    return ($parts -join ' ')
}

# ---------------------------------------------------------------------------
# Detached launch
# ---------------------------------------------------------------------------

# Start-Process with -RedirectStandardOutput creates the child with handle inheritance
# on, so the child also inherits this script's own stdout/stderr. When the script's
# output is captured or piped, a long-lived child such as the emulator then keeps that
# pipe open and the caller waits until the emulator closes. This launcher passes the
# child ONLY its log-file handles (PROC_THREAD_ATTRIBUTE_HANDLE_LIST), so it never
# holds the caller's pipe. The child gets its own process group (Ctrl+C in this console
# does not stop it) and no console window; GUI windows it opens (the emulator's phone
# window) are shown normally.
$script:DetachedLauncherSource = @'
using System;
using System.ComponentModel;
using System.Runtime.InteropServices;

public static class MyLectureDetachedLauncher {
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct STARTUPINFO {
        public int cb; public string lpReserved; public string lpDesktop; public string lpTitle;
        public int dwX, dwY, dwXSize, dwYSize, dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags;
        public short wShowWindow, cbReserved2; public IntPtr lpReserved2, hStdInput, hStdOutput, hStdError;
    }
    [StructLayout(LayoutKind.Sequential)]
    struct STARTUPINFOEX { public STARTUPINFO StartupInfo; public IntPtr lpAttributeList; }
    [StructLayout(LayoutKind.Sequential)]
    struct PROCESS_INFORMATION { public IntPtr hProcess, hThread; public int dwProcessId, dwThreadId; }
    [StructLayout(LayoutKind.Sequential)]
    struct SECURITY_ATTRIBUTES { public int nLength; public IntPtr lpSecurityDescriptor; public bool bInheritHandle; }

    [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern IntPtr CreateFileW(string name, uint access, uint share, ref SECURITY_ATTRIBUTES sa, uint disposition, uint flags, IntPtr template);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool InitializeProcThreadAttributeList(IntPtr list, int count, int flags, ref IntPtr size);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool UpdateProcThreadAttribute(IntPtr list, uint flags, IntPtr attribute, IntPtr value, IntPtr size, IntPtr prev, IntPtr retSize);
    [DllImport("kernel32.dll")]
    static extern void DeleteProcThreadAttributeList(IntPtr list);
    [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    static extern bool CreateProcessW(string app, System.Text.StringBuilder cmd, IntPtr pa, IntPtr ta, bool inherit, uint flags, IntPtr env, string dir, ref STARTUPINFOEX si, out PROCESS_INFORMATION pi);
    [DllImport("kernel32.dll")]
    static extern bool CloseHandle(IntPtr h);

    const uint GENERIC_READ = 0x80000000, GENERIC_WRITE = 0x40000000;
    const uint FILE_SHARE_READ = 1, FILE_SHARE_WRITE = 2, CREATE_ALWAYS = 2, OPEN_EXISTING = 3;
    const int STARTF_USESTDHANDLES = 0x100;
    const uint EXTENDED_STARTUPINFO_PRESENT = 0x80000, CREATE_NEW_PROCESS_GROUP = 0x200, CREATE_NO_WINDOW = 0x08000000;
    static readonly IntPtr PROC_THREAD_ATTRIBUTE_HANDLE_LIST = (IntPtr)0x20002;
    static readonly IntPtr INVALID = (IntPtr)(-1);

    static IntPtr Open(string path, bool write) {
        var sa = new SECURITY_ATTRIBUTES { nLength = Marshal.SizeOf(typeof(SECURITY_ATTRIBUTES)), bInheritHandle = true };
        IntPtr h = write
            ? CreateFileW(path, GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE, ref sa, CREATE_ALWAYS, 0, IntPtr.Zero)
            : CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, ref sa, OPEN_EXISTING, 0, IntPtr.Zero);
        if (h == INVALID) throw new Win32Exception(Marshal.GetLastWin32Error(), "Cannot open " + path);
        return h;
    }

    /// Starts app with the given command line; stdout/stderr go to the two files. Returns the PID.
    public static int Start(string app, string commandLine, string workingDir, string stdoutPath, string stderrPath) {
        IntPtr hIn = Open("NUL", false), hOut = Open(stdoutPath, true), hErr = Open(stderrPath, true);
        IntPtr handles = Marshal.AllocHGlobal(IntPtr.Size * 3), list = IntPtr.Zero;
        try {
            Marshal.WriteIntPtr(handles, 0, hIn);
            Marshal.WriteIntPtr(handles, IntPtr.Size, hOut);
            Marshal.WriteIntPtr(handles, IntPtr.Size * 2, hErr);
            IntPtr size = IntPtr.Zero;
            InitializeProcThreadAttributeList(IntPtr.Zero, 1, 0, ref size);
            list = Marshal.AllocHGlobal(size);
            if (!InitializeProcThreadAttributeList(list, 1, 0, ref size)) throw new Win32Exception(Marshal.GetLastWin32Error());
            if (!UpdateProcThreadAttribute(list, 0, PROC_THREAD_ATTRIBUTE_HANDLE_LIST, handles, (IntPtr)(IntPtr.Size * 3), IntPtr.Zero, IntPtr.Zero))
                throw new Win32Exception(Marshal.GetLastWin32Error());
            var si = new STARTUPINFOEX();
            si.StartupInfo.cb = Marshal.SizeOf(typeof(STARTUPINFOEX));
            si.StartupInfo.dwFlags = STARTF_USESTDHANDLES;
            si.StartupInfo.hStdInput = hIn; si.StartupInfo.hStdOutput = hOut; si.StartupInfo.hStdError = hErr;
            si.lpAttributeList = list;
            PROCESS_INFORMATION pi;
            var cmd = new System.Text.StringBuilder(commandLine);
            if (!CreateProcessW(app, cmd, IntPtr.Zero, IntPtr.Zero, true,
                    EXTENDED_STARTUPINFO_PRESENT | CREATE_NEW_PROCESS_GROUP | CREATE_NO_WINDOW,
                    IntPtr.Zero, workingDir, ref si, out pi))
                throw new Win32Exception(Marshal.GetLastWin32Error(), "Cannot start " + app);
            CloseHandle(pi.hThread);
            CloseHandle(pi.hProcess);
            return pi.dwProcessId;
        } finally {
            if (list != IntPtr.Zero) { DeleteProcThreadAttributeList(list); Marshal.FreeHGlobal(list); }
            Marshal.FreeHGlobal(handles);
            CloseHandle(hIn); CloseHandle(hOut); CloseHandle(hErr);
        }
    }
}
'@

# Starts a long-lived process that survives this script, with stdout/stderr in log files
# and no inherited handles to the caller. Returns the process ID.
function Start-DetachedProcess([string]$FilePath, [string[]]$Arguments, [string]$WorkingDirectory, [string]$StdOutLog, [string]$StdErrLog) {
    if (-not ('MyLectureDetachedLauncher' -as [type])) { Add-Type -TypeDefinition $script:DetachedLauncherSource }
    $commandLine = ConvertTo-CommandLine (@($FilePath) + $Arguments)
    return [MyLectureDetachedLauncher]::Start($FilePath, $commandLine, $WorkingDirectory, $StdOutLog, $StdErrLog)
}

# The adb server is a long-lived background process that "adb" starts on first use and
# that inherits every inheritable handle of whoever started it. Starting it here, detached,
# keeps it from holding this script's output pipe open (which would make a captured or
# piped run of the script wait until the adb server exits). No-op if it is already running.
function Start-AdbServer([string]$Adb, [int]$TimeoutSec = 30) {
    $log = Join-Path $script:LogDir 'adb-server.log'
    New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
    $procId = Start-DetachedProcess $Adb @('start-server') (Split-Path $Adb) $log "$log.err"
    $proc = Get-Process -Id $procId -ErrorAction SilentlyContinue
    if ($proc -and -not $proc.WaitForExit($TimeoutSec * 1000)) {
        Stop-WithError "adb start-server did not finish within $TimeoutSec s." @("Log: $log", 'Try: adb kill-server, then rerun.')
    }
}

# ---------------------------------------------------------------------------
# Session checks
# ---------------------------------------------------------------------------

function Test-InteractiveConsole {
    try { return [Environment]::UserInteractive -and -not [Console]::IsInputRedirected } catch { return $false }
}

# Returns $null when an emulator window can be shown on this desktop, otherwise the reason it cannot.
function Get-DesktopLimitation {
    if ($env:SSH_CONNECTION -or $env:SSH_CLIENT) { return 'this PowerShell runs over SSH, so windows open on no visible desktop' }
    if ([System.Diagnostics.Process]::GetCurrentProcess().SessionId -eq 0) { return 'this PowerShell runs in session 0 (a service), which has no visible desktop' }
    if (-not [Environment]::UserInteractive) { return 'this PowerShell is not attached to an interactive Windows desktop' }
    $container = Get-ItemProperty -Path 'HKLM:\SYSTEM\CurrentControlSet\Control' -Name 'ContainerType' -ErrorAction SilentlyContinue
    if ($container) { return 'this PowerShell runs inside a Windows container' }
    if ($env:CODESPACES -or $env:REMOTE_CONTAINERS -or $env:WSL_DISTRO_NAME) { return 'this shell runs in a remote or containerized environment' }
    return $null
}

function Test-NonAscii([string]$Text) { return $Text -match '[^\x20-\x7E]' }

# ---------------------------------------------------------------------------
# Local configuration (untracked)
# ---------------------------------------------------------------------------

function Read-LocalConfig {
    $config = @{}
    if (Test-Path -LiteralPath $script:ConfigFile) {
        try {
            $json = [System.IO.File]::ReadAllText($script:ConfigFile, [System.Text.Encoding]::UTF8) | ConvertFrom-Json
            foreach ($p in $json.PSObject.Properties) { $config[$p.Name] = $p.Value }
        } catch {
            Write-Warn "Ignoring unreadable $script:ConfigFile ($($_.Exception.Message))."
        }
    }
    return $config
}

function Save-LocalConfig([hashtable]$Config) {
    New-Item -ItemType Directory -Force -Path $script:LocalDir | Out-Null
    $Config['updated'] = (Get-Date).ToString('s')
    $json = [pscustomobject]$Config | ConvertTo-Json
    [System.IO.File]::WriteAllText($script:ConfigFile, $json, (New-Object System.Text.UTF8Encoding($false)))
}

# ---------------------------------------------------------------------------
# Build requirements, read from the repository (never edited here)
# ---------------------------------------------------------------------------

function Get-BuildRequirements {
    $gradleFile = Join-Path $script:RepoRoot 'app\build.gradle.kts'
    $wrapperFile = Join-Path $script:RepoRoot 'gradle\wrapper\gradle-wrapper.properties'
    $catalogFile = Join-Path $script:RepoRoot 'gradle\libs.versions.toml'
    foreach ($f in @($gradleFile, $wrapperFile, $catalogFile)) {
        if (-not (Test-Path -LiteralPath $f)) { Stop-WithError "Missing $f. Run this from a complete clone of the repository." }
    }
    $gradle = [System.IO.File]::ReadAllText($gradleFile)
    $wrapper = [System.IO.File]::ReadAllText($wrapperFile)
    $catalog = [System.IO.File]::ReadAllText($catalogFile)

    function Find([string]$Text, [string]$Pattern, [string]$What) {
        $m = [regex]::Match($Text, $Pattern)
        if (-not $m.Success) { Stop-WithError "Could not read $What from the build files." }
        return $m.Groups[1].Value
    }

    $gradleVersion = Find $wrapper 'gradle-([0-9]+\.[0-9]+(\.[0-9]+)?)-(bin|all)\.zip' 'the Gradle version'
    $agp = Find $catalog '(?m)^agp\s*=\s*"([^"]+)"' 'the Android Gradle Plugin version'
    $jvmTarget = [int](Find $gradle 'JvmTarget\.JVM_([0-9]+)' 'the Kotlin JVM target')

    # Newest JDK each Gradle release can run on (docs.gradle.org/current/userguide/compatibility.html).
    $gradleMaxJdk = [ordered]@{ '9.1' = 25; '8.14' = 24; '8.10' = 23; '8.8' = 22; '8.5' = 21; '8.3' = 20; '7.6' = 19 }
    $gv = [version]($gradleVersion.Split('.')[0..1] -join '.')
    $maxJdk = 17
    foreach ($k in $gradleMaxJdk.Keys) { if ($gv -ge [version]$k) { $maxJdk = $gradleMaxJdk[$k]; break } }
    # AGP 8.x needs JDK 17 to run.
    $minJdk = [Math]::Max($jvmTarget, $(if ([int]$agp.Split('.')[0] -ge 8) { 17 } else { 11 }))

    return [pscustomobject]@{
        ApplicationId = Find $gradle 'applicationId\s*=\s*"([^"]+)"' 'applicationId'
        CompileSdk    = [int](Find $gradle 'compileSdk\s*=\s*([0-9]+)' 'compileSdk')
        TargetSdk     = [int](Find $gradle 'targetSdk\s*=\s*([0-9]+)' 'targetSdk')
        MinSdk        = [int](Find $gradle 'minSdk\s*=\s*([0-9]+)' 'minSdk')
        GradleVersion = $gradleVersion
        Agp           = $agp
        MinJdk        = $minJdk
        MaxJdk        = $maxJdk
    }
}

# ---------------------------------------------------------------------------
# JDK discovery
# ---------------------------------------------------------------------------

function Get-JdkInfo([string]$Path) {
    if (-not $Path) { return $null }
    $java = Join-Path $Path 'bin\java.exe'
    if (-not (Test-Path -LiteralPath $java)) { return $null }
    $major = $null
    $release = Join-Path $Path 'release'
    if (Test-Path -LiteralPath $release) {
        $m = Select-String -LiteralPath $release -Pattern '^JAVA_VERSION="([0-9]+)' | Select-Object -First 1
        if ($m) { $major = [int]$m.Matches[0].Groups[1].Value }
    }
    if (-not $major) {
        $r = Invoke-Native $java @('-version')
        $m = [regex]::Match($r.Text, 'version "([0-9]+)(\.[0-9]+)?')
        if ($m.Success) {
            $major = [int]$m.Groups[1].Value
            if ($major -eq 1 -and $m.Groups[2].Success) { $major = [int]$m.Groups[2].Value.TrimStart('.') }
        }
    }
    if (-not $major) { return $null }
    return [pscustomobject]@{ Path = (Resolve-Path -LiteralPath $Path).Path; Major = $major }
}

function Get-JdkCandidates([hashtable]$Config) {
    $paths = New-Object System.Collections.Generic.List[string]
    if ($Config.ContainsKey('jdkPath') -and $Config['jdkPath']) { $paths.Add([string]$Config['jdkPath']) }
    if ($env:JAVA_HOME) { $paths.Add($env:JAVA_HOME) }
    $roots = @(
        (Join-Path $env:USERPROFILE '.jdks'),
        (Join-Path $env:ProgramFiles 'Eclipse Adoptium'),
        (Join-Path $env:ProgramFiles 'Java'),
        (Join-Path $env:ProgramFiles 'Microsoft'),
        (Join-Path $env:ProgramFiles 'Zulu'),
        (Join-Path $env:ProgramFiles 'Amazon Corretto'),
        (Join-Path $env:LOCALAPPDATA 'Programs\Eclipse Adoptium')
    )
    foreach ($root in $roots) {
        if (Test-Path -LiteralPath $root) {
            Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue | ForEach-Object { $paths.Add($_.FullName) }
        }
    }
    # Android Studio's bundled runtime (may be too new for this project's Gradle; checked below).
    foreach ($studio in @((Join-Path $env:ProgramFiles 'Android\Android Studio'), (Join-Path $env:LOCALAPPDATA 'Programs\Android Studio'))) {
        $paths.Add((Join-Path $studio 'jbr'))
    }
    $onPath = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($onPath) { $paths.Add((Split-Path (Split-Path $onPath.Source))) }

    $seen = @{}
    foreach ($p in $paths) {
        $info = Get-JdkInfo $p
        if ($info -and -not $seen.ContainsKey($info.Path.ToLowerInvariant())) {
            $seen[$info.Path.ToLowerInvariant()] = $true
            $info
        }
    }
}

function Test-JdkCompatible($Jdk, $Req) { return $Jdk.Major -ge $Req.MinJdk -and $Jdk.Major -le $Req.MaxJdk }

# Returns the JDK to use, or $null. An explicit -JdkPath that is unusable stops the script.
function Select-Jdk([string]$Override, [hashtable]$Config, $Req) {
    if ($Override) {
        $info = Get-JdkInfo $Override
        if (-not $info) { Stop-WithError "-JdkPath '$Override' is not a JDK (no bin\java.exe)." }
        if (-not (Test-JdkCompatible $info $Req)) {
            Stop-WithError "-JdkPath '$Override' is JDK $($info.Major); this project needs JDK $($Req.MinJdk)-$($Req.MaxJdk) (Gradle $($Req.GradleVersion), AGP $($Req.Agp))."
        }
        return $info
    }
    $all = @(Get-JdkCandidates $Config)
    foreach ($j in $all) {
        if (-not (Test-JdkCompatible $j $Req)) { Write-Info "Skipping JDK $($j.Major) at $($j.Path) (needs $($Req.MinJdk)-$($Req.MaxJdk))." }
    }
    $ok = @($all | Where-Object { Test-JdkCompatible $_ $Req })
    if ($ok.Count -eq 0) { return $null }
    # Saved choice first, then the lowest compatible major (closest to the JVM target).
    $saved = $ok | Where-Object { $Config.ContainsKey('jdkPath') -and $_.Path -eq $Config['jdkPath'] } | Select-Object -First 1
    if ($saved) { return $saved }
    return $ok | Sort-Object Major | Select-Object -First 1
}

# ---------------------------------------------------------------------------
# Android SDK discovery
# ---------------------------------------------------------------------------

function Test-SdkDir([string]$Path) {
    if (-not $Path -or -not (Test-Path -LiteralPath $Path -PathType Container)) { return $false }
    foreach ($sub in @('platform-tools', 'cmdline-tools', 'emulator', 'platforms')) {
        if (Test-Path -LiteralPath (Join-Path $Path $sub)) { return $true }
    }
    return $false
}

function Read-LocalPropertiesSdk {
    $file = Join-Path $script:RepoRoot 'local.properties'
    if (-not (Test-Path -LiteralPath $file)) { return $null }
    $line = Select-String -LiteralPath $file -Pattern '^sdk\.dir=(.+)$' | Select-Object -First 1
    if (-not $line) { return $null }
    return ($line.Matches[0].Groups[1].Value -replace '\\:', ':' -replace '\\\\', '\')
}

function Get-SdkCandidates([hashtable]$Config) {
    $list = @()
    if ($Config.ContainsKey('sdkPath') -and $Config['sdkPath']) { $list += [string]$Config['sdkPath'] }
    $list += @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Read-LocalPropertiesSdk), (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))
    return $list | Where-Object { $_ } | Select-Object -Unique
}

# Returns an SDK folder or $null. An explicit -SdkPath that is not an SDK stops the script.
function Select-Sdk([string]$Override, [hashtable]$Config) {
    if ($Override) {
        if (-not (Test-SdkDir $Override)) {
            Stop-WithError "-SdkPath '$Override' is not an Android SDK (expected platform-tools, cmdline-tools, emulator or platforms inside)."
        }
        return (Resolve-Path -LiteralPath $Override).Path
    }
    foreach ($p in Get-SdkCandidates $Config) {
        if (Test-SdkDir $p) { return (Resolve-Path -LiteralPath $p).Path }
    }
    return $null
}

function Get-SdkTools([string]$Sdk) {
    $sdkmanager = $null
    $avdmanager = $null
    $dirs = @(Join-Path $Sdk 'cmdline-tools\latest\bin')
    $ct = Join-Path $Sdk 'cmdline-tools'
    if (Test-Path -LiteralPath $ct) {
        $dirs += Get-ChildItem -LiteralPath $ct -Directory | Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'bin' }
    }
    foreach ($d in $dirs) {
        if (-not $sdkmanager -and (Test-Path -LiteralPath (Join-Path $d 'sdkmanager.bat'))) {
            $sdkmanager = Join-Path $d 'sdkmanager.bat'
            $avdmanager = Join-Path $d 'avdmanager.bat'
        }
    }
    $adb = Join-Path $Sdk 'platform-tools\adb.exe'
    $emulator = Join-Path $Sdk 'emulator\emulator.exe'
    return [pscustomobject]@{
        Adb        = $(if (Test-Path -LiteralPath $adb) { $adb } else { $null })
        Emulator   = $(if (Test-Path -LiteralPath $emulator) { $emulator } else { $null })
        SdkManager = $sdkmanager
        AvdManager = $avdmanager
    }
}

# Makes the chosen tools visible to child processes of this script only (nothing is persisted).
function Use-Tooling([string]$Sdk, $Jdk) {
    $env:ANDROID_HOME = $Sdk
    $env:ANDROID_SDK_ROOT = $Sdk
    $prefix = @((Join-Path $Sdk 'platform-tools'), (Join-Path $Sdk 'emulator'))
    if ($Jdk) {
        $env:JAVA_HOME = $Jdk.Path
        $prefix = @((Join-Path $Jdk.Path 'bin')) + $prefix
    }
    $env:Path = ($prefix -join ';') + ';' + $env:Path
}

# Writes sdk.dir to local.properties (untracked) unless it already names this SDK.
function Set-LocalPropertiesSdk([string]$Sdk) {
    $current = Read-LocalPropertiesSdk
    if ($current -and ((Resolve-Path -LiteralPath $current -ErrorAction SilentlyContinue).Path -eq $Sdk)) { return }
    $file = Join-Path $script:RepoRoot 'local.properties'
    $escaped = $Sdk -replace '\\', '\\' -replace ':', '\:'
    $lines = @()
    if (Test-Path -LiteralPath $file) {
        $lines = @([System.IO.File]::ReadAllLines($file) | Where-Object { $_ -notmatch '^sdk\.dir=' })
    } else {
        $lines = @('# Machine-specific; not tracked by Git. Written by scripts/setup-android.ps1.')
    }
    $lines += "sdk.dir=$escaped"
    [System.IO.File]::WriteAllLines($file, [string[]]$lines, (New-Object System.Text.UTF8Encoding($false)))
}

# ---------------------------------------------------------------------------
# Host, system images and AVDs
# ---------------------------------------------------------------------------

function Get-HostAbi {
    $arch = [System.Runtime.InteropServices.RuntimeInformation]::OSArchitecture.ToString()
    if ($arch -eq 'Arm64') { return 'arm64-v8a' }
    return 'x86_64'
}

function Test-AbiRunsOnHost([string]$Abi, [string]$HostAbi) {
    if ($HostAbi -eq 'x86_64') { return $Abi -in @('x86_64', 'x86') }
    return $Abi -eq 'arm64-v8a'
}

function Get-AvdHome {
    if ($env:ANDROID_AVD_HOME) { return $env:ANDROID_AVD_HOME }
    if ($env:ANDROID_USER_HOME) { return Join-Path $env:ANDROID_USER_HOME 'avd' }
    if ($env:ANDROID_SDK_HOME) { return Join-Path $env:ANDROID_SDK_HOME '.android\avd' }
    return Join-Path $env:USERPROFILE '.android\avd'
}

function Read-IniFile([string]$Path) {
    $map = @{}
    if (Test-Path -LiteralPath $Path) {
        foreach ($line in [System.IO.File]::ReadAllLines($Path)) {
            $i = $line.IndexOf('=')
            if ($i -gt 0) { $map[$line.Substring(0, $i).Trim()] = $line.Substring($i + 1).Trim() }
        }
    }
    return $map
}

function Get-Avds([string]$Sdk) {
    $home_ = Get-AvdHome
    if (-not (Test-Path -LiteralPath $home_)) { return }
    foreach ($ini in Get-ChildItem -LiteralPath $home_ -Filter '*.ini' -File) {
        $top = Read-IniFile $ini.FullName
        $dir = $top['path']
        if (-not $dir -or -not (Test-Path -LiteralPath $dir)) { $dir = Join-Path $home_ ($ini.BaseName + '.avd') }
        $cfg = Read-IniFile (Join-Path $dir 'config.ini')
        $sysdir = '' + $cfg['image.sysdir.1']
        $api = $null
        $m = [regex]::Match($sysdir + ' ' + $top['target'], 'android-([0-9]+)')
        if ($m.Success) { $api = [int]$m.Groups[1].Value }
        $imageOk = $sysdir -and $Sdk -and (Test-Path -LiteralPath (Join-Path $Sdk $sysdir))
        [pscustomobject]@{
            Name     = $ini.BaseName
            Dir      = $dir
            Api      = $api
            Abi      = '' + $cfg['abi.type']
            Tag      = '' + $cfg['tag.id']
            ImageOk  = [bool]$imageOk
            AudioIn  = '' + $cfg['hw.audioInput']
        }
    }
}

function Test-AvdSuitable($Avd, $Req, [string]$HostAbi) {
    return $Avd.ImageOk -and $Avd.Api -and $Avd.Api -ge $Req.MinSdk -and (Test-AbiRunsOnHost $Avd.Abi $HostAbi)
}

# ---------------------------------------------------------------------------
# Devices
# ---------------------------------------------------------------------------

function Get-AdbDevices([string]$Adb) {
    $r = Invoke-Native $Adb @('devices') -TimeoutSec 20
    foreach ($line in $r.Output) {
        $m = [regex]::Match($line, '^(\S+)\s+(device|offline|unauthorized|authorizing|recovery|sideload|bootloader)\b')
        if ($m.Success) {
            $serial = $m.Groups[1].Value
            $avd = $null
            if ($serial -like 'emulator-*' -and $m.Groups[2].Value -eq 'device') {
                $n = Invoke-Native $Adb @('-s', $serial, 'emu', 'avd', 'name') -TimeoutSec 10
                $first = $n.Output | Where-Object { $_ -and $_ -ne 'OK' } | Select-Object -First 1
                if ($first) { $avd = $first.Trim() }
            }
            [pscustomobject]@{ Serial = $serial; State = $m.Groups[2].Value; Avd = $avd; IsEmulator = $serial -like 'emulator-*' }
        }
    }
}

# Picks one connected device. Returns $null when nothing suitable is connected.
# With several devices and no -Serial/-Avd, a running $PreferredAvd is chosen, otherwise it stops.
function Select-Device([string]$Adb, [string]$Serial, [string]$Avd, [string]$PreferredAvd) {
    $devices = @(Get-AdbDevices $Adb)
    if ($Serial) {
        $d = $devices | Where-Object { $_.Serial -eq $Serial } | Select-Object -First 1
        if (-not $d) { Stop-WithError "Device '$Serial' is not connected." @("Connected: " + (($devices | ForEach-Object { "$($_.Serial) ($($_.State))" }) -join ', ')) }
        if ($d.State -ne 'device') { Stop-WithError "Device '$Serial' is '$($d.State)', not ready." @('Unlock it / accept the USB debugging prompt, or restart the emulator.') }
        return $d
    }
    $ready = @($devices | Where-Object { $_.State -eq 'device' })
    if ($Avd) { return $ready | Where-Object { $_.Avd -eq $Avd } | Select-Object -First 1 }
    if ($ready.Count -le 1) { return $ready | Select-Object -First 1 }
    $preferred = $ready | Where-Object { $PreferredAvd -and $_.Avd -eq $PreferredAvd } | Select-Object -First 1
    if ($preferred) { return $preferred }
    $list = $ready | ForEach-Object { "  -Serial $($_.Serial)" + $(if ($_.Avd) { "   (AVD $($_.Avd))" } else { '' }) }
    Stop-WithError 'Several devices are connected; choose one.' (@('Rerun with one of:') + $list)
}

function Wait-DeviceBoot([string]$Adb, [string]$Serial, [int]$TimeoutSec) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Invoke-Native $Adb @('-s', $Serial, 'shell', 'getprop', 'sys.boot_completed') -TimeoutSec 15
        if ($r.ExitCode -eq 0 -and ($r.Output -join '').Trim() -eq '1') { return $true }
        Start-Sleep -Seconds 3
    }
    return $false
}

function Get-LaunchActivity([string]$Adb, [string]$Serial, [string]$AppId) {
    $r = Invoke-Native $Adb @('-s', $Serial, 'shell', 'cmd', 'package', 'resolve-activity', '--brief', '-c', 'android.intent.category.LAUNCHER', $AppId)
    $component = $r.Output | Where-Object { $_ -like "$AppId/*" } | Select-Object -Last 1
    if (-not $component) { return $null }
    return $component.Trim()
}

function Test-AppInstalled([string]$Adb, [string]$Serial, [string]$AppId) {
    $r = Invoke-Native $Adb @('-s', $Serial, 'shell', 'pm', 'path', $AppId)
    return ($r.Output -join '') -match '^package:'
}
