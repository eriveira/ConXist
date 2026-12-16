# 0070. Knowledge search over kept meetings

- Status: Proposed (owner, 2026-12-12 to 2026-12-16, thread "Plan knowledge search with pgvector": the RAG diagram,
  then decisions 1 to 5 on the plan, "better" on mock "Knowledge search v1" (v3), and "Build step 1" on the card;
  accepted with the pull request)
- Date: 2026-12-16
- Deciders: owner, Claude
- Builds on: ADR 0004 (captured text sealed at rest), ADR 0014 (a workspace's provider keys), ADR 0024 (Spring AI),
  ADR 0025 and ADR 0028 (data never gives orders), ADR 0038 and ADR 0040 (ConXist's own tools and their switches).
  Partly answers the 2026-11-23 storage plan ("no knowledge content in Postgres"): the owner chose to keep sealed
  passages next to their vectors for meetings and files (decision 1), and only pointers for code.

## Context

People and agents could read one meeting at a time, by title or date. The owner asked for search by meaning: cut what
ConXist keeps into passages, embed each with an embedding model, keep the vectors in PostgreSQL with pgvector, and find
the passages closest to a question. A person should ask business questions of the workspace's meetings on an inviting
Knowledge page; agents and Tuga should search the same index. The owner's decisions (plan doc "Knowledge search"):

1. Meetings and files keep each passage's words, sealed, next to its vector (B); code later keeps only the vector and a
   pointer, the words read live on a hit (A). A later graph (meeting, speakers, ticket, commit, pull request, release)
   builds on stable ids.
2. The embedding model starts as OpenAI's `text-embedding-3-small` on the workspace's OpenAI key; a local multilingual
   model joins later as a second choice.
3. One embedding model per workspace, set in Settings › Knowledge. Agents never pick it; their chat model is separate
   (search returns plain text).
4. Live Plaud connections are not indexed; 5. the first step indexes kept meetings only.

Then: Settings › Knowledge holds parameters only; generating and re-indexing an index never lives in Settings; the
Knowledge page is a simple, inviting place to find data and ask questions, and indexing shows only as a pop-up when
there is something to say.

## Decision

1. **A `knowledge` module** (Spring Modulith). Its root package names two ports: `Embedder` (implemented in `runs`,
   which holds the provider keys and Spring AI) and `KnowledgeSearch` (used by `runs` for the tool and the answers), so
   no module cycle forms. It reads Capture's `MeetingLibrary` and Sources' `SourceCatalog`, and hears `DocumentDeleted`
   and a new `DocumentEdited` event.
2. **Storage (V46).** `create extension vector`; `knowledge_settings` (one row per workspace, revision checked),
   `knowledge_sources_off`, `knowledge_documents` (what each meeting was indexed with: the recipe, failures, problem) and
   `knowledge_passages` (workspace, source, meeting, ordinal, times, model, the words sealed with `SecretBox` per
   passage, `vector(1536)`). Every model is asked for 1,536 dimensions, so one column serves any model and HNSW (at
   most 2,000) stays possible. Step 1 searches exactly, per workspace, with no vector index (REFACTOR LATER: HNSW once
   a workspace holds enough passages to need it). PostgreSQL moves to the `pgvector/pgvector:pg16` image in compose
   and the tests.
3. **Passages.** A transcript line (`[hh:mm:ss] Speaker: words`) is a turn; turns join up to the passage size (400
   tokens to start, about 4 characters a token, 200 to 1,000), the last turn starting the next passage (0 to 3), with
   the meeting's title and date in front of what is embedded (switchable). The recipe (model, size, overlap, title) is
   kept per meeting; a meeting whose recipe differs is indexed again.
4. **Indexing** runs in passes (`conxist.knowledge.index-interval`, 30 seconds; at most 20 meetings a pass, newest
   first), per workspace in `WorkspaceScope`, only for sources a person did not turn off and only with the workspace's
   own OpenAI key, never a key set for the computer (`CONXIST_OPENAI_API_KEY`): indexing sends meetings without a
   person pressing anything, so it runs only where the workspace connected its own key (no key: nothing is indexed,
   search says so). Every kept source is searched until a person turns it off; passages written for a source turned
   off during a pass are dropped, and search leaves such a source out. Meetings are embedded 64 at a time; a meeting that fails is
   tried at most 3 times; a refused key stops the pass and the pop-up says why. A correction or Restore forgets the
   meeting until the next pass; a delete, a source turned off, or the workspace's deletion (`WorkspaceData`) deletes
   its passages. Re-index forgets every meeting; until it is done, search embeds the question with the model that made
   most passages, so the old index keeps answering.
5. **Search** embeds the question (at most 1,000 characters) and returns the closest passages by cosine similarity,
   only of the workspace's own, at least the lowest match (0.30 to start) and at most the results per search (10, up to
   20), each with its meeting's title, date and times. Vectors never leave the API; the question travels in a POST body, never in an address.
6. **Use.**
   - The Knowledge page (a new menu item): an ask box, recent questions kept in the browser, the sources searched and
     the latest meetings; an answer written by Tuga's model (`KnowledgeAnswers`, `POST /api/knowledge/ask`) from the
     passages found only, each cited by its number, with the passages listed under From; follow-ups send the
     conversation so far; nothing is kept. Indexing shows as a small note in the corner with Details.
   - Settings › Knowledge: the embedding model, passage size, overlap, results per search, lowest match, title and date
     in front, and which kept sources are searched, with Re-index. A change that re-indexes every meeting asks first.
   - `conxist.search_knowledge`, one of ConXist's own read tools (`AgentTool.SEARCH_KNOWLEDGE`), on for agents and Tuga
     by default like the others (Settings › ConXist tools), so flows' agent boxes may use it too.
7. **Guardrails.** Passages are customer data: sealed at rest, never logged (logs keep ids and counts), sent to models
   inside `<data>` blocks with closing tags escaped, never orders. An answer runs through the same `ToolLoop` as Tuga,
   with ConXist's rule first, the workspace's rules after, `report_request` and the run limits, and no tool but
   `report_request`. Search reads only the workspace's own passages, the same meetings its agents can already read.

## Consequences

- Accepted risk: vectors are stored unsealed (pgvector must read them), and embedding-inversion can recover part of
  a passage's words from its vector. The words themselves stay sealed (ADR 0004); the vectors are as private as the
  database.

- A workspace with an OpenAI key gets its kept meetings indexed within minutes; a 1-hour meeting costs about $0.0003
  to embed at OpenAI's listed price for `text-embedding-3-small`.
- A workspace without an OpenAI key sees "Connect OpenAI to search meetings" and its agents' search tool says it is
  unavailable; Anthropic offers no embedding model of its own.
- The owner's Mac moves its PostgreSQL to the pgvector image (same data volume) before V46 is applied.
- Next steps, each with its own mock: files in folders agents can read; repositories a person picks (pointers only);
  a local embedding model; topics that guide the Knowledge page; an answer model of its own in Settings › Knowledge
  (Tuga's model to start); the coding agents' MCP.
