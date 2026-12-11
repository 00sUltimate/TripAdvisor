package com.ultimate00s.tripadvisor.common.config;

import com.ultimate00s.tripadvisor.common.writemode.WriteModeInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WriteModeConfig implements WebMvcConfigurer {

    private final WriteModeInterceptor interceptor;

    public WriteModeConfig(WriteModeInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor);
    }
}
