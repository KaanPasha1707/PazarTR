# Builds the portable package PazarTR.zip (what we send to the instructor).
#
# Usage (PowerShell, from anywhere):
#   powershell -ExecutionPolicy Bypass -File scripts\paketle.ps1               # build + run all tests + zip
#   powershell -ExecutionPolicy Bypass -File scripts\paketle.ps1 -SkipTests    # faster, no tests
#
# Needs: JDK 21 + Maven (set $env:JAVA_HOME or have them on PATH). Output: dist\PazarTR.zip
# The zip contains PazarTR.jar (app + built-in PostgreSQL 16 + schema + demo data), the start
# scripts, the instructor guide (KILAVUZ.html/.pdf), the report and the full source code.
param(
    [switch]$SkipTests,
    [string]$Out = ""
)
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
if (-not $Out) { $Out = Join-Path $Root "dist" }
$Stage = Join-Path $Out "PazarTR"
$utf8 = New-Object Text.UTF8Encoding($false)

function Copy-Tree([string]$from, [string]$to, [string[]]$skipDirs) {
    New-Item -ItemType Directory -Force $to | Out-Null
    Get-ChildItem -LiteralPath $from -Force | ForEach-Object {
        if ($_.PSIsContainer) {
            if ($skipDirs -notcontains $_.Name -and -not $_.Name.StartsWith(".")) { Copy-Tree $_.FullName (Join-Path $to $_.Name) $skipDirs }
        } elseif ($_.Extension -ne ".pyc") {
            Copy-Item -LiteralPath $_.FullName -Destination (Join-Path $to $_.Name)
        }
    }
}

function Set-LineEndings([string]$path, [string]$eol) {
    $text = [IO.File]::ReadAllText($path) -replace "`r`n", "`n"
    if ($eol -eq "`r`n") { $text = $text -replace "`n", "`r`n" }
    [IO.File]::WriteAllText($path, $text, $utf8)
}

Write-Host "== 1/4 Maven build $(if ($SkipTests) { '(tests skipped)' } else { '+ all tests' })"
Push-Location (Join-Path $Root "app")
try {
    $mvnArgs = @("-q", "clean", "package")
    if ($SkipTests) { $mvnArgs += "-DskipTests" }
    & mvn @mvnArgs
    if ($LASTEXITCODE -ne 0) { throw "Maven build failed" }
} finally { Pop-Location }

Write-Host "== 2/4 staging $Stage"
if (Test-Path $Stage) { Remove-Item -Recurse -Force $Stage }
New-Item -ItemType Directory -Force (Join-Path $Stage "lib"), (Join-Path $Stage "rapor") | Out-Null
$target = Join-Path $Root "app\target"
Copy-Item (Join-Path $target "pazartr.jar") (Join-Path $Stage "PazarTR.jar")
Copy-Item (Join-Path $target "pazartr-tests.jar") (Join-Path $Stage "lib\pazartr-tests.jar")
Copy-Item (Join-Path $target "test-lib\junit-console.jar") (Join-Path $Stage "lib\junit-console.jar")
Copy-Item (Join-Path $Root "docs\PazarTR_Ara_Rapor.pdf") (Join-Path $Stage "rapor\PazarTR_Ara_Rapor.pdf")
Copy-Item (Join-Path $Root "docs\PazarTR_Son_Rapor.pdf") (Join-Path $Stage "rapor\PazarTR_Son_Rapor.pdf")
foreach ($f in Get-ChildItem (Join-Path $Root "packaging") -File) {
    Copy-Item $f.FullName (Join-Path $Stage $f.Name)
    $dest = Join-Path $Stage $f.Name
    if ($f.Extension -eq ".bat" -or $f.Extension -eq ".txt") { Set-LineEndings $dest "`r`n" }
    if ($f.Extension -eq ".sh") { Set-LineEndings $dest "`n" }
}
Copy-Tree $Root (Join-Path $Stage "kaynak-kod") @("target", "dist", "__pycache__", "analytics", "son-rapor-kaynak")
# internal team notes that are not part of the submission
foreach ($f in @("docs\SEED_DATA_REVIEW.md", ".env", "TESLIM_VE_DEMO_REHBERI.html")) {
    $p = Join-Path (Join-Path $Stage "kaynak-kod") $f
    if (Test-Path $p) { Remove-Item -Force $p }
}

Write-Host "== 3/4 KILAVUZ.pdf (from KILAVUZ.html, if Edge or Chrome is installed)"
$browser = @("${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
             "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe",
             "$env:ProgramFiles\Google\Chrome\Application\chrome.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
if ($browser) {
    $html = (Join-Path $Stage "KILAVUZ.html")
    $pdf = (Join-Path $Stage "KILAVUZ.pdf")
    $p = Start-Process -FilePath $browser -PassThru -Wait -WindowStyle Hidden -ArgumentList @(
        "--headless=new", "--disable-gpu", "--no-pdf-header-footer", "--user-data-dir=$env:TEMP\pazartr-pdf",
        "--print-to-pdf=`"$pdf`"", "`"file:///$($html -replace '\\','/')`"")
    if (Test-Path $pdf) { Write-Host "   KILAVUZ.pdf ok" } else { Write-Host "   (PDF could not be made; KILAVUZ.html is enough)" }
} else { Write-Host "   (no Edge/Chrome: skipped)" }

Write-Host "== 4/4 zip"
$zip = Join-Path $Out "PazarTR.zip"
if (Test-Path $zip) { Remove-Item -Force $zip }
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
# Entry names must use "/" (Windows PowerShell's CreateFromDirectory writes "\", which Linux tools
# turn into file names containing backslashes).
$fs = [IO.File]::Open($zip, [IO.FileMode]::Create)
$za = New-Object IO.Compression.ZipArchive($fs, [IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($f in Get-ChildItem $Stage -Recurse -File) {
        $rel = "PazarTR/" + $f.FullName.Substring($Stage.Length + 1).Replace('\', '/')
        [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($za, $f.FullName, $rel,
            [IO.Compression.CompressionLevel]::Optimal)
    }
} finally {
    $za.Dispose()
    $fs.Dispose()
}
"{0}  ({1:N1} MB)" -f $zip, ((Get-Item $zip).Length / 1MB)
