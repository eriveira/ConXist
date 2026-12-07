# 0047. Trial: Spring AI's tool runner drives a run's turns, with ConXist's checks plugged in

- Status: Proposed (owner, 2026-12-07: "lets do that trial you proposed"; the default stays ConXist's own loop until
  the owner decides. Owner, 2026-12-07, later: stick to Spring AI's runner, as more future proof, and build it to
  recover when Spring AI stops its loop without a word: point 5)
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
5. **Recovering a silent stop.** Spring AI ends its tool loop without a word when it can't read a call's options as
   tool options: it hands back the turn that asked for tools as if it were the answer. The gate has already checked
   that turn, so `SpringAiToolRunner` carries the run on: it hands the turn's calls to the gate, as Spring AI should
   have, and starts Spring AI's loop again from that conversation. Only that cause is carried on: the runner checks
   that Spring AI was handed options it could not read as tool options. Spring AI may also stop on purpose (a tool call
   confirmation, its own limits, a tool's direct answer); that decision is never overridden, and any stop but the
   known one fails closed, never as an answer (security review, 2026-12-07). Each recovery is logged as a warning (tool
   call count and a running total, no customer text) and counted (`recoveries()`), and the gate's limits still end
   the run, so recoveries can't loop for ever. At startup, with `spring-ai` on, each provider's chat model must take
   tool options, as ChatClient reads them (`SpringAiToolRunner.checked`, `SpringAiModel.defaultOptions`, built with no
   key and no call), or the API does not start. A failed or unreadable answer is the same failure the person sees on
   ConXist's own loop (OpenAI with no choice included), not an empty answer.
6. **Later, before observations are wired in:** turn Spring AI's prompt, completion and tool content logging off
   explicitly, with a test, and add the workspace, run and model to the recovery warning.

## Consequences

- Every test run test, the attack tests of ADR 0025 among them, runs on both runners
  (`StartTestRunOnSpringAiTest`), and Claude's adapter is tested through Spring AI's runner against the fake Claude
  server. All pass.
- Found in the trial: Spring AI ends its tool loop without a word when the chat model's options are not tool options,
  and hands back the turn that asked for tools as if it were the answer. Point 5 recovers from it. Every test run
  test runs a third time on a chat model whose options carry no tools, so Spring AI stops after every tool turn
  (`StartTestRunOnSpringAiRecoveringTest`): all pass, each recovery counted. OpenAI's adapter is tested through
  Spring AI's runner against the fake OpenAI server too.
- Gained: the turns go through Spring AI's ChatClient, so its advisors, observations and, later, Spring AI Agent's
  `ToolCallLoop` can wrap a run. Not gained yet: less code. The gate is the same size, and the Spring runner is longer
  than the loop it can replace.
- Next (owner, 2026-12-07): turn `spring-ai` on for the owner's Mac and live with it for a while, then make it the
  default and delete `ConxistToolRunner` once a security review of the tool-calling path is done.
