package com.conxist.people.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import com.conxist.people.domain.Person;
import com.conxist.people.domain.ProviderAccount;
import com.conxist.people.domain.SignInRefused;
import com.conxist.platform.UnitOfWork;
import com.conxist.platform.UnownedWorkspaces;

/**
 * Lets a person in after Google or Microsoft vouched for them (ADR 0063). Only a verified email counts. Someone who
 * signed in before comes back in by the same provider account; the same email from the other provider is refused, never
 * joined, since a provider vouching for an address once doesn't prove the mailbox is still theirs. Anyone new needs an
 * invitation, except the very first person, who also owns the workspaces made before sign-in existed. When invitations
 * are set, the first person must be invited too.
 */
public final class SignIn {

    private final PersonRepository people;
    private final Set<String> invited;
    private final UnownedWorkspaces unowned;
    private final UnitOfWork unitOfWork;
    private final Clock clock;

    /** @param invited the email addresses that may sign in for the first time, in any case */
    public SignIn(PersonRepository people, Set<String> invited, UnownedWorkspaces unowned, UnitOfWork unitOfWork,
            Clock clock) {
        this.people = people;
        this.invited = invited.stream().map(email -> email.strip().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.unowned = unowned;
        this.unitOfWork = unitOfWork;
        this.clock = clock;
    }

    public Person signIn(ProviderAccount account) {
        if (!account.emailVerified()) {
            throw new SignInRefused(SignInRefused.EMAIL_NOT_VERIFIED,
                    "The provider hasn't verified this email address.");
        }
        Instant now = clock.instant();
        return unitOfWork.inTransaction(() -> {
            people.lockForSignIn();
            Optional<Person> known = people.findBySignIn(account.provider(), account.subject());
            if (known.isPresent()) {
                people.signedIn(known.get(), now);
                return known.get();
            }
            if (people.findByEmail(account.email()).isPresent()) {
                throw new SignInRefused(SignInRefused.OTHER_PROVIDER,
                        "This email address already signs in with another provider.");
            }
            boolean first = !people.anyone();
            boolean mayJoin = first && invited.isEmpty() || invited.contains(account.email());
            if (!mayJoin) {
                throw new SignInRefused(SignInRefused.NOT_INVITED, "This email address isn't invited to ConXist.");
            }
            Person person = new Person(UUID.randomUUID(), account.name(), account.email());
            people.save(person, now);
            people.link(person, account.provider(), account.subject());
            if (first) {
                unowned.giveTo(person.id());
            }
            return person;
        });
    }
}
