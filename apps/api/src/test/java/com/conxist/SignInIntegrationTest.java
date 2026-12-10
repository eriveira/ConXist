package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import com.conxist.testing.FakePlaudConfiguration;
import com.conxist.testing.FakeSignInServer;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;

/** Signing in with Google, against a fake provider, and what a session may reach (ADR 0063). */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class SignInIntegrationTest {

    @Autowired
    WebApplicationContext context;

    @Autowired
    FakeSignInServer provider;

    @Autowired
    JdbcClient jdbc;

    /** Built here, without the test person every other test signs in as. */
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        // Someone has signed in before, so these tests never meet the first-person rule.
        someoneSignedInBefore();
    }

    private void someoneSignedInBefore() {
        jdbc.sql("""
                insert into people (id, name_sealed, email_sealed, email_hash, created_at, last_signed_in)
                values ('00000000-0000-0000-0000-00000000f175', '\\x00', '\\x00', sha256('first'), now(), now())
                on conflict do nothing
                """).update();
    }

    @Test
    void the_first_invited_person_to_sign_in_owns_the_workspaces_nobody_owned_and_their_email_is_kept_sealed()
            throws Exception {
        jdbc.sql("delete from person_sign_ins").update();
        jdbc.sql("delete from people").update();
        UUID before = UUID.randomUUID();
        jdbc.sql("insert into workspaces (id, name, description, created_at) values (:id, :name, '', now())")
                .param("id", before).param("name", "Before sign-in " + before.toString().substring(0, 8)).update();
        try {
            // Invitations are set, so even the first person must be on the list.
            signIn("alex@acme.test", "/#/sign-in/not-invited");
            MockHttpSession session = signIn("dana@acme.test", "/");

            mvc.perform(get("/api/workspaces").session(session))
                    .andExpect(jsonPath("$[*].id", hasItem(before.toString())));
            mvc.perform(get("/api/auth/me").session(session)).andExpect(jsonPath("$.email").value("dana@acme.test"));
            assertThat(jdbc.sql("select count(*) from people where position(convert_to('dana@acme.test', 'UTF8') in email_sealed) > 0")
                    .query(Long.class).single()).isZero();
            // Back again by the same account: the same person, found through the sealed row.
            MockHttpSession again = signIn("dana@acme.test", "/");
            mvc.perform(get("/api/auth/me").session(again))
                    .andExpect(jsonPath("$.id").value(JsonPath.<String>read(mvc.perform(get("/api/auth/me")
                            .session(session)).andReturn().getResponse().getContentAsString(), "$.id")));
        } finally {
            // Leaves no signed-in person behind for the other tests, only someone who signed in before.
            jdbc.sql("delete from workspace_members where person_id in (select id from people)").update();
            jdbc.sql("delete from workspaces where id = :id").param("id", before).update();
            jdbc.sql("delete from person_sign_ins").update();
            jdbc.sql("delete from people").update();
            someoneSignedInBefore();
        }
    }

    @Test
    void without_a_session_only_the_sign_in_page_answers() throws Exception {
        mvc.perform(get("/api/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", contains("google")));
        mvc.perform(get("/api/workspaces"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("sign-in.required"));
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/sources").header("X-Workspace-Id", WorkspaceHeaderConfiguration.TEST_WORKSPACE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void an_invited_person_signs_in_sees_only_their_workspaces_and_signs_out() throws Exception {
        MockHttpSession session = signIn("dana@acme.test", "/");

        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("dana@acme.test"))
                .andExpect(jsonPath("$.name").value("Dana Kim"));
        String created = mvc.perform(post("/api/workspaces").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Dana's " + UUID.randomUUID().toString().substring(0, 8) + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");
        mvc.perform(get("/api/workspaces").session(session))
                .andExpect(jsonPath("$[*].id", contains(id)));
        mvc.perform(get("/api/sources").session(session).header("X-Workspace-Id", id)).andExpect(status().isOk());
        // Someone else's workspace answers as if it didn't exist.
        WorkspaceHeaderConfiguration.ensure(jdbc);
        mvc.perform(get("/api/sources").session(session)
                        .header("X-Workspace-Id", WorkspaceHeaderConfiguration.TEST_WORKSPACE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("workspace.not-found"));

        mvc.perform(post("/api/auth/sign-out").session(session)).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void someone_not_invited_or_without_a_checked_email_is_sent_back_with_the_reason() throws Exception {
        long people = jdbc.sql("select count(*) from people").query(Long.class).single();

        signIn("sam@northwind.test", "/#/sign-in/not-invited");
        signIn("robin@acme.test", "/#/sign-in/email-not-verified");

        assertThat(jdbc.sql("select count(*) from people").query(Long.class).single()).isEqualTo(people);
    }

    /** Starts at ConXist, lets the fake provider approve as {@code email}, and follows it back to the callback. */
    private MockHttpSession signIn(String email, String landsOn) throws Exception {
        provider.signInAs(email);
        MvcResult start = mvc.perform(get("/api/auth/sign-in/google")).andExpect(status().isFound()).andReturn();
        MockHttpSession session = (MockHttpSession) start.getRequest().getSession();
        String authorize = start.getResponse().getRedirectedUrl();
        assertThat(authorize).startsWith(provider.base() + "/authorize").contains("code_challenge=", "prompt=select_account")
                .contains("scope=openid");

        HttpResponse<Void> approved;
        try (HttpClient http = HttpClient.newHttpClient()) {
            approved = http.send(HttpRequest.newBuilder(URI.create(authorize)).build(),
                    HttpResponse.BodyHandlers.discarding());
        }
        URI back = URI.create(approved.headers().firstValue("Location").orElseThrow());
        assertThat(back.getPath()).isEqualTo("/api/auth/callback/google");
        var query = UriComponentsBuilder.fromUri(back).build().getQueryParams();
        mvc.perform(get(back.getPath()).session(session)
                        .param("code", query.getFirst("code"))
                        .param("state", URLDecoder.decode(query.getFirst("state"), StandardCharsets.UTF_8)))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", landsOn));
        return session;
    }
}
