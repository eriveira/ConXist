package com.conxist.platform;

import java.util.UUID;

/**
 * The person signed in for the current request (ADR 0063). Every request to the API but signing in itself has one;
 * work that runs outside a request, such as a flow run, acts as its workspace and has none.
 */
public interface CurrentPerson {

    UUID id();
}
