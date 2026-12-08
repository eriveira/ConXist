# 0051. Skills hold no tools; Skills sit under Agents

- Status: Proposed (owner, 2026-12-08: "just one of them should have tool access", then "the complete removal for
  now", and "ok" on the mock "Skills without tools"; accepted with the pull request)
- Date: 2026-12-08
- Deciders: owner, Claude
- Changes: ADR 0011 (a skill lists the tools it needs; adding one turns on the read-only ones)

## Context

The skill editor's "Add a tool" offered only ConXist's three meeting tools: a skill's tools were the fixed `AgentTool`
list of ADR 0011, and the storage, MCP and API tools that came later never reached it. While looking at it, the owner
saw an overlap between agents and skills and asked that only one of them hold tool access. Agents already were the
only place a tool is actually given; a skill could still turn read-only tools on when added and block publishing when
one was off. The mock, three rounds: https://claude.ai/artifact/TPQGttzdP66U3HtX7Cv7n6 (sources
`App/mocks/skill-tools-v1/` to `-v3/`).

## Decision

1. **A skill is text only**: a name, when to use it, and its instructions. It holds no tools, lists none and turns none
   on. `SkillDefinition.needs`, the skill page's "Tools it uses" and its picker, the "Your instructions name …" hint,
   the problem `skill-needs-tool` and the agent page's "Needed by" lines are gone.
2. **An agent is the only place tools are turned on**, in its Tools section. Adding a skill adds its instructions and
   nothing else.
3. **Skills saved before keep working.** The tools a stored draft or version listed (`needs` in its jsonb) are ignored
   when read and dropped when the draft is next saved (`JsonSkillDefinitions`). No migration. Agents keep the tools
   they have, including read tools that adding a skill turned on before; they now show in the agent's Tools section
   like any other, and a person can turn them off there. SKILL.md import keeps ignoring `allowed-tools`.
4. **Skills sit under Agents.** The header menu loses Skills; the Agents page has two tabs, Agents and Skills
   (`#/agents`, `#/skills`). Skill links are unchanged.

## Consequences

- One rule to explain: what an agent can touch is what its Tools section shows.
- A skill written for another tool that names tools in its text still imports; the person turns the tools on in the
  agent that follows it.
- If skills ever need to suggest tools again, it comes back as a hint shown on the agent, never as access.
