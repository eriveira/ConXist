package com.conxist.people.adapter.security;

import java.util.UUID;
import com.conxist.people.PersonPrincipal;
import com.conxist.platform.CurrentPerson;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** The person whose session made the current request. Every request but signing in itself needs one (ADR 0063). */
@Component
class SessionCurrentPerson implements CurrentPerson {

    @Override
    public UUID id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof PersonPrincipal person) {
            return person.personId();
        }
        throw new IllegalStateException("No one is signed in for this request");
    }
}
