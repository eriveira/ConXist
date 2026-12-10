package com.conxist.platform.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.platform.WorkspaceDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class RequestWorkspaceTest {

    private static final UUID KNOWN = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID SOMEONE_ELSES = UUID.fromString("00000000-0000-0000-0000-0000000000cc");
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    private final AtomicInteger lookups = new AtomicInteger();
    private final RequestWorkspace workspace = new RequestWorkspace(new WorkspaceDirectory() {
        @Override
        public boolean exists(UUID id) {
            lookups.incrementAndGet();
            return KNOWN.equals(id) || SOMEONE_ELSES.equals(id);
        }

        @Override
        public List<UUID> ids() {
            return List.of(KNOWN, SOMEONE_ELSES);
        }

        @Override
        public boolean isMember(UUID id, UUID person) {
            return KNOWN.equals(id) && ALEX.equals(person);
        }
    }, () -> ALEX);

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void reads_the_header_and_checks_it_once_per_request() {
        request(KNOWN.toString());

        assertThat(workspace.id()).isEqualTo(KNOWN);
        assertThat(workspace.id()).isEqualTo(KNOWN);
        assertThat(lookups).hasValue(1);
    }

    @Test
    void refuses_a_missing_malformed_or_unknown_workspace() {
        request(null);
        assertThatThrownBy(workspace::id).isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo("workspace.required");
        request("not-an-id");
        assertThatThrownBy(workspace::id).extracting(e -> ((RuleViolation) e).code()).isEqualTo("workspace.required");
        request("0-0-0-0-aa");
        assertThatThrownBy(workspace::id).extracting(e -> ((RuleViolation) e).code()).isEqualTo("workspace.required");
        request(UUID.randomUUID().toString());
        assertThatThrownBy(workspace::id).isInstanceOf(NotFound.class);
    }

    @Test
    void a_workspace_the_person_does_not_belong_to_answers_as_missing() {
        request(SOMEONE_ELSES.toString());

        assertThatThrownBy(workspace::id).isInstanceOf(NotFound.class)
                .extracting(e -> ((NotFound) e).code()).isEqualTo("workspace.not-found");
    }

    @Test
    void is_not_known_outside_a_request() {
        assertThatThrownBy(workspace::id).isInstanceOf(IllegalStateException.class);
    }

    private static void request(String header) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (header != null) {
            request.addHeader(RequestWorkspace.HEADER, header);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
