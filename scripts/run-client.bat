@echo off
rem Opens the MIDlet in MicroEmulator 2.0.4 (a Java SE MIDP emulator; not a Sun WTK device skin).
rem Needs: build.bat jar-client, and the server running (start-server.bat). The MIDlet reaches the server at the
rem URL in the JAD (MIDlet property PI-Server-URL, default http://127.0.0.1:8085/pi).
setlocal
call "%~dp0env.bat" || exit /b 1
cd /d "%PI_HOME%"
if not exist build\dist\PropertyInsurance.jad (
  echo Build the client first: scripts\build.bat jar-client
  exit /b 1
)
java -cp "%TOOLS_LIB%\microemulator-2.0.4.jar;%TOOLS_LIB%\cldcapi11-2.0.4.jar;%TOOLS_LIB%\midpapi20-2.0.4.jar" org.microemu.app.Main build\dist\PropertyInsurance.jad
endlocal & exit /b %ERRORLEVEL%
