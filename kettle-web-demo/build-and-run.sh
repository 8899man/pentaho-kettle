#!/bin/bash
# Kettle JSON->.ktr Demo 构建运行脚本（命令行版）
# 与 build-api.sh 共用同一套混合 classpath：Spring Boot 依赖 + 本地 Kettle jar。
# 复用本地 Kettle 安装的 jar，无需联网下载 Kettle 依赖。

set -e

KETTLE_HOME="${KETTLE_HOME:-$HOME/Downloads/data-integration}"
export KETTLE_HOME
PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
BUILD_DIR="$PROJECT_DIR/target/classes"
CP_FILE="$PROJECT_DIR/target/spring-cp.txt"

if [ ! -d "$KETTLE_HOME/lib" ]; then
  echo "错误：找不到 Kettle 安装目录 $KETTLE_HOME/lib"
  exit 1
fi

# Spring Boot 依赖 classpath（API 与 Demo 共用；若未生成则先跑一次 build-api.sh 的 Maven 解析）
if [ -f "$CP_FILE" ] && [ -s "$CP_FILE" ]; then
  SPRING_CP="$(cat "$CP_FILE")"
else
  SPRING_CP=""
fi

# 收集 Kettle jar，排除与 Spring Boot 冲突的库
KETTLE_CP=""
for jar in "$KETTLE_HOME"/lib/*.jar; do
  base="$(basename "$jar")"
  case "$base" in
    jackson-*.jar|log4j-*.jar|slf4j-log4j*.jar|commons-logging-*.jar|validation-api-*.jar) continue ;;
  esac
  KETTLE_CP="${KETTLE_CP}${jar}:"
done
for jar in $(find "$KETTLE_HOME/plugins" -name '*.jar' 2>/dev/null); do
  KETTLE_CP="${KETTLE_CP}${jar}:"
done
KETTLE_CP="${KETTLE_CP}${KETTLE_HOME}/classes:"

FULL_CP="${SPRING_CP}:${KETTLE_CP}${BUILD_DIR}"

# 编译
echo "==> 编译 Java 源码..."
rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR"
find "$PROJECT_DIR/src/main/java" -name '*.java' > /tmp/kettle-demo-sources.txt
javac -encoding UTF-8 -cp "$FULL_CP" -d "$BUILD_DIR" @/tmp/kettle-demo-sources.txt

echo "==> 复制资源文件..."
cp -r "$PROJECT_DIR/src/main/resources/"* "$BUILD_DIR/" 2>/dev/null || true

# 运行（在 KETTLE_HOME 下启动，Karaf 相对路径才有效）
JSON="${1:-$PROJECT_DIR/src/main/resources/demo-transformation.json}"
OUT="${2:-$PROJECT_DIR/output/demo_trans.ktr}"
echo "==> 运行 Demo: $JSON -> $OUT"
cd "$KETTLE_HOME"
java -cp "$FULL_CP" com.demo.kettle.KettleJsonDemo "$JSON" "$OUT" 2>&1 | grep -vE "DEBUG|Karaf|Felix|Blueprint|aries|osgi" | head -40

echo "==> 完成！生成的 .ktr 在 $OUT"
