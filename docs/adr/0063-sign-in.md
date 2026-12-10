# 0063. Sign in with Google or Microsoft, invitation only

- Status: Proposed (owner, 2026-12-10: "activate a login page", mock `App/mocks/signin-v2/` approved ("good"),
  "Invitation only" picked on the decision card; accepted with the pull request)
- Date: 2026-12-10
- Deciders: owner, Claude
- Changes: ADR 0007 (workspaces become a boundary between people), ADR 0002 (the API still listens on this machine
  only; sign-in is one step towards hosting, not hosting)

## Context

ConXist had no sign-in: any workspace on the machine could be named in `X-Workspace-Id`, and the API listened on
127.0.0.1 only so that nobody else could reach it. The owner asked for a sign-in page after their own C2Trade app:
a dark brand panel that sells ConXist as a hub for every agent a team runs, with a tilted, animated view of a flow
running, and Google sign-in on the right. They picked invitation only for who may sign in.

## Decision

1. **Providers.** Google and Microsoft through OpenID Connect, with Spring Security's `oauth2Login`
   (`spring-boot-starter-security-oauth2-client`), PKCE (S256) and `prompt=select_account`, so a refused account is
   never picked again on its own. A provider is offered only when its client id and secret are set
   (`CONXIST_GOOGLE_CLIENT_ID`/`_SECRET`, `CONXIST_MICROSOFT_CLIENT_ID`/`_SECRET`); `GET /api/auth/providers` lists
   them. Calls to the provider (tokens, signing keys) time out after 5 s to connect and 10 s to read. The redirect address is `{the app's address}/api/auth/callback/{google|microsoft}`; the web app's dev server
   passes its own host to the API (`changeOrigin: false`), so it is `http://127.0.0.1:5173/...` on a computer.
2. **Only checked email addresses.** Google's `email_verified` must be true. Microsoft's issuer must be
   `https://login.microsoftonline.com/{tid}/v2.0`; only its `email` claim is used (never `preferred_username`, which a
   tenant can change), and it counts as checked for personal accounts (the consumers tenant) or when the tenant's
   domain is verified (`xms_edov`, an optional claim the app registration must add for work accounts). Anything else
   is `email-not-verified`; no email at all is `account-unusable`.
3. **Invitation only.** A new `people` module keeps `people` and `person_sign_ins` (provider and subject). Name and
   email are personal data, sealed with `CONXIST_SECRETS_KEY` and bound to their row (ADR 0004); an email is found by
   its keyed fingerprint (`SecretBox.fingerprint`, HMAC-SHA256 under a key derived for the purpose), unique. People
   come back only by provider and subject. The same email from the other provider is refused (`other-provider`),
   never joined: a provider having checked an address once doesn't prove the mailbox is still theirs. Someone new
   gets in only when their email is in `CONXIST_INVITED_EMAILS` (comma separated), else `not-invited`. **The very
   first person to sign in** becomes owner of every workspace that has no member yet (the platform port
   `UnownedWorkspaces`), so a computer that already has workspaces keeps them; they need no invitation only while no
   invitations are set. `SignIn` runs under a table lock so two first sign-ins can't both be first. Each sign-in is
   logged with the person's id and provider only.
4. **Workspaces belong to people.** `workspace_members` (V43, in the workspaces module; role `OWNER` for now). Creating
   a workspace makes its creator the owner. `GET /api/workspaces` lists only the person's own, and a workspace the
   person isn't a member of answers `workspace.not-found` (404) everywhere, through the platform port
   `CurrentPerson` read by `RequestWorkspace`. Work outside a request (`WorkspaceScope`) is unchanged.
5. **Session.** A server session in the cookie `CONXIST_SESSION` (HttpOnly, SameSite=Lax), 8 hours idle. The
   principal (`PersonOidcUser`) carries the person's id; `SessionCurrentPerson` reads it. `GET /api/auth/me` answers
   who is signed in; `POST /api/auth/sign-out` ends the session (204). Every other `/api` request without a session
   answers 401 with the problem code `sign-in.required`. The callbacks of Plaud and MCP sign-ins need the session too
   (a top-level GET carries the SameSite=Lax cookie), and finish only when the state's workspace is one the person is
   in (the platform port `WorkspaceAccess`), so nobody can have someone else's account saved into their workspace.
   The session id changes on signing in; `org.springframework.security` logs at INFO, so tokens' claims stay out of
   logs.
6. **No CSRF tokens.** `LocalOriginFilter` (the request's host and any `Origin` must be this machine) and the
   SameSite=Lax cookie stand in for them while the API only listens on this machine. They must come back before
   hosting.
7. **The app.** No session shows the sign-in page: the brand panel (claim, lede, the tilted flow scene with moving
   packets and floating cards, four pillars, "invitation only") and Light/Dark/System with a button per provider
   offered, "Opening Google…" while it leaves (not for a click that opens a new tab), English or Español, and why a
   sign-in was refused, read once from `#/sign-in/{why}`, with Use another account; on a phone that reason and the
   buttons come before the brand panel. The account menu (also on the first-run page) shows the person's name and
   email and Sign out, which says so when it fails and keeps the session. The brand panel's lede, pillars and scene
   are the owner's approved mock: an exception to "no explanatory lines" for this one public page. A request refused with
   `sign-in.required` while the app is open shows the sign-in page with "Your session ended". Motion stops under
   reduced motion; the scene is hidden from screen readers.
8. **Testing.** `FakeSignInServer` is an OIDC provider for tests and `mvn spring-boot:test-run` (Google's place): pick
   Alex or Dana (invited), Sam (not invited) or Robin (email not checked). It checks the client, redirect and PKCE and
   signs RS256 id tokens.

## Consequences

- After this merges, nobody can use ConXist on a computer until a Google or Microsoft client is set there. The first
  person to sign in owns every existing workspace.
- The mock's "Welcome" screen after a first sign-in is left out: the person lands in the app.
- The not-invited message doesn't name the account: the reason comes back in the address, and the email stays off it.
- REFACTOR LATER: inviting people from the app and a Members page (who may do what in a workspace); taking someone
  off `CONXIST_INVITED_EMAILS` doesn't stop a person who already signed in; workspace names are still unique across
  the whole machine (ADR 0007), so a name taken in another person's workspace is refused, which tells that it exists;
  the brand panel's derived colors (`color-mix` of brand tokens) become hero tokens in Branding; a 30-day limit on a
  session. Before hosting: CSRF tokens, the app's exact origins in `LocalOriginFilter`, and a Secure cookie.
