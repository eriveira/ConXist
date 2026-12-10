package com.conxist.people.config;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import com.conxist.people.adapter.security.SignInUserService;
import com.conxist.people.adapter.web.OfferedProviders;
import com.conxist.people.application.PersonRepository;
import com.conxist.people.application.SignIn;
import com.conxist.platform.UnitOfWork;
import com.conxist.platform.CurrentPerson;
import com.conxist.platform.UnownedWorkspaces;
import com.conxist.people.adapter.security.SessionCurrentPerson;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Sign-in with Google or Microsoft (ADR 0063), through Spring Security's OpenID Connect login. Every API request needs a
 * signed-in person but signing in and the list of providers; the sign-in callbacks of outside services (Plaud's and an
 * MCP server's) need one too, and check the state they bring names one of the person's workspaces. The session cookie is HttpOnly and SameSite=Lax (application.yml);
 * with {@code LocalOriginFilter}'s origin check that stands in for a CSRF token, so the app sends none.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SignInProperties.class)
class SignInConfiguration {

    static final String SIGN_IN = "/api/auth/sign-in";
    static final String CALLBACK = "/api/auth/callback/";
    static final String SIGN_OUT = "/api/auth/sign-out";
    private static final Duration PROVIDER_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration PROVIDER_READ_TIMEOUT = Duration.ofSeconds(10);
    private static final Pattern CODE = Pattern.compile("[a-z-]{1,40}");
    private static final String NOT_SIGNED_IN = """
            {"type":"about:blank","title":"Unauthorized","status":401,"detail":"Sign in to continue.",\
            "code":"sign-in.required"}""";

    @Bean
    SignIn signIn(PersonRepository people, SignInProperties properties, UnownedWorkspaces unowned,
            UnitOfWork unitOfWork, Clock clock) {
        return new SignIn(people, new HashSet<>(properties.invited()), unowned, unitOfWork, clock);
    }

    @Bean
    ClientRegistrationRepository clientRegistrations(SignInProperties properties) {
        Map<String, ClientRegistration> registrations = registrations(properties);
        return registrations::get;
    }

    @Bean
    OfferedProviders offeredProviders(SignInProperties properties) {
        return new OfferedProviders(properties.enabled() ? new ArrayList<>(registrations(properties).keySet()) : List.of());
    }

    @Bean
    CurrentPerson currentPerson(SignInProperties properties) {
        return new SessionCurrentPerson(properties.enabled());
    }

    @Bean
    SecurityFilterChain signInChain(HttpSecurity http, SignIn signIn, ClientRegistrationRepository registrations,
            SignInProperties properties) throws Exception {
        if (!properties.enabled()) {
            // Sign-in is off (ADR 0064): every request is answered as before ADR 0063, on this machine only.
            return http
                    .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                    .requestCache(cache -> cache.disable())
                    .csrf(AbstractHttpConfigurer::disable)
                    .build();
        }
        // PKCE on top of the client secret, as OAuth 2.1 asks of every client.
        DefaultOAuth2AuthorizationRequestResolver start =
                new DefaultOAuth2AuthorizationRequestResolver(registrations, SIGN_IN);
        // The provider always asks which account, so a refused account isn't picked again on its own.
        start.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce()
                .andThen(request -> request.additionalParameters(parameters -> parameters.put("prompt", "select_account"))));
        http
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/api/auth/providers", SIGN_IN + "/**", CALLBACK + "**", "/error")
                        .permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(login -> login
                        // The web app shows the sign-in page; Spring's own login page never does.
                        .loginPage("/")
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(start))
                        .redirectionEndpoint(endpoint -> endpoint.baseUri(CALLBACK + "*"))
                        .tokenEndpoint(endpoint -> endpoint.accessTokenResponseClient(tokens()))
                        .userInfoEndpoint(info -> info.oidcUserService(new SignInUserService(signIn)))
                        // Relative, so the person lands back on the address they signed in from.
                        .successHandler((request, response, authentication) -> response.sendRedirect("/"))
                        .failureHandler((request, response, failure) ->
                                response.sendRedirect("/#/sign-in/" + code(failure))))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(notSignedIn()))
                .logout(logout -> logout
                        .logoutRequestMatcher(PathPatternRequestMatcher.withDefaults()
                                .matcher(HttpMethod.POST, SIGN_OUT))
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                // A new session id on signing in, so a session someone planted before can't ride along.
                .sessionManagement(sessions -> sessions.sessionFixation(fixation -> fixation.changeSessionId()))
                .requestCache(cache -> cache.disable())
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    /** Asks the provider for its tokens with timeouts, so a provider that hangs doesn't hold the request. */
    private static RestClientAuthorizationCodeTokenResponseClient tokens() {
        RestClientAuthorizationCodeTokenResponseClient client = new RestClientAuthorizationCodeTokenResponseClient();
        client.setRestClient(RestClient.builder()
                .requestFactory(withTimeouts())
                .configureMessageConverters(converters -> converters
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .build());
        return client;
    }

    /**
     * Checks ID tokens like Spring Security's own decoder (signature from the provider's keys, expiry, audience, nonce,
     * and the issuer when one is set), reading the keys with timeouts. One decoder per provider, so its keys are cached.
     */
    @Bean
    JwtDecoderFactory<ClientRegistration> idTokenDecoders() {
        Map<String, JwtDecoder> decoders = new ConcurrentHashMap<>();
        RestTemplate keys = new RestTemplate(withTimeouts());
        return registration -> decoders.computeIfAbsent(registration.getRegistrationId(), id -> {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(registration.getProviderDetails().getJwkSetUri())
                    .restOperations(keys)
                    .build();
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(),
                    new OidcIdTokenValidator(registration)));
            decoder.setClaimSetConverter(OidcIdTokenDecoderFactory.createDefaultClaimTypeConverter());
            return decoder;
        });
    }

    private static SimpleClientHttpRequestFactory withTimeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(PROVIDER_CONNECT_TIMEOUT);
        factory.setReadTimeout(PROVIDER_READ_TIMEOUT);
        return factory;
    }

    /** API requests without a session get a problem the app turns into its sign-in page, never a redirect. */
    private static AuthenticationEntryPoint notSignedIn() {
        return (request, response, failure) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            try {
                response.getWriter().write(NOT_SIGNED_IN);
            } catch (IOException ignored) {
                // The person's connection went away; nothing more to send.
            }
        };
    }

    /** A refusal's own code ({@code not-invited}, ...); anything else that went wrong is {@code failed}. */
    static String code(Exception failure) {
        if (failure instanceof OAuth2AuthenticationException oauth) {
            String code = oauth.getError().getErrorCode();
            if (code != null && CODE.matcher(code).matches()) {
                return code;
            }
        }
        return "failed";
    }

    static Map<String, ClientRegistration> registrations(SignInProperties properties) {
        Map<String, ClientRegistration> registrations = new LinkedHashMap<>();
        SignInProperties.Provider google = properties.google();
        if (google.configured()) {
            registrations.put("google", registration("google", google)
                    .authorizationUri(google.or(google.authorizationUri(), "https://accounts.google.com/o/oauth2/v2/auth"))
                    .tokenUri(google.or(google.tokenUri(), "https://oauth2.googleapis.com/token"))
                    .jwkSetUri(google.or(google.jwkSetUri(), "https://www.googleapis.com/oauth2/v3/certs"))
                    .issuerUri(google.or(google.issuer(), "https://accounts.google.com"))
                    .clientName("Google")
                    .build());
        }
        SignInProperties.Provider microsoft = properties.microsoft();
        if (microsoft.configured()) {
            String common = "https://login.microsoftonline.com/common";
            // No issuer here: the common sign-in serves every tenant, so SignInUserService checks it per token.
            registrations.put("microsoft", registration("microsoft", microsoft)
                    .authorizationUri(microsoft.or(microsoft.authorizationUri(), common + "/oauth2/v2.0/authorize"))
                    .tokenUri(microsoft.or(microsoft.tokenUri(), common + "/oauth2/v2.0/token"))
                    .jwkSetUri(microsoft.or(microsoft.jwkSetUri(), common + "/discovery/v2.0/keys"))
                    .clientName("Microsoft")
                    .build());
        }
        return registrations;
    }

    /** Only {@code openid email profile}: ConXist reads a name and an email address, never mail or files. */
    private static ClientRegistration.Builder registration(String id, SignInProperties.Provider provider) {
        return ClientRegistration.withRegistrationId(id)
                .clientId(provider.clientId())
                .clientSecret(provider.clientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}" + CALLBACK + "{registrationId}")
                .scope(List.of("openid", "email", "profile"))
                .userNameAttributeName(IdTokenClaimNames.SUB);
    }
}
