package com.conxist.flows.domain;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * The name a Save box gives its file (ADR 0046, ADR 0054): its settings' name with {@code {date}}, {@code {time}},
 * {@code {flow}} and {@code {meeting}} filled in, and the time added when that name is taken.
 */
public final class SaveName {

    private static final int MAX_PART = 80;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH-mm");

    private SaveName() {
    }

    public static String of(SaveSettings save, LocalDateTime at, String flow, String meeting) {
        String name = save.fileName()
                .replace("{date}", DATE.format(at))
                .replace("{time}", TIME.format(at))
                .replace("{flow}", part(flow, "Flow"))
                .replace("{meeting}", part(meeting, "Flow run"))
                .strip();
        return name.isEmpty() || name.startsWith(".") ? "Flow run " + DATE.format(at) + ".md" : name;
    }

    /** The name with the time before its extension, for when the name is taken. */
    public static String withTime(String name, LocalDateTime at) {
        int dot = name.lastIndexOf('.');
        String time = " " + TIME.format(at);
        return dot <= 0 ? name + time : name.substring(0, dot) + time + name.substring(dot);
    }

    /** A title made safe for a file name: no slashes or characters storage refuses, and not too long. */
    private static String part(String text, String otherwise) {
        if (text == null) {
            return otherwise;
        }
        String clean = Folders.FORBIDDEN.matcher(text.replace('/', '-').replace('\\', '-')).replaceAll(" ")
                .replaceAll("\\s+", " ").strip();
        if (clean.length() > MAX_PART) {
            clean = clean.substring(0, MAX_PART).strip();
        }
        return clean.isEmpty() ? otherwise : clean;
    }
}
