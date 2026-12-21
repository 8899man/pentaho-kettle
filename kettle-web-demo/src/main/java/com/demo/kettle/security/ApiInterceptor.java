package com.demo.kettle.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.HashMap;
import java.util.Map;

/**
 * API 拦截器：统一处理 API Key 鉴权、租户上下文、审计日志。
 *
 * - 鉴权默认关闭（kettle.web.auth-enabled=false），Demo 开箱即用；
 *   开启后要求在 X-API-Key 头携带有效 token。
 * - token 配置格式：逗号分隔，每项为 "token" 或 "token:tenant"；
 *   带 :tenant 的 token 会把该租户写入 TenantContext，忽略客户端伪造的 X-Tenant-Id。
 * - 每个 /api/** 请求结束都会写一条审计日志。
 */
@Component
public class ApiInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ApiInterceptor.class);
    private static final String ATTR_START = "kettle_audit_start";
    private static final String ATTR_PRINCIPAL = "kettle_audit_principal";

    @Value("${kettle.web.auth-enabled:false}")
    private boolean authEnabled;

    /** 逗号分隔的 token，形如 k1, k2:teamA */
    @Value("${kettle.web.api-tokens:}")
    private String apiTokens;

    private final AuditService auditService;
    private final ObjectMapper mapper = new ObjectMapper();

    public ApiInterceptor(AuditService auditService) {
        this.auditService = auditService;
    }

    /** 解析 token -> tenant 映射 */
    private Map<String, String> tokenMap() {
        Map<String, String> m = new HashMap<>();
        if (apiTokens == null || apiTokens.trim().isEmpty()) return m;
        for (String raw : apiTokens.split(",")) {
            String item = raw.trim();
            if (item.isEmpty()) continue;
            int i = item.indexOf(':');
            if (i > 0) m.put(item.substring(0, i).trim(), item.substring(i + 1).trim());
            else m.put(item, null);
        }
        return m;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        request.setAttribute(ATTR_START, System.currentTimeMillis());
        Map<String, String> tokens = tokenMap();

        String principal = "anonymous";
        if (authEnabled) {
            String key = request.getHeader("X-API-Key");
            if (key == null || !tokens.containsKey(key)) {
                writeUnauthorized(response, "无效或缺失的 API Key");
                // 401 也要记审计
                auditService.record(tenantFromHeader(request), principal,
                        request.getMethod(), request.getRequestURI(), 401, 0);
                return false;
            }
            principal = "apikey:" + key;
            String mappedTenant = tokens.get(key);
            if (mappedTenant != null && !mappedTenant.isEmpty()) {
                TenantContext.set(mappedTenant); // token 绑定租户，忽略客户端伪造头
            } else {
                TenantContext.set(tenantFromHeader(request));
            }
        } else {
            TenantContext.set(tenantFromHeader(request));
        }
        request.setAttribute(ATTR_PRINCIPAL, principal);
        return true;
    }

    private String tenantFromHeader(HttpServletRequest request) {
        String h = request.getHeader("X-Tenant-Id");
        return (h == null || h.trim().isEmpty()) ? TenantContext.DEFAULT_TENANT : h;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) throws Exception {
        try {
            Long start = (Long) request.getAttribute(ATTR_START);
            long dur = start == null ? 0 : System.currentTimeMillis() - start;
            String principal = (String) request.getAttribute(ATTR_PRINCIPAL);
            auditService.record(TenantContext.get(), principal == null ? "anonymous" : principal,
                    request.getMethod(), request.getRequestURI(), response.getStatus(), dur);
        } finally {
            TenantContext.clear();
        }
    }

    private void writeUnauthorized(HttpServletResponse response, String msg) throws java.io.IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        Map<String, Object> body = new HashMap<>();
        body.put("success", false);
        body.put("code", "401");
        body.put("message", msg);
        body.put("data", null);
        response.getWriter().write(mapper.writeValueAsString(body));
    }
}
