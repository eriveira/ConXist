import type { Provider } from './model';
import { isCategoryOpen, providersIn } from './providers';

const provider = (id: Provider['provider'], category: Provider['category'], availability: Provider['availability']): Provider =>
  ({ provider: id, category, availability, displayName: id, signInRequired: false });

const PROVIDERS = [provider('UPLOAD', 'CAPTURE', 'LIVE'), provider('PLAUD', 'CAPTURE', 'PREVIEW')];

describe('providers', () => {
  it('lists the providers of one category', () => {
    expect(providersIn('CAPTURE', PROVIDERS).map((p) => p.provider)).toEqual(['UPLOAD', 'PLAUD']);
  });

  it('opens a category only when it has a provider', () => {
    expect(isCategoryOpen('CAPTURE', PROVIDERS)).toBe(true);
    expect(isCategoryOpen('REPO', PROVIDERS)).toBe(false);
  });
});
