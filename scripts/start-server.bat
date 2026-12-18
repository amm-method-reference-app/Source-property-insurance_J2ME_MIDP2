@echo off
rem Starts the application server in this console (stop with Ctrl+C, or run stop-server.bat from another console).
rem Listens on loopback only (config\server.properties). Needs init-db.bat and seed-db.bat to have been run.
setlocal
call "%~dp0env.bat" || exit /b 1
cd /d "%PI_HOME%"
java -cp "%PI_CP%" com.amm.pi.server.web.Main "%PI_HOME%"
endlocal & exit /b %ERRORLEVEL%
