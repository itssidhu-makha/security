Got it—keeping both roles in inventory-service makes it a hybrid service: it acts as an OAuth2 Resource Server when called by your BFF via the Gateway, and as an OAuth2 Client (private_key_jwt) when calling your Orders service via the Gateway.
Here is how both flows chain together in a single request:
1. User Flow (bff-client / client-secret): Browser (alice) → BFF (8080) → Gateway (8090) → Inventory Service (8082) (validates alice's JWT)
2. M2M Flow (inventory-service / client-jwt): Inventory Service (8082) → Keycloak (gets M2M token via private_key_jwt) → Gateway (8090) → Orders Service (8081) (validates inventory-service's JWT)
