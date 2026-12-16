$ErrorActionPreference = 'Stop'
$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$BuildRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("lem-market-simulation-robust-{0}" -f $PID)
$BuildDir = Join-Path $BuildRoot 'test-classes'
$SourcesFile = Join-Path $BuildRoot 'test-sources.txt'
$ExitCode = 0

try {
    Push-Location -LiteralPath $ProjectRoot
    New-Item -ItemType Directory -Force -Path $BuildDir | Out-Null
    $SourceLines = Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'src') -Recurse -Filter '*.java' |
        Sort-Object FullName |
        ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' }
    [System.IO.File]::WriteAllLines(
        $SourcesFile,
        [string[]]$SourceLines,
        [System.Text.UTF8Encoding]::new($false)
    )

    javac -Xlint:all -Werror -encoding UTF-8 --release 21 -d $BuildDir "@$SourcesFile"
    $ExitCode = $LASTEXITCODE
    if ($ExitCode -eq 0) {
        java -ea -cp $BuildDir lem.data.RegressionChecks (Join-Path $ProjectRoot 'data')
        $ExitCode = $LASTEXITCODE
    }
} finally {
    Pop-Location
    if (Test-Path -LiteralPath $BuildRoot) {
        Remove-Item -LiteralPath $BuildRoot -Recurse -Force
    }
}

exit $ExitCode
