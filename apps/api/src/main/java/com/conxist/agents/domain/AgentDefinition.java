package com.conxist.agents.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * What an agent is: its purpose, its brief, the skills it follows, the tools it may use (its own, those of MCP
 * servers the workspace added, and the workspace's own storage with the folders it reaches there, ADR 0037) and how it
 * thinks. Where a run stops is the workspace's run limits (ADR 0023). An agent
 * may be unfinished (even without a model); {@link #problems()} says what must be done before it can run.
 *
 * @param skills the ids of the skills it follows, in order; it follows what each skill says now (ADR 0066)
 */
public record AgentDefinition(
        String name,
        String purpose,
        String instructions,
        List<UUID> skills,
        List<AgentTool> tools,
        AgentModel model,
        List<McpToolPick> mcpTools,
        StorageAccess storage) {

    public static final int MAX_NAME_LENGTH = 60;
    public static final int MAX_PURPOSE_LENGTH = 200;
    public static final int MAX_INSTRUCTIONS_LENGTH = 8_000;
    public static final int MAX_SKILLS = 10;
    public static final int MAX_MCP_TOOLS = 30;

    /** Checks the lengths and sizes every agent must keep, and trims and de-duplicates what the person typed. */
    public AgentDefinition {
        name = requireName(name);
        purpose = limited(stripped(purpose), MAX_PURPOSE_LENGTH, "purpose-too-long",
                "Keep the purpose to " + MAX_PURPOSE_LENGTH + " characters.");
        instructions = limited(Optional.ofNullable(instructions).map(String::stripTrailing).orElse(""),
                MAX_INSTRUCTIONS_LENGTH, "instructions-too-long",
                "Keep the instructions to " + MAX_INSTRUCTIONS_LENGTH + " characters.");
        skills = distinct(skills);
        if (skills.size() > MAX_SKILLS) {
            throw new InvalidAgent("too-many-skills", "An agent can follow up to " + MAX_SKILLS + " skills.");
        }
        tools = distinct(tools);
        mcpTools = distinct(mcpTools);
        if (mcpTools.size() > MAX_MCP_TOOLS) {
            throw new InvalidAgent("too-many-mcp-tools", "An agent can use up to " + MAX_MCP_TOOLS + " MCP tools.");
        }
        storage = storage == null ? StorageAccess.NONE : storage;
    }

    /** A definition that uses no storage. */
    public AgentDefinition(String name, String purpose, String instructions, List<UUID> skills,
            List<AgentTool> tools, AgentModel model, List<McpToolPick> mcpTools) {
        this(name, purpose, instructions, skills, tools, model, mcpTools, StorageAccess.NONE);
    }

    /** A new agent: only its name and model. It needs instructions before it can run. */
    public static AgentDefinition empty(String name, AgentModel model) {
        return new AgentDefinition(name, "", "", List.of(), List.of(), model, List.of());
    }

    /** What still stops it from running, in the order the page shows its sections. */
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (instructions.isBlank()) {
            problems.add("instructions-required");
        }
        if (model == null) {
            problems.add("model-required");
        }
        return List.copyOf(problems);
    }

    private static String requireName(String name) {
        String trimmed = stripped(name);
        if (trimmed.isEmpty()) {
            throw new InvalidAgent("name-required", "Give your agent a name.");
        }
        return limited(trimmed, MAX_NAME_LENGTH, "name-too-long",
                "Keep the name to " + MAX_NAME_LENGTH + " characters.");
    }

    private static String limited(String value, int max, String code, String message) {
        if (value.codePointCount(0, value.length()) > max) {
            throw new InvalidAgent(code, message);
        }
        return value;
    }

    private static String stripped(String value) {
        return Optional.ofNullable(value).map(String::strip).orElse("");
    }

    private static <T> List<T> distinct(List<T> values) {
        if (values == null) {
            return List.of();
        }
        if (values.stream().anyMatch(Objects::isNull)) {
            throw new InvalidAgent("invalid", "Some fields are missing or not valid.");
        }
        return List.copyOf(new LinkedHashSet<>(values));
    }
}
