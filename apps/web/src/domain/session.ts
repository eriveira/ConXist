/** The signed-in person (ADR 0063). */
export interface Me {
  id: string;
  name: string;
  email: string;
}

/** The sign-in providers the API may offer, in the order it lists them. */
export type SignInProvider = 'google' | 'microsoft';

export const SIGN_IN_PROVIDERS: readonly SignInProvider[] = ['google', 'microsoft'];

/** Why the sign-in page shows: a refusal the API sent back, the person signing out, or a session that ended. */
export type SignInReason =
  | 'not-invited' | 'email-not-verified' | 'account-unusable' | 'other-provider' | 'failed' | 'signed-out' | 'ended';

const REFUSALS: readonly SignInReason[] = ['not-invited', 'email-not-verified', 'account-unusable', 'other-provider', 'failed'];

/** The reason in an address the API sends a refused sign-in back to, such as `#/sign-in/not-invited`. */
export function refusalIn(hash: string): SignInReason | null {
  const match = /^#\/sign-in\/([a-z-]+)$/.exec(hash);
  if (!match) return null;
  return REFUSALS.find((reason) => reason === match[1]) ?? 'failed';
}

/** Only the providers the app knows how to show, in the API's order. */
export function knownProviders(ids: readonly string[]): SignInProvider[] {
  return ids.filter((id): id is SignInProvider => SIGN_IN_PROVIDERS.some((known) => known === id));
}

/** The first letter of the person's name, for the avatar. */
export function initial(me: Me): string {
  return (me.name.trim()[0] ?? me.email[0] ?? '?').toUpperCase();
}
