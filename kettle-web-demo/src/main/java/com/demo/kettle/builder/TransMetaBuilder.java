package com.demo.kettle.builder;

import com.demo.kettle.model.TransformationSpec;
import org.pentaho.di.core.Condition;
import org.pentaho.di.core.database.DatabaseMeta;
import org.pentaho.di.core.row.ValueMetaAndData;
import org.pentaho.di.core.row.value.ValueMetaString;
import org.pentaho.di.trans.TransHopMeta;
import org.pentaho.di.trans.TransMeta;
import org.pentaho.di.trans.step.StepMeta;
import org.pentaho.di.trans.step.StepMetaInterface;
import org.pentaho.di.trans.steps.csvinput.CsvInputMeta;
import org.pentaho.di.trans.steps.excelinput.ExcelInputField;
import org.pentaho.di.trans.steps.excelinput.ExcelInputMeta;
import org.pentaho.di.trans.steps.excelinput.SpreadSheetType;
import org.pentaho.di.trans.steps.filterrows.FilterRowsMeta;
import org.pentaho.di.trans.steps.rowgenerator.RowGeneratorMeta;
import org.pentaho.di.trans.steps.selectvalues.SelectValuesMeta;
import org.pentaho.di.trans.steps.sort.SortRowsMeta;
import org.pentaho.di.trans.steps.tableinput.TableInputMeta;
import org.pentaho.di.trans.steps.tableoutput.TableOutputMeta;
import org.pentaho.di.trans.steps.textfileinput.TextFileInputField;
import org.pentaho.di.trans.steps.textfileoutput.TextFileField;
import org.pentaho.di.trans.steps.textfileoutput.TextFileOutputMeta;
import org.pentaho.di.trans.steps.writetolog.WriteToLogMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 核心翻译器：把前端 JSON (TransformationSpec) 转成 Kettle TransMeta。
 *
 * 关键设计：不手工拼 XML，而是用 Kettle 原生 Java API 构建元数据对象，
 * 最后由 transMeta.getXML() 序列化。这样天然保证 .ktr 格式合法、可被 Spoon 打开。
 */
public class TransMetaBuilder {

    /** 支持的 step 类型 -> 人类可读说明，前端画布据此渲染可选组件 */
    public static final Map<String, String> SUPPORTED_STEPS = new LinkedHashMap<>();
    static {
        SUPPORTED_STEPS.put("RowGenerator", "生成记录：内存数据源，无需外部依赖即可演示/测试");
        SUPPORTED_STEPS.put("TableInput", "表输入：从数据库执行 SQL 读取数据");
        SUPPORTED_STEPS.put("CsvInput", "CSV 输入：从 CSV 文件读取数据（可配置分隔符/编码/字段）");
        SUPPORTED_STEPS.put("SelectValues", "字段选择：选择/重命名字段");
        SUPPORTED_STEPS.put("WriteToLog", "写日志：把字段输出到日志");
        SUPPORTED_STEPS.put("TableOutput", "表输出：把数据写入数据库表（支持清空/字段映射）");
        SUPPORTED_STEPS.put("CsvOutput", "CSV 输出：把数据写成 CSV/文本文件");
        SUPPORTED_STEPS.put("FilterRows", "过滤记录：按条件分流（true/false 两个出口）");
        SUPPORTED_STEPS.put("SortRows", "排序记录：按指定字段升/降序排序");
        SUPPORTED_STEPS.put("ExcelInput", "Excel 输入：从 xls/xlsx 读取数据");
    }

    public TransMeta build(TransformationSpec spec) throws Exception {
        // 1. 创建转换容器
        TransMeta transMeta = new TransMeta();
        transMeta.setName(spec.getName() == null ? "web_generated_trans" : spec.getName());

        // 2. 先把数据库连接注册进转换（step 会按 name 引用）
        Map<String, DatabaseMeta> dbMap = new LinkedHashMap<>();
        if (spec.getConnections() != null) {
            for (TransformationSpec.ConnectionSpec c : spec.getConnections()) {
                DatabaseMeta db = new DatabaseMeta(
                        c.getName(),
                        c.getType(),        // e.g. MYSQL / POSTGRESQL / ORACLE
                        "JDBC",             // 访问方式
                        c.getHost(),
                        c.getDatabase(),
                        c.getPort(),
                        c.getUser(),
                        c.getPassword()
                );
                transMeta.addDatabase(db);
                dbMap.put(c.getName(), db);
            }
        }

        // 3. 按 step 定义构建 StepMeta，并用 name 建立索引（供 hops 引用）
        Map<String, StepMeta> stepIndex = new LinkedHashMap<>();
        List<StepMeta> orderedSteps = new ArrayList<>();
        for (TransformationSpec.StepSpec s : spec.getSteps()) {
            StepMetaInterface metaInterface = buildStep(s, dbMap);
            // 前端 type 与 Kettle 插件 id 不完全一致（如 CsvOutput -> TextFileOutput），
            // 用插件 id 创建 StepMeta，保证 .ktr 能被 Spoon 正确识别。
            String pluginId = pluginId(s.getType());
            StepMeta stepMeta = new StepMeta(pluginId, s.getName(), metaInterface);
            stepMeta.setDraw(true);
            stepMeta.setLocation(s.getX(), s.getY());
            transMeta.addStep(stepMeta);
            stepIndex.put(s.getName(), stepMeta);
            orderedSteps.add(stepMeta);
        }

        // 4. 构建连线（hop）
        if (spec.getHops() != null) {
            for (TransformationSpec.HopSpec h : spec.getHops()) {
                StepMeta from = stepIndex.get(h.getFrom());
                StepMeta to = stepIndex.get(h.getTo());
                if (from == null || to == null) {
                    throw new IllegalArgumentException(
                            " hop 引用的步骤不存在: " + h.getFrom() + " -> " + h.getTo());
                }
                transMeta.addTransHop(new TransHopMeta(from, to));
            }
        }

        return transMeta;
    }

    /** 根据 step type 创建对应的 Kettle step 元数据，并填充 config */
    private StepMetaInterface buildStep(TransformationSpec.StepSpec s, Map<String, DatabaseMeta> dbMap) {
        Map<String, Object> cfg = s.getConfig() == null ? new LinkedHashMap<>() : s.getConfig();
        switch (s.getType()) {
            case "RowGenerator": {
                RowGeneratorMeta meta = new RowGeneratorMeta();
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> fields = (List<Map<String, Object>>) cfg.get("fields");
                if (fields == null || fields.isEmpty()) {
                    throw new IllegalArgumentException("RowGenerator [" + s.getName() + "] 缺少 fields 配置");
                }
                meta.allocate(fields.size());
                String[] names = new String[fields.size()];
                String[] types = new String[fields.size()];
                String[] formats = new String[fields.size()];
                String[] values = new String[fields.size()];
                int[] lengths = new int[fields.size()];
                int[] precisions = new int[fields.size()];
                for (int i = 0; i < fields.size(); i++) {
                    Map<String, Object> f = fields.get(i);
                    names[i] = str(f.get("name"));
                    types[i] = typeName(str(f.get("type")));
                    formats[i] = str(f.get("format"));
                    values[i] = str(f.get("value"));
                    lengths[i] = intOf(f.get("length"), -1);
                    precisions[i] = intOf(f.get("precision"), -1);
                }
                meta.setFieldName(names);
                meta.setFieldType(types);
                meta.setFieldFormat(formats);
                meta.setValue(values);
                meta.setFieldLength(lengths);
                meta.setFieldPrecision(precisions);
                meta.setRowLimit(str(cfg.get("limit")));
                meta.setNeverEnding(false);
                return meta;
            }
            case "TableInput": {
                TableInputMeta meta = new TableInputMeta();
                String conn = str(cfg.get("connection"));
                DatabaseMeta db = dbMap.get(conn);
                if (db == null) {
                    throw new IllegalArgumentException("TableInput [" + s.getName()
                            + "] 引用了未定义的数据库连接: " + conn);
                }
                meta.setDatabaseMeta(db);
                meta.setSQL(str(cfg.get("sql")));
                return meta;
            }
            case "CsvInput": {
                CsvInputMeta meta = new CsvInputMeta();
                meta.setFilename(str(cfg.get("filename")));
                String delimiter = str(cfg.get("delimiter"));
                meta.setDelimiter(delimiter.isEmpty() ? "," : delimiter);
                String enclosure = str(cfg.get("enclosure"));
                meta.setEnclosure(enclosure.isEmpty() ? "\"" : enclosure);
                meta.setHeaderPresent(bool(cfg.get("header"), true));
                String encoding = str(cfg.get("encoding"));
                meta.setEncoding(encoding.isEmpty() ? "UTF-8" : encoding);

                @SuppressWarnings("unchecked")
                List<Map<String, Object>> fields = (List<Map<String, Object>>) cfg.get("fields");
                if (fields == null || fields.isEmpty()) {
                    throw new IllegalArgumentException("CsvInput [" + s.getName() + "] 缺少 fields 配置");
                }
                TextFileInputField[] inputFields = new TextFileInputField[fields.size()];
                for (int i = 0; i < fields.size(); i++) {
                    Map<String, Object> f = fields.get(i);
                    TextFileInputField field = new TextFileInputField();
                    field.setName(str(f.get("name")));
                    field.setType(valueType(str(f.get("type"))));
                    field.setLength(intOf(f.get("length"), -1));
                    field.setPrecision(intOf(f.get("precision"), -1));
                    String format = str(f.get("format"));
                    if (!format.isEmpty()) {
                        field.setFormat(format);
                    }
                    inputFields[i] = field;
                }
                meta.setInputFields(inputFields);
                return meta;
            }
            case "SelectValues": {
                SelectValuesMeta meta = new SelectValuesMeta();
                @SuppressWarnings("unchecked")
                List<String> fields = (List<String>) cfg.get("fields");
                if (fields == null || fields.isEmpty()) {
                    throw new IllegalArgumentException("SelectValues [" + s.getName() + "] 缺少 fields 配置");
                }
                meta.allocate(fields.size(), 0, 0);
                meta.setSelectName(fields.toArray(new String[0]));
                return meta;
            }
            case "WriteToLog": {
                WriteToLogMeta meta = new WriteToLogMeta();
                @SuppressWarnings("unchecked")
                List<String> fields = (List<String>) cfg.get("fields");
                if (fields == null || fields.isEmpty()) {
                    throw new IllegalArgumentException("WriteToLog [" + s.getName() + "] 缺少 fields 配置");
                }
                meta.allocate(fields.size());
                meta.setFieldName(fields.toArray(new String[0]));
                return meta;
            }
            case "TableOutput": {
                TableOutputMeta meta = new TableOutputMeta();
                String conn = str(cfg.get("connection"));
                DatabaseMeta db = dbMap.get(conn);
                if (db == null) {
                    throw new IllegalArgumentException("TableOutput [" + s.getName()
                            + "] 引用了未定义的数据库连接: " + conn);
                }
                meta.setDatabaseMeta(db);
                meta.setTableName(str(cfg.get("table")));
                meta.setTruncateTable(bool(cfg.get("truncate"), false));

                Object commit = cfg.get("commitSize");
                if (commit != null) {
                    meta.setCommitSize(intOf(commit, 1000));
                }

                @SuppressWarnings("unchecked")
                List<String> stream = (List<String>) cfg.get("fieldStream");
                @SuppressWarnings("unchecked")
                List<String> database = (List<String>) cfg.get("fieldDatabase");
                if (stream != null && database != null) {
                    if (stream.size() != database.size()) {
                        throw new IllegalArgumentException("TableOutput [" + s.getName()
                                + "] 的 fieldStream 与 fieldDatabase 数量不一致");
                    }
                    meta.setFieldStream(stream.toArray(new String[0]));
                    meta.setFieldDatabase(database.toArray(new String[0]));
                }
                return meta;
            }
            case "CsvOutput": {
                // Kettle 里 CSV/文本输出统一由 TextFileOutput 实现
                TextFileOutputMeta meta = new TextFileOutputMeta();
                // setDefault 初始化 extension/分隔符等默认值，否则文件名会被拼成 "xxx.null"
                meta.setDefault();
                // setDefault 后 extension 默认为 "csv"，最终文件名 = filename + "." + extension。
                // 若用户给的 filename 已带 .csv 后缀则去掉，避免出现 xxx.csv.csv。
                String fileName = str(cfg.get("filename"));
                if (fileName.toLowerCase().endsWith(".csv")) {
                    fileName = fileName.substring(0, fileName.length() - 4);
                }
                meta.setFilename(fileName);
                String sep = str(cfg.get("delimiter"));
                meta.setSeparator(sep.isEmpty() ? "," : sep);
                String enclosure = str(cfg.get("enclosure"));
                meta.setEnclosure(enclosure.isEmpty() ? "\"" : enclosure);
                meta.setHeaderEnabled(bool(cfg.get("header"), true));
                String enc = str(cfg.get("encoding"));
                meta.setEncoding(enc.isEmpty() ? "UTF-8" : enc);
                String newline = str(cfg.get("newline"));
                meta.setNewline(newline.isEmpty() ? "\n" : newline);

                @SuppressWarnings("unchecked")
                List<Map<String, Object>> fields = (List<Map<String, Object>>) cfg.get("fields");
                if (fields == null || fields.isEmpty()) {
                    throw new IllegalArgumentException("CsvOutput [" + s.getName() + "] 缺少 fields 配置");
                }
                meta.allocate(fields.size());
                TextFileField[] out = new TextFileField[fields.size()];
                for (int i = 0; i < fields.size(); i++) {
                    Map<String, Object> f = fields.get(i);
                    TextFileField tf = new TextFileField();
                    tf.setName(str(f.get("name")));
                    tf.setType(valueType(str(f.get("type"))));
                    tf.setLength(intOf(f.get("length"), -1));
                    tf.setPrecision(intOf(f.get("precision"), -1));
                    String format = str(f.get("format"));
                    if (!format.isEmpty()) tf.setFormat(format);
                    out[i] = tf;
                }
                meta.setOutputFields(out);
                return meta;
            }
            case "FilterRows": {
                FilterRowsMeta meta = new FilterRowsMeta();
                @SuppressWarnings("unchecked")
                Map<String, Object> cond = (Map<String, Object>) cfg.get("condition");
                if (cond == null || cond.isEmpty()) {
                    throw new IllegalArgumentException("FilterRows [" + s.getName() + "] 缺少 condition 配置");
                }
                String left = str(cond.get("left"));
                String func = str(cond.get("function"));
                int funcId = condFunction(func);
                // 支持 rightField（与某字段比较）或 rightValue（与常量比较）
                String rightField = str(cond.get("rightField"));
                String rightValue = str(cond.get("rightValue"));
                String type = str(cond.get("type"));
                ValueMetaAndData exact = null;
                if (rightField.isEmpty()) {
                    ValueMetaString vm = new ValueMetaString("constant");
                    exact = new ValueMetaAndData(vm, rightValue);
                }
                Condition condition = new Condition(left, funcId, rightField, exact);
                meta.setCondition(condition);
                meta.setTrueStepname(str(cfg.get("trueStep")));
                meta.setFalseStepname(str(cfg.get("falseStep")));
                return meta;
            }
            case "SortRows": {
                SortRowsMeta meta = new SortRowsMeta();
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> fields = (List<Map<String, Object>>) cfg.get("fields");
                if (fields == null || fields.isEmpty()) {
                    throw new IllegalArgumentException("SortRows [" + s.getName() + "] 缺少 fields 配置");
                }
                meta.allocate(fields.size());
                String[] names = new String[fields.size()];
                boolean[] ascending = new boolean[fields.size()];
                for (int i = 0; i < fields.size(); i++) {
                    Map<String, Object> f = fields.get(i);
                    names[i] = str(f.get("name"));
                    Object asc = f.get("ascending");
                    ascending[i] = asc == null ? true
                            : (asc instanceof Boolean ? (Boolean) asc : Boolean.parseBoolean(String.valueOf(asc)));
                }
                meta.setFieldName(names);
                meta.setAscending(ascending);
                Object sortSize = cfg.get("sortSize");
                if (sortSize != null) meta.setSortSize(str(sortSize));
                meta.setDirectory(str(cfg.get("directory")));
                return meta;
            }
            case "ExcelInput": {
                ExcelInputMeta meta = new ExcelInputMeta();
                meta.setSpreadSheetType(condSpreadsheet(str(cfg.get("spreadsheetType"))));
                String file = str(cfg.get("filename"));
                meta.setFileName(new String[]{file});

                @SuppressWarnings("unchecked")
                List<String> sheets = (List<String>) cfg.get("sheets");
                if (sheets == null || sheets.isEmpty()) sheets = java.util.Arrays.asList("Sheet1");
                meta.setSheetName(sheets.toArray(new String[0]));
                meta.setStartsWithHeader(bool(cfg.get("header"), true));
                String enc = str(cfg.get("encoding"));
                meta.setEncoding(enc.isEmpty() ? "UTF-8" : enc);

                @SuppressWarnings("unchecked")
                List<Map<String, Object>> fields = (List<Map<String, Object>>) cfg.get("fields");
                if (fields == null || fields.isEmpty()) {
                    throw new IllegalArgumentException("ExcelInput [" + s.getName() + "] 缺少 fields 配置");
                }
                ExcelInputField[] out = new ExcelInputField[fields.size()];
                for (int i = 0; i < fields.size(); i++) {
                    Map<String, Object> f = fields.get(i);
                    ExcelInputField ef = new ExcelInputField();
                    ef.setName(str(f.get("name")));
                    ef.setType(valueType(str(f.get("type"))));
                    ef.setLength(intOf(f.get("length"), -1));
                    ef.setPrecision(intOf(f.get("precision"), -1));
                    String format = str(f.get("format"));
                    if (!format.isEmpty()) ef.setFormat(format);
                    out[i] = ef;
                }
                meta.setField(out);
                return meta;
            }
            default:
                throw new IllegalArgumentException("不支持的 step 类型: " + s.getType()
                        + "，当前支持: " + SUPPORTED_STEPS.keySet());
        }
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private boolean bool(Object o, boolean defaultVal) {
        if (o == null) {
            return defaultVal;
        }
        if (o instanceof Boolean) {
            return (Boolean) o;
        }
        return Boolean.parseBoolean(String.valueOf(o));
    }

    private int intOf(Object o, int defaultVal) {
        if (o == null) {
            return defaultVal;
        }
        try {
            return Integer.parseInt(String.valueOf(o));
        } catch (NumberFormatException e) {
            return defaultVal;
        }
    }

    /** 前端 step 类型 -> Kettle 插件 id（不一致时才需要映射） */
    private String pluginId(String type) {
        if ("CsvOutput".equals(type)) return "TextFileOutput";
        return type;
    }

    /** 过滤条件函数名 -> Kettle Condition.FUNC_* 常量（大小写不敏感） */
    private int condFunction(String name) {
        if (name == null || name.trim().isEmpty()) return Condition.FUNC_EQUAL;
        switch (name.trim().toUpperCase(Locale.ROOT)) {
            case "EQUAL": case "=": return Condition.FUNC_EQUAL;
            case "NOT_EQUAL": case "!=": return Condition.FUNC_NOT_EQUAL;
            case "SMALLER": case "<": return Condition.FUNC_SMALLER;
            case "SMALLER_EQUAL": case "<=": return Condition.FUNC_SMALLER_EQUAL;
            case "LARGER": case ">": return Condition.FUNC_LARGER;
            case "LARGER_EQUAL": case ">=": return Condition.FUNC_LARGER_EQUAL;
            case "CONTAINS": return Condition.FUNC_CONTAINS;
            case "STARTS_WITH": return Condition.FUNC_STARTS_WITH;
            case "ENDS_WITH": return Condition.FUNC_ENDS_WITH;
            case "LIKE": return Condition.FUNC_LIKE;
            case "REGEXP": return Condition.FUNC_REGEXP;
            case "NULL": case "IS_NULL": return Condition.FUNC_NULL;
            case "NOT_NULL": case "IS_NOT_NULL": return Condition.FUNC_NOT_NULL;
            case "IN_LIST": return Condition.FUNC_IN_LIST;
            case "TRUE": return Condition.FUNC_TRUE;
            default: return Condition.FUNC_EQUAL;
        }
    }

    /** Excel 类型名 -> SpreadSheetType，默认 POI（同时支持 xls/xlsx） */
    private SpreadSheetType condSpreadsheet(String name) {
        if (name == null || name.trim().isEmpty()) return SpreadSheetType.POI;
        switch (name.trim().toUpperCase(Locale.ROOT)) {
            case "JXL": case "XLS": return SpreadSheetType.JXL;
            case "ODS": return SpreadSheetType.ODS;
            case "SAX_POI": case "SAX": return SpreadSheetType.SAX_POI;
            case "POI": case "XLSX": default: return SpreadSheetType.POI;
        }
    }

    /**
     * 字段类型名 -> Kettle IValueMeta 类型常量。
     * 用内置映射表而非 ValueMetaFactory.getIdForValueMeta()，因为后者依赖插件注册，
     * 在 Kettle 未初始化或独立单元测试场景会全部返回 0（String 类型），导致类型丢失。
     */
    private int valueType(String name) {
        if (name == null || name.trim().isEmpty()) {
            return 2; // 默认 String
        }
        switch (name.trim().toUpperCase(Locale.ROOT)) {
            case "STRING":
            case "VARCHAR":
            case "TEXT":
                return 2;
            case "INTEGER":
            case "INT":
            case "LONG":
                return 5;
            case "NUMBER":
            case "DOUBLE":
            case "FLOAT":
                return 1;
            case "BIGNUMBER":
            case "BIGDECIMAL":
                return 6;
            case "DATE":
                return 3;
            case "BOOLEAN":
            case "BOOL":
                return 4;
            case "BINARY":
                return 8;
            default:
                return 2;
        }
    }

    /**
     * 输入的类型名 -> Kettle 规范类型描述名（供 RowGeneratorMeta.setFieldType 使用）。
     * 同样用内置映射，避免依赖 ValueMetaFactory 的插件注册状态。
     */
    private String typeName(String name) {
        int t = valueType(name);
        switch (t) {
            case 1: return "Number";
            case 2: return "String";
            case 3: return "Date";
            case 4: return "Boolean";
            case 5: return "Integer";
            case 6: return "BigNumber";
            case 8: return "Binary";
            default: return "String";
        }
    }
}
