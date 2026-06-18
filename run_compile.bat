@echo off
title ZhaoBiao System - Compile Java GUI
echo ====================================================
echo   Compiling Java GUI Client (ZhaoBiaoGui.java)...
echo ====================================================
echo.
cd /d "%~dp0"
javac -encoding UTF-8 ZhaoBiaoGui.java
if %errorlevel% equ 0 (
    echo.
    echo [INFO] Compilation successful! Generated ZhaoBiaoGui.class.
) else (
    echo.
    echo [ERROR] Compilation failed! Please make sure JDK is installed and configured.
)
pause
