# 0056. Continue a flow run after a restart

- Status: Proposed (owner, 2026-12-09: "go" on the slice list; the "After a restart" screen of the "Running flows v2"
  mock; accepted with the pull request)
- Date: 2026-12-09
- Deciders: owner, Claude
- Builds on: ADR 0054 (Run now)

## Context

A run lives in the API that started it (ADR 0054). When ConXist restarts, a run still going is cut short: until now it
became STOPPED and the person ran the whole flow again, paying again for every agent that had finished. Slice 3 of
running flows lets the person continue it instead (mock "Running flows v2", screen "After a restart").

## Decision

1. **A restart is written down.** At startup each run still RUNNING gets a log line `RUN_CUT_SHORT` naming the boxes
   that were running, then becomes STOPPED as before (`FlowRunner.markCutShort`); a run this ConXist already runs (one
   started while it was starting up) is left alone, and each run is stopped by its own id. A run is cut short when it is STOPPED
   and its last start, continue, cut or end line is not `RUN_ENDED` (`CutShort`, mirrored by the app): a run a person
   stopped, or that ended by itself, ends with `RUN_ENDED` and can't continue. Runs cut short before this change
   (no line) count too.
2. **A person continues it; ConXist never does by itself.** The run page says which boxes finished and that their
   answers are kept, marks the box that was running "Stopped · was running", and offers "Continue from …" (`POST
   /api/flows/{id}/runs/{run}/continue`). Refused when the run was not cut short (`flow-run.not-cut-short`), is past the
   90 days runs are kept (`flow-run.too-old`), or another run of the flow is going (`flow-run.already-running`). Only
   one request reopens a STOPPED run (the update checks the status), and ConXist runs a run once at a time, so two
   presses of Continue never run the boxes twice.
3. **Same run, same drawing.** The run is set RUNNING again with the drawing and labels it started with, not the flow
   as it is now; its log carries on from its last line with `RUN_CONTINUED` (`from`: the boxes that start). Boxes DONE
   or FAILED stay so and don't run again; what a failure kept from running stays not run; every other box waits again
   and runs from its beginning. Agents in a flow only read (ADR 0054), so running a box again changes nothing.
4. **A Save box that wrote its file is done.** If its `FILE_SAVED` line is in the log it counts as done and does not
   write a second file. A restart between the write and that line can still leave two files; that is the only case.
5. **A source is read again, the same item, never the newest.** A source's text is not kept with a run (ADR 0054), so
   a box that still needs it reads it again: `SOURCE_READ` now keeps which item it read (sealed with the line), and a
   continued run reads that meeting or file again (`MeetingLibrary.read`, `LiveMeetings.text` for a live Plaud
   connection), after the same checks as the first read (the folder agents may read still reads into the same source;
   the Plaud server is the workspace's, plays Source and allows `get_transcript`), and the log says it was read again.
   If it is gone the box that needed it fails with `flow-run.source-item-gone`; a run from before this
   change, which did not keep the item, fails that box with `flow-run.cannot-reread`. An agent's answer is kept, so it
   is handed on as it was.

## Consequences

- No migration: the new log kinds fit `flow_run_events.kind`, and the item read sits in the sealed details.
- What the run ran on still comes from its first read; a continued run never mixes two meetings.
- Continuing on its own after a restart, and a box that had started a change, come with automatic starts and "Changes
  in flows" (slices 6 and 7): a box that made a change will ask a person before it runs again.
