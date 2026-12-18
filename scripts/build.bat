@echo off
rem Usage: build.bat [ant target ...]   (default target: all). Runs Apache Ant 1.7.1 on the configured JDK.
setlocal
call "%~dp0env.bat" || exit /b 1
cd /d "%PI_HOME%"
set "ANT_CP=%TOOLS_LIB%\ant-launcher-1.7.1.jar"
java -cp "%ANT_CP%" "-Dant.home=%TOOLS_LIB%" "-Dtools.lib=%TOOLS_LIB:\=/%" org.apache.tools.ant.launch.Launcher -lib "%TOOLS_LIB%" %*
endlocal & exit /b %ERRORLEVEL%
