/**
 * People (ADR 0063): who signs in to ConXist, with Google or Microsoft, and how each signs in. Sign-in is by invitation
 * only; the first person to sign in owns the workspaces made before sign-in existed. Other modules know the signed-in
 * person only through {@link com.conxist.platform.CurrentPerson}.
 */
package com.conxist.people;
