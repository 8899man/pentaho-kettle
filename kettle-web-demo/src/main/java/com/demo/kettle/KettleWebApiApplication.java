package com.demo.kettle;

import org.pentaho.di.core.KettleEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import javax.annotation.PostConstruct;

/**
 * Kettle Web 版 REST 服务启动类。
 * 启动时初始化 Kettle 引擎环境（加载插件、数据库驱动、密码编码器配置）。
 */
@SpringBootApplication
public class KettleWebApiApplication {

    private static final Logger log = LoggerFactory.getLogger(KettleWebApiApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(KettleWebApiApplication.class, args);
    }

    @PostConstruct
    public void initKettle() {
        try {
            KettleEnvironment.init();
            log.info("Kettle 引擎环境初始化完成");
        } catch (Throwable t) {
            // Karaf/OSGI 初始化失败不影响内置 step 的元数据构建（TableInput/CsvInput 等
            // 均为 kettle-engine 内置插件，不依赖 OSGI）。记录告警但允许服务继续启动，
            // 否则会因 Karaf 目录问题导致整个 API 不可用。
            log.warn("Kettle 环境初始化出现非致命告警（OSGI/Karaf 相关），服务继续启动: {}",
                    t.getMessage());
        }
    }
}
