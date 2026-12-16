import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, Outlet, ScrollRestoration, useLocation, useNavigate, useNavigation } from 'react-router';
import { logOut } from './api.ts';

export function Layout({ children = <Outlet /> }: { children?: ReactNode }) {
  const main = useRef<HTMLElement>(null);
  const { pathname } = useLocation();
  const previousPath = useRef(pathname);
  const busy = useNavigation().state !== 'idle';

  // The page changes without a reload, so move keyboard and screen reader users to the new content.
  useEffect(() => {
    if (previousPath.current !== pathname) {
      previousPath.current = pathname;
      main.current?.focus({ preventScroll: true });
    }
  }, [pathname]);

  return (
    <>
      <a className="skip" href="#content">
        Skip to content
      </a>
      <header className="site-header">
        <Link to="/" className="brand">
          VitaCatalog <span>admin</span>
        </Link>
        <LogOutButton />
      </header>
      <main id="content" ref={main} tabIndex={-1} aria-busy={busy} className={busy ? 'busy' : undefined}>
        {children}
      </main>
      <ScrollRestoration />
    </>
  );
}

function LogOutButton() {
  const navigate = useNavigate();
  const [failed, setFailed] = useState(false);

  async function leave() {
    try {
      await logOut();
      await navigate('/login');
    } catch {
      setFailed(true);
    }
  }
  return (
    <div className="log-out">
      {failed && <span role="alert">You’re still logged in. Try again.</span>}
      <button type="button" onClick={() => void leave()}>
        Log out
      </button>
    </div>
  );
}

/** Shown while the first page loads. */
export function Loading() {
  return (
    <p className="message" role="status">
      Loading…
    </p>
  );
}
