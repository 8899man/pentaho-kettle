package com.demo.kettle.security;

/**
 * 租户上下文：用 ThreadLocal 保存当前请求的租户 id，供服务层做数据隔离。
 * 由 ApiInterceptor 在请求进入时设置、结束时清理。
 */
public final class TenantContext {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();
    public static final String DEFAULT_TENANT = "default";

    private TenantContext() {}

    public static void set(String tenant) {
        CURRENT.set(tenant == null || tenant.trim().isEmpty() ? DEFAULT_TENANT : tenant);
    }

    public static String get() {
        String t = CURRENT.get();
        return t == null ? DEFAULT_TENANT : t;
    }

    public static void clear() {
        CURRENT.remove();
    }
}
