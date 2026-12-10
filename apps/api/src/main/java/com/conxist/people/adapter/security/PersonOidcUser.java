package com.conxist.people.adapter.security;

import java.util.List;
import java.util.UUID;
import com.conxist.people.PersonPrincipal;
import com.conxist.people.domain.Person;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/** A signed-in session's principal: the provider's ID token, and the ConXist person it let in (ADR 0063). */
final class PersonOidcUser extends DefaultOidcUser implements PersonPrincipal {

    private static final long serialVersionUID = 1L;

    private final UUID personId;
    private final String name;
    private final String email;

    PersonOidcUser(Person person, OidcIdToken idToken) {
        super(List.of(new SimpleGrantedAuthority("PERSON")), idToken);
        this.personId = person.id();
        this.name = person.name();
        this.email = person.email();
    }

    @Override
    public UUID personId() {
        return personId;
    }

    /** The ConXist person's id, so nothing that logs a principal's name logs an email address. */
    @Override
    public String getName() {
        return personId.toString();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String email() {
        return email;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PersonOidcUser that && that.personId.equals(personId) && super.equals(other);
    }

    @Override
    public int hashCode() {
        return personId.hashCode();
    }

    /** Only the person's id: the token's claims hold the email and name, which stay out of logs. */
    @Override
    public String toString() {
        return "PersonOidcUser[" + personId + "]";
    }
}
