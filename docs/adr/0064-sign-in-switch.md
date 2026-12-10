# 0064. A switch for sign-in, off for now

- Status: Proposed (owner, 2026-12-10: "please lest toggle off the login screen for now"; accepted with the pull
  request)
- Date: 2026-12-10
- Deciders: owner, Claude
- Changes: ADR 0063 (sign-in stays built, and is off unless turned on)

## Context

ADR 0063 put a sign-in in front of every request. Until a Google or Microsoft client is set on a computer, nobody can
get in there, and the owner has not set one up yet. They asked to turn the login screen off for now.

## Decision

1. **`conxist.sign-in.enabled`** (`CONXIST_SIGN_IN`), **false by default.** Off, the API answers every request as before
   ADR 0063: no session, no sign-in endpoints, `GET /api/auth/providers` lists none, and `GET /api/auth/me` answers
   404 `sign-in.off`. It still listens on this machine only (ADR 0002).
2. **Off, whoever uses the machine opens every workspace.** The platform port `CurrentPerson.signInOff()` says so;
   `RequestWorkspace` and `WorkspaceAccess` skip the membership check, the switcher lists every workspace, and the last
   workspace is counted over all of them. A new workspace gets **no owner**, so when sign-in is turned on, the first
   person to sign in still owns every workspace (ADR 0063).
3. **The app follows the API.** On `sign-in.off` it opens straight on its pages, and the account menu shows "You" with
   the theme and language, without a name, an email or Sign out.
4. Tests and `mvn spring-boot:test-run` keep sign-in on through the fake Google; `CONXIST_SIGN_IN=false` runs them off.
   `SignInOffIntegrationTest` covers off.

## Consequences

- Turning it on is `CONXIST_SIGN_IN=true` plus a provider client (README). Nothing has to be undone: tables, sealed
  people and memberships stay as they are.
