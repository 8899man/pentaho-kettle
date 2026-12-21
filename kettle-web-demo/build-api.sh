#!/bin/bash
# Kettle Web API 构建运行脚本
# 依赖来源：
#   1) Spring Boot Web 依赖树 —— 由 Maven 解析到 target/spring-cp.txt
#   2) Kettle 引擎 jar —— 本地 $KETTLE_HOME/lib（排除与 Spring Boot 冲突的旧 Jackson/Log4j）
# classpath 顺序：Spring Boot 优先，保证使用 2.13.x Jackson 与 logback。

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

# 0. 关键：Kettle 自带的 validation-api-1.0 缺少 Bean Validation 2.0 的
#    ParameterNameProvider，会被 Spring Boot 2.7 MVC 误判导致 NoClassDefFoundError。
#    Spring Boot 2.3+ 已不传递 validation 依赖，我们也不需要参数校验，故排除之。
#    同时导出 KETTLE_HOME 供 JVM 进程内的 KarafBoot 定位 system/karaf。

# 1. 若 Spring Boot 依赖 classpath 未生成，则调用 Maven 解析
if [ ! -f "$CP_FILE" ] || [ ! -s "$CP_FILE" ]; then
  echo "==> Maven 解析 Spring Boot 依赖..."
  mkdir -p "$PROJECT_DIR/target"
  (cd "$PROJECT_DIR" && mvn -q dependency:build-classpath \
      -Dmdep.outputFile=target/spring-cp.txt -Dmdep.includeScope=runtime)
fi
SPRING_CP="$(cat "$CP_FILE")"

# 2. 收集 Kettle jar，排除与 Spring Boot 冲突的库
#    冲突项：jackson(2.9 vs 2.13)、log4j/slf4j-log4j(与 logback 冲突)、commons-logging
KETTLE_CP=""
for jar in "$KETTLE_HOME"/lib/*.jar; do
  base="$(basename "$jar")"
  case "$base" in
    jackson-*.jar|log4j-*.jar|slf4j-log4j*.jar|commons-logging-*.jar|validation-api-*.jar) continue ;;
  esac
  KETTLE_CP="${KETTLE_CP}${jar}:"
done
# 插件目录的 jar 也纳入（含各 step 实现）
for jar in $(find "$KETTLE_HOME/plugins" -name '*.jar' 2>/dev/null); do
  KETTLE_CP="${KETTLE_CP}${jar}:"
done
# classes 目录含 kettle-password-encoder-plugins.xml 等运行必需配置
KETTLE_CP="${KETTLE_CP}${KETTLE_HOME}/classes:"

FULL_CP="${SPRING_CP}:${KETTLE_CP}${BUILD_DIR}"

# 3. 编译源码（Spring Boot + Kettle 混合 classpath）
echo "==> 编译 Java 源码..."
rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR"
find "$PROJECT_DIR/src/main/java" -name '*.java' > /tmp/kettle-api-sources.txt
javac -encoding UTF-8 -cp "$FULL_CP" -d "$BUILD_DIR" @/tmp/kettle-api-sources.txt

# 4. 复制资源
echo "==> 复制资源文件..."
cp -r "$PROJECT_DIR/src/main/resources/"* "$BUILD_DIR/" 2>/dev/null || true

# 5. 启动服务
#    关键：KarafBoot 用相对路径 './system/karaf' 定位 OSGI 目录，必须在 KETTLE_HOME 下启动，
#    否则抛 FileNotFoundException 并拖慢启动。output-dir 用绝对路径避免随工作目录改变。
echo "==> 启动 Kettle Web API (http://localhost:8080)..."
cd "$KETTLE_HOME"
exec java \
  -Dkettle.web.output-dir="$PROJECT_DIR/output/api" \
  -Dkettle.web.meta-dir="$PROJECT_DIR/output/metadata" \
  -Dkettle.web.audit-dir="$PROJECT_DIR/output/audit" \
  -Dserver.port=8080 \
  -cp "$FULL_CP" com.demo.kettle.KettleWebApiApplication
