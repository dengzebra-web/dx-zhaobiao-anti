@echo off
title ZhaoBiao System - Web Service
echo ====================================================
echo   Starting Web Service (Port 31088)...
echo   Please keep this window open. Press Ctrl+C to stop.
echo ====================================================
echo.
cd /d "%~dp0"
..\.venv\Scripts\python.exe main.py --mode server
if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Failed to start Web Service. Please check if port 31088 is already in use.
    pause
)
