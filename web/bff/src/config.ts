export interface Config {
  host: string;
  port: number;
  /** catalog-service, including `/api/v1`. */
  catalogBaseUrl: string;
  /** File with an access token for catalog-service that holds only `catalog:read` (ADR 0007). */
  catalogTokenFile: string;
  /** Time limit for one call to catalog-service, including reading the answer. */
  catalogTimeoutMs: number;
}

/** Throws if a required setting is missing or wrong, so that the BFF doesn't start (ADR 0016). */
export function readConfig(env: NodeJS.ProcessEnv): Config {
  const catalogBaseUrl = required(env, 'BFF_CATALOG_BASE_URL');
  if (!URL.canParse(catalogBaseUrl) || !/^https?:$/.test(new URL(catalogBaseUrl).protocol)) {
    throw new Error('BFF_CATALOG_BASE_URL must be an http or https URL');
  }
  if (new URL(catalogBaseUrl).username || new URL(catalogBaseUrl).password) {
    throw new Error('BFF_CATALOG_BASE_URL must not contain credentials');
  }
  return {
    host: env['BFF_HOST'] || '127.0.0.1',
    port: integer(env, 'BFF_PORT', 8090, 65_535),
    catalogBaseUrl,
    catalogTokenFile: required(env, 'BFF_CATALOG_TOKEN_FILE'),
    catalogTimeoutMs: integer(env, 'BFF_CATALOG_TIMEOUT_MS', 5_000, 60_000),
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
