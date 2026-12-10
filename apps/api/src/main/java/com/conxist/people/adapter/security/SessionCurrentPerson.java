package com.conxist.people.adapter.security;

import java.util.UUID;
import com.conxist.people.PersonPrincipal;
import com.conxist.platform.CurrentPerson;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The person signed in for this request, read from the session (ADR 0063). While sign-in is turned off (ADR 0064) it
 * is whoever uses this machine: a fixed id that is never stored as anyone's.
 */
public final class SessionCurrentPerson implements CurrentPerson {

    /** Whoever uses this machine while sign-in is off. */
    static final UUID THIS_MACHINE = new UUID(0, 0);

    private final boolean signInOn;

    public SessionCurrentPerson(boolean signInOn) {
        this.signInOn = signInOn;
    }

    @Override
    public UUID id() {
        if (!signInOn) {
            return THIS_MACHINE;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof PersonPrincipal person) {
            return person.personId();
        }
        throw new IllegalStateException("No one is signed in for this request");
    }

    @Override
    public boolean signInOff() {
        return !signInOn;
    }
}
