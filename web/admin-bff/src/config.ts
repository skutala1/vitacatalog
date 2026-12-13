export interface Config {
  host: string;
  port: number;
  /** catalog-service, including `/api/v1`. */
  catalogBaseUrl: string;
  /** File with an access token for catalog-service that holds `catalog:read` and `catalog:write` (ADR 0007). */
  catalogTokenFile: string;
  /** Time limit for one call to catalog-service, including reading the answer. */
  catalogTimeoutMs: number;
  /** The password of the shared staff account. */
  password: string;
  /** Only send the session cookie over HTTPS. */
  cookieSecure: boolean;
}

const MIN_PASSWORD_LENGTH = 12;

/** Throws if a required setting is missing or wrong, so that the server doesn't start (ADR 0014). */
export function readConfig(env: NodeJS.ProcessEnv): Config {
  const catalogBaseUrl = required(env, 'ADMIN_CATALOG_BASE_URL');
  if (!URL.canParse(catalogBaseUrl) || !/^https?:$/.test(new URL(catalogBaseUrl).protocol)) {
    throw new Error('ADMIN_CATALOG_BASE_URL must be an http or https URL');
  }
  if (new URL(catalogBaseUrl).username || new URL(catalogBaseUrl).password) {
    throw new Error('ADMIN_CATALOG_BASE_URL must not contain credentials');
  }
  const password = required(env, 'ADMIN_PASSWORD');
  if (password.length < MIN_PASSWORD_LENGTH) {
    throw new Error(`ADMIN_PASSWORD must have at least ${MIN_PASSWORD_LENGTH} characters`);
  }
  const cookieSecure = env['ADMIN_COOKIE_SECURE'] || 'true';
  if (cookieSecure !== 'true' && cookieSecure !== 'false') {
    throw new Error('ADMIN_COOKIE_SECURE must be true or false');
  }
  return {
    host: env['ADMIN_HOST'] || '127.0.0.1',
    port: integer(env, 'ADMIN_PORT', 8091, 65_535),
    catalogBaseUrl: catalogBaseUrl.replace(/\/$/, ''),
    catalogTokenFile: required(env, 'ADMIN_CATALOG_TOKEN_FILE'),
    catalogTimeoutMs: integer(env, 'ADMIN_CATALOG_TIMEOUT_MS', 5_000, 60_000),
    password,
    cookieSecure: cookieSecure === 'true',
  };
}

function required(env: NodeJS.ProcessEnv, name: string): string {
  const value = env[name];
  if (!value) {
    throw new Error(`${name} is not set`);
  }
  return value;
}

function integer(env: NodeJS.ProcessEnv, name: string, fallback: number, max: number): number {
  const text = env[name];
  if (!text) {
    return fallback;
  }
  const value = Number(text);
  if (!Number.isInteger(value) || value < 1 || value > max) {
    throw new Error(`${name} must be a whole number from 1 to ${max}`);
  }
  return value;
}
