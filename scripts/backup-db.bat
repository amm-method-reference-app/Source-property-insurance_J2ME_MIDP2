@echo off
rem Cold backup of the demo database: copies data\db to backups\db-<timestamp>. The server must be stopped first
rem (HSQLDB file mode is single-process). Restore by stopping the server and copying a backup folder back to data\db.
setlocal
call "%~dp0env.bat" || exit /b 1
cd /d "%PI_HOME%"
if exist data\db\pi.lck (
  echo The database lock file exists - stop the server before backing up.
  exit /b 1
)
for /f %%T in ('powershell -NoProfile -Command "Get-Date -Format yyyyMMdd-HHmmss"') do set STAMP=%%T
xcopy /E /I /Q data\db "backups\db-%STAMP%" >nul || exit /b 1
echo Backup written to backups\db-%STAMP%
endlocal
