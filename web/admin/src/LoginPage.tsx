import { useState, type FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { ApiError, logIn } from './api.ts';

function explain(error: unknown): string {
  const status = error instanceof ApiError ? error.status : undefined;
  if (status === 401) {
    return 'That password is wrong.';
  }
  return status === 429
    ? 'Too many wrong passwords. Wait 30 seconds, then try again.'
    : 'The admin server didn’t answer. Try again in a moment.';
}

/** Only paths on this site: the address can come from anyone. */
function safeTarget(from: string | null): string {
  if (!from?.startsWith('/')) {
    return '/';
  }
  const url = new URL(from, window.location.origin);
  return url.origin === window.location.origin ? url.pathname + url.search : '/';
}

export function LoginPage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const [message, setMessage] = useState<string>();
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const password = new FormData(event.currentTarget).get('password') as string;
    setBusy(true);
    setMessage(undefined);
    try {
      await logIn(password);
      await navigate(safeTarget(params.get('from')), { replace: true });
    } catch (error) {
      setMessage(explain(error));
      setBusy(false);
    }
  }

  return (
    <main className="login">
      <title>Log in | VitaCatalog admin</title>
      <h1>VitaCatalog admin</h1>
      <form onSubmit={(event) => void submit(event)}>
        <div className="field">
          <label htmlFor="password">Staff password</label>
          <input id="password" name="password" type="password" autoComplete="current-password" required maxLength={200} />
        </div>
        {message && (
          <p className="problem" role="alert">
            {message}
          </p>
        )}
        <button className="button" disabled={busy}>
          {busy ? 'Logging in…' : 'Log in'}
        </button>
      </form>
    </main>
  );
}
