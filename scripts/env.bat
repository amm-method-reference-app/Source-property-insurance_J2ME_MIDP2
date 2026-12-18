@echo off
rem Shared environment for all scripts. Override by setting these variables before calling a script.
rem   JAVA_HOME  JDK used to build and run (Temurin 8 was used for the recorded runs)
rem   TOOLS_LIB  folder holding hsqldb-1.8.0.10.jar, junit-3.8.2.jar, ant-*.jar, cldcapi11 and midpapi20 jars
if not defined JAVA_HOME set "JAVA_HOME=C:\AMM\tools-j2me\jdk\jdk8u514-b01"
if not defined TOOLS_LIB set "TOOLS_LIB=C:\AMM\tools-j2me\lib"
set "PI_HOME=%~dp0.."
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "PI_CP=%PI_HOME%\build\server;%TOOLS_LIB%\hsqldb-1.8.0.10.jar"
if not exist "%JAVA_HOME%\bin\java.exe" (
  echo JAVA_HOME does not point to a JDK: %JAVA_HOME%
  exit /b 1
)
