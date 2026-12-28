package dev.donjoy.config;

import dev.donjoy.service.LoginStore;
import dev.donjoy.utils.LoginInterceptor;
import dev.donjoy.utils.RefreshTokenInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Set;

@Configuration
public class MvcConfig implements WebMvcConfigurer {
    private final LoginStore store;
    private final Set<Long> adminIds;

    public MvcConfig(LoginStore store, @Value("${donjoy.admin-ids:}") Set<Long> adminIds) {
        this.store = store;
        this.adminIds = adminIds;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RefreshTokenInterceptor(store)).order(0);
        registry.addInterceptor(new LoginInterceptor(adminIds)).order(1);
    }
}
