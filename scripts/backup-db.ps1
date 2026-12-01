param(
    [string]$ContainerName = "registrar-postgres",
    [string]$BackupDir = "$PSScriptRoot\..\backups",
    [int]$RetentionDays = 30
)

$ErrorActionPreference = "Stop"

$envFile = "$PSScriptRoot\..\.env"
$dbName = "registrar_db"
$dbUser = "postgres"

if (Test-Path $envFile) {
    Get-Content $envFile | ForEach-Object {
        if ($_ -match '^\s*POSTGRES_DB\s*=\s*(.+)$') { $dbName = $matches[1].Trim() }
        if ($_ -match '^\s*DB_USERNAME\s*=\s*(.+)$') { $dbUser = $matches[1].Trim() }
    }
}

New-Item -ItemType Directory -Force -Path $BackupDir | Out-Null
$timestamp = Get-Date -Format "yyyyMMdd_HHmmss"
$targetFile = Join-Path $BackupDir "${dbName}_${timestamp}.sql"
$containerTmp = "/tmp/${dbName}_${timestamp}.sql"

Write-Host "Creating PostgreSQL backup for '$dbName' from container '$ContainerName'..." -ForegroundColor Cyan
docker exec $ContainerName pg_dump -U $dbUser -d $dbName --clean --if-exists -f $containerTmp
if ($LASTEXITCODE -ne 0) { throw "pg_dump failed inside container '$ContainerName'." }

docker cp "${ContainerName}:${containerTmp}" $targetFile
docker exec $ContainerName rm -f $containerTmp

Get-ChildItem -Path $BackupDir -Filter "*.sql" |
    Where-Object { $_.LastWriteTime -lt (Get-Date).AddDays(-$RetentionDays) } |
    Remove-Item -Force

Write-Host "Backup saved successfully: $targetFile" -ForegroundColor Green

