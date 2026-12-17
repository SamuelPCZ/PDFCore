package com.example.pdf.config;

import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;

@Configuration(proxyBeanMethods = false)
public class PdfSecurityConfiguration {
    private final boolean enabled;

    public PdfSecurityConfiguration(Environment environment) {
        enabled = environment.acceptsProfiles(Profiles.of("prod", "production"))
                || environment.getProperty("pdfcore.auth.enabled", Boolean.class, false);
    }

    @Bean
    InMemoryUserDetailsManager pdfCoreUsers(Environment environment) {
        if (!enabled) {
            return new InMemoryUserDetailsManager();
        }

        String username = environment.getProperty("PDFCORE_USERNAME");
        String password = environment.getProperty("PDFCORE_PASSWORD");
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            throw new IllegalStateException("Configura PDFCORE_USERNAME y PDFCORE_PASSWORD para habilitar la autenticación.");
        }
        if (username.indexOf(':') >= 0) {
            throw new IllegalStateException("PDFCORE_USERNAME no puede contener dos puntos.");
        }

        var encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        return new InMemoryUserDetailsManager(User.withUsername(username)
                .password(encoder.encode(password)).roles("USER").build());
    }

    @Bean
    SecurityFilterChain pdfSecurity(HttpSecurity http, InMemoryUserDetailsManager users,
                                    @Value("${spring.servlet.multipart.max-request-size}") DataSize requestLimit)
            throws Exception {
        http.requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .addFilterAfter(new PdfRequestSizeFilter(requestLimit.toBytes()), AuthorizationFilter.class);
        if (!enabled) {
            return http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                    .csrf(AbstractHttpConfigurer::disable).build();
        }

        var entryPoint = new BasicAuthenticationEntryPoint();
        entryPoint.setRealmName("PDFCore");
        var provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8());
        var basic = new BasicAuthenticationFilter(new ProviderManager(provider), entryPoint);
        var maskedTokens = new XorCsrfTokenRequestAttributeHandler();

        // Authenticate before CSRF validation so missing credentials receive a Basic challenge.
        return http.addFilterBefore(basic, CsrfFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.csrfTokenRequestHandler(new CsrfTokenRequestHandler() {
                    @Override
                    public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> token) {
                        maskedTokens.handle(request, response, token);
                    }

                    @Override
                    public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
                        // Use the header so rejected uploads do not require parsing multipart data.
                        return request.getHeader(token.getHeaderName()) == null
                                ? null : maskedTokens.resolveCsrfTokenValue(request, token);
                    }
                }))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler((request, response, exception) -> {
                            if (SecurityContextHolder.getContext().getAuthentication() == null) {
                                entryPoint.commence(request, response,
                                        new InsufficientAuthenticationException("HTTP Basic credentials required"));
                            } else {
                                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            }
                        }))
                .build();
    }
}
