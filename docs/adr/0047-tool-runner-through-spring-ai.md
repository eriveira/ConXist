# 0047. Spring AI's tool runner drives a run's turns, with ConXist's checks plugged in

- Status: Accepted (owner, 2026-12-07: "lets make spring-ai the only runner, lets remove all code of ConXist own
  runner"). Started as a trial ("lets do that trial you proposed"); the owner then chose Spring AI's runner as more
  future proof and asked for recovery from a silent stop (point 5), then for it to be the only runner (point 6)
- Date: 2026-12-07
- Deciders: owner, Claude
- Changes: ADR 0024 (point "ConXist's run loop stays ConXist's": the checks stay ConXist's, the loop is Spring AI's)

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
6. **The only runner** (owner, 2026-12-07). `ConxistToolRunner`, `ToolRunner.CONXIST` and the switch
   (`conxist.runs.tool-runner`, `CONXIST_TOOL_RUNNER`) are removed; points 2 and 4 no longer hold. Test runs and Tuga
   always run on `SpringAiToolRunner`, and the startup check always runs. `ToolRunner` stays as the application's port,
   so the checks keep no Spring AI type.
7. **Before observations are wired in** (owner, 2026-12-07: done). Spring AI's content switches are set off in
   `application.yml` (chat client and chat model prompt and answer, error text, tool input and results, vector store
   answers), pinned by `SpringAiContentLoggingTest` with its own log at WARN. The recovery warning names the run by ids
   and model (`ToolRunner.Gate.run()`: who, workspace, what it ran on, model), never customer text.

## Consequences

- Every test run test and Tuga test, the attack tests of ADR 0025 among them, runs on Spring AI's runner (the
  scripted model answers through a Spring AI chat model, `PortAsSpringAi`); before ConXist's loop was removed they
  passed on both. Claude's and OpenAI's adapters are tested through Spring AI's runner against the fake servers.
- Found in the trial: Spring AI ends its tool loop without a word when the chat model's options are not tool options,
  and hands back the turn that asked for tools as if it were the answer. Point 5 recovers from it. Every test run
  test runs a third time on a chat model whose options carry no tools, so Spring AI stops after every tool turn
  (`StartTestRunOnSpringAiRecoveringTest`): all pass, each recovery counted. OpenAI's adapter is tested through
  Spring AI's runner against the fake OpenAI server too.
- Gained: the turns go through Spring AI's ChatClient, so its advisors, observations and, later, Spring AI Agent's
  `ToolCallLoop` can wrap a run. Not gained yet: less code. The gate is the same size, and the Spring runner is longer
  than the loop it can replace.
- The security review of the tool-calling path was done before point 5 merged (no blocker). A silent stop that is not
  the known cause now ends the run with an error the person sees, where ConXist's loop would have gone on: the
  recovery warning and those errors in the API log are what to watch.
