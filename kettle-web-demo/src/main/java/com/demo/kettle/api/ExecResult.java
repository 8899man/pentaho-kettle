package com.demo.kettle.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 转换执行结果。供画布执行面板展示：成败、统计、日志、结果行数据。
 */
public class ExecResult {

    private boolean success;
    private String name;
    private long errors;
    private long linesRead;
    private long linesWritten;
    private long linesOutput;
    private long linesUpdated;
    private List<String> logs = new ArrayList<>();
    /** 结果行：每行是一个 字段名->值 的映射；表头顺序由 columns 给出 */
    private List<String> columns = new ArrayList<>();
    private List<Map<String, Object>> rows = new ArrayList<>();
    private String error;
    private long durationMs;

    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public long getErrors() { return errors; }
    public void setErrors(long errors) { this.errors = errors; }
    public long getLinesRead() { return linesRead; }
    public void setLinesRead(long linesRead) { this.linesRead = linesRead; }
    public long getLinesWritten() { return linesWritten; }
    public void setLinesWritten(long linesWritten) { this.linesWritten = linesWritten; }
    public long getLinesOutput() { return linesOutput; }
    public void setLinesOutput(long linesOutput) { this.linesOutput = linesOutput; }
    public long getLinesUpdated() { return linesUpdated; }
    public void setLinesUpdated(long linesUpdated) { this.linesUpdated = linesUpdated; }
    public List<String> getLogs() { return logs; }
    public void setLogs(List<String> logs) { this.logs = logs; }
    public List<String> getColumns() { return columns; }
    public void setColumns(List<String> columns) { this.columns = columns; }
    public List<Map<String, Object>> getRows() { return rows; }
    public void setRows(List<Map<String, Object>> rows) { this.rows = rows; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }
}
