package com.conxist.people.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.conxist.people.domain.Person;
import com.conxist.people.domain.ProviderAccount;
import com.conxist.people.domain.SignInProvider;
import com.conxist.people.domain.SignInRefused;
import com.conxist.platform.UnownedWorkspaces;
import com.conxist.testing.ImmediateUnitOfWork;
import com.conxist.testing.TestClock;
import org.junit.jupiter.api.Test;

class SignInTest {

    private final InMemoryPeople people = new InMemoryPeople();
    private final List<UUID> givenUnowned = new ArrayList<>();
    private final SignIn signIn = new SignIn(people, Set.of(), unowned(), new ImmediateUnitOfWork(), TestClock.fixed());
    private final SignIn withInvitations = new SignIn(people, Set.of(" Dana@Acme.test "), unowned(),
            new ImmediateUnitOfWork(), TestClock.fixed());

    @Test
    void the_first_person_gets_in_without_an_invitation_and_owns_the_workspaces_nobody_owns() {
        Person alex = signIn.signIn(google("alex-1", "Alex@Acme.test", true));

        assertThat(alex.email()).isEqualTo("alex@acme.test");
        assertThat(alex.name()).isEqualTo("Alex Rivera");
        assertThat(givenUnowned).containsExactly(alex.id());
    }

    @Test
    void after_the_first_person_only_invited_addresses_get_in_and_own_nothing_old() {
        Person alex = signIn.signIn(google("alex-1", "alex@acme.test", true));

        Person dana = withInvitations.signIn(google("dana-1", "dana@acme.test", true));
        assertThat(dana.id()).isNotEqualTo(alex.id());
        assertThat(givenUnowned).containsExactly(alex.id());

        assertThatThrownBy(() -> withInvitations.signIn(google("sam-1", "sam@northwind.test", true)))
                .isInstanceOf(SignInRefused.class)
                .extracting(e -> ((SignInRefused) e).code()).isEqualTo(SignInRefused.NOT_INVITED);
        assertThat(people.people).hasSize(2);
    }

    @Test
    void someone_who_signed_in_before_comes_back_by_the_same_account_and_their_email_is_never_joined_from_another() {
        Person alex = signIn.signIn(google("alex-1", "alex@acme.test", true));

        assertThat(signIn.signIn(google("alex-1", "alex@acme.test", true))).isEqualTo(alex);
        assertThatThrownBy(() -> signIn.signIn(new ProviderAccount(SignInProvider.MICROSOFT, "ms-9", "ALEX@acme.test",
                true, "Alex R.")))
                .extracting(e -> ((SignInRefused) e).code()).isEqualTo(SignInRefused.OTHER_PROVIDER);
        assertThat(people.links).doesNotContainKey("MICROSOFT ms-9");
        assertThat(givenUnowned).containsExactly(alex.id());
    }

    @Test
    void when_invitations_are_set_the_first_person_must_be_invited_too() {
        assertThatThrownBy(() -> withInvitations.signIn(google("sam-1", "sam@northwind.test", true)))
                .extracting(e -> ((SignInRefused) e).code()).isEqualTo(SignInRefused.NOT_INVITED);
        assertThat(people.people).isEmpty();

        Person dana = withInvitations.signIn(google("dana-1", "dana@acme.test", true));
        assertThat(givenUnowned).containsExactly(dana.id());
    }

    @Test
    void an_email_the_provider_has_not_verified_never_gets_in() {
        assertThatThrownBy(() -> signIn.signIn(google("alex-1", "alex@acme.test", false)))
                .isInstanceOf(SignInRefused.class)
                .extracting(e -> ((SignInRefused) e).code()).isEqualTo(SignInRefused.EMAIL_NOT_VERIFIED);
        assertThat(people.people).isEmpty();
        assertThat(givenUnowned).isEmpty();
    }

    @Test
    void an_account_without_a_usable_email_or_id_is_refused() {
        assertThatThrownBy(() -> google("alex-1", "not an address", true))
                .extracting(e -> ((SignInRefused) e).code()).isEqualTo(SignInRefused.ACCOUNT_UNUSABLE);
        assertThatThrownBy(() -> google(" ", "alex@acme.test", true))
                .extracting(e -> ((SignInRefused) e).code()).isEqualTo(SignInRefused.ACCOUNT_UNUSABLE);
        assertThat(new ProviderAccount(SignInProvider.GOOGLE, "alex-1", "alex@acme.test", true, " ").name())
                .isEqualTo("alex");
    }

    private static ProviderAccount google(String subject, String email, boolean verified) {
        return new ProviderAccount(SignInProvider.GOOGLE, subject, email, verified, "Alex Rivera");
    }

    private UnownedWorkspaces unowned() {
        return personId -> {
            givenUnowned.add(personId);
            return 1;
        };
    }

    private static final class InMemoryPeople implements PersonRepository {

        final List<Person> people = new ArrayList<>();
        final Map<String, UUID> links = new HashMap<>();

        @Override
        public void lockForSignIn() {
        }

        @Override
        public Optional<Person> findBySignIn(SignInProvider provider, String subject) {
            UUID id = links.get(provider + " " + subject);
            return people.stream().filter(p -> p.id().equals(id)).findFirst();
        }

        @Override
        public Optional<Person> findByEmail(String email) {
            return people.stream().filter(p -> p.email().equalsIgnoreCase(email)).findFirst();
        }

        @Override
        public boolean anyone() {
            return !people.isEmpty();
        }

        @Override
        public void save(Person person, Instant at) {
            people.add(person);
        }

        @Override
        public void link(Person person, SignInProvider provider, String subject) {
            links.putIfAbsent(provider + " " + subject, person.id());
        }

        @Override
        public void signedIn(Person person, Instant at) {
        }
    }
}
