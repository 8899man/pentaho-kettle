package com.demo.kettle.service;

import com.demo.kettle.api.BuildResult;
import com.demo.kettle.builder.TransMetaBuilder;
import com.demo.kettle.model.TransformationSpec;
import org.pentaho.di.trans.TransMeta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * 转换构建服务：把前端 JSON 翻译成 Kettle .ktr，可选落盘。
 * 这是 Web 版 Kettle 的服务端核心，纯内存构建，无状态、可水平扩展。
 */
@Service
public class TransBuildService {

    private static final Logger log = LoggerFactory.getLogger(TransBuildService.class);

    private final TransMetaBuilder builder = new TransMetaBuilder();

    /** 是否把生成的 .ktr 落盘，默认关闭（仅返回 XML 更安全） */
    @Value("${kettle.web.save-to-disk:false}")
    private boolean saveToDisk;

    /** 落盘目录 */
    @Value("${kettle.web.output-dir:output/api}")
    private String outputDir;

    public BuildResult build(TransformationSpec spec) {
        if (spec == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (spec.getSteps() == null || spec.getSteps().isEmpty()) {
            throw new IllegalArgumentException("转换至少需要一个 step");
        }

        log.info("构建转换: name={}, steps={}, hops={}",
                spec.getName(), spec.getSteps().size(),
                spec.getHops() == null ? 0 : spec.getHops().size());

        TransMeta transMeta;
        String xml;
        try {
            transMeta = builder.build(spec);
            xml = transMeta.getXML();
        } catch (IllegalArgumentException e) {
            // 参数/配置错误（如不支持的 step、缺字段）交给 400 处理器
            throw e;
        } catch (Exception e) {
            // Kettle 引擎内部异常视为 500
            throw new IllegalStateException("Kettle 转换构建失败: " + e.getMessage(), e);
        }

        String savedPath = null;
        if (saveToDisk) {
            savedPath = persist(spec.getName(), xml);
        }

        return new BuildResult(
                transMeta.getName(),
                transMeta.nrSteps(),
                transMeta.getTransHops().size(),
                xml,
                savedPath
        );
    }

    private String persist(String name, String xml) {
        try {
            String safeName = (name == null || name.trim().isEmpty())
                    ? "trans" : name.replaceAll("[^a-zA-Z0-9_\\-]", "_");
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
            Path dir = Paths.get(outputDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path file = dir.resolve(safeName + "_" + ts + ".ktr");
            Files.write(file, xml.getBytes(StandardCharsets.UTF_8));
            log.info("已落盘: {}", file);
            return file.toString();
        } catch (IOException e) {
            throw new IllegalStateException("写入 .ktr 文件失败: " + e.getMessage(), e);
        }
    }
}
