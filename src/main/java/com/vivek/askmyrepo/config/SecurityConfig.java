package com.vivek.askmyrepo.config;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Configuration
public class SecurityConfig {

    @Value("${app.frontend-url:http://localhost:5173}")
    private String frontendUrl;

    @Value("${spring.app.cors.allowed-origins:}")
    private List<String> extraAllowedOrigins;

    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
        var matcher = PathPatternRequestMatcher.withDefaults();
        var apiEndpoints = new OrRequestMatcher(
                matcher.matcher("/me"),
                matcher.matcher("/repos/**"),
                matcher.matcher("/ask"),
                matcher.matcher("/admin/**")
        );

        AuthenticationEntryPoint unauthorizedJsonEntryPoint = (request, response, authException) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"Please sign in with GitHub to continue.\"}");
        };

        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/ping", "/error", "/oauth2/**", "/login/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(o -> o.defaultSuccessUrl(frontendUrl, true))
                .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                        unauthorizedJsonEntryPoint,
                        apiEndpoints))
                .logout(l -> l
                        .invalidateHttpSession(true)
                        .deleteCookies("SESSION", "JSESSIONID")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        Set<String> origins = new LinkedHashSet<>();
        addNormalizedOrigin(origins, frontendUrl);
        if (extraAllowedOrigins != null) {
            for (String origin : extraAllowedOrigins) {
                addNormalizedOrigin(origins, origin);
            }
        }

        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.copyOf(origins));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private void addNormalizedOrigin(Set<String> origins, String origin) {
        if (origin == null) return;
        String trimmed = origin.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (!trimmed.isEmpty()) {
            origins.add(trimmed);
        }
    }
}