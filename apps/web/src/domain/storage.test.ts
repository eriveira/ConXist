import { readPastedKey } from './storage';

const ACCOUNT = '0123456789abcdef0123456789abcdef';
const KEY_ID = 'f'.repeat(28) + '7c2e';
const SECRET = 'a'.repeat(60) + '9f1b';

describe('Reading the key Cloudflare shows once', () => {
  it('finds the account in the S3 address and the key by its labels, never the token value', () => {
    const pasted = `Token value\nAbCdEfGhIjKlMnOpQrStUvWxYz0123456789abcd\nAccess Key ID\n${KEY_ID}\nSecret Access Key\n${SECRET}\n`
      + `Use jurisdiction-specific endpoints for S3 clients:\nDefault  https://${ACCOUNT}.r2.cloudflarestorage.com\n`
      + `European Union (EU)  https://${ACCOUNT}.eu.r2.cloudflarestorage.com`;
    expect(readPastedKey(pasted)).toEqual({ accountId: ACCOUNT, accessKeyId: KEY_ID, secret: SECRET, looksLikeEmail: false });
  });

  it('without labels, tells the key and the secret apart by their shape', () => {
    expect(readPastedKey(`${SECRET} ${KEY_ID} https://${ACCOUNT}.r2.cloudflarestorage.com`))
      .toEqual({ accountId: ACCOUNT, accessKeyId: KEY_ID, secret: SECRET, looksLikeEmail: false });
  });

  it('takes only the value on a label’s own line, so a missing key ID is never the secret or the token', () => {
    const read = readPastedKey(`Access Key ID\n\nSecret Access Key\n${SECRET}\nToken value\nAbCdEfGhIjKlMnOpQrStUvWxYz0123`);
    expect(read.secret).toBe(SECRET);
    expect(read.accessKeyId).toBe('');
  });

  it('says when a paste is an email, and finds nothing in it', () => {
    expect(readPastedKey('someone@example.test')).toEqual({ accountId: '', accessKeyId: '', secret: '', looksLikeEmail: true });
    expect(readPastedKey('hello').looksLikeEmail).toBe(false);
  });
});
