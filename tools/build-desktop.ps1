$ErrorActionPreference = "Stop"

$arch = $env:PROCESSOR_ARCHITECTURE
$platform = if ($arch -eq "AMD64") { "x64" } else { $arch }

dotnet build "$PSScriptRoot\..\apps\desktop\Audixa.Desktop.csproj" -c Debug -p:Platform=$platform
if ($LASTEXITCODE -ne 0) {
    throw "Desktop build failed (dotnet exit code $LASTEXITCODE)."
}
