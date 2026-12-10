package com.conxist.people.domain;

import java.util.UUID;

/** Someone who signs in to ConXist. */
public record Person(UUID id, String name, String email) {
}
