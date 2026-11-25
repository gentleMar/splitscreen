param(
    [string]$MinecraftRoot = (Join-Path $PSScriptRoot '../.minecraft'),
    [string]$VersionProfile = '1.21.1-NeoForge',
    [switch]$Install
)

$ErrorActionPreference = 'Stop'
$project = $PSScriptRoot
$minecraft = (Resolve-Path -LiteralPath $MinecraftRoot).Path
$version = $VersionProfile
$instance = Join-Path $minecraft "versions/$version"
$libraries = Join-Path $minecraft 'libraries'
$profile = Get-Content -LiteralPath (Join-Path $instance "$version.json") -Raw | ConvertFrom-Json
$output = Join-Path $project 'build'
$classes = Join-Path $output ('compile-' + [guid]::NewGuid().ToString('N'))
$artifact = Join-Path $output 'splitscreen-0.1.0.jar'

$controlify = Get-Item -LiteralPath (Join-Path $instance 'mods/controlify-3.0.1+lts+1.21.1-neoforge.jar')
$neoForgeJars = Get-ChildItem -LiteralPath (Join-Path $libraries 'net/neoforged/neoforge/21.1.265') -Filter '*.jar'
$minecraftJar = Join-Path $libraries 'net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar'
$classpath = @($neoForgeJars.FullName) + @($minecraftJar, $controlify.FullName)
$classpath += @($profile.libraries | ForEach-Object {
    if ($_.downloads.artifact.path) {
        $library = Join-Path $libraries $_.downloads.artifact.path
        if (Test-Path -LiteralPath $library -PathType Leaf) { $library }
    }
})
$sources = Get-ChildItem -LiteralPath (Join-Path $project 'src/main/java') -Recurse -Filter '*.java' -File

New-Item -ItemType Directory -Path $classes -Force | Out-Null
$javacArgs = @('--release', '21', '-proc:none', '-encoding', 'UTF-8', '-d', $classes, '-classpath', ($classpath -join ';')) + @($sources.FullName)
$javacArgs = $javacArgs | ForEach-Object { '"' + ($_ -replace '\\', '/' -replace '"', '\"') + '"' }
$argFile = Join-Path $classes 'javac.args'
[IO.File]::WriteAllLines($argFile, $javacArgs, [Text.UTF8Encoding]::new($false))
try {
    & javac "@$argFile"
    if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
    Remove-Item -LiteralPath $argFile
    & jar --create --file $artifact -C $classes . -C (Join-Path $project 'src/main/resources') .
    if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
    if ($Install) {
        Copy-Item -LiteralPath $artifact -Destination (Join-Path $instance 'mods') -Force
    }
    Write-Output $artifact
} finally {
    $resolvedClasses = (Resolve-Path -LiteralPath $classes).Path
    if ($resolvedClasses.StartsWith($output + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $resolvedClasses -Recurse -Force
    }
}
