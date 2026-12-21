package com.demo.kettle.api;

import java.util.ArrayList;
import java.util.List;

/**
 * 异步执行状态（供前端轮询）。
 * status: PENDING / RUNNING / SUCCESS / FAILED；progress: 0-100；
 * logs 为增量日志（可滚动展示），result 为执行完成后的完整结果。
 */
public class ExecStatus {

    private String id;
    private String name;
    private String status;
    private int progress;
    private String message;
    private List<String> logs = new ArrayList<>();
    private ExecResult result;
    private long submittedAt;
    private long finishedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getProgress() { return progress; }
    public void setProgress(int progress) { this.progress = progress; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public List<String> getLogs() { return logs; }
    public void setLogs(List<String> logs) { this.logs = logs; }
    public ExecResult getResult() { return result; }
    public void setResult(ExecResult result) { this.result = result; }
    public long getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(long submittedAt) { this.submittedAt = submittedAt; }
    public long getFinishedAt() { return finishedAt; }
    public void setFinishedAt(long finishedAt) { this.finishedAt = finishedAt; }
}
