[CmdletBinding()]
param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Java = $env:JAVA_HOME,
    [switch]$Fixture
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true

if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (!$Java) { $Java = Join-Path $env:LOCALAPPDATA 'Programs\Android Studio\jbr' }
$env:JAVA_HOME = $Java
$platform = Join-Path $Sdk 'platforms\android-36\android.jar'
$tools = Join-Path $Sdk 'build-tools\36.0.0'
$source = Join-Path $PSScriptRoot 'app\src\main'
$build = Join-Path $PSScriptRoot 'build\local'
$stage = Join-Path $build ([guid]::NewGuid().ToString('N'))
$classes = Join-Path $stage 'classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null

$assetPath = Join-Path $source 'assets'
$manifestSource = Join-Path $source 'AndroidManifest.xml'
$packageName = 'com.reddot.cataloglive'
$apkName = 'REDDOT-Catalog-Live.apk'
$extraFiles = @()
if ($Fixture) {
    $fixtureSource = Join-Path $PSScriptRoot 'fixtures\app'
    $manifestSource = Join-Path $fixtureSource 'AndroidManifest.xml'
    $packageName = 'com.reddot.catalogfixture'
    $apkName = 'REDDOT-Catalog-Fixtures.apk'
    $extraFiles = Get-ChildItem -LiteralPath (Join-Path $fixtureSource 'java') -Recurse -File -Filter '*.java'
    $assetPath = Join-Path $stage 'assets'
    Copy-Item -LiteralPath (Join-Path $source 'assets') -Destination $assetPath -Recurse
    Copy-Item -LiteralPath (Join-Path $fixtureSource 'assets\fixtures') -Destination $assetPath -Recurse
}
$manifest = Join-Path $stage 'AndroidManifest.xml'
$manifestText = Get-Content -LiteralPath $manifestSource -Raw
$manifestText.Replace('<manifest ', ('<manifest package="{0}" ' -f $packageName)) |
    Set-Content -LiteralPath $manifest -Encoding utf8

$resourceJava = Join-Path $stage 'generated-java'
New-Item -ItemType Directory -Path $resourceJava | Out-Null
$resources = Join-Path $stage 'resources.zip'
& (Join-Path $tools 'aapt2.exe') compile --dir (Join-Path $source 'res') -o $resources
$unsigned = Join-Path $stage 'base.apk'
$linkArguments = @(
    'link', '-I', $platform, '--manifest', $manifest, '--min-sdk-version', '24',
    '--target-sdk-version', '36', '--version-code', '5', '--version-name', '0.4.1',
    '--java', $resourceJava, '--custom-package', 'com.reddot.cataloglive',
    '-A', $assetPath, '-o', $unsigned, $resources
)
& (Join-Path $tools 'aapt2.exe') @linkArguments
$resourceClasses = Get-ChildItem -LiteralPath $resourceJava -Recurse -File -Filter '*.java'
$parser = Join-Path $PSScriptRoot 'app\libs\jsoup-1.24.1.jar'
$files = Get-ChildItem -LiteralPath (Join-Path $source 'java') -Recurse -File -Filter '*.java'
& (Join-Path $Java 'bin\javac.exe') --release 17 -encoding UTF-8 -classpath "$platform;$parser" -d $classes $files.FullName $extraFiles.FullName $resourceClasses.FullName
$classArchive = Join-Path $stage 'classes.jar'
& (Join-Path $Java 'bin\jar.exe') --create --file $classArchive -C $classes .
& (Join-Path $tools 'd8.bat') --lib $platform --min-api 24 --output $stage $classArchive $parser


$archive = [IO.Compression.ZipFile]::Open($unsigned, [IO.Compression.ZipArchiveMode]::Update)
try {
    # Windows AAPT2 writes backslashes for nested assets in this standalone build.
    $nestedAssets = @($archive.Entries | Where-Object { $_.FullName.Contains('\') })
    foreach ($entry in $nestedAssets) {
        $normalized = $archive.CreateEntry($entry.FullName.Replace('\', '/'))
        $normalized.LastWriteTime = $entry.LastWriteTime
        $originalStream = $entry.Open()
        $normalizedStream = $normalized.Open()
        try { $originalStream.CopyTo($normalizedStream) }
        finally {
            $originalStream.Dispose()
            $normalizedStream.Dispose()
        }
        $entry.Delete()
    }
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, (Join-Path $stage 'classes.dex'), 'classes.dex') | Out-Null
    $license = Join-Path $PSScriptRoot 'app\libs\jsoup-LICENSE.txt'
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $license, 'META-INF/NOTICE-jsoup.txt') | Out-Null
} finally {
    $archive.Dispose()
}

$aligned = Join-Path $stage 'aligned.apk'
& (Join-Path $tools 'zipalign.exe') -f -p 4 $unsigned $aligned
$debugKey = Join-Path $build 'demo-debug.jks'
if (!(Test-Path -LiteralPath $debugKey)) {
    $keyArguments = @(
        '-genkeypair', '-keystore', $debugKey, '-storepass', 'android', '-keypass', 'android',
        '-alias', 'androiddebugkey', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000',
        '-dname', 'CN=REDDOT Catalog Live Demo,O=Android Debug,C=US'
    )
    & (Join-Path $Java 'bin\keytool.exe') @keyArguments
}

$apk = Join-Path $build $apkName
$signArguments = @(
    'sign', '--ks', $debugKey, '--ks-pass', 'pass:android', '--key-pass', 'pass:android',
    '--ks-key-alias', 'androiddebugkey', '--out', $apk, $aligned
)
& (Join-Path $tools 'apksigner.bat') @signArguments
& (Join-Path $tools 'apksigner.bat') verify --verbose $apk
Get-Item -LiteralPath $apk


