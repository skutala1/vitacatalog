// Tests the running staging setup from the outside, through the gateway: ./staging.sh check
// It creates one draft and deletes it again. It also uses up the request limit, which recovers within seconds.
import { readFileSync } from 'node:fs';
import { request } from 'node:https';
import { connect } from 'node:net';
import { connect as connectTls } from 'node:tls';

const SHOP = 'shop.localhost';
const ADMIN = 'admin.localhost';
const secret = (name) => readFileSync(new URL(`.secrets/${name}`, import.meta.url), 'utf8');
const ca = secret('tls-cert.pem');
let failures = 0;

function check(what, passed) {
  console.log(`${passed ? 'ok    ' : 'FAILED'}  ${what}`);
  failures += passed ? 0 : 1;
}

/** Connects to this machine directly: not every system knows *.localhost. The certificate is checked. */
function call(site, path, { method = 'GET', headers = {}, body, host = site } = {}) {
  return new Promise((resolve, reject) => {
    const options = { host: '127.0.0.1', port: 8443, servername: site, ca, method, path, agent: false };
    const sent = request({ ...options, headers: { Host: host, ...headers } }, (answer) => {
      let text = '';
      answer.setEncoding('utf8');
      answer.on('data', (chunk) => (text += chunk));
      answer.on('end', () => resolve({ status: answer.statusCode, headers: answer.headers, text }));
    });
    sent.on('error', reject);
    sent.end(body);
  });
}
/** Ignores only the name in the certificate, so that the gateway itself has to refuse the connection. */
const acceptsTls = (servername) =>
  new Promise((resolve) => {
    const options = { host: '127.0.0.1', port: 8443, servername, ca, checkServerIdentity: () => undefined };
    const socket = connectTls(options, () => resolve(socket.destroy() && true));
    socket.on('error', () => resolve(false));
  });
const json = (answer) => JSON.parse(answer.text);
const opens = (port) =>
  new Promise((resolve) => {
    const socket = connect({ host: '127.0.0.1', port }, () => resolve(socket.destroy() && true));
    socket.on('error', () => resolve(false));
  });

// Both sites
for (const site of [SHOP, ADMIN]) {
  const page = await call(site, '/');
  check(`${site} shows its page`, page.status === 200 && page.text.includes('<div id="root">'));
  check(`${site} opens links to pages inside the site`, (await call(site, '/products/some-product')).text === page.text);
  const script = /src="(\/assets\/[^"]+)"/.exec(page.text)?.[1];
  const asset = await call(site, script ?? '/missing');
  check(`${site} lets browsers keep its scripts`, asset.headers['cache-control']?.includes('max-age=31536000') === true);
  check(`${site} answers 404 for an unknown asset`, (await call(site, '/assets/unknown.js')).status === 404);
  for (const [what, answer] of Object.entries({ page, asset, api: await call(site, '/api/v1/unknown') })) {
    const { headers } = answer;
    check(
      `${site} sends the security headers once (${what})`,
      // Repeated headers are joined with a comma.
      /^default-src 'none';[^,]* frame-ancestors 'none'$/.test(headers['content-security-policy'] ?? '') &&
        headers['x-content-type-options'] === 'nosniff' &&
        !/\d/.test(headers.server ?? ''),
    );
  }
}
check('a wrong host name is refused', (await call(SHOP, '/', { host: 'evil.example' })).status === 421);
check('an unknown TLS name is refused', (await acceptsTls(SHOP)) && !(await acceptsTls('evil.example')));

// Storefront
const products = await call(SHOP, '/api/v1/products?limit=100');
const sample = products.status === 200 ? json(products).items[0] : undefined;
check('the storefront lists products (if not: ./staging.sh seed)', sample !== undefined);
check('a listed product can be opened', (await call(SHOP, `/api/v1/products/${sample?.slug}`)).status === 200);
check('the storefront never shows the hidden sample products', !products.text.includes('hidden-'));
for (const slug of ['hidden-draft', 'hidden-discontinued']) {
  check(`${slug} cannot be opened`, (await call(SHOP, `/api/v1/products/${slug}`)).status === 404);
}
check('the storefront API cannot change anything', (await call(SHOP, '/api/v1/products', { method: 'POST' })).status === 404);

// Admin
const own = { 'Sec-Fetch-Site': 'same-origin', 'Content-Type': 'application/json' };
const login = (password) =>
  call(ADMIN, '/api/v1/session', { method: 'POST', headers: own, body: JSON.stringify({ password }) });
check('the admin API wants a login', (await call(ADMIN, '/api/v1/products')).status === 401);
check('a wrong password is refused', (await login('wrong-password')).status === 401);
const session = await login(secret('admin-password').trim());
check('the password works', session.status === 204);
const [cookie = ''] = session.headers['set-cookie'] ?? [];
check('the login cookie is protected', ['Secure', 'HttpOnly', 'SameSite=Strict'].every((flag) => cookie.includes(flag)));
const staff = { Cookie: cookie.split(';')[0] };
const types = json(await call(ADMIN, '/api/v1/product-types', { headers: staff }));
check('there is a product type to test with (if not: ./staging.sh seed)', types.items.length > 0);
if (types.items.length > 0) {
  const slug = `check-${Date.now().toString(36)}`;
  const product = { slug, name: 'Check', brand: 'Vitacat Basics', productType: types.items[0].code, form: 'tablet' };
  const create = (site) =>
    call(ADMIN, '/api/v1/products', {
      method: 'POST',
      headers: { ...own, ...staff, 'Sec-Fetch-Site': site },
      body: JSON.stringify(product),
    });
  check('a change from another site is refused', (await create('cross-site')).status === 403);
  const created = await create('same-origin');
  check('staff can create a draft', created.status === 201);
  check('the storefront does not show the draft', (await call(SHOP, `/api/v1/products/${slug}`)).status === 404);
  const { id, version } = json(created);
  const headers = { ...own, ...staff, 'If-Match': `"${version}"` };
  check('staff can delete it', (await call(ADMIN, `/api/v1/products/${id}`, { method: 'DELETE', headers })).status === 204);
}
await call(ADMIN, '/api/v1/session', { method: 'DELETE', headers: { ...own, ...staff } });
check('logging out ends the login', (await call(ADMIN, '/api/v1/products', { headers: staff })).status === 401);

// Limits
const large = { method: 'POST', headers: own, body: ' '.repeat(1_100_000) };
check('a huge request is refused', (await call(ADMIN, '/api/v1/session', large)).status === 413);
const many = await Promise.all(Array.from({ length: 120 }, () => call(SHOP, '/api/v1/products?limit=1')));
check('the refusal has the security headers', many.some((answer) => answer.status === 429 && answer.headers['content-security-policy']));
const limited = many.filter(({ status }) => status === 429);
check(`too many requests are refused (${limited.length} of 120)`, limited.length > 0 && limited.length < 120);
check('the refusal is in our error format', limited[0]?.headers['content-type'] === 'application/problem+json');
check('plain HTTP gets no page', (await opens(8443)) && !(await plainHttpWorks()));

async function plainHttpWorks() {
  return fetch('http://127.0.0.1:8443/').then((answer) => answer.ok, () => false);
}

console.log(failures === 0 ? '\nEverything works.' : `\n${failures} checks failed.`);
process.exitCode = failures === 0 ? 0 : 1;
