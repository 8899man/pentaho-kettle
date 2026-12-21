package com.demo.kettle.api;

import com.demo.kettle.builder.JobMetaBuilder;
import com.demo.kettle.model.JobSpec;
import com.demo.kettle.service.JobBuildService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 作业 REST 接口：JobSpec -> .kjb。
 *
 * POST /api/job/build   —— 前端作业定义 -> .kjb XML
 * GET  /api/job/entries —— 返回支持的作业项类型，供前端渲染组件面板
 */
@RestController
@RequestMapping("/api/job")
public class JobController {

    @Autowired
    private JobBuildService buildService;

    @PostMapping("/build")
    public ApiResponse<BuildResult> build(@RequestBody JobSpec spec) {
        return ApiResponse.ok("作业构建成功", buildService.build(spec));
    }

    @GetMapping("/entries")
    public ApiResponse<Map<String, String>> supportedEntries() {
        return ApiResponse.ok(new LinkedHashMap<>(JobMetaBuilder.SUPPORTED_ENTRIES));
    }
}
