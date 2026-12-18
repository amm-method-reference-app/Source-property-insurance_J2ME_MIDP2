@echo off
setlocal
call "%~dp0env.bat" || exit /b 1
echo JAVA_HOME = %JAVA_HOME%
java -version 2>&1
set MISSING=0
for %%J in (hsqldb-1.8.0.10.jar junit-3.8.2.jar ant-1.7.1.jar ant-launcher-1.7.1.jar ant-junit-1.7.1.jar cldcapi11-2.0.4.jar midpapi20-2.0.4.jar microemulator-2.0.4.jar) do (
  if exist "%TOOLS_LIB%\%%J" (echo found   %%J) else (echo MISSING %%J & set MISSING=1)
)
if exist "%PI_HOME%\config\db.local.properties" (echo found   config\db.local.properties) else (echo not yet created: config\db.local.properties - run init-db.bat)
endlocal & exit /b %MISSING%
