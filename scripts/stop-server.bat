@echo off
rem Asks the running server to stop by creating its stop file (server.stop.file, default data\stop.signal).
rem The server polls for the file, shuts down the scheduler, the HTTP gateway and the database, then deletes it.
rem This never kills a process: only the server that is watching this folder reacts.
setlocal
call "%~dp0env.bat" || exit /b 1
if not exist "%PI_HOME%\data" mkdir "%PI_HOME%\data"
echo stop> "%PI_HOME%\data\stop.signal"
echo Stop requested. The server console should report "shutting down" within a second or two.
endlocal
