@echo off
chcp 65001 >nul
cd /d "%~dp0"
python -m pip install -r requirements.txt
echo.
echo 依赖安装完成，现在可以双击运行爬虫.bat
pause
