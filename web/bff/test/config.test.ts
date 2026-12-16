import { expect, test } from 'vitest';
import { readConfig } from '../src/config.ts';

const valid = { BFF_CATALOG_BASE_URL: 'http://catalog.example/api/v1', BFF_CATALOG_TOKEN_FILE: '/run/token' };

test('uses port 8090 unless told otherwise', () => {
  expect(readConfig(valid).port).toBe(8090);
  expect(readConfig({ ...valid, BFF_PORT: '9000' }).port).toBe(9000);
});

test.each([
  { ...valid, BFF_CATALOG_BASE_URL: undefined },
  { ...valid, BFF_CATALOG_TOKEN_FILE: undefined },
  { ...valid, BFF_CATALOG_TOKEN_FILE: '' },
  { ...valid, BFF_CATALOG_BASE_URL: 'not a url' },
  { ...valid, BFF_CATALOG_BASE_URL: 'file:///etc' },
  { ...valid, BFF_CATALOG_BASE_URL: 'http://user:synthetic@catalog.example/api/v1' },
  { ...valid, BFF_PORT: '80x' },
  { ...valid, BFF_PORT: '70000' },
  { ...valid, BFF_CATALOG_TIMEOUT_MS: '0' },
])('refuses to start with wrong settings (%#)', (env) => {
  expect(() => readConfig(env)).toThrow(/^BFF_/);
});
