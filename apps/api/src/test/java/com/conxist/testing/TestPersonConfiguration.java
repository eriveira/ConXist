package com.conxist.testing;

import java.util.List;
import java.util.UUID;
import com.conxist.people.PersonPrincipal;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.ConfigurableMockMvcBuilder;
import org.springframework.test.web.servlet.setup.MockMvcConfigurer;
import org.springframework.web.context.WebApplicationContext;

/**
 * Every MockMvc request is made by the signed-in {@link #TEST_PERSON} (ADR 0063), so the workspaces a test creates
 * through the API are its own. A test of signing in itself builds its own MockMvc.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestPersonConfiguration {

    public static final UUID TEST_PERSON = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    @Bean
    MockMvcBuilderCustomizer signedInTestPerson() {
        return builder -> builder.apply(new MockMvcConfigurer() {
            @Override
            public RequestPostProcessor beforeMockMvcCreated(ConfigurableMockMvcBuilder<?> mockMvc,
                    WebApplicationContext context) {
                return SecurityMockMvcRequestPostProcessors.authentication(signedIn(TEST_PERSON));
            }
        });
    }

    /** A session of the given person, as signing in makes one. */
    public static TestingAuthenticationToken signedIn(UUID personId) {
        PersonPrincipal person = new TestPerson(personId, "Alex Rivera", "alex@acme.test");
        return new TestingAuthenticationToken(person, null, List.of(new SimpleGrantedAuthority("PERSON")));
    }

    private record TestPerson(UUID personId, String name, String email) implements PersonPrincipal {
    }
}
