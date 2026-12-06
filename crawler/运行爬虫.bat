@echo off
chcp 65001 >nul
cd /d "%~dp0"
python gamer520_spider.py %*
echo.
pause
