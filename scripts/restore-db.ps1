param(
    [Parameter(Mandatory = $true)]
    [string]$BackupFile,
    [string]$ContainerName = "registrar-postgres",
    [switch]$Force
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $BackupFile)) {
    throw "Backup file not found: $BackupFile"
}

$envFile = "$PSScriptRoot\..\.env"
$dbName = "registrar_db"
$dbUser = "postgres"

if (Test-Path $envFile) {
    Get-Content $envFile | ForEach-Object {
        if ($_ -match '^\s*POSTGRES_DB\s*=\s*(.+)$') { $dbName = $matches[1].Trim() }
        if ($_ -match '^\s*DB_USERNAME\s*=\s*(.+)$') { $dbUser = $matches[1].Trim() }
    }
}

if (-not $Force) {
    $confirm = Read-Host "This will overwrite database '$dbName' from '$BackupFile'. Type YES to continue"
    if ($confirm -ne "YES") {
        Write-Host "Restore cancelled." -ForegroundColor Yellow
        exit 0
    }
}

$containerTmp = "/tmp/hsis_restore.sql"
Write-Host "Restoring '$BackupFile' into '$dbName'..." -ForegroundColor Cyan

docker cp $BackupFile "${ContainerName}:${containerTmp}"
docker exec $ContainerName psql -v ON_ERROR_STOP=1 -U $dbUser -d $dbName -f $containerTmp
$exitCode = $LASTEXITCODE
docker exec $ContainerName rm -f $containerTmp

if ($exitCode -ne 0) {
    throw "Database restore failed with exit code $exitCode."
}

Write-Host "Database '$dbName' restored successfully." -ForegroundColor Green