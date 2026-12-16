import { readFile } from 'node:fs/promises';
import type { Config } from './config.ts';

/**
 * catalog-service couldn't be used. `reason` goes to the log, so it never holds the token, a URL, or a message from
 * another library, which could quote them.
 */
export class CatalogError extends Error {
  readonly reason: string;

  constructor(reason: string) {
    super(reason);
    this.name = 'CatalogError';
    this.reason = reason;
  }
}

export interface CatalogRequest {
  method: string;
  /** Below the base URL, for example `/products`. */
  path: string;
  query: URLSearchParams;
  ifMatch?: string | undefined;
  /** JSON, exactly as the browser sent it: parsing it could change large or precise numbers. */
  body?: string | undefined;
}

export interface CatalogAnswer {
  status: number;
  headers: Record<string, string>;
  body: string;
}

/** Answers that are about the staff member's request. All others are a problem between the two servers. */
const PASSED_ON = new Set([400, 404, 409, 412, 428]);

/** The only place that talks to catalog-service. */
export class Catalog {
  readonly #config: Config;

  constructor(config: Config) {
    this.#config = config;
  }

  async send({ method, path, query, ifMatch, body }: CatalogRequest): Promise<CatalogAnswer> {
    const token = await this.#readToken();
    const url = `${this.#config.catalogBaseUrl}${path}${query.size > 0 ? `?${query.toString()}` : ''}`;
    let response;
    let text;
    try {
      response = await fetch(url, {
        method,
        headers: {
          Authorization: `Bearer ${token}`,
          ...(ifMatch === undefined ? {} : { 'If-Match': ifMatch }),
          ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        },
        ...(body === undefined ? {} : { body }),
        // A redirect could take the token somewhere else.
        redirect: 'error',
        signal: AbortSignal.timeout(this.#config.catalogTimeoutMs),
      });
      text = await response.text();
    } catch (error) {
      throw new CatalogError(`call failed: ${errorCode(error)}`);
    }

    const type = response.headers.get('content-type')?.split(';')[0] ?? '';
    const expected =
      response.status === 204 ||
      (response.ok && type === 'application/json') ||
      (PASSED_ON.has(response.status) && type === 'application/problem+json');
    if (!expected) {
      throw new CatalogError(`answered ${response.status} ${/^[\w/+.-]{1,60}$/.test(type) ? type : 'without a known type'}`);
    }
    return { status: response.status, headers: this.#headers(response, type), body: text };
  }

  #headers(response: Response, type: string): Record<string, string> {
    const headers: Record<string, string> = type ? { 'Content-Type': type } : {};
    const etag = response.headers.get('etag');
    if (etag !== null) {
      headers['ETag'] = etag;
    }
    const location = response.headers.get('location');
    if (location !== null) {
      // Names catalog-service's own address. The same path below our API is what the browser can use.
      const path = new URL(location, this.#config.catalogBaseUrl).pathname;
      headers['Location'] = `/api/v1${path.slice(new URL(this.#config.catalogBaseUrl).pathname.length)}`;
    }
    return headers;
  }

  /** Read for every call, so that whatever issues tokens can replace the file. */
  async #readToken(): Promise<string> {
    let token;
    try {
      token = (await readFile(this.#config.catalogTokenFile, 'utf8')).trim();
    } catch (error) {
      throw new CatalogError(`token file not readable: ${errorCode(error)}`);
    }
    if (!/^[\w.~+/-]+=*$/.test(token)) {
      throw new CatalogError('token file does not hold a token');
    }
    return token;
  }
}

/** The kind of error, without its message. */
function errorCode(error: unknown): string {
  if (!(error instanceof Error)) {
    return 'unknown';
  }
  const source = error.cause instanceof Error ? error.cause : error;
  return 'code' in source && typeof source.code === 'string' ? source.code : source.name;
}
