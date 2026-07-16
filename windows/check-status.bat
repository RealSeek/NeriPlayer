@echo off
REM NeriPlayer Windows 移植项目 - 快速状态检查脚本 (Windows 版本)

echo =========================================
echo   NeriPlayer Windows 移植项目状态
echo =========================================
echo.

REM 检查项目结构
echo 📁 项目结构检查：
if exist "shared\src\commonMain\kotlin" (
    echo   ✅ shared\src\commonMain\kotlin 存在
) else (
    echo   ❌ shared\src\commonMain\kotlin 不存在
)

if exist "desktop\src\jvmMain\kotlin" (
    echo   ✅ desktop\src\jvmMain\kotlin 存在
) else (
    echo   ❌ desktop\src\jvmMain\kotlin 不存在
)

echo.

REM 检查关键文件
echo 📄 关键文件检查：
if exist "build.gradle.kts" (echo   ✅ build.gradle.kts) else (echo   ❌ build.gradle.kts)
if exist "settings.gradle.kts" (echo   ✅ settings.gradle.kts) else (echo   ❌ settings.gradle.kts)
if exist "shared\build.gradle.kts" (echo   ✅ shared\build.gradle.kts) else (echo   ❌ shared\build.gradle.kts)
if exist "desktop\build.gradle.kts" (echo   ✅ desktop\build.gradle.kts) else (echo   ❌ desktop\build.gradle.kts)
if exist "desktop\src\jvmMain\kotlin\Main.kt" (echo   ✅ desktop\src\jvmMain\kotlin\Main.kt) else (echo   ❌ desktop\src\jvmMain\kotlin\Main.kt)

echo.

REM 检查 Gradle wrapper
echo 🔧 构建工具检查：
if exist "gradlew.bat" (
    echo   ✅ Gradle wrapper 存在
) else (
    echo   ⚠️  Gradle wrapper 不存在 ^(需要运行 gradle wrapper^)
)

echo.
echo =========================================
echo   运行 gradlew.bat tasks 查看可用任务
echo   运行 gradlew.bat :desktop:run 启动应用
echo =========================================
pause
