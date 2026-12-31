package org.oauth.downstreamservice.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Value("${gateway.secret}")
    private String gatewaySecret;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .authorizeHttpRequests(
                auth -> auth.
                        requestMatchers("/").permitAll()
                        .requestMatchers("/api/order/**")
                        .access((authentication, context)->{
                            boolean isAuthenticated = authentication.get().isAuthenticated() && !(authentication.get() instanceof AnonymousAuthenticationToken);
                            String header = context.getRequest().getHeader("X-Gateway-Secret");
                            return new AuthorizationDecision(isAuthenticated && gatewaySecret.equals(header));
                        })
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));

        return http.build();
    }
}
