package com.demo.kettle.api;

import com.demo.kettle.security.ApiInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 跨域配置。
 *
 * 画布原型是纯静态单文件 HTML，既由 Spring Boot 托管（同源），
 * 也支持用户直接以 file:// 打开后调用本服务。后者属于跨域请求，
 * 因此需要开放 CORS。原型阶段允许所有来源；生产环境应收敛为白名单。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Autowired
    private ApiInterceptor apiInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 鉴权 + 租户上下文 + 审计：覆盖所有 API，排除预检请求
        registry.addInterceptor(apiInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns();
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }
}
