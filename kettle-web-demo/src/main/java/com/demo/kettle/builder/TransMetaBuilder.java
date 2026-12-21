package com.demo.kettle.builder;

import com.demo.kettle.model.TransformationSpec;
import org.pentaho.di.core.database.DatabaseMeta;
import org.pentaho.di.core.row.value.ValueMetaFactory;
import org.pentaho.di.trans.TransHopMeta;
import org.pentaho.di.trans.TransMeta;
import org.pentaho.di.trans.step.StepMeta;
import org.pentaho.di.trans.step.StepMetaInterface;
import org.pentaho.di.trans.steps.csvinput.CsvInputMeta;
import org.pentaho.di.trans.steps.rowgenerator.RowGeneratorMeta;
import org.pentaho.di.trans.steps.selectvalues.SelectValuesMeta;
import org.pentaho.di.trans.steps.tableinput.TableInputMeta;
import org.pentaho.di.trans.steps.tableoutput.TableOutputMeta;
import org.pentaho.di.trans.steps.textfileinput.TextFileInputField;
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
            StepMeta stepMeta = new StepMeta(s.getType(), s.getName(), metaInterface);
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
