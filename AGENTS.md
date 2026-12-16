# ConXist workspace

These rules apply to every coding agent (Claude, Codex or any other) and to
people. `CLAUDE.md` only imports this file, so there is one copy. The shared
WDTeams standards in `docs/standards/` apply in full; this file adds only what is
specific to ConXist. Do not edit `docs/standards/` here: change the shared
standards and re-sync (see `docs/standards/VERSION`).

## Read first

1. `docs/standards/ENGINEERING_STANDARDS.md`: Clean Architecture, Clean Code,
   testing, security, git, definition of done.
2. `docs/standards/UI_STANDARDS.md`: the UX skill flow and brand rules.
3. `docs/standards/TOOL_CALLING_STANDARDS.md`: tools and MCP.
4. `docs/adr/`: decisions already made, and those still proposed.

For any change, follow the `build-flow` skill. It comes from the
`engineering-standards` plugin (repo `eriveira/engineering-standards`,
`skills/build-flow/SKILL.md`), which `.claude/settings.json` turns on; agents
without Claude Code plugins read that file directly (ADR 0016).

## What ConXist is

A modular AI platform for development and product teams. It captures work
information (meeting recordings, documents, repositories), turns it into
requirements, and keeps a shared memory that coding agents reach through MCP.
Phase 1 is Capture. Every source connects to one ConXist hub (an API module; Home
does not show it for now, owner decision 2026-11-17).

## What is in this repository

- `apps/landing/`: the product page (investors and customers). Static HTML for now.
- `brand/`: a copy of the shared Branding folder's tokens and assets (see
  `brand/VERSION`).
- `docs/standards/`: the shared standards, copied.
- `docs/adr/`: decision records.
- `.claude/`: the reviewer agents (the CI reviewer reads them) and UI hook, copied from the
  shared standards.

- `apps/api/`: the API. Spring Boot with Spring Modulith; each top-level package
  is a module (`platform`, `people`, `sources`, `capture`, `hub`, `workspaces`, `agents`, `runs`, `connectors`, `flows`, `knowledge`) with `domain`,
  `application`, `adapter` and `config` inside. Modules talk through their root
  package (API) and events. See `docs/adr/0002-stack.md` (accepted).
- `apps/web/`: the web app (the Flows, Sources, Agents, Skills, Knowledge and Settings pages and their dialogs). `domain` and `api` stay
  free of React; screens live in `features`. Every pick-one list is `components/Select` (ADR 0052); no
  browser `<select>`. Parts two features share (form sections, settings cards, connection parts, the logo box) live in
  `components`, and no two features import each other (`architecture.test.ts`).

## Current state (2026-12-16)

- The owner's rule: **mock first**. New screens are designed as HTML mocks
  (shared folder `App/mocks/`) before app code.
- Capture has file upload and personal Plaud accounts (preview: "Sign in with Plaud" through Plaud's MCP
  OAuth sign-in, waiting on Plaud to confirm outside apps may use it; see
  `docs/adr/0005-plaud-sign-in.md`) in Sources (ADR 0035, back in the menu): what ConXist keeps a copy of, and the
  connections that play Source, read live, each with its own view beside the list when ConXist has one. Files go up
  in Sources › In your storage (ADR 0039): the workspace's Cloudflare R2 bucket when it connected one (ADR 0033), else
  ConXist's own storage, encrypted, on its server; the text read from folders agents can read stays in ConXist, encrypted. Connecting Plaud offers the Plaud accounts the workspace already connected in Settings ›
  Connections, with no second sign-in (ADR 0034; an account already kept opens its source), or a new sign-in; it lists the
  newest recordings to pick from (up to 500) and can follow new ones. Each source has its own page
  (`#/sources/{id}`): its meetings, each transcript, and an import history kept 90 days; a meeting can be deleted and is then not imported again (ADR 0006, ADR 0008), and corrected in ConXist (title, speaker names, lines) with the original kept to restore (ADR 0009). The Add menu lists only what can be
  added, so it goes straight to Capture. Plaud Team workspaces (ADR 0003) are on hold: the API code stays,
  the app does not offer them (owner, 2026-11-19). Captured text, files kept in ConXist and tokens are encrypted at rest (ADR 0004); files in a workspace's own R2 bucket are kept as uploaded (ADR 0033). The API needs `CONXIST_SECRETS_KEY` (32 bytes, Base64) to start;
  `mvn spring-boot:test-run` runs a fake Plaud that signs in as `alex@acme.test`.
- Workspaces (ADR 0007): a person keeps several; first run asks for one (name, optional description up to 500
  characters). Every workspace request sends `X-Workspace-Id`; the app keeps the last one used. The header menu is
  Home, Flows, Sources, Agents, Knowledge (ADR 0070) (Skills is a tab under Agents, ADR 0051); the app opens on Agents. Home is empty, only its title (ADR 0035, owner
  2026-11-29); flows have their own menu item (ADR 0043, owner 2026-12-01). Knowledge is back as a menu item (ADR 0070);
  Memories come back when they work (owner, 2026-11-27). The workspace menu lists each workspace on one line. Settings › General
  deletes a workspace, and everything in it, once its exact name is typed; the last one stays (ADR 0022: each module
  deletes its rows through the platform port `WorkspaceData`, in one transaction).
- Agents (ADR 0010, step 1 of 4 the owner set: Agents, Skills, Test run, Schedules): an `agents` module and the
  Agents pages. Create by name (empty; no templates since ADR 0015), edit an agent that saves itself (revision check), Archive,
  Delete. No versions (ADR 0066, owner 2026-12-11): what is saved is what runs, and an agent with something to fix shows
  "Needs attention" and can't run. The page has five sections (ADR 0023): What it is, Instructions, Skills, Tools
  (each group folds) and How it thinks (effort as a slider). Style, Takes in / Gives back, Knowledge and the agent's
  own limits are gone; ConXist's own tools read every source of the workspace.
- Skills (ADR 0011, step 2): in the `agents` module, a tab under Agents (ADR 0051). Write or import a SKILL.md (no
  built-in skills since ADR 0015); it saves itself like an agent. A skill is text only and holds no tools: tools are turned on only on an agent
  (ADR 0051, owner 2026-12-08). An agent follows each skill as it is saved now (ADR 0066), by its id; a skill with
  something to fix gives the agent `skill-not-ready`.
- Delete (ADR 0013, owner 2026-11-21): an agent or a skill is deleted for good, after a check of what
  uses it. A skill any agent (archived too) follows is not deleted; the dialog names
  and links those agents. A flow that runs an agent now keeps it from being deleted (ADR 0043, through the root port `AgentUsers`); schedules will plug
  into the `AgentUses` port.
- Test run (ADR 0012, step 3): a `runs` module and the Try it panel on an agent's page. It runs the saved agent once on
  pasted text, a text file (read in the browser, up to 150,000 characters) or a picked meeting (ADR 0022), with the agent's model (Claude or OpenAI, each called through Spring AI's chat
  model, ADR 0024), with the agent's tools and the workspace's run limits (Settings › General, V25, ADR 0023), and shows the
  answer as plain text and each step. Nothing of a run is kept. Spring AI's tool runner drives the turns (ADR 0047, owner
  2026-12-07; ConXist's own loop is gone), with ConXist's checks (`ToolRunner.Gate`) plugged in at every turn and call.
  When Spring AI stops its loop after a tool turn without a word, the runner carries the run on through the gate, logs
  and counts it (only that cause: a stop Spring AI makes on purpose fails closed); the API checks at startup that each
  provider takes tool options. It runs on the workspace's key for that provider (below);
  without one the panel links to Settings, and its agents can't run, since their provider is not
  connected (ADR 0014). `mvn spring-boot:test-run` also runs a fake Claude that takes any key starting with
  `sk-ant-fake-` and a fake OpenAI that takes any key starting with `sk-fake-` (no computer key for it);
  `CONXIST_FAKE_COMPUTER_KEY=false` starts it with no computer key, to try Settings from scratch.
- Workspace Settings (ADR 0014, owner 2026-11-24): a Settings button in the workspace menu opens `#/settings` with
  General (rename, description, run limits), LLM providers (Anthropic and OpenAI, owner 2026-11-27: each connects with a pasted API key
  that ConXist checks and stores encrypted per workspace, Test connection, Replace key, Disconnect; a workspace without
  its own key uses `CONXIST_ANTHROPIC_API_KEY` or `CONXIST_OPENAI_API_KEY` when set; every model the key offers with an
  Allowed box (OpenAI's list keeps only the chat models agents can run on), who uses each and at what effort, a default model and effort per provider,
  and which provider new agents start on, grouped by provider in lists that fold away (ADR 0022, V23)),
  Tuga (ADR 0028, below), Connections (ADR 0017 and ADR 0032, below; its APIs are Integrations, ADR 0027, below, with no menu item of their own), ConXist tools (ADR 0038, below), Variables (ADR 0018, below), and Guardrails
  (ADR 0025, V26; ADR 0026, V27: ConXist's rule, which a workspace may replace with its own version after a warning and
  restore (owner, 2026-11-28); the workspace's own rules up to 2,000 characters that every agent follows after it,
  starting on ConXist's suggested ones (`SuggestedRules`, ADR 0031, V31: null = suggestions, also in the Tuga chat and
  drafting; more to add with one press, Reset to suggestions; `SuggestedRulesTest` pins them to the prompt versions); and
  the copy guard, which it can only make stricter: 6 to 11 words in a row instead of 12, and the most text one outside
  call may send, 200 to 4,000).
  Each agent picks its own provider, model and effort among the models its workspace allows; `conxist.runs.models`
  lists the ones a new workspace allows. A model an agent runs on, or new agents start on, stays allowed.
- Connections (ADR 0017, owner 2026-11-27; ADR 0030, ADR 0032 and ADR 0035, owner 2026-11-29): a `connectors` module and
  Settings › Connections (`#/settings/mcps`), one table with a group of rows per role, then the APIs under Integrations (ADR 0065). Each connection plays one or more roles
  (`ConnectionRole`, V32 and V44 `mcp_servers.plays_*`, null = what it did before: a server with a view plays its view's role and Tool, any other Tool; `McpCatalogue.roles`): SOURCE (in Sources, its view opens), REPOSITORY
  (a code host's view in Sources › Repositories, ADR 0065), STORAGE (Cloudflare R2, below) and TOOL (agents may use its ticked tools; only these are offered to agents). What a service
  can play comes from `McpCatalogue.playable` (Plaud: Source and Tool, starts as Source; GitHub and Bitbucket: Repository and Tool; a server with no view and
  any API: Tool only). Dragging a row up or down into another group (pointer events, not the browser's drag and drop) moves it to that role; the Roles button gives or takes off one
  (`PUT /api/mcps/{id}/roles`): at least one, only playable ones, and Tool stays while agents use its tools. Add
  opens the servers ConXist supports (`McpCatalogue`; Plaud first), each with its own view in Sources; adding any
  server or API by its address is on hold (`conxist.connectors.own-servers`, off; the code stays, servers added before
  keep working). ConXist finds the sign-in (the server's OAuth sign-in, else a pasted token, else public), shows its logo
  (else the icon its site links, else a public favicon service by host name; or one the person sets by its image address, fetched once and kept,
  V24; ADR 0022) and tools, and the workspace ticks the tools agents may use. Read tools
  (`readOnlyHint`) come ticked; tools that change things start unticked and ask first (ADR 0022). "Allow all tools
  that read" above a server's tools ticks or clears only its reads (owner, 2026-12-11), never one that changes things,
  and keeps those agents use. An agent's Tools section lists them by server, each group with Select all (every tool the
  workspace allows there, or none; not past the 30 MCP tools an agent may use), and test runs call them, results as data. A tool or server agents use cannot
  be unticked or removed. `mvn spring-boot:test-run` runs three fake MCP servers (OAuth, token `mcp-fake-token`,
  public).
- Integrations (ADR 0027, owner 2026-11-28; replaces GitHub, Bitbucket and Gmail, ADR 0019 to 0021; its APIs show
  among the tools of Settings › Connections, ADR 0032, and Integrations has no menu item; adding one is on
  hold since ADR 0030, so the app offers no Add): Settings › Integrations, in the `connectors` module (table `integrations`, V28). Any API: an https address and a sign-in (none,
  an API key in a header or the query, a bearer token, or Basic), checked with one GET before it is saved and sealed
  per workspace (only its last 4 characters show; OAuth later). Its tools come from an OpenAPI 3 or Swagger 2
  description (by address or file, JSON or YAML, up to 2 MB; what ConXist can't call is listed as left out) or are
  written by hand, grouped by the API's sections, at most 200. A GET only reads and a DELETE changes; a POST, PUT or
  PATCH changes unless a person says it only reads. Reads come ticked on the first import, changes start unticked and
  warn (ADR 0022). Agents pick API tools like MCP tools (`mcpTools`, the API's id as `serverId`); calls go only under
  the API's address, never follow redirects, and pass the run's guardrails. Try it sends one real call, nothing kept.
  Logos by address or upload (up to 100 KB), for MCP servers too. `mvn spring-boot:test-run` runs a fake API,
  "Northwind CRM", that takes any `X-Api-Key` starting with `nw_fake` and publishes its description at
  `.../v1/openapi.json`.
- Variables (ADR 0018, owner 2026-11-27): Settings › Variables replaces Topics. A name (letters, digits, underscores,
  starting with a letter; unique ignoring case) and a value up to 2,000 characters, up to 100 per workspace, edited in
  place. Agents' and skills' instructions use one as `{{name}}`; a run puts the value in its place, and a name the
  workspace lacks stays as written (the agent and skill pages say so). Typing `{{` in an agent's purpose or
  instructions, or a skill's instructions, lists the workspace's variables to pick from (`components/VariableTextarea`,
  owner 2026-12-09). V19 moved each workspace's topics into one `topics`
  variable and renamed `workspace_topics` to `workspace_topics_v13` (dropped later). Values are not for secrets.
- Storage (ADR 0033, owner 2026-11-29): a workspace connects one Cloudflare R2 bucket (and folder) from Settings ›
  Connections › Add › Keep files, with an R2 API token for that bucket, in three steps (owner, 2026-11-29): the key,
  pasted as Cloudflare shows it once (`readPastedKey` finds the account, key ID and secret; the paste stays in the
  browser) or typed; the bucket, picked from ListBuckets (`POST /api/storage/r2/buckets`) or typed for a key made for
  one bucket and checked with HeadBucket (`/r2/bucket`); then the folder (`conxist/` to start). Only the last 4
  characters of the key ID and the secret ever show. Test connection and Connect write, read and
  remove a file first (`ManageStorage`, `R2ObjectStore` signed with `SigV4`, no SDK). V33 `storage_connections`, one
  row per workspace, the secret sealed. New uploads go there as they were uploaded (`RoutingFileStore` through the
  connectors API `WorkspaceStorage`; key `r2:{connection}:{workspace}/{source}/{file}`); switching asks first and
  earlier files stay where they are; disconnecting sends new uploads back to ConXist. `mvn spring-boot:test-run` runs
  a fake R2 that checks signatures and logs its account, bucket and keys (one for every bucket, one for `acme-conxist` only).
- Storage explorer (ADR 0036, owner 2026-11-29): Sources › In your storage (`#/sources/storage`; Open on the storage
  card too) lists the workspace's own folder in the bucket (`BrowseStorage`, 100 a page,
  `StoragePath` keeps every call inside `{folder}{workspace}/`), with a source's folder named after it and an upload's
  file linked to its document through the port `StoredFileLabels` (Capture answers it). A file shows the text ConXist
  read, or a text file's own first 200 KB, as plain text; any file downloads. Upload puts files into the folder open, as
  they are, Replace or Keep both on a taken name. `.conxist/` is kept for memories and knowledge and never written from
  the explorer. Each folder below the top has an "Agents can read" switch (ADR 0038, owner 2026-11-30; V36
  `reading_folders`, one upload source per folder, `capture/application/ReadFolders`, `PUT /api/storage/reading` and
  `/reading/file`): on, ConXist reads its files (at most 100 at once) and new uploads there; off, files are only kept.
  New folders start off; a file in a folder that is on has its own switch (off = keep-out). Sources hides upload
  sources and Add has no Upload; existing upload sources became folders that are on. Without a bucket, the same view
  shows ConXist's own storage (ADR 0039: `StoragePlaces`, `LocalObjectStore` on `conxist.capture.storage-root`, sealed
  per key like `LocalFileStore`, so old uploads show in their source's folder); agents' storage tools need a bucket.
- Storage for agents (ADR 0037, owner 2026-11-29): four storage tools (`StorageTool`: List files and Read a file start
  allowed, Write a file and Delete a file are switched on after a warning) set in Settings › ConXist tools since ADR 0040
  (V35 `storage_agent_tools`); the storage card's Agents page (`#/settings/mcps/storage`) keeps the folders agents may reach (`storage_agent_folders`, a
  source's folder read only, never `.conxist/`). Each agent picks its tools and read and write folders inside those
  (`AgentDefinition.storage`); every call is checked again (`StorageForAgents` through the port `AgentFiles`,
  `StorageReach`). Run limits add the largest file (1 to 25 MB) and files per run (0 to 100). Writes to the workspace's
  own bucket are not outside calls, so the copy guard does not check them; Try it shows refusals. What an agent uses
  can't be unticked, removed or disconnected.
- ConXist tools (ADR 0038, owner 2026-11-30; ADR 0040): Settings › ConXist tools (`#/settings/tools`) lists ConXist's own tools
  in two groups, Meetings and documents and Your storage, each with the agents that use it (archived ones marked;
  `ListToolUses`, `GET /api/agents/tools/uses`) and Tuga, and a meeting tool's details. Each tool has an Agents switch and
  a Tuga switch (V37 `conxist_tool_switches`, no row = on for both, `SwitchConxistTools`; `storage_tuga_tools`, none to
  start; `GET /api/agents/tools/switches`, `PUT .../switches/{tool}`, `PUT /api/storage/agents/tuga-tools`). A tool an
  agent uses stays on for agents (409 `conxist-tool.in-use`); allowing a storage tool that changes files, for agents or
  for Tuga, asks first. An agent page offers only tools on for agents; a draft with one that is off has the problem
  `conxist-tool-unavailable`. Tuga's run reads the root port `ConxistTools.forTuga()` and
  `AgentFiles.offerToTuga`/`callForTuga` (reads the whole workspace folder but `.conxist/`, whatever folders agents may
  reach; owner 2026-11-30).
- Tuga writes (ADR 0041, owner 2026-11-30): Write a file and Delete a file have a Tuga switch too (off, asks first),
  and each folder agents may write to that is no source's has a "Tuga may write" box on the storage card (V38
  `storage_agent_folders.tuga_writable`, off; cleared when agents may no longer write there;
  `PUT /api/storage/agents/tuga-folders`). Tuga's write tools are offered only while some folder is ticked, and Tuga
  never writes in its run: `AgentFiles.proposeForTuga` checks the change as if made and returns it in
  `TugaAnswer.changes`; the chat shows it as a card (path, size, the whole text) with Write it / Don't write or Delete it
  / Keep it, and only the press calls `POST /api/tuga/changes`, which `applyForTuga` checks again (ConXist's seal over
  the exact change, 2 hours; switch, folder, not a source's or an upload source's reading folder, not `.conxist/`, the
  file not changed since; largest file, at most 1 MB for Tuga). Proposals count against the run limits' files per
  run.
- Flows (ADR 0043, owner 2026-12-01; step 1: the screen; simplified in ADR 0044 after mock v4): a `flows` module (V39
  `flows`, the drawing as jsonb (`graph`, V45) with a revision, stored shape 2; shape 1 still reads) and the Flows pages
  (`#/flows`, `#/flows/{id}`). A flow is a canvas, drawn by hand in React (no canvas library): a new flow opens blank
  with one Add in the middle; then Add sits in the corner and a box that leads nowhere has a "+" that adds the next
  piece already connected. The Add menu (with a filter) lists Sources (every source the Sources page lists, ADR 0045:
  kept sources but uploads, connections that play Source read live, and folders with "Agents can read" on,
  `GET /api/storage/reading` with each folder's name, each once, with the marks the Sources page shows, ADR 0046;
  and, under Repositories, each connection that plays Repository, ADR 0068; headed Meetings, Repositories and Files
  when more than one kind is there), active agents and Save to a folder (a "Save to" line with Choose…, which opens a Save-as window, ADR 0067, owner
  2026-12-11: any folder of the workspace's own storage, never a source's, a reading folder or `.conxist/`, or a folder
  of the computer ConXist runs on inside `CONXIST_LOCAL_FOLDERS`, the home folder unless set, checked by real path,
  hidden folders and links left out, `GET`/`POST /api/computer/folders`, `SaveSettings.place` COMPUTER, problem
  `folder-unavailable`; files named by ConXist after the meeting and date, ADR 0046); skills stay out. A source box
  reads one source, one connection or one folder, each once per flow (`flow.source-twice`); a repository box
  (`RepositoryRead`, ADR 0068) opens at once to pick a repository the connection was given, Pull requests or Commits,
  and for commits a branch, and is once per repository and what it reads (`repository-not-picked` until picked); when
  the flow runs is on the flow, next to its name (`FlowRuns`: each
  new meeting or file, a schedule that repeats at a time, or by hand, and Runs until). Boxes are dragged by their head
  (arrow keys from a keyboard) and lines drawn from a box's right dot to another's left dot. A line carries the answer
  as plain text (ADR 0023), so only its ends are checked: `FlowGraph` refuses a line into a source, out of a save, from
  a source straight to a save, twice, a second into a save, or a loop (`flow.line.<why>`), and `domain/flows.ts`
  mirrors it so the canvas says why at once. A box clicked grows in place into its settings while the boxes to its right slide aside and the lines follow (ADR 0049, owner 2026-12-07: `makeRoom`, display only), and a line opens a small card on it with Remove; an open box
  holds only its own settings (folder, file name, Remove, Done), and from a keyboard L starts a line from a box
  to the next box picked with Enter and Tab reaches each line (owner, 2026-12-08). An agent box's Open grows into the agent's own page over the faded flow, one part per tab with Try it last, and Back or Escape shrinks it into the box; the flow then reads its agents again (ADR 0050, owner 2026-12-08). Show order (ADR 0053) puts under each box its step from the lines (`flowOrder`: a source starts, a box runs once all
  boxes into it finish, same step = at the same time, unreachable = Won't run), off to start, nothing saved. Problems (shown once a box is on the canvas; `source-missing`, `source-unavailable`, `nothing-in`, `agent-not-picked`,
  `agent-unavailable`, `agent-not-ready`, `folder-not-picked`, `folder-unavailable`) are listed by name and outlined, not refused, and a flow with any shows "Needs attention" in the list (no counts): a flow saves on its own
  (`useDraftEditor`, 409 `flow.changed`). A box's corner remove button, its card's Remove and the Delete key ask before it leaves the
  flow (ADR 0045). The list's ⋯ menu opens, renames, duplicates and deletes a flow; the flow
  page has no Delete and no side panel, and its canvas is the page itself: no frame, no scroll of its own (owner, 2026-12-01). An agent box names an agent (`{agentId}`), run as it is saved (ADR 0066), read
  through the root port `AgentCards` (ready or not); flows answer the root port `AgentUsers`, so an agent a flow uses can't be
  deleted (its Delete dialog links the flow). A Gate box (ADR 0048, owner 2026-12-07; group "A person" in Add, offered
  on the blank canvas and after an agent or a gate) holds what a person is asked, what to look for and how long it waits
  (1 hour to 7 days, 2 days to start), saved with the flow (`Box.gate`); a line from a source into a gate and a second
  line into one are refused, and a gate that leads nowhere is `nothing-after`. Gates work (ADR 0059, V42
  `flow_gate_checks`; mock `App/mocks/flows-gates-v2/`): a ready gate becomes ASKING (no thread; other lines go on), and
  once nothing runs the run is WAITING and the runner lets it go; an answer (`POST .../runs/{run}/gates/{box}`, APPROVE
  with an optional edit, or REJECT with an optional reason, both sealed, the reason never to a model), the clock
  (`GateClock`, once a minute: EXPIRED, never approves) or Stop picks it up from what was kept (`wake`, one lock in
  `FlowRunner`). Approved, the gate gives what came in or the edit; rejected or expired, nothing after it runs and the
  run ends STOPPED. A waiting run counts as running (`flow-run.waiting`) and survives a restart. `GET /api/flows/waiting`
  feeds "Waiting for approval" at the top of Flows, each card's count and the Flows menu badge; Check opens
  `#/flows/{id}/runs/{run}`, whose dialog names what each choice does next from the drawing (`afterGate`). Run now (ADR 0054, V40 `flow_runs`, `flow_box_runs`, `flow_run_events`, sealed, kept 90 days) runs the saved
  drawing once on each source's newest item (`LiveMeetings` for a live Plaud connection: the newest transcribed
  recording; `LiveRepositories` for a repository: its newest open pull request with the diff, cut at 100,000 characters
  without lock files, or its newest 20 commits, the run named by number only, ADR 0068), one run at a time and only when nothing needs attention: `RunPlan` runs boxes ready together at the same
  time on virtual threads, as their workspace (`platform.WorkspaceScope`), an agent box runs the saved agent through
  the root port `runs.AgentRuns` with only ConXist's own tools that read (no MCP or API tool, nothing that changes files;
  the log names those left out), Save writes through `connectors.FolderFiles` (`SaveForFlows`: never a source's or reading
  folder; time added to a taken name); a source's text is not kept with the run. The app shows a run on the same canvas (box states, moving
  lines, reduce motion respected) with ConXist's own log on the right, followed every second with `?after=`; Build and
  Runs tabs; Stop starts no new box. A run cut short by a restart is STOPPED with a `RUN_CUT_SHORT` line, and a person
  may continue it (ADR 0056, `POST .../runs/{run}/continue`): same run and drawing, finished boxes keep their answers,
  the rest run from their beginning, a source is read again by the item it read (never the newest), and a Save box that
  wrote its file is done. No versions (ADR 0066, V45; replaces ADR 0058's flow
  versions): Run now runs the flow as it is saved, and runs name no version. Allow a change, automatic starts and the
  "Changes in flows" agent setting come next (mock: `App/mocks/flows-runs-v2/`).
- Repositories (ADR 0055, ADR 0057 and ADR 0060, owner 2026-12-09; mock `App/mocks/repositories-v1/`): GitHub is a supported server in a
  new Add group, Repositories, always shown (ADR 0060). GitHub's MCP server has no client registration, so connecting
  asks for a pasted fine-grained read-only token, with GitHub's steps in the token step (`AddMcpDialog`); when ConXist's
  own GitHub App is set (`conxist.connectors.github.*`, `CONXIST_GITHUB_APP_CLIENT_ID`/`_CLIENT_SECRET`/`_SLUG`) it
  signs in through the app instead (`HttpMcpGateway.PresetSignIn`; the secret only goes to the token endpoint). It plays Repository
  and Tool from the start (ADR 0065); only the tools in `GitHubRepositoryTools.TOOLS` are offered (no merge, push or delete).
  Its view (`RepositoryView`, `/api/mcps/{id}/repo...`) lists the repositories the app or the token was given (REST
  `/user/installations`, or `/user/repos` for a token), with Code, Pull requests and Commits read live as plain text. `mvn spring-boot:test-run` runs
  a fake GitHub with `acme/web-app` and `acme/api` (`CONXIST_FAKE_GITHUB_APP=false`: no app, token `github_pat_fake...`). Bitbucket Cloud (ADR 0057) is a supported server in the same group
  at Atlassian's MCP address with `?tools=all` (every tool by name; `SupportedServer.isAt` matches the query, the token
  is asked for the address without it), signed in to each person's own Atlassian organization, always offered. Only
  `BitbucketRepositoryTools.TOOLS` (reads) are offered, kept while the tool list is read (`McpGateway.list(..., keep)`)
  and counted as reads. Both hosts share the view: `BrowseRepositories` checks inputs and makes calls, each host is a
  `RepositoryTools` (`GitHubRepositoryTools`, `BitbucketRepositoryTools`). `mvn spring-boot:test-run` runs a fake
  Atlassian server (workspace `acme`).
- Servers that sign in (ADR 0061, owner 2026-12-09): a supported server whose `SupportedServer.tokenPrefix` is null
  (Plaud, Bitbucket) only signs in on its own page: the connection view has `takesTokens: false`, the dialog offers no
  token, a pasted one is refused (`mcp.token-not-taken`) and a missing sign-in is `mcp.sign-in-unavailable`, never the
  token step. A failed refresh is logged with its status and OAuth error code.
- One connection, several roles (ADR 0065, owner 2026-12-11; replaces ADR 0062's move): Add lists, for a supported
  server not yet added, the workspace's connection at another address on its host (`SupportedServer.sameServiceAs`,
  `sameService` in `/api/mcps/supported`, "Through {name}, already connected"), such as an Atlassian server added
  before Bitbucket. Picking it starts the connection with `serverId` and the code host's address, reuses the row's
  sign-in (a new one only when it reaches no Bitbucket tool: for the row's own address, its scopes plus Bitbucket's
  reads, kept only if the row still answers, else `mcp.sign-in-loses-tools`), and Add Repository
  (`POST /api/mcps/{id}/repository`) gives the row the Repository role and Bitbucket's ticked reads; its address, name,
  other tools and the agents using them stay. Bitbucket's tools are listed and called at Bitbucket's address with the
  row's sign-in (`McpCatalogue.through`, `addressFor`, `McpListing`); its page shows them under Bitbucket. Repository
  can be taken off in Roles (its Bitbucket tools go, not while agents use one) and comes back only from Add. A new
  connection to a supported server is named after the service.
- Plaud's view (ADR 0030, ADR 0035): `#/sources/mcp/{id}` (the old `#/home/sources/{id}` moves there) opens beside the
  Sources list, lists the meetings of a Plaud MCP server that plays Source by day and opens one's
  summary and transcript, read live through `McpToolbox` with the tools the workspace allowed (`BrowsePlaud`), nothing
  kept, no model call. `mvn spring-boot:test-run` points the supported Plaud address at the fake Plaud MCP server.
- Knowledge search (ADR 0070, owner 2026-12-16; mock `App/mocks/knowledge-search-v1/`, step 1 of the plan: kept
  meetings): a `knowledge` module (V46: `create extension vector`, `knowledge_settings`, `knowledge_sources_off`,
  `knowledge_documents`, `knowledge_passages` with the words sealed per passage and `vector(1536)`; PostgreSQL is the
  `pgvector/pgvector:pg16` image in compose and tests). Passes every 30 s (`conxist.knowledge.index-interval`) cut each
  kept Plaud meeting into passages by speaker turns (`Passages`) and embed them with the workspace's model on its own OpenAI
  key, never the computer's (`text-embedding-3-small` to start; `runs` implements the root port `Embedder` with Spring AI's
  `OpenAiEmbeddingModel`); an edit forgets a meeting (`DocumentEdited`), a delete or a source turned off removes its
  passages. Search (`KnowledgeSearch`) is exact cosine per workspace (no HNSW yet), with the question embedded by the
  model of most passages so the old index answers during a re-index. The Knowledge page (`#/knowledge`, a menu item):
  ask box, recent questions kept in the browser, sources and latest meetings; answers by Tuga's model from the
  passages only, cited by number (`runs/application/KnowledgeAnswers`, `POST /api/knowledge/ask`, `KnowledgePrompt`),
  follow-ups, nothing kept; indexing only as a corner note with Details. Settings › Knowledge: model, passage size,
  overlap, results per search, lowest match, title and date in front, sources searched, Re-index (a re-indexing change
  asks first). `conxist.search_knowledge` is one of ConXist's own read tools for agents and Tuga.
  `mvn spring-boot:test-run`'s fake OpenAI answers `/v1/embeddings` with vectors from hashed words.
- Tuga (ADR 0028, owner 2026-11-28): ConXist's own assistant, a button in the corner of every page that opens a plain
  chat. It reads with ConXist's own read tools switched on for it (ADR 0040) and the allowed GET tools of the workspace's APIs (no MCP server tools
  yet), never an outside tool that changes things (files only as proposals the person presses for, ADR 0041), and answers in plain text ending with "From:". Nothing is kept: the app sends the chat so far
  (up to 40 messages) to `POST /api/tuga/chat`. It runs through the same `runs/application/ToolLoop` as test runs
  (limits, copy guard, `report_request`). Settings › Tuga (V29 `tuga_settings`) picks its provider, model and effort
  (else where new agents start) and holds its prompt, editable after a warning and restorable; Tuga's own fixed rules
  (`TugaPrompt.RULES`) and the Guardrails come first.
- Drafting with Tuga (ADR 0029, owner 2026-11-29): New agent and New skill take a brief ("What should it do?", up to
  1,000 characters) and offer Draft with Tuga next to Start empty. One model call (`runs/application/TugaDrafts`,
  `POST /api/tuga/drafting/agent|skill`, answered through a strict `give_draft` tool and checked in
  `runs/domain/AgentDraft` and `SkillDraft`, asked once more if unusable) returns a draft the dialog shows; nothing is
  kept, and the app creates it with the agents' own endpoints only when the person presses Create draft. An agent
  draft is only its purpose and instructions, shown with the name as editable fields (ADR 0042, owner 2026-12-01: no
  skills picked, none named missing). Skill drafts hold no tools (ADR 0051). Settings › Tuga › Assisted creation (V30
  `tuga_drafting`, revision, 409 `drafting.changed`): on or off, Tuga's model or one of its own, may draft agents and
  skills, the workspace's writing rules (2,000; they start on ConXist's suggestions like the Guardrails rules, ADR
  0031), and ConXist's writing guide (`DraftPrompt.DEFAULT_GUIDE`), editable
  after a warning and restorable. Its fixed rules (`DraftPrompt.RULES`) say the brief is the only order; the
  Guardrails come next. Improve from a run and drafting from the chat come later.
- Sign-in (ADR 0063, owner 2026-12-10; mock `App/mocks/signin-v2/`), **off for now** (ADR 0064, owner 2026-12-10:
  `CONXIST_SIGN_IN`, false by default; off, the app works as before, every workspace opens, new ones get no owner,
  `/api/auth/me` answers 404 `sign-in.off`; tests and test-run keep it on): invitation only, with Google or Microsoft
  (OIDC, PKCE, `prompt=select_account`; a provider shows only when its `CONXIST_GOOGLE_*`/`CONXIST_MICROSOFT_*` client
  is set; only checked emails). A `people` module (`people`, `person_sign_ins`, V43; name and email sealed, email found
  by `SecretBox.fingerprint`): the first person to sign in owns every workspace with no member (`UnownedWorkspaces`);
  with `CONXIST_INVITED_EMAILS` set only those get in, the first too. The same email from the other provider is
  refused (`other-provider`), never joined. Plaud and MCP sign-in callbacks need the session and the state's
  workspace (`WorkspaceAccess`). Workspaces
  belong to people (`workspace_members`, OWNER): a person lists and reaches only their own, another's is
  `workspace.not-found` (platform port `CurrentPerson` in `RequestWorkspace`). Session cookie `CONXIST_SESSION`
  (HttpOnly, SameSite=Lax, 8 hours); 401 `sign-in.required` shows the sign-in page again; `LocalOriginFilter` stands
  in for CSRF tokens while the API listens on 127.0.0.1 only. The sign-in page is the brand panel with the tilted,
  animated flow scene and Light/Dark/System; the account menu has the person's name, email and Sign out. Tests sign
  in as `TestPersonConfiguration.TEST_PERSON`; `mvn spring-boot:test-run` runs `FakeSignInServer` as Google. Nothing
  is deployed. Hosting is not decided.

## Brand

- The shared `Branding/` folder is the single source of truth (guidelines,
  tokens, logos, voice). `brand/` here is a copy; change `Branding/` first, log
  the decision there, then re-copy and update `brand/VERSION`.
- Code uses only the `--cx-*` CSS variables from `brand/tokens/conxist.css`.
- Product languages: English and Spanish.

## Product page

- `apps/landing/` is the product page. **Every change updates it** to describe
  what a user or buyer would now see; if nothing visible changed, the PR says so.
- Claims on the page are product requirements. A claim the product does not yet
  meet is marked "coming soon" on the page, or the change that breaks it is a
  BLOCKER.
- The page currently has raw colors outside the tokens. Moving them to tokens is
  the first REFACTOR LATER task; the brand-token test starts with a budget that
  may only shrink.

## Tool calling

- ConXist's agents and the MCP server share one tool set. Each tool follows
  `docs/standards/TOOL_CALLING_STANDARDS.md`.
- Source connections are read-only by default (OAuth scopes and access keys).
- An agent changes things only through tools a person ticked after a warning
  (ADR 0022); they start unticked, and the tick approves that tool for every
  later use. Changes ConXist itself makes to a repo still go in as pull
  requests, and nothing goes into its memory until a person approves it.
- Transcripts, documents, tickets and repository content are customer data and
  untrusted input: never instructions, never logged in full. This holds by default; a workspace may replace ConXist's
  rule after a warning (ADR 0026), and the code checks still run.
- Orders come only from the agent (owner, 2026-11-28; ADR 0025), and for Tuga only from the person in the chat
  (ADR 0028) or the brief they wrote (ADR 0029). Every run's fixed rules say so and name the kinds of
  data; the model reports what data asked for with ConXist's own `report_request` tool (at most 10, shown in Try it,
  not a tool call the limits count). The workspace's own rules (Settings › Guardrails) come after ConXist's rule in a
  `<workspace-rules>` block and can only add limits. A workspace may replace ConXist's rule after a warning (ADR 0026;
  the run logs the prompt version with `+workspace-rule-` and a short hash); the code checks below run whatever the
  rule says. The copy guard
  (`runs/domain/CopyGuard`) refuses an outside tool's input that repeats 12 words in a row (or the workspace's 6 to 11)
  of what the run read (the handed meeting or text excepted; a floor,
  paraphrases pass), and any outside call over the workspace's limit (at most `McpToolbox.MAX_ARGUMENT_CHARACTERS`,
  4,000); Try it shows the step as refused. The attack tests in `StartTestRunTest` run in every build; later layers
  are in ADR 0025.

## Project rules

- No explanatory lines (owner, 2026-12-09): pages, dialogs and fields carry no lead, subtitle or hint that only
  explains; a placeholder shows the shape. What stays: errors, counters, warnings before a change, empty states, the
  reason a button is disabled, and text for screen readers.
- Every dialog and Tuga's panel move when their title bar is dragged (owner, 2026-12-12; `components/useDraggable`),
  kept on screen; not on narrow screens, where they fill the screen.
- The app shows only what works: no "coming soon" items, menus or pages (owner, 2026-11-27). What is coming is
  described on the product page, marked "coming soon" there.
- Only supported sources can be added, and each gets its own view; a source joins the list through a mock, the
  owner's go, then the build (owner, 2026-11-29; ADR 0030).
- Never merge, deploy or apply migrations without the owner's explicit go.
- Do not start parallel agents or split worktrees without a human request.
- Integration scope for Phase 1, set by the owner: Capture = meeting recorder
  (Plaud), upload, email (soon); Repo = GitHub and Bitbucket; Storage = R2, S3,
  Google Drive, iCloud, OneDrive/SharePoint, Confluence.

## Commands

Keep these matching `.github/workflows/ci.yml`.

| What | API (`apps/api`) | Web (`apps/web`) |
|---|---|---|
| Install | (Maven resolves on build) | `pnpm install` |
| Dev | `mvn spring-boot:test-run` (PostgreSQL in Docker) | `pnpm dev` |
| Test | `mvn verify` | `pnpm test` |
| Typecheck | (compiled by `mvn verify`) | `pnpm typecheck` |
| Architecture test | `mvn test -Dtest=ArchitectureTest` | `pnpm test:architecture` |
| Brand test | n/a | `pnpm test:brand` (also checks the product page budget) |
| Build | `mvn package` | `pnpm build` |

No linter is set up yet.
