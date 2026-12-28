# Builds the debug APK. Run scripts/prepare.sh first (Git Bash) to gather assets.
$ErrorActionPreference = 'Continue'
$dev = if ($env:ANDROID_DEV) { $env:ANDROID_DEV } else { 'M:\AndroidDev' }
New-Item -ItemType Directory -Force "$dev\tmp" | Out-Null
# JDK 17 on Windows fails with "Unable to establish loopback connection" when the temp
# path for its AF_UNIX wakeup pipe is long; point it at a short folder.
$env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=$dev\tmp -Djava.io.tmpdir=$dev\tmp"
$env:JAVA_HOME = (Get-ChildItem "$dev\jdk-17*" -Directory | Select-Object -First 1).FullName
$env:GRADLE_USER_HOME = "$dev\gradle-home"
$env:ANDROID_HOME = "$dev\sdk"
# Releases are signed with ~\.android\debug.keystore. With this set (as for the emulator) Gradle would quietly make
# another key, and installed apps refuse updates signed with it.
Remove-Item Env:ANDROID_USER_HOME, Env:ANDROID_SDK_HOME, Env:ANDROID_PREFS_ROOT -ErrorAction SilentlyContinue
Set-Location (Split-Path $PSScriptRoot -Parent)
& .\gradlew.bat $(if ($args.Count -gt 0) { $args } else { "assembleDebug" }) --console=plain
exit $LASTEXITCODE
