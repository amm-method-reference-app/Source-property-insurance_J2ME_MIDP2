@echo off
rem Loads the synthetic demo history through the real services (takes a few seconds to a minute).
rem Refuses a non-demo or non-empty database. Demo sign-ins are written to data\demo-credentials.txt (never commit it).
setlocal
call "%~dp0env.bat" || exit /b 1
cd /d "%PI_HOME%"
java -cp "%PI_CP%" com.amm.pi.server.tools.DemoTool seed "%PI_HOME%"
endlocal & exit /b %ERRORLEVEL%
