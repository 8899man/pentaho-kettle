package com.demo.kettle.service;

import com.demo.kettle.api.BuildResult;
import com.demo.kettle.builder.JobMetaBuilder;
import com.demo.kettle.model.JobSpec;
import org.pentaho.di.job.JobMeta;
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
 * 作业构建服务：把 JobSpec 翻译成 Kettle .kjb，可选落盘。
 */
@Service
public class JobBuildService {

    private static final Logger log = LoggerFactory.getLogger(JobBuildService.class);

    private final JobMetaBuilder builder = new JobMetaBuilder();

    @Value("${kettle.web.save-to-disk:false}")
    private boolean saveToDisk;

    @Value("${kettle.web.output-dir:output/api}")
    private String outputDir;

    public BuildResult build(JobSpec spec) {
        if (spec == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (spec.getEntries() == null || spec.getEntries().isEmpty()) {
            throw new IllegalArgumentException("作业至少需要一个 entry");
        }

        log.info("构建作业: name={}, entries={}, hops={}", spec.getName(),
                spec.getEntries().size(), spec.getHops() == null ? 0 : spec.getHops().size());

        JobMeta jobMeta;
        String xml;
        try {
            jobMeta = builder.build(spec);
            xml = jobMeta.getXML();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Kettle 作业构建失败: " + e.getMessage(), e);
        }

        String savedPath = null;
        if (saveToDisk) {
            savedPath = persist(spec.getName(), xml);
        }
        return new BuildResult(
                jobMeta.getName(),
                jobMeta.nrJobEntries(),
                jobMeta.getJobhops().size(),
                xml,
                savedPath
        );
    }

    private String persist(String name, String xml) {
        try {
            String safeName = (name == null || name.trim().isEmpty())
                    ? "job" : name.replaceAll("[^a-zA-Z0-9_\\-]", "_");
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
            Path dir = Paths.get(outputDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path file = dir.resolve(safeName + "_" + ts + ".kjb");
            Files.write(file, xml.getBytes(StandardCharsets.UTF_8));
            log.info("作业已落盘: {}", file);
            return file.toString();
        } catch (IOException e) {
            throw new IllegalStateException("写入 .kjb 文件失败: " + e.getMessage(), e);
        }
    }
}
