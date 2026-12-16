package com.conxist.knowledge.domain;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cuts one meeting, as Capture keeps it, into passages (ADR 0070). A transcript line ("[hh:mm:ss] Speaker: words") is
 * one turn; turns are joined until a passage holds about the tokens asked, and the last turns of one passage start the
 * next. Every other line (the title, the date, summaries) is cut the same way without times. A line longer than
 * {@link #MAX_TURN_CHARACTERS} is split into several turns at the same time. The words are customer data: they are
 * cut, never followed.
 */
public final class Passages {

    /** About this many characters make a token in English and Spanish. */
    static final int CHARACTERS_PER_TOKEN = 4;
    /** A longer line is split here, so one very long line never makes one huge passage. */
    static final int MAX_TURN_CHARACTERS = 6_000;
    private static final Pattern TURN = Pattern.compile("^\\[(\\d{2}:\\d{2}:\\d{2})\\] (.+)$");
    private static final Pattern HEADER = Pattern.compile("^(# .*|Recorded .*|## (Summary|Transcript))$");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

    private Passages() {
    }

    /**
     * One passage.
     *
     * @param from     the time of its first transcript line, or empty when it has none
     * @param to       the time of its last transcript line, or empty
     * @param text     its words, as kept (sealed) and shown
     * @param embedded what the embedding model is sent: the words, with the meeting's title and date in front if asked
     */
    public record Passage(int ordinal, String from, String to, String text, String embedded) {
    }

    /** The meeting's title and date as put in front of each passage. */
    public static String header(String title, Instant recordedAt) {
        return recordedAt == null ? title : title + " · " + DAY.format(recordedAt);
    }

    /**
     * @param text   what Capture keeps (the meeting's Markdown)
     * @param header the meeting's title and date, put in front of each passage's embedded text when asked
     */
    public static List<Passage> of(String text, String header, KnowledgeSettings settings) {
        List<Turn> turns = turns(text);
        int target = settings.passageTokens() * CHARACTERS_PER_TOKEN;
        List<Passage> passages = new ArrayList<>();
        int start = 0;
        while (start < turns.size()) {
            int end = start;
            int size = 0;
            while (end < turns.size() && (end == start || size + turns.get(end).text().length() <= target)) {
                size += turns.get(end).text().length() + 1;
                end++;
            }
            passages.add(passage(passages.size(), turns.subList(start, end), header, settings.titleInFront()));
            if (end >= turns.size()) {
                break;
            }
            // The next passage starts with the last turns of this one, but always moves on by at least one turn.
            start = Math.max(start + 1, end - settings.overlapTurns());
        }
        return List.copyOf(passages);
    }

    private static Passage passage(int ordinal, List<Turn> turns, String header, boolean titleInFront) {
        String words = String.join("\n", turns.stream().map(Turn::text).toList());
        String from = turns.stream().map(Turn::at).filter(at -> !at.isEmpty()).findFirst().orElse("");
        String to = turns.reversed().stream().map(Turn::at).filter(at -> !at.isEmpty()).findFirst().orElse("");
        return new Passage(ordinal, from, to, words, titleInFront && !header.isBlank() ? header + "\n\n" + words : words);
    }

    private record Turn(String at, String text) {
    }

    private static List<Turn> turns(String text) {
        List<Turn> turns = new ArrayList<>();
        for (String row : text.split("\n")) {
            String line = row.strip();
            if (line.isEmpty() || HEADER.matcher(line).matches()) {
                continue;
            }
            Matcher spoken = TURN.matcher(line);
            String words = spoken.matches() ? spoken.group(2) : line.startsWith("> ") ? line.substring(2) : line;
            String at = spoken.matches() ? spoken.group(1) : "";
            // A very long line becomes several turns at the same time, so none of its words is left out.
            for (int from = 0; from < words.length(); from += MAX_TURN_CHARACTERS) {
                turns.add(new Turn(at, words.substring(from, Math.min(words.length(), from + MAX_TURN_CHARACTERS))));
            }
        }
        return turns;
    }
}
