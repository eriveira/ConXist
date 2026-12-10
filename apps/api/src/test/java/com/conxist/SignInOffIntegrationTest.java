package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Sign-in turned off (ADR 0064, the default for now): the app works as before ADR 0063, with no session. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfiguration.class)
class SignInOffIntegrationTest {

    @TempDir
    static Path uploads;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("conxist.capture.storage-root", () -> uploads.toString());
        registry.add("conxist.sign-in.enabled", () -> "false");
        registry.add("conxist.secrets.encryption-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void every_workspace_opens_without_signing_in_and_new_ones_get_no_owner() throws Exception {
        UUID someoneElses = UUID.randomUUID();
        jdbc.sql("insert into workspaces (id, name, description, created_at) values (:id, :name, '', now())")
                .param("id", someoneElses).param("name", "Earlier " + someoneElses.toString().substring(0, 8)).update();

        mvc.perform(get("/api/auth/providers")).andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
        mvc.perform(get("/api/auth/me")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("sign-in.off"));
        String created = mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Off " + UUID.randomUUID().toString().substring(0, 8) + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        mvc.perform(get("/api/workspaces"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(id)))
                .andExpect(jsonPath("$[*].id", hasItem(someoneElses.toString())));
        mvc.perform(get("/api/sources").header(WorkspaceHeaderConfiguration.HEADER, someoneElses.toString()))
                .andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from workspace_members where workspace_id = :id")
                .param("id", UUID.fromString(id)).query(Long.class).single()).isZero();
    }
}
