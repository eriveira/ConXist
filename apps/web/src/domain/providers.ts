import type { Category, Provider } from './model';

export function providersIn(category: Category, providers: readonly Provider[]): Provider[] {
  return providers.filter((provider) => provider.category === category);
}

/** A category is open when it has a provider to add. */
export function isCategoryOpen(category: Category, providers: readonly Provider[]): boolean {
  return providersIn(category, providers).length > 0;
}
