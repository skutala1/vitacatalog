import { expect, test } from 'vitest';
import { readConfig } from '../src/config.ts';

const valid = {
  ADMIN_CATALOG_BASE_URL: 'http://catalog.example/api/v1',
  ADMIN_CATALOG_TOKEN_FILE: '/run/token',
  ADMIN_PASSWORD: 'twelve-chars',
};

test('listens on this machine only, with a secure cookie, unless told otherwise', () => {
  expect(readConfig(valid)).toMatchObject({ host: '127.0.0.1', port: 8091, cookieSecure: true });
  expect(readConfig({ ...valid, ADMIN_COOKIE_SECURE: 'false' }).cookieSecure).toBe(false);
});

test.each([
  { ...valid, ADMIN_PASSWORD: undefined },
  { ...valid, ADMIN_PASSWORD: 'eleven-char' },
  { ...valid, ADMIN_CATALOG_BASE_URL: undefined },
  { ...valid, ADMIN_CATALOG_BASE_URL: 'ftp://catalog.example' },
  { ...valid, ADMIN_CATALOG_BASE_URL: 'http://user:synthetic@catalog.example/api/v1' },
  { ...valid, ADMIN_CATALOG_TOKEN_FILE: '' },
  { ...valid, ADMIN_COOKIE_SECURE: 'no' },
  { ...valid, ADMIN_PORT: '70000' },
])('refuses to start with wrong settings (%#)', (env) => {
  expect(() => readConfig(env)).toThrow(/^ADMIN_/);
});

test('does not repeat the password in its error', () => {
  expect(() => readConfig({ ...valid, ADMIN_PASSWORD: 'short-one' })).toThrow(/^(?!.*short-one)/);
});
