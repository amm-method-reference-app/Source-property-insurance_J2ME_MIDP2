@echo off
rem Creates the local demo database (schema + reference data) and generates config\db.local.properties
rem with a random database password. Refuses to run if tables already exist. Build first (build.bat).
setlocal
call "%~dp0env.bat" || exit /b 1
cd /d "%PI_HOME%"
java -cp "%PI_CP%" com.amm.pi.server.tools.DemoTool init "%PI_HOME%"
endlocal & exit /b %ERRORLEVEL%
