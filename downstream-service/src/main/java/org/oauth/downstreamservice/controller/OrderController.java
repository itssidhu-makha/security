package org.oauth.downstreamservice.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class OrderController {

    @GetMapping("/api/orders")
    public Map<String, Object> getOrders(@AuthenticationPrincipal Jwt jwt){
        assert jwt.getExpiresAt() != null;
        return Map.of(
                "user", jwt.getClaimAsString("preferred_username"),
                "tokenExpiresAt", jwt.getExpiresAt(),
                "orders", List.of("order-1","order-2")
        );
    }
}
