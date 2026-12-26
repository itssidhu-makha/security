package org.oauth.inventoryservice.controller;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {
    private final RestClient gatewayM2MRestClient;

    public InventoryController(RestClient gatewayM2MRestClient){
        this.gatewayM2MRestClient = gatewayM2MRestClient;
    }

    @GetMapping
    public Map<String, Object> getInventoryWithOrders(@AuthenticationPrincipal Jwt jwt){

        Map<String, Object> orderResponse = gatewayM2MRestClient.get()
                .uri("/api/orders")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        //bff-client
        assert orderResponse != null;
        return Map.of(
                "whichUserIsCallingInventory" , jwt.getClaimAsString("preferred_username"),
                "InboundClientAzp", jwt.getClaimAsString("azp"),
                "Inventory Items" , List.of("lap-01","lap-02"),
                "downstreamOrdersCall", orderResponse

        );
    }

}
