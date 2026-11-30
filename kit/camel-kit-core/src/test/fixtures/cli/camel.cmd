@echo off
if not "%~1"=="--version" exit /b 1
echo     sun.java.command = main.CamelJBang --version 1>&2
echo 4.22.1
