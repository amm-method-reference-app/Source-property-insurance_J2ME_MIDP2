@echo off
rem Drops every table of the demo database. You must type the phrase DELETE DEMO DATA when asked.
rem After a reset, run init-db.bat and seed-db.bat again. Stop the server first.
setlocal
call "%~dp0env.bat" || exit /b 1
cd /d "%PI_HOME%"
java -cp "%PI_CP%" com.amm.pi.server.tools.DemoTool reset "%PI_HOME%"
endlocal & exit /b %ERRORLEVEL%
