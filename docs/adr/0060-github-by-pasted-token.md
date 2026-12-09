# 0060. GitHub with a pasted read-only token

- Status: Accepted (owner, 2026-12-09: "Paste a GitHub token")
- Date: 2026-12-09
- Deciders: owner, Claude
- Amends: ADR 0055 (GitHub shown only once ConXist's own GitHub App is set)

## Context

ADR 0055 showed GitHub in Connections › Add only once ConXist's own GitHub App was registered and its keys set. Until
then nobody saw GitHub at all, and the owner said that is not the experience ConXist needs (2026-12-09). Offered three
ways out, the owner chose a pasted token: GitHub always shows, and each person makes a fine-grained, read-only token on
GitHub and pastes it. There is no app to register, at the cost of a few more steps per person.

GitHub's MCP server takes a fine-grained personal access token as a bearer token. A fine-grained token is limited to
the repositories its owner picks, and to the permissions picked; GitHub enforces both.

## Decision

1. **GitHub is always listed** under Repositories. Connecting it finds no sign-in ConXist can use (GitHub offers no
   client registration), so ConXist asks for a token, through the same token step any server uses (`TOKEN_NEEDED`):
   checked with GitHub's MCP server before anything is kept, stored sealed (ADR 0004). Only a fine-grained token
   (`github_pat_`, `SupportedServer.tokenPrefix`) is taken: a classic or OAuth token reaches every repository its
   owner can, so it is refused (`mcp.token-kind`) before it is sent anywhere. When ConXist's own GitHub App
   is set, connecting still signs in through it (ADR 0055), and "Use a token instead" stays.
2. **The token step guides the person** for GitHub: a link to GitHub's page for a new fine-grained token, and four
   steps: name and expiry; Repository access › Only select repositories; Permissions › Contents and Pull requests
   Read-only (Metadata is read-only already), everything else No access; Generate token, copy, paste. Repositories of
   an organization may need its owner to approve the token.
3. **The view lists the token's repositories** (`RepositoryHost.Access.TOKEN`): GitHub's REST `GET /user/repos`, which
   for a fine-grained token answers only the repositories it was given, paged, at most 500. A connection signed in
   through the app keeps listing the app's installations. "Choose repositories on GitHub" opens GitHub's token
   settings for a token connection, the app's install page for an app connection.
4. **Nothing else changes**: only the read tools of ADR 0055 are offered and checked at each call, whatever the token
   may do; the view's guardrails stay. A token is not refreshed: when GitHub refuses it (expired or revoked) the
   connection is marked as needing a sign-in, and signing in again asks for a new token.
5. **`mvn spring-boot:test-run`** keeps the fake GitHub App; `CONXIST_FAKE_GITHUB_APP=false` starts without it, so
   GitHub asks for a token. The fake takes any token starting with `github_pat_fake`, which reads `acme/web-app` only.

## Consequences

- Anyone can connect GitHub today, without the owner registering an app.
- Each person makes and renews their own token. ConXist checks that it is fine-grained but can't read back its
  permissions, so the steps say plainly to give only read access, and ConXist offers only read tools whatever the token
  allows.
- The GitHub App path stays for a hosted ConXist, where one sign-in is smoother.
