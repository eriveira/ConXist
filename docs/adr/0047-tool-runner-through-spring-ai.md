# 0047. Trial: Spring AI's tool runner drives a run's turns, with ConXist's checks plugged in

- Status: Proposed (owner, 2026-12-07: "lets do that trial you proposed"; the default stays ConXist's own loop until
  the owner decides)
- Date: 2026-12-07
- Deciders: owner, Claude
- Changes: ADR 0024 (point "ConXist's run loop stays ConXist's", only behind the switch below)

## Context

ADR 0024 moved every model call to Spring AI but kept ConXist's own run loop, because every guardrail of ADR 0025 sits
in it and needs the whole run before a tool runs: the copy guard, the outside-call size limit, the workspace's run
limits (turns, tool calls, time, text read), storage reach, change tools, `report_request` not counted as a call, and
the refused steps Try it shows. Spring AI 2.1 added a replaceable `ToolCallingManager`, tool call confirmation and tool
call limits, so the owner asked whether its own tool runner could carry those checks instead.

## Decision

1. **One gate, two runners.** The checks moved out of the loop into `ToolRunner.Gate` (in `ToolLoop`): before each
   turn (turn and time limits, the time the call may take), after it (tokens, the step, how it ended, the tool call
   limit) and each call (copy guard, size limit, `RunTools`, text read). A `ToolRunner` only carries turns to the gate.
   The gate refuses calls whose turn it did not check first, so a runner can't skip it.
2. **ConXist's runner** (`ConxistToolRunner`) is the old loop, unchanged in behaviour, and stays the default.
3. **Spring AI's runner** (`SpringAiToolRunner`): a `ChatClient` with Spring AI's `ToolCallingAdvisor` drives the
   turns. ConXist plugs in at its two hooks: an advisor inside the tool loop (`TurnChecks`) runs the checks before and
   after each model call and gives each call the time the run has left; ConXist's `ToolCallingManager`
   (`CheckedTools`) hands each turn's calls to the gate instead of running them. The tools Spring AI is handed still
   refuse to run. Spring AI's own tool call limits and confirmations are not used: the workspace's limits stay the
   ones that count.
4. **The switch.** `conxist.runs.tool-runner` (`CONXIST_TOOL_RUNNER`): `conxist` (default) or `spring-ai`, for test
   runs and Tuga alike.

## Consequences

- Every test run test, the attack tests of ADR 0025 among them, runs on both runners
  (`StartTestRunOnSpringAiTest`), and Claude's adapter is tested through Spring AI's runner against the fake Claude
  server. All pass.
- Found in the trial: Spring AI ends its tool loop without a word when the chat model's options are not tool options,
  and hands back the turn that asked for tools as if it were the answer. `SpringAiToolRunner` fails closed on that:
  a run that ends without the gate ending it is an error, never an answer.
- Gained: the turns go through Spring AI's ChatClient, so its advisors, observations and, later, Spring AI Agent's
  `ToolCallLoop` can wrap a run. Not gained yet: less code. The gate is the same size, and the Spring runner is longer
  than the loop it can replace.
- To decide (owner): turn `spring-ai` on for the owner's Mac and live with it for a while, then make it the default
  and delete `ConxistToolRunner`; or keep ConXist's loop.
