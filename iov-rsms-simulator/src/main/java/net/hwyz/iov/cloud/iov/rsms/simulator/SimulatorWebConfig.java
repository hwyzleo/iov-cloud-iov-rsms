package net.hwyz.iov.cloud.iov.rsms.simulator;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class SimulatorWebConfig implements WebMvcConfigurer {
    private final SimulatorAuthInterceptor authInterceptor;

    public SimulatorWebConfig(SimulatorAuthInterceptor authInterceptor) {
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor).addPathPatterns("/api/rsms-sim/**");
    }
}
