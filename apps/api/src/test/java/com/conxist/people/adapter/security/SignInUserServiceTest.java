package com.conxist.people.adapter.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;
import com.conxist.people.domain.ProviderAccount;
import com.conxist.people.domain.SignInProvider;
import com.conxist.people.domain.SignInRefused;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;

class SignInUserServiceTest {

    private static final String TENANT = "72f988bf-86f1-41af-91ab-2d7cd011db47";

    @Test
    void google_counts_an_email_as_checked_only_when_it_says_so() {
        assertThat(account(SignInProvider.GOOGLE, Map.of("email", "Alex@Acme.test", "email_verified", true)))
                .extracting(ProviderAccount::email, ProviderAccount::emailVerified)
                .containsExactly("alex@acme.test", true);
        assertThat(account(SignInProvider.GOOGLE, Map.of("email", "alex@acme.test")).emailVerified()).isFalse();
    }

    @Test
    void microsoft_needs_an_issuer_naming_the_tokens_own_tenant() {
        Map<String, Object> work = Map.of("email", "alex@acme.test", "xms_edov", true, "tid", TENANT,
                "iss", "https://login.microsoftonline.com/" + TENANT + "/v2.0");
        assertThat(account(SignInProvider.MICROSOFT, work).emailVerified()).isTrue();

        Map<String, Object> otherIssuer = Map.of("email", "alex@acme.test", "xms_edov", true, "tid", TENANT,
                "iss", "https://login.microsoftonline.com/" + SignInUserService.MICROSOFT_CONSUMERS + "/v2.0");
        assertThat(account(SignInProvider.MICROSOFT, otherIssuer).emailVerified()).isFalse();

        Map<String, Object> unchecked = Map.of("email", "alex@acme.test", "tid", TENANT,
                "iss", "https://login.microsoftonline.com/" + TENANT + "/v2.0");
        assertThat(account(SignInProvider.MICROSOFT, unchecked).emailVerified()).isFalse();
    }

    @Test
    void a_work_account_counts_only_its_email_claim_with_a_verified_domain() {
        String issuer = "https://login.microsoftonline.com/" + TENANT + "/v2.0";
        assertThat(account(SignInProvider.MICROSOFT, Map.of("email", "alex@acme.test", "email_verified", true,
                "tid", TENANT, "iss", issuer)).emailVerified()).isFalse();
        assertThatThrownBy(() -> account(SignInProvider.MICROSOFT, Map.of("preferred_username", "alex@acme.test",
                "xms_edov", true, "tid", TENANT, "iss", issuer)))
                .isInstanceOfSatisfying(SignInRefused.class,
                        refused -> assertThat(refused.code()).isEqualTo(SignInRefused.ACCOUNT_UNUSABLE));
    }

    @Test
    void a_personal_microsoft_account_has_a_checked_email() {
        String consumers = SignInUserService.MICROSOFT_CONSUMERS;
        assertThat(account(SignInProvider.MICROSOFT, Map.of("email", "alex@outlook.test", "tid", consumers,
                "iss", "https://login.microsoftonline.com/" + consumers + "/v2.0")).emailVerified()).isTrue();
    }

    private static ProviderAccount account(SignInProvider provider, Map<String, Object> claims) {
        OidcIdToken.Builder token = OidcIdToken.withTokenValue("token")
                .subject("subject-1")
                .claim("name", "Alex Rivera")
                .issuedAt(Instant.parse("2026-12-10T12:00:00Z"))
                .expiresAt(Instant.parse("2026-12-10T13:00:00Z"));
        claims.forEach(token::claim);
        return SignInUserService.account(provider, token.build());
    }
}
