package org.oauth.bffclient.controller;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

@RestController
public class BffController {
    private final RestClient gatewayRestClient;

    public BffController(RestClient gatewayRestClient){
        this.gatewayRestClient = gatewayRestClient;
    }

    @GetMapping("/")
    public String home(){
        return "Public Home. Go to /profile or /orders to trigger Keycloak PKCE login.";
    }

    @GetMapping("/profile")
    public Map<String, Object> profile(@AuthenticationPrincipal OidcUser oidcUser){
        return Map.of(
                "username", oidcUser.getPreferredUsername(),
        "email", oidcUser.getEmail(),
        "idaTokenClaims", oidcUser.getClaims()

        );
    }

    @GetMapping("/orders")
    public ResponseEntity<?> getOrderViaGateway(){
        // Token is attached automatically by OAuth2ClientHttpRequestInterceptor
        try {
            Map<String, Object> body = gatewayRestClient.get()
                    .uri("/api/orders")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return ResponseEntity.ok(body);
        } catch (RestClientResponseException ex) {
            // Exposes the REAL error from Gateway (8090) or Orders (8081) instead of triggering a login loop!
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of(
                            "downstreamStatus", ex.getStatusCode().value(),
                            "downstreamError", ex.getResponseBodyAsString()
                    ));
        }
    }
}
