// Local development: the settings from README.md, unless the environment sets them. ADMIN_PASSWORD has no default.
import { fileURLToPath } from 'node:url';
import { readConfig } from './config.ts';
import { startServer } from './server.ts';

await startServer(
  readConfig({
    ADMIN_CATALOG_BASE_URL: 'http://localhost:8080/api/v1',
    ADMIN_CATALOG_TOKEN_FILE: fileURLToPath(new URL('../.dev-auth/token', import.meta.url)),
    // The local site has no HTTPS.
    ADMIN_COOKIE_SECURE: 'false',
    ...process.env,
  }),
);
