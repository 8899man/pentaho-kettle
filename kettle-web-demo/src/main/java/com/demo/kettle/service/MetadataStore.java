package com.demo.kettle.service;

import com.demo.kettle.builder.TransMetaBuilder;
import com.demo.kettle.model.MetaRecord;
import com.demo.kettle.model.TransformationSpec;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 元数据仓库：把画布转换定义（TransformationSpec）持久化到本地 JSON 文件。
 *
 * 设计要点：
 * 1) 按 tenant 分目录隔离（output/metadata/{tenant}/），为多租户预留；
 * 2) 每条记录 = 一个 {id}.json（含 spec + 元信息）+ 一个 {id}.ktr（构建产物）；
 * 3) 使用 Jackson 序列化，字段顺序稳定、可读，便于人工查看和版本管理；
 * 4) 纯文件系统、零外部依赖，符合 Demo 定位；生产可替换为 DB 实现同一接口。
 */
@Service
public class MetadataStore {

    private static final Logger log = LoggerFactory.getLogger(MetadataStore.class);

    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    @Value("${kettle.web.meta-dir:output/metadata}")
    private String metaDir;

    private final TransMetaBuilder builder = new TransMetaBuilder();

    /** 生成 id：时间戳 + 随机短串，避免并发碰撞 */
    private String newId() {
        return System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private Path tenantDir(String tenant) {
        String t = (tenant == null || tenant.trim().isEmpty()) ? "default" : safe(tenant);
        return Paths.get(metaDir).toAbsolutePath().normalize().resolve(t);
    }

    private String safe(String s) {
        return s.replaceAll("[^a-zA-Z0-9_\\-]", "_");
    }

    /** 保存（新增或更新）。id 为空则新建；返回最终记录。 */
    public synchronized MetaRecord save(String tenant, TransformationSpec spec, String id) {
        if (spec == null || spec.getSteps() == null || spec.getSteps().isEmpty()) {
            throw new IllegalArgumentException("转换至少需要一个 step");
        }
        Path dir = tenantDir(tenant);
        String recId = (id == null || id.trim().isEmpty()) ? newId() : safe(id);
        Path file = dir.resolve(recId + ".json");
        long now = System.currentTimeMillis();

        MetaRecord rec;
        if (Files.exists(file)) {
            try {
                rec = mapper.readValue(file.toFile(), MetaRecord.class);
                rec.setUpdatedAt(now);
            } catch (IOException e) {
                throw new IllegalStateException("读取已有元数据失败: " + e.getMessage(), e);
            }
        } else {
            rec = new MetaRecord();
            rec.setId(recId);
            rec.setCreatedAt(now);
            rec.setUpdatedAt(now);
        }
        rec.setName(spec.getName() == null || spec.getName().trim().isEmpty()
                ? "未命名转换" : spec.getName());
        rec.setSpec(spec);

        // 同步构建 .ktr 落盘（保存后即可下载、可被 Spoon 打开）
        try {
            String xml = builder.build(spec).getXML();
            Path ktr = dir.resolve(recId + ".ktr");
            Files.write(ktr, xml.getBytes(StandardCharsets.UTF_8));
            rec.setKtrPath(dir.relativize(ktr).toString());
        } catch (Exception e) {
            log.warn("保存时构建 .ktr 失败（不影响 spec 保存）: {}", e.getMessage());
        }

        try {
            Files.createDirectories(dir);
            Files.write(file, mapper.writeValueAsBytes(rec),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("保存元数据失败: " + e.getMessage(), e);
        }
        log.info("元数据已保存: tenant={}, id={}, name={}", tenant, recId, rec.getName());
        return rec;
    }

    /** 列出某租户下全部转换的摘要（按更新时间倒序）。 */
    public synchronized List<MetaRecord> list(String tenant) {
        Path dir = tenantDir(tenant);
        if (!Files.isDirectory(dir)) {
            return new ArrayList<>();
        }
        try {
            return Files.list(dir)
                    .filter(p -> p.toString().endsWith(".json"))
                    .map(p -> {
                        try {
                            return mapper.readValue(p.toFile(), MetaRecord.class);
                        } catch (IOException e) {
                            log.warn("跳过无法解析的元数据文件 {}: {}", p, e.getMessage());
                            return null;
                        }
                    })
                    .filter(r -> r != null)
                    .sorted(Comparator.comparingLong(MetaRecord::getUpdatedAt).reversed())
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new IllegalStateException("列出元数据失败: " + e.getMessage(), e);
        }
    }

    /** 读取单条完整记录。 */
    public synchronized MetaRecord get(String tenant, String id) {
        Path file = tenantDir(tenant).resolve(safe(id) + ".json");
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return mapper.readValue(file.toFile(), MetaRecord.class);
        } catch (IOException e) {
            throw new IllegalStateException("读取元数据失败: " + e.getMessage(), e);
        }
    }

    /** 重命名（同时更新 spec.name 与记录 name）。 */
    public synchronized MetaRecord rename(String tenant, String id, String newName) {
        MetaRecord rec = get(tenant, id);
        if (rec == null) {
            return null;
        }
        if (newName == null || newName.trim().isEmpty()) {
            throw new IllegalArgumentException("新名称不能为空");
        }
        rec.setName(newName);
        if (rec.getSpec() != null) {
            rec.getSpec().setName(newName);
        }
        rec.setUpdatedAt(System.currentTimeMillis());
        // 重新构建 ktr 以反映新名称
        try {
            if (rec.getSpec() != null) {
                String xml = builder.build(rec.getSpec()).getXML();
                Files.write(tenantDir(tenant).resolve(safe(id) + ".ktr"),
                        xml.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            log.warn("重命名后重建 .ktr 失败: {}", e.getMessage());
        }
        try {
            Files.write(tenantDir(tenant).resolve(safe(id) + ".json"), mapper.writeValueAsBytes(rec),
                    StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("重命名失败: " + e.getMessage(), e);
        }
        return rec;
    }

    /** 删除记录及其 .ktr。 */
    public synchronized boolean delete(String tenant, String id) {
        Path dir = tenantDir(tenant);
        Path json = dir.resolve(safe(id) + ".json");
        Path ktr = dir.resolve(safe(id) + ".ktr");
        boolean any = false;
        try {
            if (Files.exists(json)) { Files.delete(json); any = true; }
            if (Files.exists(ktr)) { Files.delete(ktr); }
        } catch (IOException e) {
            throw new IllegalStateException("删除元数据失败: " + e.getMessage(), e);
        }
        log.info("元数据已删除: tenant={}, id={}", tenant, id);
        return any;
    }

    /** 读取已保存记录的 .ktr 内容（供下载）。 */
    public synchronized String readKtr(String tenant, String id) {
        Path ktr = tenantDir(tenant).resolve(safe(id) + ".ktr");
        if (!Files.exists(ktr)) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(ktr), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取 .ktr 失败: " + e.getMessage(), e);
        }
    }

    /**
     * 首次启动把 resources 下的内置示例导入到 default 租户，便于开箱即用。
     * 仅当该租户仓库为空时执行，避免覆盖用户改动。
     */
    public synchronized void importBuiltinExamples() {
        Path dir = tenantDir("default");
        if (Files.isDirectory(dir)) {
            try {
                if (Files.list(dir).anyMatch(p -> p.toString().endsWith(".json"))) {
                    return;
                }
            } catch (IOException ignored) { }
        }
        String[] examples = {"demo-transformation.json", "demo-csv-to-table.json", "demo-execute.json"};
        for (String ex : examples) {
            try {
                java.io.InputStream in = getClass().getClassLoader().getResourceAsStream(ex);
                if (in == null) continue;
                TransformationSpec spec = mapper.readValue(in, TransformationSpec.class);
                MetaRecord rec = save("default", spec, null);
                log.info("已导入内置示例: {} -> {}", ex, rec.getId());
            } catch (Exception e) {
                log.warn("导入内置示例 {} 失败: {}", ex, e.getMessage());
            }
        }
    }
}
