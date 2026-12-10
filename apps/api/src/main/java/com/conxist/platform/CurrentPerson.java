package com.conxist.platform;

import java.util.UUID;

/**
 * The person signed in for the current request (ADR 0063). Every request to the API but signing in itself has one;
 * work that runs outside a request, such as a flow run, acts as its workspace and has none.
 */
public interface CurrentPerson {

    UUID id();

    /**
     * True while sign-in is turned off ({@code CONXIST_SIGN_IN}, ADR 0064): as before ADR 0063, whoever uses this
     * machine opens every workspace, and a new workspace gets no owner, so the first person to sign in once it is on
     * still owns them all.
     */
    default boolean signInOff() {
        return false;
    }
}
