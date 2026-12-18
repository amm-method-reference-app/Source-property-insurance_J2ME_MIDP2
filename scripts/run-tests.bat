@echo off
rem Builds and runs the automated tests (JUnit 3.8.2) against temporary demo databases under build\testdata.
rem Output is written to build\reports\test-output.txt. Exit code 0 means every test passed.
setlocal
call "%~dp0build.bat" test
endlocal & exit /b %ERRORLEVEL%
