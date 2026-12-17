package app.schedease;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class WebConfig implements WebMvcConfigurer {
    private final AuthInterceptor auth;
    private final String[] corsOrigins;

    WebConfig(AuthInterceptor auth, @Value("${app.cors-origins}") String[] corsOrigins) {
        this.auth = auth;
        this.corsOrigins = corsOrigins;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(auth)
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/auth/signup", "/api/auth/login", "/api/health", "/api/google/callback");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // Tokens travel in a header, not cookies, so no credentials are allowed cross-origin.
        registry.addMapping("/api/**").allowedOrigins(corsOrigins)
                .allowedMethods("GET", "POST", "PUT", "DELETE");
    }
}
