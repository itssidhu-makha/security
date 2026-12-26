# Spring Security, OAuth2/OIDC & Keycloak Architecture Notes

## 1. Client `SecurityFilterChain` (PKCE & OIDC Logout)

### Question
Explain this code in detail:

```java
DefaultOAuth2AuthorizationRequestResolver pkceResolver =
        new DefaultOAuth2AuthorizationRequestResolver(repo, "/oauth2/authorization");
pkceResolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());

// RP-initiated OIDC logout
OidcClientInitiatedLogoutSuccessHandler logoutHandler = new OidcClientInitiatedLogoutSuccessHandler(repo);
logoutHandler.setPostLogoutRedirectUri("/{baseUrl}");

http.authorizeHttpRequests(auth -> auth
        .requestMatchers("/").permitAll()
        .anyRequest().authenticated())
    .oauth2Login(oauth2 -> oauth2.authorizationEndpoint(
        authz -> authz.authorizationRequestResolver(pkceResolver)
    ))
    .logout(logout -> logout.logoutSuccessHandler(logoutHandler));

return http.build();
```

### Answer
This code configures **Spring Security for an OAuth 2.0 / OpenID Connect (OIDC) client**, enforcing **PKCE** (Proof Key for Code Exchange) during login and setting up **RP-Initiated Logout** when a user signs out. It typically lives inside a `@Bean` method returning a `SecurityFilterChain` in a Spring Boot application.

#### Enforcing PKCE for Login
* **`DefaultOAuth2AuthorizationRequestResolver`:** Intercepts incoming requests to `/oauth2/authorization/{registrationId}` and builds the redirect URL to the Identity Provider (IdP) such as Keycloak.
* **`repo` (`ClientRegistrationRepository`):** Holds OAuth2 provider details (client ID, secret, authorization URI, etc.) loaded from `application.yml`.
* **`OAuth2AuthorizationRequestCustomizers.withPkce()`:** Generates a cryptographic `code_verifier`, hashes it into a `code_challenge`, and attaches `code_challenge` and `code_challenge_method=S256` to the login URL to protect the authorization code flow from interception.

#### Configuring OIDC RP-Initiated Logout
> *Note: "RPC" in the original comment is a common typo for **RP** (Relying Party).*

* **`OidcClientInitiatedLogoutSuccessHandler`:** Redirects the user to the IdP's `end_session_endpoint` upon logout so they are signed out of **both** your local application session and Keycloak.
* **`setPostLogoutRedirectUri("/{baseUrl}")`:** Tells Keycloak where to redirect the browser after logout (`{baseUrl}` resolves dynamically to your app's root URL). This URI must be registered in Keycloak's **Valid post logout redirect URIs**.

#### Wiring Everything into `HttpSecurity`
* **`authorizeHttpRequests(...)`:** Leaves `/` public (`permitAll()`) and requires authentication for all other routes.
* **`oauth2Login(...)`:** Plugs `pkceResolver` into the authorization endpoint so every login uses PKCE.
* **`logout(...)`:** Attaches `logoutHandler` so `/logout` triggers full OIDC single sign-out.
* **`http.build()`:** Compiles the rules into a `SecurityFilterChain`.

---

## 2. Bean Lifecycle & Execution Timing

### Question
I am using Keycloak. So this is just a bean that gets registered and is called only when a user hits `/logout`?

### Answer
**Not quite—the `@Bean` is registered once at application startup, and the `SecurityFilterChain` it builds runs on every HTTP request, though `logoutHandler` only executes when `/logout` is triggered.**

1. **At Application Startup (`@Bean` Creation):** Spring runs the `@Bean` method **once** at boot to build and register the `SecurityFilterChain`.
2. **On Every HTTP Request (The Filter Chain):** Every incoming request passes through security filters:
    * `AuthorizationFilter` checks `authorizeHttpRequests` rules on every request.
    * `OAuth2AuthorizationRequestRedirectFilter` activates when initiating login (`/oauth2/authorization/keycloak`), running `pkceResolver`.
    * `LogoutFilter` inspects every request to see if it matches `/logout`.
3. **Only When `/logout` Is Hit (`logoutHandler`):** When a `POST` request (with CSRF token) hits `/logout`, `LogoutFilter` clears the local session and invokes `OidcClientInitiatedLogoutSuccessHandler` to redirect the user to Keycloak's logout endpoint.

> **Keycloak Tip:** Configure **Valid post logout redirect URIs** (e.g., `http://localhost:8080/*`) in the Keycloak Admin Console to avoid *"Invalid redirect uri"* errors on logout.

---

## 3. Outbound `RestClient` with OAuth2 Token Interceptor

### Question
Explain this and what's the difference between this and the above one:

```java
@Bean
public RestClient gatewayRestClient(RestClient.Builder builder, OAuth2AuthorizedClientManager oauthClientManager) {
    // Automatically injects Bearer token and refreshes it via Refresh Token when expired
    OAuth2ClientHttpRequestInterceptor interceptor =
            new OAuth2ClientHttpRequestInterceptor(oauthClientManager);
    interceptor.setClientRegistrationIdResolver(request -> "keycloak");

    return builder.baseUrl("http://localhost:8090")
            .requestInterceptor(interceptor)
            .build();
}
```

### Answer
This `RestClient` bean configures an **outbound HTTP client** that automatically attaches a Keycloak Bearer access token to API calls your backend makes to `http://localhost:8090`, whereas the previous `SecurityFilterChain` protects **inbound** browser requests to your application.

#### Code Breakdown
* **`RestClient`:** Spring's modern synchronous HTTP client (introduced in Spring Framework 6.1 / Spring Boot 3.2).
* **`OAuth2AuthorizedClientManager`:** Retrieves stored access tokens for the active user or refreshes expired tokens automatically.
* **`OAuth2ClientHttpRequestInterceptor`:** Intercepts outgoing requests and adds `Authorization: Bearer <access_token>`.
* **`setClientRegistrationIdResolver(request -> "keycloak")`:** Links the interceptor to the `keycloak` client configuration in `application.yml`.
* **`baseUrl("http://localhost:8090")`:** Sets the base target URL (your API Gateway).

#### Key Differences

| Feature | `SecurityFilterChain` (Client) | `RestClient` (Outbound) |
| :--- | :--- | :--- |
| **Direction of Traffic** | **Inbound:** Protects your app's endpoints from unauthenticated users. | **Outbound:** Calls downstream APIs (`localhost:8090`) on behalf of the user. |
| **When It Runs** | Runs automatically as a servlet filter on every incoming HTTP request. | Runs only when your code injects and executes requests with `gatewayRestClient`. |
| **OAuth2 Role** | **OAuth2 Client** handling browser login (PKCE) and logout (OIDC). | **API Consumer** forwarding Bearer access tokens to a Resource Server. |

---

## 4. BFF `/profile` Controller (`OidcUser`)

### Question
Explain this:

```java
@GetMapping("/profile")
public Map<String, Object> profile(@AuthenticationPrincipal OidcUser oidcUser) {
    return Map.of(
        "username", oidcUser.getPreferredUsername(),
        "email", oidcUser.getEmail(),
        "idaTokenClaims", oidcUser.getClaims()
    );
}
```

### Answer
This Spring MVC REST endpoint retrieves the currently logged-in user's profile details and ID token claims from their active Keycloak session and returns them as JSON.

* **`@GetMapping("/profile")`:** Exposes a protected `GET /profile` endpoint.
* **`@AuthenticationPrincipal OidcUser oidcUser`:** Extracts the authenticated `OidcUser` from the `SecurityContext` (backed by the user's server-side session). `OidcUser` holds profile data and the decoded **ID Token**.
* **`Map.of(...)`:** Returns `preferred_username`, `email`, and all ID token claims via `oidcUser.getClaims()`. *(Note: `Map.of` throws a `NullPointerException` if any value—such as `email`—is `null` in Keycloak).*

---

## 5. Gateway `SecurityWebFilterChain` (OAuth2 Resource Server)

### Question
Explain this and how it is different from the client `SecurityFilterChain`:

```java
public class GatewaySecurityConfig {

    @Bean
    public SecurityWebFilterChain securityFilterChain(ServerHttpSecurity http) {
        http
            .csrf(ServerHttpSecurity.CsrfSpec::disable)
            .authorizeExchange(exchanges -> exchanges.anyExchange().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));

        return http.build();
    }
}
```

### Answer
This is a **reactive Spring Security configuration**... *(paste the rest of your notes here)*


This is a **reactive Spring Security configuration** for an API Gateway acting as an **OAuth2 Resource Server**, validating incoming Bearer JWT tokens rather than managing browser logins and sessions. *(Requires @Configuration and @EnableWebFluxSecurity annotations).* 

* **SecurityWebFilterChain & ServerHttpSecurity:** Built for Spring WebFlux (reactive Netty) used by Spring Cloud Gateway, rather than Spring MVC (Servlet).
* **.csrf(ServerHttpSecurity.CsrfSpec::disable):** Disables CSRF because requests are stateless and use Authorization: Bearer headers instead of cookies.
* **.authorizeExchange(...):** Requires every incoming request to be authenticated.
* **.oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults())):** Validates incoming JWT signatures, issuers, and expirations against Keycloak's public keys (JWKS), returning 401 Unauthorized if invalid or missing.

##### Key Differences

DimensionClient SecurityFilterChainGateway SecurityWebFilterChain
****OAuth2 Role****
**OAuth2 Client** (handles logins, sessions, logout).**OAuth2 Resource Server** (validates Bearer JWTs).
****Web Stack****
Servlet / Spring MVC (HttpSecurity).Reactive / WebFlux (ServerHttpSecurity).
****Unauthenticated Action****
Redirects (302) to Keycloak login page.Immediately returns 401 Unauthorized.
****State & CSRF****
Stateful (JSESSIONID cookie), CSRF enabled.Stateless (Authorization header), CSRF disabled.

#### 6. Resource Server Controller (Jwt) vs. BFF Controller (OidcUser)

#### Question
Explain this and its difference from the BFF controller:
public Map<String, Object> getOrders(@AuthenticationPrincipal Jwt jwt){
assert jwt.getExpiresAt() != null;
return Map.of(
"user", jwt.getClaimAsString("preferred_username"),
"tokenExpiresAt", jwt.getExpiresAt(),
"orders", List.of("order-1","order-2")
);
}

### Answer
This is a **Resource Server endpoint** (on the Gateway or a downstream microservice) that reads user claims directly from the incoming `Bearer` **JWT Access Token**, whereas the BFF `/profile` controller reads from a session-backed `OidcUser` **ID Token**.

* **`@AuthenticationPrincipal Jwt jwt`:** Injects the decoded **Access Token** (`Jwt`) validated from the `Authorization: Bearer <token>` header.
* **`assert jwt.getExpiresAt() != null;`:** Ensures the `exp` claim exists so `Map.of(...)` does not receive `null` *(note: Java `assert` only runs if `-ea` is enabled on the JVM)*.
* **`Map.of(...)`:** Extracts `preferred_username` and `exp` from the Access Token alongside mock order data.

#### Key Differences

| Dimension | BFF Controller (`/profile`) | Resource Server Controller (`getOrders`) |
| :--- | :--- | :--- |
| **Location** | **BFF / Client App** (browser-facing). | **Resource Server** (API Gateway / microservice). |
| **Injected Principal** | `OidcUser` (session-based user identity). | `Jwt` (stateless `Bearer` token). |
| **Token Type Read** | **ID Token** (proves user authentication to the client). | **Access Token** (authorizes API access). |
| **Authentication Mechanism** | Browser session cookie (`JSESSIONID`). | `Authorization: Bearer <jwt>` header sent by `gatewayRestClient`. |
</CreativeWritingPad>


### Scopes

#### Default vs. Optional Assignment

When you attach a Client Scope to a client in Keycloak, you choose between two behaviors:

* **Default:** Keycloak always runs the mappers in this scope whenever that client requests a token. *(Best if your app always talks to the API Gateway).*
* **Optional:** Keycloak only runs the mappers if the app explicitly asks for it in the login URL using the `scope` parameter (e.g., `scope=openid api-gateway-access`).

#### How to Set It Up in the Keycloak Admin UI

1. Go to **Client scopes** in the left menu and click **Create client scope**.
2. Name it `api-gateway-access`, keep **Type** as `None` (or `Default` if you want every single app in the entire realm to get it automatically), and click **Save**.
3. Open the **Mappers** tab -> **Configure a new mapper** -> select **Audience**.
4. Set **Included Custom Audience** to `api-gateway`, toggle **Add to access token** to `On`, and click **Save**.
5. Go to **Clients** -> select your app -> **Client scopes** tab -> click **Add client scope** -> select `api-gateway-access` -> choose **Default**.

#### How It Behaves at Runtime

* **Standard login (`scope=openid profile`):** Keycloak issues a normal token without `"api-gateway"` in the `aud` claim.
* **Explicit request (`scope=openid profile markets`):** Keycloak triggers `gateway-audience-mapper`, adds `"api-gateway"` to the `aud` array, and includes `"markets"` in the token's `"scope"` claim.

---

### Why Their Auth Flows Are Completely Different

Yes—structurally, `inventory-service` acts as an OAuth2 Client just like your BFF app, except it uses a non-interactive machine-to-machine (`client_credentials`) auth flow with no user login screen, no sessions, and no cookies.

| Dimension | BFF App (`bff-client`) | Inventory Service (`inventory-service`) |
| :--- | :--- | :--- |
| **Who is being authenticated?** | **A human user** (e.g., `alice`) using a browser. | **The service itself** (`inventory-service`) running in the background. |
| **OAuth2 Grant Type** | `authorization_code` + PKCE (interactive login redirect). | `client_credentials` (direct server-to-server `/token` call). |
| **Client Authentication** | `client_secret` (`bff-super-secret`). | `private_key_jwt` (signed with `private-key.pem`). |
| **Browser Redirects / Login UI?** | **Yes** (`oauth2Login()` redirects to Keycloak's login page). | **No** (no browser, no login form, no `/logout`). |
| **Session / Cookies (`JSESSIONID`)?** | **Stateful** (stores user tokens in HTTP session). | **Stateless** (stores service token in memory via `OAuth2AuthorizedClientService`). |
| **Token `sub` / `preferred_username`** | Alice's user ID & `"alice"`. | Service account ID & `"service-account-inventory-service"`. |

### Very Important:
Local clock check: Spring compares the stored expiresAt timestamp against the current system clock (Instant.now()), minus a default 60-second clock-skew buffer.

# Dual-Token Architecture in `inventory-service`

In a microservice architecture, `inventory-service` operates in **two distinct OAuth 2.0 / OIDC roles simultaneously**:

1. **OAuth2 Resource Server (Inbound):** Intercepts incoming HTTP requests, extracts the caller's Bearer JWT, and validates its signature and claims.
2. **OAuth2 Client (Outbound):** Authenticates itself as a machine-to-machine (M2M) client to Keycloak using `private_key_jwt`, caches its own access token, and attaches it to outbound calls made via `gatewayM2MRestClient`.

---

## Request & Token Flow

```text
[Caller / Gateway] ──(1. Inbound Bearer JWT: User "alice")──▶ [BearerTokenAuthenticationFilter]
                                                                       │
                                                              (Validates via NimbusJwtDecoder)
                                                                       │
                                                                       ▼
                                                              [Inventory Controller]
                                                                       │
[API Gateway :8090] ◀─(3. Outbound Bearer JWT: M2M Service)── [OAuth2ClientHttpRequestInterceptor]
                                                                       │
                                                              (2. Fetches/Refreshes via client_credentials)
                                                                       ▼
                                                                  [Keycloak]
```

---

## Side-by-Side Comparison of Spring Security Classes

| Stage / Responsibility | Inbound Token (Received by `inventory-service`) | Outbound Token (Sent by `inventory-service` via `gatewayM2MRestClient`) |
| :--- | :--- | :--- |
| **Spring Security Module** | **OAuth2 Resource Server** (`oauth2ResourceServer`) | **OAuth2 Client** (`oauth2Client`) |
| **Filter / Interceptor** | `BearerTokenAuthenticationFilter` (Servlet filter intercepting incoming requests) | `OAuth2ClientHttpRequestInterceptor` (`RestClient` interceptor modifying outgoing requests) |
| **Token Source** | Extracted from incoming `Authorization: Bearer ...` header via `DefaultBearerTokenResolver` | Requested from Keycloak's `/token` endpoint via `RestClientClientCredentialsTokenResponseClient` |
| **Token Representation** | `Jwt` (`org.springframework.security.oauth2.jwt.Jwt`) | `OAuth2AccessToken` (`org.springframework.security.oauth2.core.OAuth2AccessToken`) |
| **Wrapper / Context Object** | `JwtAuthenticationToken` (stored in `SecurityContextHolder` for the current request thread) | `OAuth2AuthorizedClient` (bundles `ClientRegistration` + `OAuth2AccessToken`) |
| **Cryptographic Operation** | **Verifies** signature using Keycloak's public JWKS via `NimbusJwtDecoder` + `JwtTimestampValidator` / `JwtIssuerValidator` | **Signs** a 60-second `client_assertion` JWT using `private-key.pem` via `NimbusJwtClientAuthenticationParametersConverter` |
| **Caching & Lifecycle** | Stateless validation per request (public JWKS keys are cached by `NimbusJwtDecoder`) | Cached in memory via `AuthorizedClientServiceOAuth2AuthorizedClientManager` + `InMemoryOAuth2AuthorizedClientService` (refreshed lazily 60s before expiry) |
| **Identity Represented** | The upstream caller (e.g., end-user `alice` via `bff-client`, or another microservice) | `inventory-service` itself (its Keycloak Service Account) |

---

## Key Architectural Takeaway

Because these two pipelines are independent in `SecurityConfig`:
* **Inbound security** populates `SecurityContextHolder` with the caller's `JwtAuthenticationToken`.
* **Outbound calls** via `gatewayM2MRestClient` ignore the incoming `SecurityContextHolder` identity and authenticate solely as the `inventory-service` machine identity (`sub` = service account).
