param([string]$PostgresBin, [string]$OcrBin, [string]$Tessdata,
      [string]$DataRoot=(Join-Path $PSScriptRoot '.local'),
      [string]$BackupBin, [string]$BackupRoot=(Join-Path $PSScriptRoot '.backups'))
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not $env:JAVA_HOME) { throw 'Set JAVA_HOME to JDK 25 before starting.' }
$java = Join-Path $env:JAVA_HOME 'bin/java.exe'
$env:Path = "$(Join-Path $env:JAVA_HOME 'bin');$env:Path"
if ($OcrBin) { $env:Path = "$OcrBin;$env:Path" }
if ($Tessdata) { $env:TESSDATA_PREFIX = $Tessdata }
mvn -B -ntp package
if ($LASTEXITCODE -ne 0) { throw 'Maven build failed.' }
$processes = @()
$startedDatabases = @()
$services = @('accounts','gateway','reports','exchange')
$dockerStarted = $false
try {
    if ($PostgresBin) {
        $root = [IO.Path]::GetFullPath($DataRoot)
        New-Item -ItemType Directory -Force $root | Out-Null
        $dataLock = [IO.File]::Open("$root/.run.lock",'OpenOrCreate','ReadWrite','None')
        $databases = @(@{Name='ledger';Port=55432})
        if (Test-Path 'exchange/pom.xml') { $databases += @{Name='exchange';Port=55433} }
        foreach ($item in $databases) {
            $name = $item.Name
            $dir = Join-Path $root $name
            $keyFile = Join-Path $root "$name.key"
            if (-not (Test-Path "$dir/PG_VERSION")) {
                $password = [guid]::NewGuid().ToString('N')
                [IO.File]::WriteAllText($keyFile,$password)
                & "$PostgresBin/initdb.exe" -D $dir -U $name "--pwfile=$keyFile" --auth=scram-sha-256 --locale=C -E UTF8
                if ($LASTEXITCODE -ne 0) {throw "Cannot initialise $name"}
            }
            $password = [IO.File]::ReadAllText($keyFile)
            $port = $item.Port
            & "$PostgresBin/pg_ctl.exe" -D $dir -l "$root/$name.log" -o "-h 127.0.0.1 -p $port" -w start
            if ($LASTEXITCODE -ne 0) {throw "Cannot start $name on $port. See $root/$name.log"}
            $startedDatabases += $dir
            [Environment]::SetEnvironmentVariable("${name}_URL".ToUpperInvariant(),"jdbc:postgresql://127.0.0.1:$port/postgres",'Process')
            [Environment]::SetEnvironmentVariable("${name}_PASSWORD".ToUpperInvariant(),$password,'Process')
            if ($name -eq 'exchange') {
                $env:EXTERNAL_URL="jdbc:postgresql://127.0.0.1:$port/postgres"
                $env:EXTERNAL_PASSWORD=$password
            }
        }
        if (Test-Path receipts/pom.xml) {
            if (-not (Get-Command tesseract -ErrorAction SilentlyContinue) -or -not (Get-Command pdftoppm -ErrorAction SilentlyContinue)) {throw 'Set OcrBin to a folder containing tesseract and pdftoppm.'}
            $env:SERVER_ADDRESS='127.0.0.1'
            $services += 'receipts'
        }
    } else {
        docker compose up -d --build
        if ($LASTEXITCODE -ne 0) { throw 'Docker Compose failed. Start Docker Desktop and retry.' }
        $dockerStarted = $true
    }
    foreach ($service in $services) {
        if (-not (Test-Path "$service/pom.xml")) { continue }
        $jar = (Get-ChildItem "$service/target/$service-*.jar" | Select-Object -First 1).FullName
        $processes += Start-Process $java -ArgumentList @('-jar', ('"' + $jar + '"')) -PassThru -WindowStyle Hidden -RedirectStandardOutput "$service/target/service.log" -RedirectStandardError "$service/target/service-error.log"
    }
    $addresses = @('http://127.0.0.1:8080/api/ledger/health','http://127.0.0.1:8082/health','http://127.0.0.1:8083/health','http://127.0.0.1:8084/health')
    $ready = $false
    for ($i = 0; $i -lt 60; $i++) {
        if ($processes | Where-Object HasExited) { throw 'A service stopped. See target/service.log in its module.' }
        try { foreach ($address in $addresses) {Invoke-RestMethod $address -TimeoutSec 2 | Out-Null}; $ready = $true; break } catch { Start-Sleep -Seconds 1 }
    }
    if (-not $ready) { throw 'Startup timed out. See accounts/target/service.log.' }
    if ($PostgresBin -and -not $BackupBin -and (Test-Path "$PostgresBin/pg_dump.exe")) {$BackupBin=$PostgresBin}
    if ($PostgresBin -and $BackupBin) {
        $backupJob=Start-Job -ArgumentList "$PSScriptRoot/live-copy.ps1",$BackupBin,$BackupRoot,$root -ScriptBlock {
            param($script,$bin,$dest,$data)
            New-Item -ItemType Directory -Force $dest | Out-Null
            while($true){
                $daily=Join-Path $dest (Get-Date -Format 'yyyy-MM-dd')
                if(-not (Test-Path $daily)){
                    try { & $script -Action Backup -BackupBin $bin -Snapshot $daily -DataRoot $data }
                    catch { Add-Content (Join-Path $dest 'backup-errors.log') "$(Get-Date -Format o) $($_.Exception.Message)" }
                }
                Start-Sleep -Seconds 300
            }
        }
    }
    mvn -f desktop/pom.xml javafx:run
    if ($LASTEXITCODE -ne 0) { throw "JavaFX завершився з кодом $LASTEXITCODE" }
} finally {
    if($backupJob){Stop-Job $backupJob; Remove-Job $backupJob}
    foreach ($process in $processes) { if (-not $process.HasExited) { $process.Kill(); $process.WaitForExit() } }
    if ($dockerStarted) { docker compose stop }
    foreach ($dir in $startedDatabases) { & "$PostgresBin/pg_ctl.exe" -D $dir -m fast -w stop }
    if($dataLock){$dataLock.Dispose()}
}
