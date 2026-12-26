package org.oauth.inventoryservice.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWK;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.endpoint.NimbusJwtClientAuthenticationParametersConverter;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.RestClientTokenExchangeTokenResponseClient;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@EnableWebSecurity
@Configuration
public class SecurityConfig {

    @Bean
    //all inbound traffic interception for bearer token
    // Every inbound request to /api/inventory/** must carry a valid Bearer JWT
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.
                csrf(AbstractHttpConfigurer::disable)
        // Every inbound request to /api/inventory/** must carry a valid Bearer JWT
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                //below code tells spring to fetch keycloak's public keys(via issue-uri/jwk-set-uri)
                //Verifies the signature and expiration of every incoming JWT
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));

        return http.build();
    }

    @Bean
    //for outbound traffic handling using private key loaded into the memory as bean and apssed on to Nimbus decoder
    //private key loading
    public JWK clientJwk(@Value("classpath:certs/private-key.pem")Resource privateKeyResource) throws IOException, JOSEException {
        String pem = new String(privateKeyResource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return JWK.parseFromPEMEncodedObjects(pem);
    }

    @Bean
    //outbound traffic bean
    //acquires, caches and refreshed outbound tokens
    public OAuth2AuthorizedClientManager authorizedClientManager(ClientRegistrationRepository repo,
                                                                 //OAuth2AuthorizedClientService :: By default, Spring Boot auto-configures InMemoryOAuth2AuthorizedClientService,
                                                                 // which stores the OAuth2AuthorizedClient (and its OAuth2AccessToken) in a local in-memory ConcurrentHashMap
                                                                 // inside your JVM's RAM
                                                                 OAuth2AuthorizedClientService clientService,
                                                                 JWK clientJwk){

        //RestClient o make outbound call to /token endpoint using grant_type = client_credentials
        var tokenResponseClient = new RestClientClientCredentialsTokenResponseClient();

        //cerate a signed client_assertion JWT using your clientJWK private key, and attaches client_assertion_type to request body
        tokenResponseClient.addParametersConverter(
                new NimbusJwtClientAuthenticationParametersConverter<>(clientRegistration -> clientJwk));

        //builder for strategy to how to talk to Keycloak's /token endpoint
        //its just a builder pattern to. in following code, we create a manager using this builder
        var provider = OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials(builder -> builder.accessTokenResponseClient(tokenResponseClient))
                .build();

        //it checks clientService first ->
        // if a valid token is saved locally, it returns it -> if not, it asks provider to fetch a new one and saves it into clientService.
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(repo, clientService);
        manager.setAuthorizedClientProvider(provider);
        return manager;

    }

    @Bean
    public RestClient gatewayM2MRestClient(RestClient.Builder builder, OAuth2AuthorizedClientManager authorizedClientManager){
        var interceptor = new OAuth2ClientHttpRequestInterceptor(authorizedClientManager);
        //Looks up the client registration named "keycloak-m2m" from your application.yml.
        //2. Asks authorizedClientManager for a valid token (returning the cached one, or minting a new one if expired/within 60s of expiring).
        //3. Injects Authorization: Bearer <access-token> into the outbound request headers.
        interceptor.setClientRegistrationIdResolver(request -> "keycloak-m2m");

        return builder
                .baseUrl("http://localhost:8090") //Points all calls made with this RestClient bean to your API Gateway
                .requestInterceptor(interceptor)
                .build();
    }
}
