import { randomBytes, scrypt, timingSafeEqual } from 'node:crypto';
import { promisify } from 'node:util';

const deriveKey = promisify<string, Buffer, number, Buffer>(scrypt);

const MAX_FAILURES = 5;
const LOCK_MS = 30_000;
const IDLE_MS = 30 * 60_000;
const LIFETIME_MS = 8 * 60 * 60_000;

/** Checks the staff password, and refuses to for a while after too many wrong ones in a row. */
export class PasswordCheck {
  readonly #salt = randomBytes(16);
  readonly #expected: Promise<Buffer>;
  #failures = 0;
  #lockedUntil = 0;

  constructor(password: string) {
    this.#expected = deriveKey(password, this.#salt, 32);
  }

  /** Seconds until the next attempt is allowed, or 0. */
  lockedSeconds(): number {
    return Math.max(0, Math.ceil((this.#lockedUntil - Date.now()) / 1000));
  }

  /** Call only if `lockedSeconds()` is 0. */
  async matches(password: string): Promise<boolean> {
    // Counted before the slow part, so that parallel attempts can't get past the limit.
    this.#failures++;
    if (this.#failures >= MAX_FAILURES) {
      this.#failures = 0;
      this.#lockedUntil = Date.now() + LOCK_MS;
    }
    const matches = timingSafeEqual(await deriveKey(password, this.#salt, 32), await this.#expected);
    if (matches) {
      this.#failures = 0;
      this.#lockedUntil = 0;
    }
    return matches;
  }
}

/** Logins, in memory: a restart ends them all. */
export class Sessions {
  readonly #sessions = new Map<string, { startedAt: number; usedAt: number }>();

  create(): string {
    for (const id of this.#sessions.keys()) {
      this.#isCurrent(id);
    }
    const id = randomBytes(32).toString('base64url');
    this.#sessions.set(id, { startedAt: Date.now(), usedAt: Date.now() });
    return id;
  }

  /** Whether this login is still valid. Counts as using it. */
  use(id: string | undefined): boolean {
    if (id === undefined || !this.#isCurrent(id)) {
      return false;
    }
    this.#sessions.get(id)!.usedAt = Date.now();
    return true;
  }

  end(id: string | undefined): void {
    if (id !== undefined) {
      this.#sessions.delete(id);
    }
  }

  /** Forgets the session if it has ended. */
  #isCurrent(id: string): boolean {
    const session = this.#sessions.get(id);
    const now = Date.now();
    if (session && now - session.usedAt < IDLE_MS && now - session.startedAt < LIFETIME_MS) {
      return true;
    }
    this.#sessions.delete(id);
    return false;
  }
}
