package com.conxist.people;

import java.util.UUID;

/** Who a signed-in session belongs to: the principal of every authenticated request (ADR 0063). */
public interface PersonPrincipal {

    UUID personId();

    String name();

    String email();
}
