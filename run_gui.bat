@echo off
title ZhaoBiao System - Java GUI Client (Standalone)
echo ====================================================
echo   Starting Standalone Java GUI Client...
echo ====================================================
echo.
cd /d "%~dp0"
if not exist ZhaoBiaoGui.class (
    echo Compiling ZhaoBiaoGui.java...
    javac -encoding UTF-8 ZhaoBiaoGui.java
)
java ZhaoBiaoGui
if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Failed to start Java GUI.
    pause
)

