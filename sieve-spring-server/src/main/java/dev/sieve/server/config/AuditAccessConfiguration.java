package dev.sieve.server.config;

import dev.sieve.server.audit.AuditAccessInterceptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Puts the audit trail, the monitored portfolio, hit decisions and subject access reports behind
 * the bearer token {@code sieve.audit.read-token}: all hold customer data.
 */
@Configuration
public class AuditAccessConfiguration implements WebMvcConfigurer {

    private final ObjectProvider<SieveProperties> properties;

    /**
     * Creates the configuration.
     *
     * @param properties the Sieve settings, read lazily so web test slices without them still start
     */
    public AuditAccessConfiguration(ObjectProvider<SieveProperties> properties) {
        this.properties = properties;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AuditAccessInterceptor(properties))
                .addPathPatterns(
                        "/api/v1/audit",
                        "/api/v1/audit/**",
                        "/api/v1/monitoring",
                        "/api/v1/monitoring/**",
                        "/api/v1/decisions",
                        "/api/v1/decisions/**",
                        "/api/v1/subject-access/**");
    }
}
