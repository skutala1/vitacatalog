// Local development: the settings from README.md, unless the environment sets them.
import { fileURLToPath } from 'node:url';
import { readConfig } from './config.ts';
import { startServer } from './server.ts';

await startServer(
  readConfig({
    BFF_CATALOG_BASE_URL: 'http://localhost:8080/api/v1',
    BFF_CATALOG_TOKEN_FILE: fileURLToPath(new URL('../.dev-auth/token', import.meta.url)),
    ...process.env,
  }),
);
