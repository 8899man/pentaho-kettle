package com.demo.kettle.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * 审计服务：把每次 API 调用追加写到审计日志文件（按租户分文件），
 * 记录时间/租户/主体/方法/路径/结果/耗时。
 *
 * Demo 用文件审计，零外部依赖；生产可替换为 syslog/ES/消息队列。
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    @Value("${kettle.web.audit-dir:output/audit}")
    private String auditDir;

    @Value("${kettle.web.audit-enabled:true}")
    private boolean enabled;

    private final SimpleDateFormat tsFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS");

    public synchronized void record(String tenant, String principal, String method,
                                    String uri, int status, long durationMs) {
        if (!enabled) return;
        String line = String.format("%s | tenant=%s | user=%s | %s %s | status=%d | %dms%n",
                tsFormat.format(new Date()), safe(tenant), safe(principal),
                method, uri, status, durationMs);
        try {
            Path dir = Paths.get(auditDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path file = dir.resolve(safe(tenant) + ".log");
            Files.write(file, line.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("审计日志写入失败: {}", e.getMessage());
        }
    }

    private String safe(String s) {
        if (s == null || s.trim().isEmpty()) return "default";
        return s.replaceAll("[^a-zA-Z0-9_\\-@.]", "_");
    }
}
