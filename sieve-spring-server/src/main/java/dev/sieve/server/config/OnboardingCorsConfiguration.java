package dev.sieve.server.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Lets the configured web origins call the onboarding endpoints from a browser, so the dashboard's
 * onboarding page can screen on this server ({@code #/onboard?api=...}).
 */
@Configuration
public class OnboardingCorsConfiguration implements WebMvcConfigurer {

    private final ObjectProvider<SieveProperties> properties;

    /**
     * Creates the configuration.
     *
     * @param properties holds the allowed origins; absent in test slices that do not load them
     */
    public OnboardingCorsConfiguration(ObjectProvider<SieveProperties> properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        SieveProperties p = properties.getIfAvailable();
        if (p == null
                || p.onboarding() == null
                || p.onboarding().allowedOrigins() == null
                || p.onboarding().allowedOrigins().isEmpty()) {
            return;
        }
        registry.addMapping("/api/v1/onboarding/**")
                .allowedOrigins(p.onboarding().allowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST")
                .allowedHeaders("Content-Type");
    }
}
