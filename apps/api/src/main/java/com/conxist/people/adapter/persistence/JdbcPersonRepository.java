package com.conxist.people.adapter.persistence;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import com.conxist.people.application.PersonRepository;
import com.conxist.people.domain.Person;
import com.conxist.people.domain.SignInProvider;
import com.conxist.platform.SecretBox;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * People with their name and email sealed and bound to their row (ADR 0004, ADR 0063). An email is found by its keyed
 * fingerprint, so the database never holds an address in the clear.
 */
@Repository
class JdbcPersonRepository implements PersonRepository {

    private static final String EMAIL_PURPOSE = "people.email";

    private final JdbcClient jdbc;
    private final SecretBox box;
    private final RowMapper<Person> person;

    JdbcPersonRepository(JdbcClient jdbc, SecretBox box) {
        this.jdbc = jdbc;
        this.box = box;
        this.person = (row, rowNumber) -> {
            UUID id = row.getObject("id", UUID.class);
            return new Person(id, open(row.getBytes("name_sealed"), id, "name"),
                    open(row.getBytes("email_sealed"), id, "email"));
        };
    }

    @Override
    public void lockForSignIn() {
        // Reads still go through; only another sign-in's write waits.
        jdbc.sql("lock table people in share row exclusive mode").update();
    }

    @Override
    public Optional<Person> findBySignIn(SignInProvider provider, String subject) {
        return jdbc.sql("""
                select p.id, p.name_sealed, p.email_sealed from people p
                join person_sign_ins s on s.person_id = p.id
                where s.provider = :provider and s.subject = :subject
                """)
                .param("provider", provider.name())
                .param("subject", subject)
                .query(person)
                .optional();
    }

    @Override
    public Optional<Person> findByEmail(String email) {
        return jdbc.sql("select id, name_sealed, email_sealed from people where email_hash = :hash")
                .param("hash", emailHash(email))
                .query(person)
                .optional();
    }

    @Override
    public boolean anyone() {
        return jdbc.sql("select exists(select 1 from people)").query(Boolean.class).single();
    }

    @Override
    public void save(Person person, Instant at) {
        jdbc.sql("""
                insert into people (id, name_sealed, email_sealed, email_hash, created_at, last_signed_in)
                values (:id, :name, :email, :hash, :at, :at)
                """)
                .param("id", person.id())
                .param("name", seal(person.name(), person.id(), "name"))
                .param("email", seal(person.email(), person.id(), "email"))
                .param("hash", emailHash(person.email()))
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public void link(Person person, SignInProvider provider, String subject) {
        jdbc.sql("insert into person_sign_ins (provider, subject, person_id) values (:provider, :subject, :person)")
                .param("provider", provider.name())
                .param("subject", subject)
                .param("person", person.id())
                .update();
    }

    @Override
    public void signedIn(Person person, Instant at) {
        jdbc.sql("update people set last_signed_in = :at where id = :id")
                .param("id", person.id())
                .param("at", Timestamp.from(at))
                .update();
    }

    private byte[] emailHash(String email) {
        return box.fingerprint(email.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8), EMAIL_PURPOSE);
    }

    private byte[] seal(String value, UUID id, String field) {
        return box.seal(value.getBytes(StandardCharsets.UTF_8), context(id, field));
    }

    private String open(byte[] sealed, UUID id, String field) {
        return new String(box.open(sealed, context(id, field)), StandardCharsets.UTF_8);
    }

    /** Binds a sealed value to its row and column, so it can't be moved to another person or field. */
    private static byte[] context(UUID id, String field) {
        byte[] name = ("people." + field).getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(16 + name.length)
                .putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).put(name).array();
    }
}
