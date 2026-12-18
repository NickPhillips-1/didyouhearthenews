package com.newsrater.config;

import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * Servlet session security. Tests with {@code WebEnvironment.NONE} do not load this chain.
 * Do not match the H2 console with {@code PathRequest.toH2Console()}: canary turns the console off
 * and that matcher then crashes startup.
 */
@Configuration
@EnableWebSecurity
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {

    private final CorsConfigurationSource corsConfigurationSource;

    public SecurityConfig(CorsConfigurationSource corsConfigurationSource) {
        this.corsConfigurationSource = corsConfigurationSource;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable);
        http.formLogin(AbstractHttpConfigurer::disable);
        http.httpBasic(AbstractHttpConfigurer::disable);
        http.logout(AbstractHttpConfigurer::disable);
        http.requestCache(cache -> {
            cache.disable();
        });
        http.cors(cors -> cors.configurationSource(corsConfigurationSource));
        http.headers(headers -> headers.frameOptions(frame -> {
            frame.sameOrigin();
        }));
        http.securityContext(context -> context
                .securityContextRepository(new HttpSessionSecurityContextRepository()));
        http.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(
                (request, response, authException) -> writeUnauthorized(response)));
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.PUT, "/api/account/onboarding").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/account/finish").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/management/access").permitAll()
                .requestMatchers("/api/cluster/**", "/api/management/**").authenticated()
                .requestMatchers("/error", "/actuator/health").permitAll()
                .anyRequest().permitAll());
        return http.build();
    }

    private static void writeUnauthorized(HttpServletResponse response) throws java.io.IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"message\":\"Sign in to continue.\"}");
    }
}
