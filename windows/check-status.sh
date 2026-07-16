#!/bin/bash

# NeriPlayer Windows 移植项目 - 快速状态检查脚本

echo "========================================="
echo "  NeriPlayer Windows 移植项目状态"
echo "========================================="
echo ""

# 检查项目结构
echo "📁 项目结构检查："
if [ -d "shared/src/commonMain/kotlin" ]; then
    echo "  ✅ shared/src/commonMain/kotlin 存在"
else
    echo "  ❌ shared/src/commonMain/kotlin 不存在"
fi

if [ -d "desktop/src/jvmMain/kotlin" ]; then
    echo "  ✅ desktop/src/jvmMain/kotlin 存在"
else
    echo "  ❌ desktop/src/jvmMain/kotlin 不存在"
fi

echo ""

# 检查关键文件
echo "📄 关键文件检查："
files=(
    "build.gradle.kts"
    "settings.gradle.kts"
    "shared/build.gradle.kts"
    "desktop/build.gradle.kts"
    "desktop/src/jvmMain/kotlin/Main.kt"
)

for file in "${files[@]}"; do
    if [ -f "$file" ]; then
        echo "  ✅ $file"
    else
        echo "  ❌ $file"
    fi
done

echo ""

# 统计代码文件
echo "📊 代码统计："
if [ -d "shared/src/commonMain/kotlin" ]; then
    shared_count=$(find shared/src/commonMain/kotlin -name "*.kt" 2>/dev/null | wc -l)
    echo "  Shared 模块: $shared_count 个 Kotlin 文件"
fi

if [ -d "desktop/src/jvmMain/kotlin" ]; then
    desktop_count=$(find desktop/src/jvmMain/kotlin -name "*.kt" 2>/dev/null | wc -l)
    echo "  Desktop 模块: $desktop_count 个 Kotlin 文件"
fi

echo ""

# 检查 Gradle wrapper
echo "🔧 构建工具检查："
if [ -f "gradlew" ]; then
    echo "  ✅ Gradle wrapper 存在"
else
    echo "  ⚠️  Gradle wrapper 不存在（需要运行 gradle wrapper）"
fi

echo ""
echo "========================================="
echo "  运行 ./gradlew tasks 查看可用任务"
echo "  运行 ./gradlew :desktop:run 启动应用"
echo "========================================="
