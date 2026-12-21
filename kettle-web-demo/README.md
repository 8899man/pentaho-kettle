# Kettle Web 版 · 核心链路 Demo

验证 Web 版 Kettle 最核心的一条链路：

```
浏览器画布产出 JSON  →  后端翻译成 Kettle TransMeta  →  生成可被 Spoon/Carte 执行的 .ktr
```

已完成五件事：
1. **命令行 Demo**：`KettleJsonDemo` 读 JSON → 生成 `.ktr` → 回读验证
2. **Spring Boot REST API**：把翻译器封装成 HTTP 服务，前端可直接调用
3. **前端画布原型**：单文件 HTML 可视化设计器，拖拽编排 → 调用 API → 生成/下载 `.ktr`
4. **执行引擎接入**：画布可直接运行转换，实时看到状态、统计、日志与结果数据（本地 Kettle `Trans` API，零额外服务）
5. **元数据持久化**：画布转换保存到后端仓库，支持列出/打开/重命名/删除/下载，刷新不丢失，按租户目录隔离
6. **step 扩展**：从 6 类扩展到 10 类，新增 CsvOutput、FilterRows、SortRows、ExcelInput，覆盖过滤/排序/文件输出/Excel 场景
7. **作业（.kjb）支持**：把作业 JSON 翻译成 Kettle JobMeta，支持串联转换与条件分支，生成可被 Spoon 打开的 `.kjb`
8. **异步执行 + 进度轮询**：提交执行立即返回 executionId，后台线程池执行并滚动采集日志与阶段进度，前端轮询展示，长转换不阻塞
9. **权限 / 多租户 / 审计**：API Key 鉴权（可配置开关）、token 绑定租户防伪造、ThreadLocal 租户上下文、按租户分文件的审计日志

## 目录结构

```
kettle-web-demo/
├── pom.xml                          # Maven 配置（仅解析 Spring Boot Web 依赖树）
├── src/main/java/com/demo/kettle/
│   ├── KettleWebApiApplication.java # REST 服务启动类（初始化 Kettle 引擎）
│   ├── KettleJsonDemo.java          # 命令行 Demo 入口
│   ├── api/                         # REST 层：Controller / 响应 / 全局异常处理 / CORS
│   │   ├── TransController.java
│   │   ├── ApiResponse.java
│   │   ├── BuildResult.java
│   │   ├── ExecResult.java          # 执行结果 DTO：状态/统计/日志/结果行
│   │   ├── GlobalExceptionHandler.java
│   │   └── WebConfig.java           # CORS：允许 file:// 直开画布时跨域调 API
│   ├── service/TransBuildService.java # 服务层：构建 + 可选落盘
│   ├── service/TransExecService.java  # 服务层：Kettle Trans API 执行 + 日志/结果收集
│   ├── service/MetadataStore.java     # 服务层：元数据仓库（分租户持久化转换定义）
│   ├── api/MetaController.java        # REST：元数据 CRUD / 下载
│   ├── model/TransformationSpec.java # 前端 JSON 对应的纯数据模型（与 Kettle 解耦）
│   ├── model/MetaRecord.java          # 元数据记录（spec + 元信息 + ktr 路径）
│   ├── model/JobSpec.java             # 作业定义纯数据模型（.kjb）
│   ├── builder/TransMetaBuilder.java # 核心翻译器：JSON -> Kettle TransMeta
│   ├── builder/JobMetaBuilder.java    # 作业翻译器：JobSpec -> Kettle JobMeta
│   ├── service/JobBuildService.java   # 服务层：作业构建 + 可选落盘
│   ├── service/AsyncExecManager.java  # 服务层：异步执行 + 进度/日志采集
│   ├── api/ExecStatus.java            # 异步执行状态 DTO
│   ├── api/JobController.java         # REST：作业构建 / 作业项列表
│   └── security/                      # 鉴权 / 多租户 / 审计
│       ├── ApiInterceptor.java        # 拦截器：API Key 鉴权 + 租户上下文 + 审计
│       ├── TenantContext.java          # ThreadLocal 租户上下文
│       └── AuditService.java          # 审计日志（按租户分文件）
├── src/main/resources/
│   ├── application.properties
│   ├── static/index.html            # 前端画布原型（零外部依赖，单文件）
│   ├── demo-transformation.json     # 示例1：TableInput → SelectValues → WriteToLog
│   ├── demo-csv-to-table.json       # 示例2：CsvInput → SelectValues → TableOutput
│   ├── demo-execute.json            # 示例3：RowGenerator → WriteToLog（可直接运行，无需外部依赖）
│   ├── demo-extended-steps.json     # 示例4：RowGenerator → SortRows → WriteToLog（排序，可直接运行）
│   ├── demo-filter-execute.json     # 示例5：FilterRows 双分支分流（可直接运行）
│   └── demo-filter-csv.json         # 示例6：FilterRows → CsvOutput（构建演示，见下方说明）
├── build-api.sh                     # 构建并启动 REST API
├── build-and-run.sh                 # 构建并运行命令行 Demo
└── output/                          # 生成的 .ktr
```

## 前置条件

- Java 8 + Maven 3.x
- 本地 Kettle 9.2 安装（默认 `~/Downloads/data-integration`，可用 `KETTLE_HOME` 覆盖）
- 首次运行需联网让 Maven 下载 Spring Boot Web 依赖（约 32 个 jar，之后走本地缓存）

## 一、前端画布原型（可视化设计器）

启动 REST API 后，浏览器打开 **http://localhost:8080/** 即可使用画布（由 Spring Boot 托管，同源无需 CORS）。
也可直接双击 `src/main/resources/static/index.html` 用 `file://` 打开——后端已开放 CORS，同样能生成 `.ktr`。

功能：

- **组件面板**：自动从 `GET /api/trans/steps` 拉取支持的 step（API 不可用时降级为内置 5 类）
- **拖拽编排**：左侧组件拖到画布建节点；从节点右侧圆点拖到另一节点即建立连线
- **动态配置**：选中节点，右侧按 step 类型渲染专属表单（含 CSV 字段子表、数据库连接下拉等）
- **连接管理**：可视化维护数据库连接（名称/类型/主机/端口/库/用户）
- **导入导出**：画布 ↔ JSON 双向转换，导出的 JSON 即 `POST /api/trans/build` 的请求体
- **生成 ktr**：点「⚡ 生成 .ktr」调用后端，控制台显示结果并可下载 `.ktr`
- **运行转换**：点「▶ 运行」直接执行当前转换，控制台分「日志/结果/输出」三栏展示状态、行数统计、逐步日志与结果数据表格
- **异步运行**：点「▶ 异步运行」提交后立即返回，后台执行；控制台实时轮询展示进度百分比与滚动日志，完成后显示完整结果。长转换场景不阻塞 UI
- **运行示例**：点「运行示例」一键加载内存数据源转换（RowGenerator → WriteToLog）并自动执行，无需任何数据库/文件即可体验完整链路
- **保存 / 打开**：点「💾 保存」把当前画布存入后端元数据仓库（新建或覆盖更新）；点「📂 打开」列出已保存转换，支持打开、下载 `.ktr`、删除。数据落在 `output/metadata/{租户}/`，刷新页面不丢失
- **作业设计器**：点「🗂 作业」打开作业面板，编辑作业 JSON（或加载示例），点「生成 .kjb」调用后端翻译并下载 `.kjb`
- **画布操作**：节点/连线选中后按 Delete 删除；右下角缩放/复位；空白处拖动平移

原型为零外部依赖的单文件 HTML（原生 JS + SVG），不依赖 React Flow / CDN。

### 执行引擎说明

执行走**本地 Kettle `Trans` Java API**（服务内已嵌引擎，无需单独启动 Carte 服务）：`TransMeta → new Trans() → execute() → waitUntilFinished()`。日志通过 `KettleLogStore` 按执行通道捕获；行数统计优先取 `Result`，为 0 时从日志的「完成处理」行解析兜底。演示场景用 `RowGenerator`（内存数据源）避免依赖真实数据库/文件。

**同步 vs 异步**：`POST /execute` 同步执行并在一次响应里返回全部结果，适合短转换；`POST /execute-async` 用 `AsyncExecManager` 把执行提交到线程池并立即返回 `executionId`，后台通过 `TransAdapter` 回调 + 300ms 定时日志拉取维护阶段进度（PENDING→RUNNING→SUCCESS/FAILED，progress 0-100）与滚动日志，前端 `GET /execution/{id}` 轮询。执行记录存内存，服务重启清空（Demo 定位，生产应接持久化与分布式队列）。日志中的换行/制表符在写入前统一清洗，保证 JSON 合法。

## 作业（.kjb）支持

作业由若干 entry 组成，用 hop 连接，可串联多个转换并做条件分支。前端点「🗂 作业」进入作业面板，或直接调 API：

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/job/build` | 作业 JSON → 生成 `.kjb`，返回 XML + 元数据 |
| `GET` | `/api/job/entries` | 返回支持的作业项类型 |

支持的作业项：`Start` / `Trans`（运行 `.ktr`）/ `Success` / `Dummy`。hop 的 `condition` 支持 `unconditional` / `true` / `false`，分别对应无条件、成功、失败连线。作业 JSON 示例：

```json
{
  "name": "demo_web_job",
  "entries": [
    { "name": "开始", "type": "Start", "x": 80, "y": 120, "config": {} },
    { "name": "执行转换", "type": "Trans", "x": 300, "y": 120,
      "config": { "filename": "/path/to/demo_trans.ktr", "transname": "demo_trans" } },
    { "name": "成功", "type": "Success", "x": 540, "y": 120, "config": {} }
  ],
  "hops": [
    { "from": "开始", "to": "执行转换", "condition": "unconditional" },
    { "from": "执行转换", "to": "成功", "condition": "true" }
  ]
}
```

示例文件：`demo-job.json`（串联）、`demo-job-branch.json`（含 true/false 分支）。构建用 `JobMeta` 原生 API，`getXML()` 输出的 `.kjb` 可被 Spoon 直接打开。当前版本聚焦 `.kjb` **生成**；作业**执行**需在完整 Kettle 环境用 Kitchen 运行（本 Demo 的降级初始化未加载 OSGI，且作业执行依赖真实 `.ktr` 路径）。

## 权限、多租户与审计

在服务层用 `ApiInterceptor` 统一处理三件事，配置在 `application.properties`：

| 配置 | 默认 | 说明 |
|---|---|---|
| `kettle.web.auth-enabled` | `false` | API Key 鉴权开关，Demo 默认关闭便于开箱；生产置 `true` |
| `kettle.web.api-tokens` | `demo-key:default` | 逗号分隔 token，格式 `token` 或 `token:tenant`；带 `:tenant` 的 token 绑定租户 |
| `kettle.web.audit-enabled` | `true` | 审计日志开关 |
| `kettle.web.audit-dir` | `output/audit` | 审计日志目录，按租户分文件 `{tenant}.log` |

- **鉴权**：开启后所有 `/api/**` 必须在 `X-API-Key` 头携带有效 token，否则 401。前端顶部有「API Key」「租户」输入框，会自动注入到所有请求头。
- **多租户**：租户通过 `X-Tenant-Id` 头传递（缺省 `default`），但 **token 绑定的租户优先级更高** —— 拦截器把租户写入 `TenantContext`，服务层据此隔离元数据仓库（`output/metadata/{tenant}/`）与审计日志，客户端无法伪造租户越权。
- **审计**：每次 API 调用追加一条记录到 `output/audit/{tenant}.log`，含时间/租户/主体/方法/路径/HTTP 状态/耗时。

鉴权开启示例：

```bash
# 启动时开启鉴权，定义两个 token（demo-key 绑定 default，teamA-key 绑定 teamA）
java -Dkettle.web.auth-enabled=true \
     -Dkettle.web.api-tokens='demo-key:default,teamA-key:teamA' \
     ... -cp "$CP" com.demo.kettle.KettleWebApiApplication

curl -H 'X-API-Key: demo-key' http://localhost:8080/api/meta/list     # 200
curl http://localhost:8080/api/meta/list                              # 401
```

> 注：前端「下载 .ktr」采用 `fetch + blob` 并注入 `X-API-Key`/`X-Tenant-Id`，鉴权开启时同样可用；命令行下载可用 `curl -H 'X-API-Key: ...'`。

## 二、启动 REST API（推荐）

```bash
export KETTLE_HOME=/path/to/data-integration   # 可选
./build-api.sh
```

服务启动在 `http://localhost:8080`，约 8 秒就绪。接口：

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/trans/health` | 健康检查 |
| `GET` | `/api/trans/steps` | 返回支持的 step 类型（供前端渲染组件面板） |
| `POST` | `/api/trans/build` | 前端 JSON → 生成 `.ktr`，返回 XML + 元数据 |
| `POST` | `/api/trans/execute` | 前端 JSON → 用 Kettle 引擎同步执行，返回状态/统计/日志/结果行 |
| `POST` | `/api/trans/execute-async` | 提交异步执行，立即返回 executionId |
| `GET` | `/api/trans/execution/{id}` | 轮询异步执行状态/进度/日志/结果 |
| `GET` | `/api/meta/list` | 列出已保存的转换（租户隔离） |
| `GET` | `/api/meta/{id}` | 打开单个转换完整定义 |
| `POST` | `/api/meta/save?id=` | 保存转换（id 为空新建，非空更新） |
| `PUT` | `/api/meta/{id}/rename?name=` | 重命名 |
| `DELETE` | `/api/meta/{id}` | 删除 |
| `GET` | `/api/meta/{id}/ktr` | 下载已保存转换的 `.ktr` |
| `POST` | `/api/job/build` | 作业 JSON → 生成 `.kjb` |
| `GET` | `/api/job/entries` | 返回支持的作业项类型 |

调用示例：

```bash
# 查询支持的 step
curl http://localhost:8080/api/trans/steps

# 构建转换
curl -X POST http://localhost:8080/api/trans/build \
  -H "Content-Type: application/json" \
  --data-binary @src/main/resources/demo-csv-to-table.json
```

成功响应：

```json
{
  "success": true,
  "code": "0",
  "message": "转换构建成功",
  "data": {
    "name": "csv_to_table_etl",
    "stepCount": 3,
    "hopCount": 2,
    "xml": "<?xml version...",
    "savedPath": "output/api/csv_to_table_etl_20261221_235701.ktr"
  }
}
```

参数错误（如不支持的 step）返回 HTTP 400 + `success:false`；引擎内部错误返回 500。

配置（`application.properties`）：`kettle.web.save-to-disk` 控制是否落盘，`kettle.web.output-dir` 指定目录，`kettle.web.meta-dir` 指定元数据仓库根目录（默认 `output/metadata`，按租户分目录，缺省 `default`）。首次启动自动导入 3 个内置示例到 default 租户。鉴权/审计相关配置见「权限、多租户与审计」章节。

## 三、运行命令行 Demo

```bash
./build-and-run.sh                                    # 用默认示例
./build-and-run.sh my-flow.json output/my.ktr         # 自定义
```

已验证输出：

```
[1/5] Kettle 环境初始化完成
[2/5] 读取前端 JSON: csv_to_table_etl，steps=3，hops=2
[3/5] 构建 TransMeta 完成，步骤数=3
[4/5] 写出 .ktr 文件 (17159 字节)
[5/5] 回读验证通过: 名称/3步骤/2跳正确
```

## JSON 协议（前端画布 ↔ 后端）

```json
{
  "name": "csv_to_table_etl",
  "connections": [
    { "name": "target_db", "type": "MYSQL", "host": "localhost",
      "port": "3306", "database": "etl_demo", "user": "root", "password": "password" }
  ],
  "steps": [
    { "name": "读取用户CSV", "type": "CsvInput", "x": 100, "y": 100,
      "config": { "filename": "/data/users.csv", "delimiter": ",", "header": true,
        "encoding": "UTF-8",
        "fields": [ {"name":"id","type":"Integer","length":10},
                    {"name":"name","type":"String","length":100} ] } },
    { "name": "选择关键字段", "type": "SelectValues", "x": 350, "y": 100,
      "config": { "fields": ["id", "name"] } },
    { "name": "写入用户表", "type": "TableOutput", "x": 600, "y": 100,
      "config": { "connection": "target_db", "table": "dim_user", "truncate": false,
        "fieldStream": ["id","name"], "fieldDatabase": ["user_id","user_name"] } }
  ],
  "hops": [
    { "from": "读取用户CSV", "to": "选择关键字段" },
    { "from": "选择关键字段", "to": "写入用户表" }
  ]
}
```

- `steps[].name`：画布节点唯一标识，hops 通过它引用
- `steps[].type`：映射到 Kettle step 插件 id
- `steps[].config`：该 step 的参数，不同 type 结构不同
- `hops[]`：对应 Kettle 的 TransHopMeta 连线

## 当前支持的 step 类型

| type | 说明 | config 字段 |
|---|---|---|
| `RowGenerator` | 生成记录（内存数据源） | `limit`, `fields:[{name,type,value,length,precision,format}]` |
| `TableInput` | 表输入 | `connection`, `sql` |
| `CsvInput` | CSV 输入 | `filename`, `delimiter`, `enclosure`, `header`, `encoding`, `fields:[{name,type,length,precision,format}]` |
| `SelectValues` | 字段选择 | `fields: []` |
| `WriteToLog` | 写日志 | `fields: []` |
| `TableOutput` | 表输出 | `connection`, `table`, `truncate`, `commitSize`, `fieldStream:[]`, `fieldDatabase:[]` |
| `CsvOutput` | CSV 输出（Kettle 插件 id `TextFileOutput`） | `filename`, `delimiter`, `enclosure`, `header`, `encoding`, `fields:[{name,type,length,precision,format}]` |
| `FilterRows` | 过滤记录（双分支） | `condition:{left,function,rightField,rightValue,type}`, `trueStep`, `falseStep` |
| `SortRows` | 排序记录 | `fields:[{name,ascending}]`, `sortSize`, `directory` |
| `ExcelInput` | Excel 输入 | `filename`, `spreadsheetType`, `sheets:[]`, `header`, `encoding`, `fields:[{name,type,length,precision,format}]` |

字段 `type` 支持：`String`/`Integer`/`Number`/`BigNumber`/`Date`/`Boolean`/`Binary`（大小写不敏感，含常见别名）。
`FilterRows.condition.function` 支持：`EQUAL`/`NOT_EQUAL`/`LARGER`/`LARGER_EQUAL`/`SMALLER`/`SMALLER_EQUAL`/`CONTAINS`/`STARTS_WITH`/`ENDS_WITH`/`LIKE`/`REGEXP`/`NULL`/`NOT_NULL`/`IN_LIST`/`TRUE`（也接受 `>`、`<` 等符号）。`rightField` 非空表示与字段比较，否则与 `rightValue` 常量比较。
`ExcelInput.spreadsheetType` 支持 `POI`（默认，xls/xlsx）/`JXL`/`ODS`/`SAX_POI`。
`CsvOutput` 的 `filename` 可带或不带 `.csv` 后缀，构建时规范化为 Kettle 的 `filename + extension` 形式。

> **已知环境限制**：本 Demo 用降级方式初始化 Kettle（OSGI/Karaf 未加载），缺少文件压缩插件，
> 因此 `CsvOutput` 在**执行**阶段会报 `No compression provider found with name = None`；
> 其**元数据构建（生成 .ktr）完全正常**，在完整 Kettle 9.2 环境（Spoon/Pan/Carte）下执行无此问题。
> 需要可执行的文件输出演示请改用数据库 `TableOutput`；`demo-filter-csv.json` 仅用于构建/导出演示。

## 关键实现说明

- **不手工拼 XML**：用 Kettle 原生 Java API 构建 `TransMeta`，由 `getXML()` 序列化，天然保证 `.ktr` 合法、可被 Spoon 打开。
- **字段类型用内置映射表**：`ValueMetaFactory.getIdForValueMeta()` 依赖插件注册，在 Kettle 未初始化时全部返回 0，故翻译器内置类型映射，独立场景也正确。
- **依赖与冲突处理**：Spring Boot 依赖由 Maven 解析；运行时 classpath 排除 Kettle 自带的旧 `validation-api-1.0`/`jackson-2.9`/`log4j`，统一用 Spring Boot 管理版本，避免 `NoClassDefFoundError: ParameterNameProvider`。
- **Karaf/OSGI 非致命**：`KettleEnvironment.init()` 的 Karaf 报错降级为告警（内置 step 不依赖 OSGI），并在 `KETTLE_HOME` 下启动以定位 `system/karaf`。

## 如何扩展新 step

1. 在 `TransMetaBuilder.buildStep()` 的 switch 里加一个 case
2. 用 Kettle 原生 `XxxMeta` 类构建（先 `javap` 确认 setXxx 方法签名）
3. 在 `SUPPORTED_STEPS` 里登记，供前端查询可用组件
4. 前端为每个 type 提供对应的动态配置表单

## 演进路线

已完成：
- ✅ 前端画布输出 JSON 协议，调用 `POST /api/trans/build` 生成 `.ktr`
- ✅ 执行引擎接入：`POST /api/trans/execute` 本地执行，画布展示日志/结果

已完成清单：
1. 元数据持久化：转换/连接存库，支持列出、打开、重命名、删除、下载（刷新不丢失）
2. 扩展更多 step：CsvOutput、FilterRows、SortRows、ExcelInput（共 10 类）
3. 作业（`.kjb`）支持：串联转换 + true/false 条件分支，生成合法 `.kjb`
4. 异步执行 + 进度轮询：线程池异步提交 + 进度/滚动日志轮询，前端异步运行按钮
5. 权限、多租户、审计：API Key 鉴权 + token 绑定租户 + 审计日志

后续可拓展方向：调度（quartz / cron）、数据库连接管理 UI、step 插件化加载、结果集分页与大数据量流式输出。
