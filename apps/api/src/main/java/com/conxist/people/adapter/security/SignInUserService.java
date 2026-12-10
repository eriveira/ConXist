package com.conxist.people.adapter.security;

import java.util.Locale;
import java.util.Map;
import com.conxist.people.application.SignIn;
import com.conxist.people.domain.Person;
import com.conxist.people.domain.ProviderAccount;
import com.conxist.people.domain.SignInProvider;
import com.conxist.people.domain.SignInRefused;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Turns the ID token Google or Microsoft sent back, already checked by Spring Security (signature, audience, expiry,
 * nonce), into a ConXist person through {@link SignIn}. A refusal ends the sign-in with its code; nothing about the
 * account is logged but the provider and the code.
 */
public final class SignInUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    /** The tenant of personal Microsoft accounts, whose email address Microsoft has always checked. */
    static final String MICROSOFT_CONSUMERS = "9188040d-6c67-4c5b-b112-36a304b66dad";
    private static final Logger LOG = LoggerFactory.getLogger(SignInUserService.class);

    private final OidcUserService provider = new OidcUserService();
    private final SignIn signIn;

    public SignInUserService(SignIn signIn) {
        this.signIn = signIn;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest request) {
        OidcUser user = provider.loadUser(request);
        SignInProvider from = SignInProvider.valueOf(
                request.getClientRegistration().getRegistrationId().toUpperCase(Locale.ROOT));
        try {
            Person person = signIn.signIn(account(from, user.getIdToken()));
            LOG.info("Signed in: person={} provider={}", person.id(), from);
            return new PersonOidcUser(person, user.getIdToken());
        } catch (SignInRefused refused) {
            LOG.info("Sign-in refused: provider={} reason={}", from, refused.code());
            throw new OAuth2AuthenticationException(new OAuth2Error(refused.code()), refused.getMessage());
        }
    }

    static ProviderAccount account(SignInProvider provider, OidcIdToken token) {
        Map<String, Object> claims = token.getClaims();
        boolean verified = switch (provider) {
            case GOOGLE -> Boolean.TRUE.equals(token.getEmailVerified());
            case MICROSOFT -> microsoftVerified(token, claims);
        };
        return new ProviderAccount(provider, token.getSubject(), token.getEmail(), verified, token.getFullName());
    }

    /**
     * Microsoft's common sign-in serves every tenant, so its issuer has to name the tenant the token says it came from.
     * Only its {@code email} claim is used (never {@code preferred_username}, which a tenant can change), and it counts
     * as checked for a personal account, or when the tenant's domain is verified ({@code xms_edov}, an optional claim
     * the app registration adds).
     */
    private static boolean microsoftVerified(OidcIdToken token, Map<String, Object> claims) {
        String tenant = token.getClaimAsString("tid");
        String issuer = token.getIssuer() == null ? "" : token.getIssuer().toString();
        if (tenant == null || !issuer.equals("https://login.microsoftonline.com/" + tenant + "/v2.0")) {
            return false;
        }
        Object domainVerified = claims.get("xms_edov");
        return MICROSOFT_CONSUMERS.equals(tenant) || Boolean.TRUE.equals(domainVerified)
                || "true".equals(String.valueOf(domainVerified));
    }
}
