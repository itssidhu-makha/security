# Microservices OAuth2 / OIDC Security Architecture (Keycloak + Spring Security)

This project demonstrates an end-to-end OAuth2 / OpenID Connect (OIDC) security architecture using **Keycloak**, a **Backend-for-Frontend (BFF)** service, an **API Gateway**, and a **Downstream Resource Server**.

---

## Architecture Overview

```text
┌──────────┐     1. OIDC Login (PKCE)      ┌──────────────────────────┐
│          │ ────────────────────────────► │         Keycloak         │
│          │ ◄──────────────────────────── │   (localhost:8180)       │
│  Browser │    ID + Access + Refresh      │   Realm: demo-realm      │
│          │                               └──────────────────────────┘
│          │     2. Session Cookie                      ▲
│          │        (BFF_SESSION_ID)                    │ 4. Validate JWT
└────┬─────┘                                            │    (JWKS / Issuer)
     │                                                  │
     ▼                                                  │
┌──────────────────────────┐   3. Bearer JWT    ┌───────┴──────────────────┐
│       BFF Service        │ ─────────────────► │       API Gateway        │
│    (localhost:8080)      │   (aud:api-gateway)│    (localhost:8090)      │
│  Client: bff-client      │                    │  Validates aud & injects │
└──────────────────────────┘                    │  X-Gateway-Secret        │
                                                └───────┬──────────────────┘
                                                        │
                                                        │ 5. Bearer JWT +
                                                        │    X-Gateway-Secret
                                                        ▼
                                                ┌──────────────────────────┐
                                                │    Downstream Service    │
                                                │    (127.0.0.1:8081)      │
                                                │  / (Public)              │
                                                │  /api/orders (Protected) │
                                                └──────────────────────────┘
```

### Services & Ports

| Service | Host / Port | Role |
| :--- | :--- | :--- |
| **Keycloak** | `http://localhost:8180` | Identity Provider (`demo-realm`) issuing tokens with `preferred_username` and `api-gateway` audience. |
| **BFF Service** | `http://localhost:8080` | Handles browser login via Authorization Code + PKCE (`S256`), manages user session, and forwards Bearer tokens via `RestClient`. |
| **API Gateway** | `http://localhost:8090` | OAuth2 Resource Server validating `aud: api-gateway`, stripping/injecting `X-Gateway-Secret`, and routing `/api/orders/**`. |
| **Downstream Service** | `http://127.0.0.1:8081` | OAuth2 Resource Server exposing `/` publicly and restricting `/api/orders` to authenticated requests arriving via the API Gateway. |

---

## Component Breakdown & File References

### 1. Keycloak Identity Provider
* **Configuration File:** `keycloak-import/demo-realm.json`
* **Key Setup:**
    * Explicitly defines built-in OIDC scopes (`openid`, `profile`, `email`) alongside the custom `markets` scope under `clientScopes`.
    * `openid` is included in the access token scope so Spring Security can call Keycloak's `/userinfo` endpoint without receiving a `403 Forbidden`.
    * `profile` maps Keycloak's `username` attribute to `preferred_username` for Spring Security's principal lookup.
    * `markets` uses an audience mapper (`gateway-audience-mapper`) to add `"api-gateway"` to the JWT `aud` claim.
    * Configures `bff-client` (Authorization Code + PKCE `S256`, optional `markets` scope) and test user `alice`.

### 2. BFF Service (`localhost:8080`)
* **Configuration Files:**
    * `bff-service/src/main/resources/application.yml`
    * `bff-service/src/main/java/.../SecurityConfig.java`
* **Key Setup:**
    * Authenticates users via OAuth2 Authorization Code flow with PKCE (`S256`) and stores session state in an HTTP-only `BFF_SESSION_ID` cookie (`SameSite=Lax`).
    * Requests `openid`, `markets`, and `profile` scopes and resolves the principal name from `preferred_username`.
    * Supports RP-initiated OIDC logout redirecting back to `{baseUrl}/`.
    * Configures `gatewayRestClient` with `OAuth2ClientHttpRequestInterceptor` to automatically attach the Bearer access token and refresh it silently via the Refresh Token when calling the API Gateway (`http://localhost:8090`).

### 3. API Gateway (`localhost:8090`)
* **Configuration Files:**
    * `api-gateway/src/main/resources/application.yml`
    * `api-gateway/src/main/java/.../SecurityConfig.java`
* **Key Setup:**
    * Acts as a stateless reactive OAuth2 Resource Server requiring authentication on all routes.
    * Validates incoming JWTs against Keycloak's `issuer-uri` and enforces that the `aud` claim contains `api-gateway`.
    * Uses default gateway filters (`RemoveRequestHeader` followed by `AddRequestHeader`) to strip any spoofed `X-Gateway-Secret` header from external callers and inject the trusted secret before routing `/api/orders/**` to `http://127.0.0.1:8081`.

### 4. Downstream Service (`127.0.0.1:8081`)
* **Configuration Files:**
    * `downstream-service/src/main/resources/application.yml`
    * `downstream-service/src/main/java/.../SecurityConfig.java`
    * `downstream-service/src/main/java/.../BaseController.java`
* **Key Setup:**
    * Binds strictly to `127.0.0.1:8081` and validates incoming JWTs (`issuer-uri` and `audiences: api-gateway`).
    * Permits unauthenticated access to `/` (`BaseController#home`).
    * Protects `/api/orders/**` (`BaseController#getOrders`) with a custom authorization check requiring both a valid JWT and the matching `X-Gateway-Secret` header, blocking direct bypass calls with `403 Forbidden`.

---

## Running & Testing Locally

### 1. Start Keycloak
Run Keycloak with `--import-realm` pointing to `keycloak-import/demo-realm.json` on port `8180`.

### 2. Start the Spring Boot Services
Start each application in its own terminal:
1. `downstream-service` on port `8081`
2. `api-gateway` on port `8090`
3. `bff-service` on port `8080`

### 3. Verify Security Behavior
1. **Public Downstream Endpoint:** `GET http://localhost:8081/` returns `200 OK` without authentication.
2. **Direct Downstream Bypass Attempt:** `GET http://localhost:8081/api/orders` with a valid Bearer token returns `403 Forbidden` because `X-Gateway-Secret` is missing.
3. **End-to-End Flow via BFF:** Open `http://localhost:8080`, log in at Keycloak as `alice` / `password`, and call the BFF endpoint backed by `gatewayRestClient` to retrieve `alice`'s orders via `http://localhost:8090/api/orders` (`200 OK`).

---

## Moving to Docker Compose / Kubernetes (Production Hardening)

* **Network Isolation:** Replace the local `X-Gateway-Secret` check with container network isolation—use `expose: ["8081"]` (instead of `ports`) on an internal bridge network in Docker Compose, or a `ClusterIP` Service with a `NetworkPolicy` restricted to `app: api-gateway` pods in Kubernetes.
* **Issuer vs. JWK Set URI:** When containers reach Keycloak over internal Docker/Kubernetes DNS (`http://keycloak:8080/realms/demo-realm`) while browsers log in via the external URL (`http://localhost:8180/realms/demo-realm`), configure both `issuer-uri` (external URL) and `jwk-set-uri` (internal URL) in `api-gateway` and `downstream-service`.

## How the BFF Requests & Refreshes Tokens from Keycloak

Token acquisition and renewal are handled automatically by **Spring Security OAuth2 Client** inside `bff-service` (`localhost:8080`)—no manual HTTP token-exchange code is required. When `.oauth2Login(...)` and `OAuth2ClientHttpRequestInterceptor` are configured, Spring Security implements the standard **OAuth2 Authorization Code + PKCE (`S256`)** and **Refresh Token** flows out of the box.

```text
┌──────────┐                                  ┌────────────────────────┐     ┌──────────────────┐
│ Browser  │                                  │      BFF Service       │     │     Keycloak     │
│          │                                  │   (localhost:8080)     │     │ (localhost:8180) │
└────┬─────┘                                  └───────────┬────────────┘     └────────┬─────────┘
     │  1. GET /orders (unauthenticated)                  │                           │
     │ ─────────────────────────────────────────────────► │                           │
     │                                                    │                           │
     │  2. 302 Redirect to /auth + PKCE code_challenge    │                           │
     │ ◄───────────────────────────────────────────────── │                           │
     │                                                    │                           │
     │  3. User authenticates (alice / password)          │                           │
     │ ─────────────────────────────────────────────────────────────────────────────► │
     │                                                    │                           │
     │  4. 302 Redirect to /login/oauth2/code/keycloak?code=...                       │
     │ ◄───────────────────────────────────────────────────────────────────────────── │
     │                                                    │                           │
     │  5. GET /login/oauth2/code/keycloak?code=...       │                           │
     │ ─────────────────────────────────────────────────► │                           │
     │                                                    │  6. POST /token           │
     │                                                    │     (code + code_verifier │
     │                                                    │      + Basic client auth) │
     │                                                    │ ────────────────────────► │
     │                                                    │                           │
     │                                                    │  7. ID + Access + Refresh │
     │                                                    │ ◄──────────────────────── │
     │  8. Set-Cookie: BFF_SESSION_ID                     │                           │
     │ ◄───────────────────────────────────────────────── │                           │
```

---

### 1. Initial Login Flow (`OAuth2LoginAuthenticationFilter` -> Keycloak `/token`)

When an unauthenticated user accesses a protected BFF endpoint:

1. **Authorization Redirect (`/auth`):** `OAuth2AuthorizationRequestRedirectFilter` generates a PKCE `code_verifier` and `code_challenge`, saves them in the HTTP session, and redirects the browser to Keycloak's authorization endpoint (`http://localhost:8180/realms/demo-realm/protocol/openid-connect/auth`) with `client_id=bff-client` and `scope=openid markets profile`.
2. **Authorization Code Callback:** After `alice` authenticates, Keycloak redirects the browser back to `http://localhost:8080/login/oauth2/code/keycloak?code=...&state=...`.
3. **Server-to-Server Token Exchange (`/token`):** `OAuth2LoginAuthenticationFilter` intercepts the callback and delegates to `OidcAuthorizationCodeAuthenticationProvider`. This provider sends a direct server-to-server `POST` request from the BFF (`8080`) to Keycloak's token endpoint (`http://localhost:8180/realms/demo-realm/protocol/openid-connect/token`) containing:
    * `grant_type=authorization_code`
    * `code=<authorization_code>`
    * `code_verifier=<pkce_verifier>`
    * `Authorization: Basic <base64(bff-client:bff-super-secret)>` (via `client-authentication-method: client_secret_basic`)
4. **Server-Side Session Storage:** Keycloak validates the authorization code, client credentials, and PKCE verifier, then returns the **ID Token**, **Access Token**, and **Refresh Token**. Spring Security stores them server-side inside an `OAuth2AuthorizedClient` tied to the user's `BFF_SESSION_ID` cookie (`HttpSessionOAuth2AuthorizedClientRepository`).

---

### 2. Outbound API Calls & Automatic Token Refresh (`OAuth2ClientHttpRequestInterceptor`)

When the authenticated user calls `GET http://localhost:8080/orders` and the BFF invokes `gatewayRestClient`:

1. **Session Lookup:** `OAuth2ClientHttpRequestInterceptor` intercepts the outbound `RestClient` request before it leaves the BFF and loads the `OAuth2AuthorizedClient` registered under `"keycloak"` for the current session.
2. **Expiration Check & Silent Renewal:**
    * **Valid Access Token:** If the token is still within its `300s` lifespan (`accessTokenLifespan: 300`), the interceptor injects `Authorization: Bearer <access_token>` into the request to `http://localhost:8090/api/orders`.
    * **Expired Access Token:** `RefreshTokenOAuth2AuthorizedClientProvider` automatically sends a `POST` request to Keycloak's `/token` endpoint with `grant_type=refresh_token` and `refresh_token=<refresh_token>`, stores the newly issued tokens in the session, and attaches the fresh Bearer token to the outbound API Gateway request.

---

### Summary of Responsibilities

| Component | Owner | Responsibility |
| :--- | :--- | :--- |
| **`OAuth2AuthorizationRequestRedirectFilter`** | Spring Security (`bff-service`) | Initiates the OIDC login redirect and attaches the PKCE `code_challenge`. |
| **`OAuth2LoginAuthenticationFilter`** | Spring Security (`bff-service`) | Exchanges the temporary `code`, `code_verifier`, and `client_secret` for ID, Access, and Refresh tokens at `/token`. |
| **`HttpSessionOAuth2AuthorizedClientRepository`** | Spring Security (`bff-service`) | Keeps Access and Refresh tokens server-side in memory/session linked to `BFF_SESSION_ID`. |
| **`OAuth2ClientHttpRequestInterceptor`** | Spring Security (`bff-service`) | Reads the stored Access Token for `gatewayRestClient`, silently refreshes it via `/token` if expired, and injects `Authorization: Bearer ...`. |
| **Keycloak `/protocol/openid-connect/token`** | Keycloak (`8180`) | Standard OIDC token endpoint that mints and signs JWTs according to `demo-realm` scopes and mappers. |
