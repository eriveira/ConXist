package com.conxist.people.application;

import java.time.Instant;
import java.util.Optional;
import com.conxist.people.domain.Person;
import com.conxist.people.domain.SignInProvider;

public interface PersonRepository {

    /** Holds back other sign-ins until this transaction ends, so two first sign-ins can't both own everything. */
    void lockForSignIn();

    Optional<Person> findBySignIn(SignInProvider provider, String subject);

    /** Matches the address ignoring case. */
    Optional<Person> findByEmail(String email);

    /** Whether anyone has signed in yet. */
    boolean anyone();

    void save(Person person, Instant at);

    /** Links a provider account to a new person. */
    void link(Person person, SignInProvider provider, String subject);

    void signedIn(Person person, Instant at);
}
