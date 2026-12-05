package com.connecta.backend.config;

import com.connecta.backend.auth.controller.ProblemDetailAccessHandlers;
import com.connecta.backend.auth.controller.SessionActivityFilter;
import com.connecta.backend.auth.service.session.SessionService;
import com.connecta.backend.auth.service.token.TokenService;
import com.connecta.backend.user.domain.Roles;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableMethodSecurity
class SecurityConfig {
    private static final String[] PUBLIC_PATHS = {
        "/actuator/health",
        "/api/auth/register", "/api/auth/login", "/api/auth/refresh", "/api/auth/logout",
        "/api/auth/password-reset-requests", "/api/auth/password-resets",
        "/api/setup/**",
        "/api/invitations/preview", "/api/invitations/accept-new",

        "/api/realtime/uploads/*",

        "/api/meta/oauth/callback", "/api/meta/instagram/callback",

        "/api/meta/webhooks",

        "/api/meta/deauthorize", "/api/meta/data-deletion", "/api/meta/data-deletion/*",

        "/ws/inbox",

        "/api/files/*",
        "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"
    };

    private static final String[] PRODUCT_CATEGORY_PATHS = {
        "/api/organizations/*/product-categories", "/api/organizations/*/product-categories/*"
    };

    private static final String[] META_CONNECTION_PATHS = {"/api/organizations/*/meta/**"};

    private static final String[] ASSIGNMENT_PATHS = {
        "/api/organizations/*/conversations/*/assignment", "/api/organizations/*/conversations/*/assignments"
    };

    private static final String[] ANALYTICS_PATHS = {"/api/organizations/*/analytics/**"};

    private static final List<String> ALLOWED_METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, SessionService sessions, RoleHierarchy roleHierarchy,
            @Value("${app.metrics.scrape-token:}") String scrapeToken) throws Exception {
        ProblemDetailAccessHandlers errors = new ProblemDetailAccessHandlers();
        return http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(PUBLIC_PATHS).permitAll()

                        .requestMatchers("/api/admin/organizations", "/api/admin/users/**").hasRole(Roles.OWNER)

                        .requestMatchers("/api/admin/**").hasRole(Roles.ADMIN)

                        .requestMatchers(HttpMethod.POST, PRODUCT_CATEGORY_PATHS).hasRole(Roles.ADMIN)
                        .requestMatchers(HttpMethod.PUT, PRODUCT_CATEGORY_PATHS).hasRole(Roles.ADMIN)
                        .requestMatchers(HttpMethod.DELETE, PRODUCT_CATEGORY_PATHS).hasRole(Roles.ADMIN)
                        .requestMatchers(ASSIGNMENT_PATHS).hasRole(Roles.ADMIN)
                        .requestMatchers(META_CONNECTION_PATHS).hasRole(Roles.ADMIN)
                        .requestMatchers(ANALYTICS_PATHS).hasRole(Roles.ADMIN)

                        .requestMatchers("/actuator/prometheus").access(new MetricsScrapeAccess(scrapeToken, roleHierarchy))
                        .requestMatchers("/actuator/**").hasRole(Roles.ADMIN)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .bearerTokenResolver(ignoreTokenOnPublicPaths())
                        .jwt(j -> j.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                .addFilterAfter(new SessionActivityFilter(sessions), BearerTokenAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .build();
    }

    private static BearerTokenResolver ignoreTokenOnPublicPaths() {
        RequestMatcher publicPaths = new OrRequestMatcher(Arrays.stream(PUBLIC_PATHS)
                .map(path -> (RequestMatcher) PathPatternRequestMatcher.withDefaults().matcher(path))
                .toList());
        DefaultBearerTokenResolver defaults = new DefaultBearerTokenResolver();
        return request -> publicPaths.matches(request) ? null : defaults.resolve(request);
    }

    @Bean
    RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.fromHierarchy(
                Roles.AUTHORITY_PREFIX + Roles.OWNER + " > " + Roles.AUTHORITY_PREFIX + Roles.ADMIN + "\n"
                + Roles.AUTHORITY_PREFIX + Roles.ADMIN + " > " + Roles.AUTHORITY_PREFIX + Roles.AGENT);
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(TokenService.CLAIM_ROLES);
        authorities.setAuthorityPrefix(Roles.AUTHORITY_PREFIX);
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") String origins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).toList());
        config.setAllowedMethods(ALLOWED_METHODS);
        config.setAllowedHeaders(List.of("*"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
