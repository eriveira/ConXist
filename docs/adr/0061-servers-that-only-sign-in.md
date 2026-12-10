# 0061. Servers that sign in are never offered a token

- Status: Accepted (owner, 2026-12-09 meeting: "Plaud allows you to do signing … you are forcing me to put a token")
- Date: 2026-12-09
- Deciders: owner, Claude
- Amends: ADR 0017 (a server without a sign-in ConXist can use asks for a token), ADR 0060

## Context

Connecting or signing in again to Plaud showed "Use a token instead" and a paragraph about the server's sign-in next to
the Sign in button. Plaud (and Bitbucket through Atlassian, ADR 0057) sign in on their own page; nobody has a token for
them, so the link only adds a way to fail. And if the server's sign-in did not answer for a moment, ConXist fell back to
the token step (`TOKEN_NEEDED`), so the owner was asked for a token for a service that never gives one.

The owner's Mac log also showed Plaud refusing a stored sign-in with no line saying why the refresh before it failed.

## Decision

1. **A supported server says whether it takes a token** (`SupportedServer.tokenPrefix`: `null` = none, the server
   only signs in; empty = any; a prefix = only that kind, GitHub's `github_pat_`, ADR 0060). Plaud and Bitbucket take
   none. Servers added by address before the list (ADR 0030) still take any.
2. **For a server that takes none**, the connection view says so (`takesTokens: false`) and the dialog shows only
   Sign in: no "Use a token instead". A pasted token is refused (`mcp.token-not-taken`) before it is sent anywhere.
   When its sign-in can't be found, ConXist says the sign-in page isn't answering (`mcp.sign-in-unavailable`) and the
   person tries again; it never falls back to the token step.
3. **A refresh that fails is logged** with its reason (HTTP status and the OAuth error code, such as `invalid_grant`;
   never a token), so the next "sign in again" can be explained.

## Consequences

- Plaud's Sign in again is one press, as it should be. GitHub keeps its token step.
- The token step and its code stay for GitHub and for servers added by address.
