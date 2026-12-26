# Keycloak Realm Import Configuration (`demo-realm`)

This file is a **Keycloak realm import/export configuration** that declaratively defines a realm named `demo-realm`, its session and token lifetimes, an OAuth2/OIDC client (`bff-client`) with PKCE, logout redirects, and a custom audience claim, plus a seeded test user (`alice`).

You can import this JSON directly into Keycloak on startup (e.g., via `--import-realm` or a Docker volume mount) or through the Admin Console.

---

## Complete Valid Realm JSON (`demo-realm.json`)

```json
{
  "realm": "demo-realm",
  "enabled": true,
  "accessTokenLifespan": 300,
  "ssoSessionIdleTimeout": 1800,
  "ssoSessionMaxLifespan": 36000,
  "clients": [
    {
      "clientId": "bff-client",
      "enabled": true,
      "clientAuthenticatorType": "client-secret",
      "secret": "bff-super-secret",
      "standardFlowEnabled": true,
      "directAccessGrantsEnabled": false,
      "redirectUris": [
        "http://localhost:8080/login/oauth2/code/keycloak"
      ],
      "webOrigins": [
        "http://localhost:8080"
      ],
      "attributes": {
        "pkce.code.challenge.method": "S256",
        "post.logout.redirect.uris": "http://localhost:8080/*"
      },
      "protocolMappers": [
        {
          "name": "gateway-audience-mapper",
          "protocol": "openid-connect",
          "protocolMapper": "oidc-audience-mapper",
          "config": {
            "included.custom.audience": "api-gateway",
            "access.token.claim": "true"
          }
        }
      ]
    }
  ],
  "users": [
    {
      "username": "alice",
      "enabled": true,
      "email": "alice@example.com",
      "firstName": "Alice",
      "lastName": "Smith",
      "credentials": [
        {
          "type": "password",
          "value": "password",
          "temporary": false
        }
      ]
    }
  ]
}
```

---

## 1. Realm & Token/Session Lifetimes

```json
{
  "realm": "demo-realm",
  "enabled": true,
  "accessTokenLifespan": 300,
  "ssoSessionIdleTimeout": 1800,
  "ssoSessionMaxLifespan": 36000
}
```

* **`"realm": "demo-realm"` & `"enabled": true`:** Creates and activates the `demo-realm` tenant/isolation boundary in Keycloak.
* **`"accessTokenLifespan": 300`:** Access tokens expire in **300 seconds (5 minutes)**. This short lifetime pairs well with Spring Security's `OAuth2ClientHttpRequestInterceptor` / `OAuth2AuthorizedClientManager`, which automatically refreshes the access token using the refresh token once it expires.
* **`"ssoSessionIdleTimeout": 1800`:** The user's Keycloak SSO session expires after **1,800 seconds (30 minutes)** of inactivity.
* **`"ssoSessionMaxLifespan": 36000`:** Even if active, the Keycloak SSO session cannot exceed **36,000 seconds (10 hours)** before requiring a fresh login.

---

## 2. Client Configuration (`bff-client`)

### Core Client & Grant Settings

```json
{
  "clientId": "bff-client",
  "enabled": true,
  "clientAuthenticatorType": "client-secret",
  "secret": "bff-super-secret",
  "standardFlowEnabled": true,
  "directAccessGrantsEnabled": false
}
```

* **`"clientId": "bff-client"`:** Matches `spring.security.oauth2.client.registration.keycloak.client-id` in your BFF Spring Boot application.
* **`"clientAuthenticatorType": "client-secret"` & `"secret": "bff-super-secret"`:** Marks this as a **confidential client** that authenticates to Keycloak's token endpoint using a client secret. *(Note: Hardcoding `"bff-super-secret"` in plain text is fine for local development, but use environment variables or secrets in production).*
* **`"standardFlowEnabled": true`:** Enables the **Authorization Code Flow** (the standard interactive login flow used by your BFF + PKCE).
* **`"directAccessGrantsEnabled": false`:** Disables the legacy **Resource Owner Password Credentials (ROPC)** grant (`password` grant), which is deprecated in OAuth 2.1.

### Redirects, CORS Origins & PKCE / Logout Attributes

```json
{
  "redirectUris": [
    "http://localhost:8080/login/oauth2/code/keycloak"
  ],
  "webOrigins": [
    "http://localhost:8080"
  ],
  "attributes": {
    "pkce.code.challenge.method": "S256",
    "post.logout.redirect.uris": "http://localhost:8080/*"
  }
}
```

* **`"redirectUris"`:** Allows Keycloak to redirect back to your BFF's Spring Security callback URL (`http://localhost:8080/login/oauth2/code/keycloak`) after login.
* **`"webOrigins"`:** Sets allowed CORS origins for browser requests involving this client.
* **`"pkce.code.challenge.method": "S256"`:** Enforces SHA-256 PKCE code challenges on the client in Keycloak, matching `OAuth2AuthorizationRequestCustomizers.withPkce()` in your Spring Security configuration.
* **`"post.logout.redirect.uris": "http://localhost:8080/*"`:** Permits Keycloak to redirect back to your BFF after RP-initiated logout (`OidcClientInitiatedLogoutSuccessHandler`).

### Protocol Mapper (`gateway-audience-mapper`)

```json
{
  "protocolMappers": [
    {
      "name": "gateway-audience-mapper",
      "protocol": "openid-connect",
      "protocolMapper": "oidc-audience-mapper",
      "config": {
        "included.custom.audience": "api-gateway",
        "access.token.claim": "true"
      }
    }
  ]
}
```

* Adds `"api-gateway"` into the **`aud` (audience)** claim of the **Access Token** (`"access.token.claim": "true"`).
* **Why this matters:** Resource servers (such as your API Gateway or downstream microservices) often validate the `aud` claim to ensure a token was specifically intended for them rather than another API.

---

## 3. Seeded Test User (`alice`)

```json
{
  "users": [
    {
      "username": "alice",
      "enabled": true,
      "email": "alice@example.com",
      "firstName": "Alice",
      "lastName": "Smith",
      "credentials": [
        {
          "type": "password",
          "value": "password",
          "temporary": false
        }
      ]
    }
  ]
}
```

* Pre-creates an active user `alice` (`alice@example.com`) with password `"password"`.
* **`"temporary": false`:** Ensures Alice is not forced to reset her password upon first login, making local testing seamless.

```json
{
    "clientId": "inventory-service",
    "enabled": true,
    "clientAuthenticatorType": "client-jwt",
    "standardFlowEnabled": false,
    "directAccessGrantsEnabled": false,
    "serviceAccountsEnabled": true,
    "attributes": {
    "use.jwks.url": "false",
    "jwt.credential.certificate": "<YOUR_BASE64_PUBLIC_CERT_OR_USE_JWKS_URL>"
    },
    "protocolMappers": [
      {
        "name": "gateway-audience-mapper",
        "protocol": "openid-connect",
        "protocolMapper": "oidc-audience-mapper",
        "config": {
        "included.custom.audience": "api-gateway",
        "access.token.claim": "true"
        }
      }
    ]
}
```

* **`"clientAuthenticatorType"`:**  "client-jwt": Tells Keycloak to authenticate this client via a signed JWT assertion (private_key_jwt).
* **`"standardFlowEnabled"`:**  false: Disables browser login redirects (this is a backend service, not a user-facing app).
* **`"serviceAccountsEnabled"`:**  true: Enables the OAuth2 client_credentials grant so the service can request tokens as itself.
* **`"gateway-audience-mapper"`:**  Ensures the M2M token also receives "aud": "api-gateway" so your Gateway (8090) accepts it alongside user tokens.