package com.conxist.people.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The account a provider vouched for at sign-in: its fixed subject id, the email it gives and whether it checked that
 * email, and the name to show. The email is kept in lower case, so the same address always matches.
 */
public record ProviderAccount(SignInProvider provider, String subject, String email, boolean emailVerified,
        String name) {

    static final int MAX_SUBJECT = 255;
    static final int MAX_EMAIL = 320;
    static final int MAX_NAME = 200;
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+");

    public ProviderAccount {
        if (provider == null || subject == null || subject.isBlank() || subject.length() > MAX_SUBJECT) {
            throw new SignInRefused(SignInRefused.ACCOUNT_UNUSABLE, "The provider sent no usable account id.");
        }
        email = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        if (email.length() > MAX_EMAIL || !EMAIL.matcher(email).matches()) {
            throw new SignInRefused(SignInRefused.ACCOUNT_UNUSABLE, "The provider sent no usable email address.");
        }
        name = name == null || name.isBlank() ? email.substring(0, email.indexOf('@')) : name.strip();
        if (name.length() > MAX_NAME) {
            int end = Character.isHighSurrogate(name.charAt(MAX_NAME - 1)) ? MAX_NAME - 1 : MAX_NAME;
            name = name.substring(0, end);
        }
    }
}
