package com.demo.kettle.service;

import com.demo.kettle.api.ExecResult;
import com.demo.kettle.builder.TransMetaBuilder;
import com.demo.kettle.model.TransformationSpec;
import org.pentaho.di.core.Result;
import org.pentaho.di.core.RowMetaAndData;
import org.pentaho.di.core.logging.KettleLoggingEvent;
import org.pentaho.di.core.logging.KettleLogStore;
import org.pentaho.di.core.logging.LogLevel;
import org.pentaho.di.core.row.RowMetaInterface;
import org.pentaho.di.trans.Trans;
import org.pentaho.di.trans.TransMeta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 转换执行服务：复用构建器生成 TransMeta，用 Kettle 原生 Trans API 同步执行，
 * 收集执行状态、逐步统计、日志与结果行。
 *
 * 说明：服务内的 KettleEnvironment 已在启动时初始化，故此处直接执行无需再初始化引擎，
 * 也不会有独立 JVM 启动时 Karaf 的漫长等待。
 */
@Service
public class TransExecService {

    private static final Logger log = LoggerFactory.getLogger(TransExecService.class);
    private static final Pattern STEP_STATS = Pattern.compile(
            "完成处理 \\(I=(\\d+), O=(\\d+), R=(\\d+), W=(\\d+), U=(\\d+), E=(\\d+)\\)");

    private final TransMetaBuilder builder = new TransMetaBuilder();

    public ExecResult execute(TransformationSpec spec) {
        if (spec == null || spec.getSteps() == null || spec.getSteps().isEmpty()) {
            throw new IllegalArgumentException("转换至少需要一个 step");
        }

        ExecResult out = new ExecResult();
        out.setName(spec.getName());
        long start = System.currentTimeMillis();

        Trans trans = null;
        try {
            TransMeta transMeta = builder.build(spec);
            trans = new Trans(transMeta);
            trans.setLogLevel(LogLevel.BASIC);
            trans.execute(null);
            trans.waitUntilFinished();

            Result result = trans.getResult();
            out.setSuccess(result.getResult() && result.getNrErrors() == 0);
            out.setErrors(result.getNrErrors());
            out.setLinesRead(result.getNrLinesRead());
            out.setLinesWritten(result.getNrLinesWritten());
            out.setLinesOutput(result.getNrLinesOutput());
            out.setLinesUpdated(result.getNrLinesUpdated());

            collectLogs(trans, out);
            collectResultRows(trans, out);
            out.setError(out.isSuccess() ? null : "转换执行失败，请查看日志中的错误行");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("执行转换失败", e);
            out.setSuccess(false);
            out.setError(e.getMessage() == null ? e.toString() : e.getMessage());
            out.getLogs().add("ERROR: " + e.getMessage());
        } finally {
            out.setDurationMs(System.currentTimeMillis() - start);
        }
        return out;
    }

    /** 按执行通道抓取 Kettle 日志；若 Result 统计为 0，则从日志的“完成处理”行解析逐步统计作为兜底 */
    private void collectLogs(Trans trans, ExecResult out) {
        List<String> lines = new ArrayList<>();
        long read = 0, written = 0, output = 0, updated = 0;
        try {
            String channelId = trans.getLogChannelId();
            List<KettleLoggingEvent> events = KettleLogStore.getLogBufferFromTo(channelId, false, 0, 2000);
            if (events != null) {
                for (KettleLoggingEvent e : events) {
                    Object msg = e.getMessage();
                    String text = msg == null ? "" : String.valueOf(msg);
                    lines.add("[" + e.getLevel() + "] " + text);
                    Matcher m = STEP_STATS.matcher(text);
                    if (m.find()) {
                        // 累加各 step 的 R/W/O/U（Result 汇总为 0 时的可靠兜底）
                        read += Long.parseLong(m.group(3));
                        written += Long.parseLong(m.group(4));
                        output += Long.parseLong(m.group(2));
                        updated += Long.parseLong(m.group(5));
                    }
                }
            }
        } catch (Exception e) {
            lines.add("WARN: 日志采集失败: " + e.getMessage());
        }
        out.setLogs(lines);

        if (out.getLinesWritten() == 0 && written > 0) out.setLinesWritten(written);
        if (out.getLinesRead() == 0 && read > 0) out.setLinesRead(read);
        if (out.getLinesOutput() == 0 && output > 0) out.setLinesOutput(output);
        if (out.getLinesUpdated() == 0 && updated > 0) out.setLinesUpdated(updated);
    }

    /** 提取结果行（末端 step 产出的行），转成 表头 + Map 行，供画布表格展示 */
    private void collectResultRows(Trans trans, ExecResult out) {
        List<RowMetaAndData> rows = trans.getResultRows();
        if (rows == null || rows.isEmpty()) {
            return;
        }
        RowMetaInterface meta = rows.get(0).getRowMeta();
        String[] names = meta.getFieldNames();
        List<String> columns = new ArrayList<>();
        for (String n : names) columns.add(n);
        out.setColumns(columns);

        List<Map<String, Object>> dataRows = new ArrayList<>();
        for (RowMetaAndData row : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            Object[] values = row.getData();
            for (int i = 0; i < names.length && i < values.length; i++) {
                Object v = values[i];
                m.put(names[i], v == null ? null : String.valueOf(v));
            }
            dataRows.add(m);
        }
        out.setRows(dataRows);
    }
}
