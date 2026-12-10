package com.conxist.people.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sign-in settings (ADR 0063). A provider without a client id isn't offered. {@code invited} lists the email addresses
 * that may sign in for the first time. The endpoint addresses default to the provider's own; tests point them at a
 * fake.
 */
@ConfigurationProperties("conxist.sign-in")
public record SignInProperties(List<String> invited, Provider google, Provider microsoft) {

    public SignInProperties {
        invited = invited == null ? List.of() : invited.stream().filter(email -> !email.isBlank()).toList();
        google = google == null ? Provider.NONE : google;
        microsoft = microsoft == null ? Provider.NONE : microsoft;
    }

    public record Provider(String clientId, String clientSecret, String authorizationUri, String tokenUri,
            String jwkSetUri, String issuer) {

        static final Provider NONE = new Provider(null, null, null, null, null, null);

        boolean configured() {
            return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
        }

        String or(String value, String fallback) {
            return value == null || value.isBlank() ? fallback : value;
        }
    }
}
