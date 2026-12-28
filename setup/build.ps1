# Builds the new home screen and the phone remote on this laptop. Never contacts the TV.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$here = $PSScriptRoot
$result = Join-Path $here 'build-result.txt'
$log = Join-Path $here 'build-log.txt'
function Save-Result([string]$text) { [IO.File]::WriteAllText($result, "$(Get-Date -Format s)`n$text`n") }
Save-Result 'started'
[IO.File]::WriteAllText($log, '')
try {
    function Find-Jdk {
        Get-ChildItem 'C:\Program Files\Microsoft', 'C:\Program Files\Eclipse Adoptium', 'C:\Program Files\Java' -Directory -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -match '^jdk-?17' -and (Test-Path "$($_.FullName)\bin\jlink.exe") } |
            Select-Object -First 1 -ExpandProperty FullName
    }
    $jdk = Find-Jdk
    if (-not $jdk) {
        Write-Host "`n[1/3] Installing Microsoft's Java 17 (Windows will ask for permission) ..."
        winget install --id Microsoft.OpenJDK.17 -e --source winget
        $jdk = Find-Jdk
        if (-not $jdk) { throw 'Java 17 did not install.' }
    }
    Write-Host "[1/3] Java: $jdk"
    $env:JAVA_HOME = $jdk

    $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
    $env:ANDROID_HOME = $sdk
    if (-not ((Test-Path "$sdk\platforms\android-34\android.jar") -and (Test-Path "$sdk\build-tools\34.0.0\d8.bat"))) {
        $mgr = "$sdk\cmdline-tools\latest\bin\sdkmanager.bat"
        if (-not (Test-Path $mgr)) {
            Write-Host "`n[2/3] Downloading Google's Android command line tools (about 150 MB) ..."
            $tmp = Join-Path $env:TEMP ('cmdline-' + [guid]::NewGuid().ToString('N'))
            New-Item -ItemType Directory $tmp | Out-Null
            Invoke-WebRequest -UseBasicParsing 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' -OutFile "$tmp\t.zip"
            Expand-Archive "$tmp\t.zip" "$tmp\x"
            New-Item -ItemType Directory -Force "$sdk\cmdline-tools" | Out-Null
            Move-Item "$tmp\x\cmdline-tools" "$sdk\cmdline-tools\latest"
        }
        Write-Host "`n[2/3] Getting the Android build parts. Google shows its licence: read it, then type y and press Enter to accept.`n"
        & $mgr "--sdk_root=$sdk" '"platforms;android-34"' '"build-tools;34.0.0"'
        if (-not (Test-Path "$sdk\platforms\android-34\android.jar")) { throw 'The Android build parts did not install (was the licence accepted?).' }
    }
    Write-Host "[2/3] Android SDK: $sdk"

    $docs = Join-Path $env:USERPROFILE 'Documents'
    $made = @()
    foreach ($app in @(@{ Name = 'home screen'; Dir = "$docs\cleanyourtv\launcher" }, @{ Name = 'phone remote'; Dir = "$docs\tv-remote" })) {
        Write-Host "`n[3/3] Building the $($app.Name). The first time takes several minutes ..."
        Set-Location -LiteralPath $app.Dir
        [IO.File]::WriteAllText("$($app.Dir)\local.properties", "sdk.dir=$($sdk -replace '\\', '\\')`n")
        $ErrorActionPreference = 'Continue'
        & .\gradlew.bat assembleRelease --console=plain 2>&1 | ForEach-Object { "$_" } | Tee-Object -FilePath $log -Append
        $code = $LASTEXITCODE
        $ErrorActionPreference = 'Stop'
        $apk = Get-Item 'app\build\outputs\apk\release\app-release.apk' -ErrorAction SilentlyContinue
        if ($code -ne 0 -or -not $apk) { throw "The $($app.Name) didn't build (exit $code)." }
        $made += "$($apk.FullName)`n$($apk.Length) bytes`n$((Get-FileHash $apk.FullName -Algorithm SHA256).Hash)"
    }
    Save-Result "OK`n$($made -join "`n")"
    Write-Host "`nBoth are built. Nothing on the TV changed yet. Next: 4-INSTALL."
} catch {
    Save-Result "FAILED: $($_.Exception.Message)"
    Write-Host "`nIt stopped: $($_.Exception.Message)`nNothing on the TV changed. The reason is saved."
    exit 1
}
