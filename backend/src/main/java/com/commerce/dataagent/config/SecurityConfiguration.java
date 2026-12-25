package com.commerce.dataagent.config;

import com.commerce.dataagent.mapper.AccountMapper;
import com.commerce.dataagent.security.SessionCredentialsFilter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AccountMapper accountMapper) throws Exception {
        return http
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/", "/shop", "/shop/**", "/admin", "/admin/**",
                                "/api/health", "/api/auth/csrf", "/api/auth/login", "/error").permitAll()
                        // 公开注册只开放写入这一个入口，仍受 CSRF 保护。
                        .requestMatchers(HttpMethod.POST, "/api/auth/register").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/media/**", "/api/public/catalog/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/session").authenticated()
                        .requestMatchers("/api/customer/**").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.DELETE, "/api/admin/media/**").hasRole("ADMIN")
                        .requestMatchers("/api/admin/knowledge/**", "/api/admin/evaluation/**").hasRole("ADMIN")
                        .requestMatchers("/api/admin/fulfillment/**", "/api/admin/analytics/**", "/api/admin/agent/**", "/api/admin/business/**")
                                .hasAnyRole("OPERATOR", "ADMIN")
                        .anyRequest().denyAll())
                .formLogin(login -> login
                        .loginProcessingUrl("/api/auth/login")
                        .successHandler((request, response, auth) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT))
                        .failureHandler((request, response, exception) ->
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED))
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((request, response, auth) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, exception) ->
                        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
                .requestCache(cache -> cache.disable())
                // 会话凭据版本在授权之前核对，改密后的旧会话不再进入业务接口。
                .addFilterAfter(new SessionCredentialsFilter(accountMapper), SecurityContextHolderFilter.class)
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
