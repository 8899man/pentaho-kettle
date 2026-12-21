package com.demo.kettle.api;

import com.demo.kettle.model.MetaRecord;
import com.demo.kettle.model.TransformationSpec;
import com.demo.kettle.security.TenantContext;
import com.demo.kettle.service.MetadataStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 元数据仓库 REST 接口：画布转换的保存/列表/打开/重命名/删除/下载。
 *
 * 租户通过请求头 X-Tenant-Id 传递，缺省为 default（第一版不做鉴权，
 * 第五项「权限/多租户/审计」阶段再接入鉴权并强制此头）。
 */
@RestController
@RequestMapping("/api/meta")
public class MetaController {

    @Autowired
    private MetadataStore store;

    private String tenant(String header) {
        // 优先用拦截器写入的租户上下文（token 绑定的租户优先级最高，防伪造头）；
        // 未设置时回退到请求头（兼容无拦截器的单元测试场景）。
        String ctx = TenantContext.get();
        if (ctx != null && !TenantContext.DEFAULT_TENANT.equals(ctx)) return ctx;
        return (header == null || header.trim().isEmpty()) ? "default" : header;
    }

    @GetMapping("/list")
    public ApiResponse<List<MetaRecord>> list(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenant) {
        return ApiResponse.ok(store.list(tenant(tenant)));
    }

    @GetMapping("/{id}")
    public ApiResponse<MetaRecord> get(
            @PathVariable("id") String id,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenant) {
        MetaRecord rec = store.get(tenant(tenant), id);
        if (rec == null) {
            return ApiResponse.fail("404", "转换不存在: " + id);
        }
        return ApiResponse.ok(rec);
    }

    /** 保存：id 为空则新建，非空则覆盖更新 */
    @PostMapping("/save")
    public ApiResponse<MetaRecord> save(
            @RequestBody TransformationSpec spec,
            @RequestParam(value = "id", required = false) String id,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenant) {
        return ApiResponse.ok("保存成功", store.save(tenant(tenant), spec, id));
    }

    @PutMapping("/{id}/rename")
    public ApiResponse<MetaRecord> rename(
            @PathVariable("id") String id,
            @RequestParam("name") String name,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenant) {
        MetaRecord rec = store.rename(tenant(tenant), id, name);
        if (rec == null) {
            return ApiResponse.fail("404", "转换不存在: " + id);
        }
        return ApiResponse.ok("重命名成功", rec);
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(
            @PathVariable("id") String id,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenant) {
        boolean ok = store.delete(tenant(tenant), id);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("deleted", ok);
        return ApiResponse.ok("删除成功", data);
    }

    /** 下载已保存转换的 .ktr 文件 */
    @GetMapping(value = "/{id}/ktr", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> downloadKtr(
            @PathVariable("id") String id,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenant) {
        String xml = store.readKtr(tenant(tenant), id);
        if (xml == null) {
            return ResponseEntity.notFound().build();
        }
        String fileName = id + ".ktr";
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"" + fileName + "\"")
                .body(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
