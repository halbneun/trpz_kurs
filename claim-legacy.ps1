param([Parameter(Mandatory)][string]$OwnerEmail,[string]$DataRoot=(Join-Path $PSScriptRoot '.local'))
$ErrorActionPreference='Stop'
$driver=Get-ChildItem "$env:USERPROFILE/.m2/repository/org/postgresql/postgresql/*/postgresql-*.jar" | Where-Object Name -notmatch 'sources|javadoc' | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if(-not $driver){throw 'First build the project using Maven.'}
& "$env:JAVA_HOME/bin/java.exe" -cp $driver.FullName "$PSScriptRoot/tools/ClaimLegacy.java" $DataRoot $OwnerEmail
if($LASTEXITCODE -ne 0){throw 'Migration failed. Check the data directory, owner and possible duplicate account names.'}
