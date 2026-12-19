# Local, isolated Android 15 emulator for the editor. Leaves the SDK emulator untouched.
param([string]$Sdk = $env:ANDROID_HOME, [int]$Port = 5566, [switch]$Install)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Split-Path (Split-Path (Get-Command adb.exe).Source) }
$root = Split-Path $PSScriptRoot
$build = Join-Path $root 'app\build'
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$serial = "emulator-$Port"
$name = 'Anatej35'
$env:ANDROID_HOME = $Sdk
$env:ANDROID_SDK_ROOT = $Sdk
$env:ANDROID_AVD_HOME = Join-Path $build 'test-avd'
$dir = Join-Path $env:ANDROID_AVD_HOME "$name.avd"
$emulator = Join-Path $build 'android35\emulator\emulator.exe'
if ((& $adb devices) -match "^$serial\s") {
    if ((& $adb -s $serial get-state) -ne 'device' -or
        @(& $adb -s $serial emu avd name)[0].Trim() -ne $name) {
        throw "$serial is already in use. Choose another even port."
    }
} else {
    $system = 'system-images\android-35\google_apis\x86_64'
    if (!(Test-Path "$Sdk\$system\system.img")) {
        & "$Sdk\cmdline-tools\latest\bin\android.exe" sdk install 'system-images;android-35;google_apis;x86_64'
        if (!(Test-Path "$Sdk\$system\system.img")) { throw 'API 35 image unavailable.' }
    }
    New-Item -ItemType Directory -Force $dir | Out-Null
    if (!(Test-Path $emulator)) {
        $zip = Join-Path $build 'emu35.zip'
        Invoke-WebRequest 'https://dl.google.com/android/repository/emulator-windows_x64-13610412.zip' -OutFile $zip
        if ((Get-FileHash $zip).Hash -ne '0865071aecf3d90a5b967cb6cb0cd48bea0a58a26ef4953b32037671c129b7e9') {
            throw 'Unexpected emulator archive checksum.'
        }
        [IO.Compression.ZipFile]::ExtractToDirectory($zip, "$build\android35")
    }
    Set-Content "$env:ANDROID_AVD_HOME\$name.ini" "avd.ini.encoding=UTF-8`npath=$dir`ntarget=android-35" -Encoding ascii
    if (!(Test-Path "$dir\config.ini")) {
        Set-Content "$dir\config.ini" @'
avd.ini.encoding=UTF-8
abi.type=x86_64
avd.ini.displayname=Anatej 35
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.ramSize=1536
hw.lcd.width=720
hw.lcd.height=1600
hw.lcd.density=300
hw.keyboard=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader
hw.camera.back=none
hw.camera.front=none
disk.dataPartition.size=4G
image.sysdir.1=system-images\android-35\google_apis\x86_64\
tag.id=google_apis
tag.display=Google APIs
'@ -Encoding ascii
    }
    $options = "-avd $name -port $Port -no-window -no-snapshot -no-audio -no-boot-anim -gpu swiftshader_indirect -memory 2048 -feature -Vulkan,-QuickbootFileBacked"
    $process = Start-Process -FilePath $emulator -ArgumentList $options -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput "$build\qa$Port.log" -RedirectStandardError "$build\qa$Port-err.log"
    $deadline = (Get-Date).AddMinutes(4)
    do {
        if ($process.HasExited -or (Get-Date) -gt $deadline) { throw "Emulator failed to boot. See $build\qa$Port.log" }
        Start-Sleep -Seconds 2
    } until (((& $adb devices) -match "^$serial\s+device") -and ((& $adb -s $serial shell getprop sys.boot_completed) -eq '1'))
}
if ($Install) {
    & $adb -s $serial install -r "$build\outputs\apk\debug\app-arm64-v8a-debug.apk"
    if ($LASTEXITCODE) { throw 'Build :app:assembleDebug before installing.' }
    & $adb -s $serial shell am start -W -n com.anatej.photo/.MainActivity
}
Write-Output "$serial ready. Stop with adb -s $serial emu kill"
