@echo off
chcp 65001 >nul
setlocal

rem ---- 按需修改这两行 ----
if "%JAVA_HOME%"=="" set JAVA_HOME=D:\520\tools\jdk\jdk-17.0.21+9
if "%ANDROID_HOME%"=="" set ANDROID_HOME=D:\520\android-sdk

set PATH=%JAVA_HOME%\bin;%PATH%

where gradle >nul 2>nul
if errorlevel 1 (
  if exist "D:\520\tools\gradle-8.7\bin\gradle.bat" (
    set GRADLE_CMD=D:\520\tools\gradle-8.7\bin\gradle.bat
  ) else (
    echo [错误] 未找到 gradle，请安装 Gradle 8.7 或修改本脚本里的路径。
    exit /b 1
  )
) else (
  set GRADLE_CMD=gradle
)

call "%GRADLE_CMD%" -p "%~dp0" assembleRelease --console=plain
if errorlevel 1 (
  echo.
  echo [失败] 编译未通过，请查看上面的日志。
  exit /b 1
)

echo.
echo [完成] APK: %~dp0app\build\outputs\apk\release\app-release.apk
endlocal
