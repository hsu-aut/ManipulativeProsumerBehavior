$ErrorActionPreference = 'Stop'
$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$BuildRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("lem-market-simulation-robust-{0}" -f $PID)
$BuildDir = Join-Path $BuildRoot 'classes'
$SourcesFile = Join-Path $BuildRoot 'sources.txt'
$ExitCode = 0

try {
    New-Item -ItemType Directory -Force -Path $BuildDir | Out-Null
    $SourceLines = Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'src\main\java') -Recurse -Filter '*.java' |
        Sort-Object FullName |
        ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' }
    [System.IO.File]::WriteAllLines(
        $SourcesFile,
        [string[]]$SourceLines,
        [System.Text.UTF8Encoding]::new($false)
    )

    javac -encoding UTF-8 --release 21 -d $BuildDir "@$SourcesFile"
    $ExitCode = $LASTEXITCODE
    if ($ExitCode -eq 0) {
        $JavaArgs = @('--data', (Join-Path $ProjectRoot 'data'))
        if (-not ($args -contains '--output')) {
            $JavaArgs += @('--output', (Join-Path $ProjectRoot 'output'))
        }
        $JavaArgs += $args
        java -cp $BuildDir lem.Main @JavaArgs
        $ExitCode = $LASTEXITCODE
    }
} finally {
    if (Test-Path -LiteralPath $BuildRoot) {
        Remove-Item -LiteralPath $BuildRoot -Recurse -Force
    }
}

exit $ExitCode
