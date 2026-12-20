# Run with Windows PowerShell 5.1 (System.Drawing on .NET Framework).
param(
    [Parameter(Mandatory=$true)][string]$FrontAtlas,
    [Parameter(Mandatory=$true)][string]$SideAtlas,
    [Parameter(Mandatory=$true)][string]$OutputDirectory
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
Add-Type -Path (Join-Path $PSScriptRoot 'VehicleAtlasBuilder.cs') -ReferencedAssemblies 'System.Drawing.dll','System.dll','System.Core.dll'
[VehicleAtlasBuilder]::Build((Resolve-Path -LiteralPath $FrontAtlas).Path, (Join-Path $OutputDirectory 'front'), $true)
[VehicleAtlasBuilder]::Build((Resolve-Path -LiteralPath $SideAtlas).Path, (Join-Path $OutputDirectory 'side'), $false)
