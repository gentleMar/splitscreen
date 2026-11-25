param(
    [string]$MinecraftRoot = (Join-Path $PSScriptRoot '../.minecraft'),
    [string]$VersionProfile = '1.21.1-NeoForge'
)

$ErrorActionPreference = 'Stop'
$version = $VersionProfile
$minecraft = (Resolve-Path -LiteralPath $MinecraftRoot).Path.Replace('\', '/')
$profile = Get-Content -Raw -LiteralPath "$minecraft/versions/$version/$version.json" | ConvertFrom-Json
$game = (New-Item -ItemType Directory -Path (Join-Path $PSScriptRoot 'build/playtest') -Force).FullName.Replace('\', '/')
$artifact = & (Join-Path $PSScriptRoot 'build.ps1') -MinecraftRoot $minecraft -VersionProfile $version
$null = New-Item -ItemType Directory -Path "$game/mods", "$game/natives" -Force

foreach ($mod in @('controlify-3.0.1+lts+1.21.1-neoforge.jar', 'yet_another_config_lib_v3-3.8.2+1.21.1-neoforge.jar')) {
    Copy-Item -LiteralPath "$minecraft/versions/$version/mods/$mod" -Destination "$game/mods" -Force
}
Copy-Item -LiteralPath $artifact -Destination "$game/mods" -Force

$classpath = @(foreach ($library in $profile.libraries) {
    $allow = $null -eq $library.rules
    foreach ($rule in $library.rules) {
        if ((-not $rule.os.name -or $rule.os.name -in @('windows', 'universal')) -and -not $rule.os.arch) {
            $allow = $rule.action -eq 'allow'
        }
    }
    if ($allow -and $library.downloads.artifact.path) {
        "$minecraft/libraries/$($library.downloads.artifact.path)"
    }
}) + @("$minecraft/versions/$version/$version.jar")

$variables = @{
    natives_directory = "$game/natives"
    launcher_name = 'splitscreen-playtest'
    launcher_version = '0.1.0'
    classpath = $classpath -join ';'
    classpath_separator = ';'
    library_directory = "$minecraft/libraries"
    version_name = $version
    primary_jar_name = "$version.jar"
    auth_player_name = 'SplitTestHost'
    game_directory = $game
    assets_root = "$minecraft/assets"
    assets_index_name = $profile.assetIndex.id
    auth_uuid = '31f7dc8c-5ac5-382c-8ac3-1d49526eadd5'
    auth_access_token = '0'
    clientid = '0'
    auth_xuid = '0'
    user_type = 'legacy'
    version_type = 'release'
}

$arguments = @('-Xms512m', '-Xmx3G', '-Dsplitscreen.guestHeap=2G')
$arguments += @($profile.arguments.jvm | Where-Object { $_ -is [string] })
$arguments += @($profile.mainClass) + @($profile.arguments.game | Where-Object { $_ -is [string] })
$quoted = $arguments | ForEach-Object {
    '"' + [regex]::Replace($_, '\$\{([^}]+)\}', { param($match) $variables[$match.Groups[1].Value] }) + '"'
}
$argFile = Join-Path $game 'launch.args'
[IO.File]::WriteAllLines($argFile, [string[]]$quoted, [Text.UTF8Encoding]::new($false))
Push-Location $game
try {
    & java "@$argFile"
    if ($LASTEXITCODE -ne 0) { throw "Minecraft exited with code $LASTEXITCODE" }
} finally {
    Pop-Location
}
