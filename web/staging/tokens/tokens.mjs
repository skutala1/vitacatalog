// Stands in for an identity provider: signs the access tokens for catalog-service (ADR 0007). Only for a setup on one
// machine; a shared environment needs a real one.
//
//   node tokens.mjs         keeps a short-lived token for each server up to date, and tells catalog-service which key
//                           signed them, the way an identity provider does (OpenID Connect discovery)
//   node tokens.mjs seed    writes one token with all scopes, for the sample data
//
// Each token has its own volume, so that a server can only read its own.
import { createPublicKey, generateKeyPairSync, sign } from 'node:crypto';
import { existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';

// catalog-service has the same address in compose.yaml and refuses tokens of any other issuer.
const ISSUER = 'http://tokens:8080';
const KEY_ID = 'staging';
const KEY_FILE = '/keys/key.pem';
const LIFETIME_SECONDS = 15 * 60;
const RENEW_SECONDS = 5 * 60;

/** Readers never see half a file. */
function write(path, content, mode) {
  writeFileSync(`${path}.new`, content, { mode });
  renameSync(`${path}.new`, path);
}

function writeToken(name, subject, scope) {
  const part = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
  const now = Math.floor(Date.now() / 1000);
  const claims = { iss: ISSUER, sub: subject, aud: 'catalog-service', iat: now, exp: now + LIFETIME_SECONDS, scope };
  const content = `${part({ alg: 'RS256', typ: 'JWT', kid: KEY_ID })}.${part(claims)}`;
  const signature = sign('sha256', Buffer.from(content), key).toString('base64url');
  write(`/tokens/${name}/token`, `${content}.${signature}`, 0o600);
}

if (!existsSync(KEY_FILE)) {
  const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 3072 });
  write(KEY_FILE, privateKey.export({ type: 'pkcs8', format: 'pem' }), 0o600);
}
const key = readFileSync(KEY_FILE, 'utf8');

if (process.argv[2] === 'seed') {
  writeToken('seed', 'staging-seed', 'catalog:read catalog:write catalog:admin');
} else {
  const publicKey = { ...createPublicKey(key).export({ format: 'jwk' }), kid: KEY_ID, use: 'sig', alg: 'RS256' };
  const documents = {
    '/.well-known/openid-configuration': {
      issuer: ISSUER,
      jwks_uri: `${ISSUER}/jwks`,
      subject_types_supported: ['public'],
      id_token_signing_alg_values_supported: ['RS256'],
    },
    '/jwks': { keys: [publicKey] },
  };
  createServer((request, response) => {
    const found = Object.hasOwn(documents, request.url) ? documents[request.url] : undefined;
    response.writeHead(found ? 200 : 404, { 'Content-Type': 'application/json' });
    response.end(JSON.stringify(found ?? {}));
  }).listen(8080);
  const renew = () => {
    writeToken('read', 'storefront-bff', 'catalog:read');
    writeToken('write', 'admin-bff', 'catalog:read catalog:write');
    console.log(JSON.stringify({ time: Date.now(), msg: 'tokens renewed' }));
  };
  // Compares clock times often: one long timer would stand still while a laptop sleeps, and the tokens would expire.
  let renewedAt = -Infinity;
  const tick = () => {
    if (Date.now() - renewedAt >= RENEW_SECONDS * 1000) {
      renew();
      renewedAt = Date.now();
    }
  };
  tick();
  setInterval(tick, 5_000);
  for (const signal of ['SIGINT', 'SIGTERM']) {
    process.once(signal, () => process.exit());
  }
}
