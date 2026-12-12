# 0068. Repositories in flows

- Status: Proposed (owner, 2026-12-12: "We should be able to add more sources, repos, etc, lets plan", then "looks good"
  on the plan and mock "Flow sources v1", first step "Repositories in flows, by hand"; accepted with the pull request)
- Date: 2026-12-12
- Deciders: owner, Claude
- Changes: ADR 0045 (the Add menu lists every source the Sources page lists) and ADR 0054 (Run now reads each source's
  newest item). Builds on ADR 0055, ADR 0057 and ADR 0065 (connections that play Repository).

## Context

The Add menu of a flow listed the sources ConXist keeps, the connections that play Source and the folders agents can
read. GitHub and Bitbucket play Repository, so a flow could not start from a repository, although Sources › Repositories
already reads their code, pull requests and commits live. The plan the owner approved: every source and repository a
workspace connected can start a flow; each source box says what it reads; the flow reads that one thing as plain text,
as data, never as orders. Flows still run only by hand (Run now); automatic starts are the next step.

## Decision

1. **A repository box.** A source box may read a repository of a connection that plays Repository:
   `source = {connectionId, repository: {name, reads, branch}}` (`RepositoryRead`), with `reads` either
   `PULL_REQUESTS` (the newest open pull request, by number) or `COMMITS` (the newest commits of `branch`, or of the
   repository's own branch when none). A branch is kept only for commits. The drawing stores it (no migration).
2. **Picked in the box.** The Add menu lists, under Sources, Meetings, Repositories and Files (a heading each when more
   than one kind is there). Repositories holds one row per connection that plays Repository; the box it adds opens at
   once and picks the repository from what the connection was given, what it reads and the branch, with the same reads
   as Sources › Repositories. Until a repository is picked the flow has the problem `repository-not-picked`.
3. **Once each.** A repository is read once for its pull requests and once for the commits of each branch
   (`flow.source-twice` otherwise); the box says so before it saves.
4. **What a run reads.** The connectors root port `LiveRepositories` (implemented by `BrowseRepositories`) reads, with
   only the read tools the workspace allowed: a pull request's number, title, state, author, branches, counts,
   description and diff, the diff cut at 100,000 characters with lock files left out by name, both said in the text; or
   up to 20 commits, newest first, with short SHAs, authors, dates and messages. The run is labelled "Pull request #142"
   or "Commits on main up to 1f3a9c2" (the Save box's file name and the Runs list use it); the log names the item by
   number only. A run cut short reads the same pull request, or the commits up to the same one, again (ADR 0056).
5. **Checks.** A box whose connection is gone or no longer plays Repository has `source-unavailable`. A repository
   the connection is no longer given, a missing tool or a sign-in needed fail the box when the flow runs, with the same
   messages as the repository view; no open pull request fails it with `flow-run.no-open-pull`. Checking every
   repository on each view of a flow would call the code host each time, so it waits for the run.
6. **Guardrails.** What a repository holds is written by whoever can push to it: it goes to agents as data, under
   ConXist's rule and the workspace's Guardrails, the copy guard and `report_request`, as meetings do. Agents in flows
   keep only ConXist's own read tools. A source's text is not kept with the run.

## Consequences

- A flow can review the newest pull request, or summarise the newest commits, of any repository a workspace connected.
- Commits are read without their diffs (no host tool for a commit's diff is offered yet); a pull request is read with
  its diff. "Into branch" for pull requests and "also when new commits are pushed" come with automatic starts, where
  they decide what starts a run.
- Next (plan "Flow sources v1"): automatic starts for every source kind (a check every 5 minutes, starting from now, one
  run at a time per flow); then Jira and Confluence as sources, each with its own view first; webhooks once ConXist is
  hosted.
