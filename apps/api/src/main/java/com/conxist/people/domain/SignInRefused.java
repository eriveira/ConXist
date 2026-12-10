package com.conxist.people.domain;

/** A sign-in ConXist turns down. The code reaches the sign-in page, which says why in the person's language. */
public final class SignInRefused extends RuntimeException {

    public static final String NOT_INVITED = "not-invited";
    public static final String EMAIL_NOT_VERIFIED = "email-not-verified";
    public static final String ACCOUNT_UNUSABLE = "account-unusable";
    /** The email already signs in with the other provider; accounts are never joined by email alone. */
    public static final String OTHER_PROVIDER = "other-provider";

    private final String code;

    public SignInRefused(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
