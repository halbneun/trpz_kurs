[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Backup','Restore')][string]$Action,
    [Parameter(Mandatory)][string]$Archive,
    [string]$DataRoot = (Join-Path $PSScriptRoot '.local')
)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root=[IO.Path]::GetFullPath($DataRoot)
$file=[IO.Path]::GetFullPath($Archive)
if ($file.StartsWith($root.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase)) {
    throw 'Keep the archive outside the data directory.'
}
function Test-Layout([string]$folder) {
    foreach ($db in 'ledger','exchange') {
        if (-not (Test-Path "$folder/$db/PG_VERSION") -or -not (Test-Path "$folder/$db.key")) {
            throw "Missing PostgreSQL data or key for $db."
        }
        if (Test-Path "$folder/$db/postmaster.pid") {throw "Stop $db before copying."}
    }
}
if($Action -eq 'Restore'){
    if(Test-Path -LiteralPath $root){ throw 'Choose a new data directory for restoration.' }
    $temp=$root+'.restore-'+[guid]::NewGuid().ToString('N')
    [IO.Compression.ZipFile]::ExtractToDirectory($file,$temp)
    Test-Layout $temp
    [IO.Directory]::Move($temp,$root)
    Write-Output "Restored to $root"
} else {
    if(Test-Path -LiteralPath $file){ throw 'Choose a new archive name.' }
    $mutex=[IO.File]::Open("$root/.run.lock",'OpenOrCreate','ReadWrite','None')
    try {
        Test-Layout $root
        $temp=$file+'.partial-'+[guid]::NewGuid().ToString('N')
        $zip=[IO.Compression.ZipFile]::Open($temp,'Create')
        try {
            foreach($db in 'ledger','exchange'){
                [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,"$root/$db.key","$db.key")
                foreach($item in (Get-ChildItem "$root/$db" -Recurse -Force)){
                    $name=$item.FullName.Substring($root.Length+1).Replace('\','/')
                    if($item.PSIsContainer){[void]$zip.CreateEntry($name+'/')}
                    else{[void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$item.FullName,$name)}
                }
            }
        } finally {$zip.Dispose()}
        [IO.File]::Move($temp,$file)
        Write-Output "Saved to $file"
    } finally {$mutex.Dispose()}
}
