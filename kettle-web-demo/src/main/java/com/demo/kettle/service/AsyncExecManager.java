package com.demo.kettle.service;

import com.demo.kettle.api.ExecResult;
import com.demo.kettle.api.ExecStatus;
import com.demo.kettle.builder.TransMetaBuilder;
import com.demo.kettle.model.TransformationSpec;
import org.pentaho.di.core.Result;
import org.pentaho.di.core.RowMetaAndData;
import org.pentaho.di.core.logging.KettleLogStore;
import org.pentaho.di.core.logging.KettleLoggingEvent;
import org.pentaho.di.core.logging.LogLevel;
import org.pentaho.di.core.row.RowMetaInterface;
import org.pentaho.di.trans.Trans;
import org.pentaho.di.trans.TransAdapter;
import org.pentaho.di.trans.TransMeta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 异步执行管理器：提交转换执行到线程池，立即返回 executionId；
 * 后台执行期间持续采集日志与阶段进度，前端通过 getStatus(id) 轮询。
 *
 * 说明：执行记录保存在内存，服务重启后清空（Demo 定位）；生产应接入持久化与分布式任务队列。
 */
@Service
public class AsyncExecManager {

    private static final Logger log = LoggerFactory.getLogger(AsyncExecManager.class);
    private static final Pattern STEP_STATS = Pattern.compile(
            "完成处理 \\(I=(\\d+), O=(\\d+), R=(\\d+), W=(\\d+), U=(\\d+), E=(\\d+)\\)");

    private final ConcurrentHashMap<String, ExecStatus> tasks = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "kettle-async-exec");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService logPoller = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "kettle-log-poller");
        t.setDaemon(true);
        return t;
    });

    private final TransMetaBuilder builder = new TransMetaBuilder();

    /** 提交异步执行，返回 executionId */
    public ExecStatus submit(TransformationSpec spec) {
        if (spec == null || spec.getSteps() == null || spec.getSteps().isEmpty()) {
            throw new IllegalArgumentException("转换至少需要一个 step");
        }
        final TransformationSpec copy = spec; // 调用方不会复用；如需严格隔离可深拷贝
        String id = System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 8);
        ExecStatus st = new ExecStatus();
        st.setId(id);
        st.setName(copy.getName());
        st.setStatus("PENDING");
        st.setProgress(0);
        st.setMessage("已排队，等待执行");
        st.setSubmittedAt(System.currentTimeMillis());
        tasks.put(id, st);

        executor.submit(() -> run(id, copy));
        return snapshot(st);
    }

    private void run(String id, TransformationSpec spec) {
        ExecStatus st = tasks.get(id);
        st.setStatus("RUNNING");
        st.setProgress(10);
        st.setMessage("正在构建转换元数据…");
        appendLog(st, "[INFO] 开始执行: " + spec.getName());

        Trans trans = null;
        ScheduledFuture<?> poller = null;
        try {
            TransMeta transMeta = builder.build(spec);
            trans = new Trans(transMeta);
            trans.setLogLevel(LogLevel.BASIC);

            final Trans transRef = trans;
            final ExecStatus stRef = st;
            trans.addTransListener(new TransAdapter() {
                @Override
                public void transStarted(Trans t) {
                    stRef.setProgress(30);
                    stRef.setMessage("转换已启动");
                    appendLog(stRef, "[INFO] 转换已启动");
                }
                @Override
                public void transActive(Trans t) {
                    if (stRef.getProgress() < 80) stRef.setProgress(80);
                    stRef.setMessage("转换执行中…");
                }
                @Override
                public void transFinished(Trans t) {
                    appendLog(stRef, "[INFO] 转换执行结束");
                }
            });

            // 每 300ms 拉取一次日志增量，实现滚动日志效果
            final AtomicInteger lastLogCount = new AtomicInteger(0);
            poller = logPoller.scheduleAtFixedRate(() -> {
                try {
                    pullLogDelta(transRef, stRef, lastLogCount);
                } catch (Exception ignore) { }
            }, 300, 300, TimeUnit.MILLISECONDS);

            trans.execute(null);
            trans.waitUntilFinished();

            // 收尾：拉取剩余日志，收集结果
            pullLogDelta(trans, st, lastLogCount);
            Result result = trans.getResult();

            ExecResult er = new ExecResult();
            er.setName(spec.getName());
            er.setSuccess(result.getResult() && result.getNrErrors() == 0);
            er.setErrors(result.getNrErrors());
            er.setLinesRead(result.getNrLinesRead());
            er.setLinesWritten(result.getNrLinesWritten());
            er.setLinesOutput(result.getNrLinesOutput());
            er.setLinesUpdated(result.getNrLinesUpdated());
            collectResultRows(trans, er);
            applyStatsFromLogs(st, er);
            er.setError(er.isSuccess() ? null : "转换执行失败，请查看日志中的错误行");
            er.setDurationMs(System.currentTimeMillis() - st.getSubmittedAt());

            st.setResult(er);
            st.setStatus(er.isSuccess() ? "SUCCESS" : "FAILED");
            st.setProgress(100);
            st.setMessage(er.isSuccess() ? "执行成功" : (er.getError() == null ? "执行失败" : er.getError()));
            log.info("异步执行完成: id={}, success={}", id, er.isSuccess());
        } catch (IllegalArgumentException e) {
            st.setStatus("FAILED");
            st.setProgress(100);
            st.setMessage("参数错误: " + e.getMessage());
            appendLog(st, "ERROR: " + e.getMessage());
        } catch (Exception e) {
            log.error("异步执行失败: id={}", id, e);
            st.setStatus("FAILED");
            st.setProgress(100);
            st.setMessage("执行异常: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
            appendLog(st, "ERROR: " + e.getMessage());
        } finally {
            if (poller != null) poller.cancel(false);
            st.setFinishedAt(System.currentTimeMillis());
        }
    }

    /** 把 Kettle 日志通道的新增部分追加到 ExecStatus.logs */
    private void pullLogDelta(Trans trans, ExecStatus st, AtomicInteger lastCount) {
        List<KettleLoggingEvent> events = KettleLogStore.getLogBufferFromTo(
                trans.getLogChannelId(), false, 0, 5000);
        if (events == null) return;
        int total = events.size();
        int from = lastCount.get();
        if (total <= from) return;
        for (int i = from; i < total; i++) {
            Object msg = events.get(i).getMessage();
            appendLog(st, "[" + events.get(i).getLevel() + "] " + (msg == null ? "" : msg));
        }
        lastCount.set(total);
    }

    private void appendLog(ExecStatus st, String line) {
        // Kettle 日志消息常含换行/Tab 等控制字符，直接序列化会产出非法 JSON
        // （浏览器 resp.json() 会抛错），这里统一清洗为单行。
        if (line == null) line = "";
        line = line.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
        synchronized (st.getLogs()) {
            st.getLogs().add(line);
        }
    }

    /** 与同步执行一致：Result 汇总为 0 时，从日志的「完成处理」行解析逐步统计兜底 */
    private void applyStatsFromLogs(ExecStatus st, ExecResult er) {
        long read = 0, written = 0, output = 0, updated = 0;
        synchronized (st.getLogs()) {
            for (String line : st.getLogs()) {
                Matcher m = STEP_STATS.matcher(line);
                if (m.find()) {
                    read += Long.parseLong(m.group(3));
                    written += Long.parseLong(m.group(4));
                    output += Long.parseLong(m.group(2));
                    updated += Long.parseLong(m.group(5));
                }
            }
        }
        if (er.getLinesWritten() == 0 && written > 0) er.setLinesWritten(written);
        if (er.getLinesRead() == 0 && read > 0) er.setLinesRead(read);
        if (er.getLinesOutput() == 0 && output > 0) er.setLinesOutput(output);
        if (er.getLinesUpdated() == 0 && updated > 0) er.setLinesUpdated(updated);
    }

    private void collectResultRows(Trans trans, ExecResult er) {
        List<RowMetaAndData> rows = trans.getResultRows();
        if (rows == null || rows.isEmpty()) return;
        RowMetaInterface meta = rows.get(0).getRowMeta();
        String[] names = meta.getFieldNames();
        List<String> columns = new ArrayList<>();
        for (String n : names) columns.add(n);
        er.setColumns(columns);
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
        er.setRows(dataRows);
    }

    /** 轮询状态；不存在返回 null */
    public ExecStatus getStatus(String id) {
        ExecStatus st = tasks.get(id);
        return st == null ? null : snapshot(st);
    }

    /** 深拷贝快照，避免轮询时读到正在修改的 logs */
    private ExecStatus snapshot(ExecStatus src) {
        ExecStatus s = new ExecStatus();
        s.setId(src.getId());
        s.setName(src.getName());
        s.setStatus(src.getStatus());
        s.setProgress(src.getProgress());
        s.setMessage(src.getMessage());
        s.setSubmittedAt(src.getSubmittedAt());
        s.setFinishedAt(src.getFinishedAt());
        s.setResult(src.getResult());
        synchronized (src.getLogs()) {
            s.setLogs(new ArrayList<>(src.getLogs()));
        }
        return s;
    }
}
