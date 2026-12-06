[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Backup','Restore')][string]$Action,
    [Parameter(Mandatory)][string]$BackupBin,
    [Parameter(Mandatory)][string]$Snapshot,
    [string]$DataRoot=(Join-Path $PSScriptRoot '.local'),
    [string]$PostgresBin,
    [int]$LedgerPort=55432, [int]$ExchangePort=55433
)
$ErrorActionPreference='Stop'
$folder=[IO.Path]::GetFullPath($Snapshot)
$root=[IO.Path]::GetFullPath($DataRoot)
$previousPassword=$env:PGPASSWORD
try {
  if($Action -eq 'Backup'){
    if(Test-Path -LiteralPath $folder){throw 'Choose a new snapshot name.'}
    $temp=$folder+'.partial-'+[guid]::NewGuid().ToString('N')
    New-Item -ItemType Directory -Path $temp -Force | Out-Null
    foreach($name in 'ledger','exchange'){
      $env:PGPASSWORD=[IO.File]::ReadAllText("$root/$name.key").Trim()
      $port=if($name -eq 'ledger'){$LedgerPort}else{$ExchangePort}
      & "$BackupBin/pg_dump.exe" -h 127.0.0.1 -p $port -U $name -d postgres -Fc -f "$temp/$name.dump"
      if($LASTEXITCODE -ne 0){throw "Could not back up $name"}
      & "$BackupBin/pg_restore.exe" -l "$temp/$name.dump" | Out-Null
      if($LASTEXITCODE -ne 0){throw "Unreadable dump for $name"}
      (Get-FileHash "$temp/$name.dump" -Algorithm SHA256).Hash | Set-Content "$temp/$name.sha256"
    }
    [IO.Directory]::Move($temp,$folder)
    Write-Output "Snapshot complete: $folder"
  } else {
    if(-not $PostgresBin){throw 'Set PostgresBin for restoration.'}
    if(Test-Path -LiteralPath $root){throw 'Restore to a new directory.'}
    foreach($name in 'ledger','exchange'){
      if((Get-FileHash "$folder/$name.dump" -Algorithm SHA256).Hash -ne (Get-Content "$folder/$name.sha256" -Raw).Trim()){throw "Checksum mismatch: $name"}
    }
    $staging=$root+'.restore-'+[guid]::NewGuid().ToString('N')
    New-Item -ItemType Directory -Path $staging | Out-Null
    foreach($name in 'ledger','exchange'){
      $dir="$staging/$name"
      $env:PGPASSWORD=[guid]::NewGuid().ToString('N')
      [IO.File]::WriteAllText("$staging/$name.key",$env:PGPASSWORD)
      & "$PostgresBin/initdb.exe" -D $dir -U $name "--pwfile=$staging/$name.key" --auth=scram-sha-256 --locale=C -E UTF8 | Out-Null
      if($LASTEXITCODE -ne 0){throw "initdb failed for $name"}
      $ctl=Start-Process "$PostgresBin/pg_ctl.exe" -ArgumentList @('-D',('"'+$dir+'"'),'-l',('"'+$staging+'/'+$name+'.log"'),'-o','"-h 127.0.0.1 -p 55591"','-w','start') -WindowStyle Hidden -PassThru
      if(-not $ctl.WaitForExit(60000) -or $ctl.ExitCode -ne 0){throw 'Cannot start the temporary restore database on port 55591'}
      try{
        if($name -eq 'ledger'){
          & "$BackupBin/psql.exe" -h 127.0.0.1 -p 55591 -U $name -d postgres -v ON_ERROR_STOP=1 -c 'CREATE ROLE finance_client NOLOGIN' | Out-Null
          if($LASTEXITCODE -ne 0){throw 'Cannot create application role'}
        }
        & "$BackupBin/pg_restore.exe" -h 127.0.0.1 -p 55591 -U $name -d postgres --exit-on-error --single-transaction --no-owner "$folder/$name.dump"
        if($LASTEXITCODE -ne 0){throw "Restore failed: $name"}
      } finally {
        & "$PostgresBin/pg_ctl.exe" -D $dir -m fast -w stop | Out-Null
        if($LASTEXITCODE -ne 0){throw 'Cannot stop the temporary instance'}
      }
    }
    [IO.Directory]::Move($staging,$root)
    Write-Output "Restored to $root"
  }
} finally {$env:PGPASSWORD=$previousPassword}
