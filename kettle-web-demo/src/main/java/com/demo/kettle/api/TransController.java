package com.demo.kettle.api;

import com.demo.kettle.builder.TransMetaBuilder;
import com.demo.kettle.model.TransformationSpec;
import com.demo.kettle.service.TransBuildService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Kettle Web 版核心 REST 接口。
 *
 * POST /api/trans/build  —— 前端画布 JSON -> .ktr XML
 * GET  /api/trans/steps   —— 返回支持的 step 类型，供前端渲染组件面板
 * GET  /api/trans/health  —— 健康检查
 */
@RestController
@RequestMapping("/api/trans")
public class TransController {

    @Autowired
    private TransBuildService buildService;

    @PostMapping("/build")
    public ApiResponse<BuildResult> build(@RequestBody TransformationSpec spec) {
        return ApiResponse.ok("转换构建成功", buildService.build(spec));
    }

    @GetMapping("/steps")
    public ApiResponse<Map<String, String>> supportedSteps() {
        Map<String, String> steps = new LinkedHashMap<>(TransMetaBuilder.SUPPORTED_STEPS);
        return ApiResponse.ok(steps);
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("status", "UP");
        info.put("engine", "Kettle Engine 9.2");
        info.put("supportedSteps", TransMetaBuilder.SUPPORTED_STEPS.size());
        return ApiResponse.ok(info);
    }
}
