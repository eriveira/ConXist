package com.conxist.flows.domain;

/** A line from one box's right dot to another box's left dot: what the first gives goes into the second. */
public record Line(String from, String to) {
}
