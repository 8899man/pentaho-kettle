package com.demo.kettle;

import com.demo.kettle.builder.TransMetaBuilder;
import com.demo.kettle.model.TransformationSpec;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.pentaho.di.core.KettleEnvironment;
import org.pentaho.di.trans.TransMeta;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * 最小可运行 Demo：前端 JSON -> Kettle TransMeta -> .ktr XML 文件。
 *
 * 这验证了 Web 版 Kettle 最核心的一条链路：
 *   浏览器画布产出 JSON  ->  后端翻译成 Kettle 元数据  ->  生成可被 Spoon/Carte 执行的 .ktr
 */
public class KettleJsonDemo {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        String jsonPath = args.length > 0 ? args[0] : "src/main/resources/demo-transformation.json";
        String outPath = args.length > 1 ? args[1] : "output/demo_trans.ktr";

        // Kettle 引擎必须先初始化（加载插件、数据库驱动等）
        // Karaf/OSGI 初始化失败不影响内置 step 的元数据构建，降级为告警继续
        try {
            KettleEnvironment.init();
        } catch (Throwable t) {
            System.out.println("[WARN] Kettle 环境初始化出现非致命告警（OSGI/Karaf 相关）: " + t.getMessage());
        }
        System.out.println("[1/5] Kettle 环境初始化完成");

        // 读取前端 JSON
        TransformationSpec spec = MAPPER.readValue(new File(jsonPath), TransformationSpec.class);
        System.out.println("[2/5] 读取前端 JSON: " + spec.getName()
                + "，steps=" + spec.getSteps().size() + "，hops=" + spec.getHops().size());

        // 翻译成 TransMeta
        TransMeta transMeta = new TransMetaBuilder().build(spec);
        System.out.println("[3/5] 构建 TransMeta 完成，步骤数=" + transMeta.nrSteps());

        // 序列化为 .ktr XML
        String xml = transMeta.getXML();
        Files.createDirectories(Paths.get(outPath).getParent());
        Files.write(Paths.get(outPath), xml.getBytes(StandardCharsets.UTF_8));
        System.out.println("[4/5] 写出 .ktr 文件: " + outPath + " (" + xml.length() + " 字节)");

        // 回读验证：证明生成的 XML 能被 Kettle 正确解析（关键验证点）
        TransMeta reparsed = new TransMeta(outPath);
        System.out.println("[5/5] 回读验证通过: 名称=" + reparsed.getName()
                + "，步骤数=" + reparsed.nrSteps()
                + "，跳数=" + reparsed.getTransHops().size());

        System.out.println("\n=== 生成 XML 片段（前 12 行）===");
        String[] lines = xml.split("\\n");
        for (int i = 0; i < Math.min(12, lines.length); i++) {
            System.out.println(lines[i]);
        }

        // Kettle 的 Karaf/Felix 容器会启动非 daemon 线程阻止 JVM 退出，
        // 命令行 Demo 完成后主动退出（Web API 模式不适用，勿在 Application 中调用）。
        System.exit(0);
    }
}
