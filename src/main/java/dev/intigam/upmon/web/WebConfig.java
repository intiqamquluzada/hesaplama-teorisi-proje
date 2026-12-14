package dev.intigam.upmon.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final ProtocolInterceptor protocolInterceptor;

    public WebConfig(ProtocolInterceptor protocolInterceptor) {
        this.protocolInterceptor = protocolInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(protocolInterceptor)
                .addPathPatterns(UploadController.BASE, UploadController.BASE + "/**");
    }
}
