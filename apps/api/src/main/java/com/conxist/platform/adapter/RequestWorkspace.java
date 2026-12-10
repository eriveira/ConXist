package com.conxist.platform.adapter;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import com.conxist.platform.CurrentPerson;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.WorkspaceAccess;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.platform.WorkspaceDirectory;
import com.conxist.platform.WorkspaceScope;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Reads the workspace from the request's {@value #HEADER} header and checks that it exists and that the signed-in
 * person belongs to it (ADR 0063), once per request. A workspace the person doesn't belong to answers as missing, so
 * its existence isn't revealed. Only requests that act on a workspace read it, so listing or creating workspaces works
 * without one.
 */
@Component
class RequestWorkspace implements CurrentWorkspace, WorkspaceAccess {

    static final String HEADER = "X-Workspace-Id";
    /** Only the full 36-character form; {@link UUID#fromString} alone also takes short forms such as 0-0-0-0-1. */
    private static final Pattern UUID_FORM =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final String CHECKED = RequestWorkspace.class.getName() + ".checked";

    private final WorkspaceDirectory directory;
    private final CurrentPerson person;

    RequestWorkspace(WorkspaceDirectory directory, CurrentPerson person) {
        this.directory = directory;
        this.person = person;
    }

    @Override
    public UUID id() {
        // Work a request started that runs after it, such as a flow run (ADR 0054).
        Optional<UUID> scoped = WorkspaceScope.current();
        if (scoped.isPresent()) {
            return scoped.get();
        }
        ServletRequestAttributes request = currentRequest();
        Object checked = request.getAttribute(CHECKED, RequestAttributes.SCOPE_REQUEST);
        if (checked instanceof UUID id) {
            return id;
        }
        UUID id = parse(request.getRequest().getHeader(HEADER));
        if (!directory.exists(id) || !directory.isMember(id, person.id())) {
            throw new NotFound("workspace.not-found", "This workspace no longer exists. Choose another one.");
        }
        request.setAttribute(CHECKED, id, RequestAttributes.SCOPE_REQUEST);
        return id;
    }

    @Override
    public boolean mayAct(UUID workspaceId) {
        return directory.isMember(workspaceId, person.id());
    }

    private static ServletRequestAttributes currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes;
        }
        throw new IllegalStateException("The current workspace is only known inside a request; pass the id instead");
    }

    /** A missing or malformed header both mean the app has not chosen a workspace. */
    private static UUID parse(String header) {
        String value = header == null ? "" : header.strip();
        if (!UUID_FORM.matcher(value).matches()) {
            throw new RuleViolation("workspace.required", "Choose a workspace first.");
        }
        return UUID.fromString(value);
    }
}
