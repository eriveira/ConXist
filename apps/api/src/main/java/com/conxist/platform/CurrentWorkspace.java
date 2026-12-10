package com.conxist.platform;

import java.util.UUID;

/**
 * The workspace the current request acts for: the one the app names in each request (ADR 0007), and only one the
 * signed-in person belongs to (ADR 0063).
 */
public interface CurrentWorkspace {

    UUID id();
}
