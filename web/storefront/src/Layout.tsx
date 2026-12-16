import { useEffect, useRef, type ReactNode } from 'react';
import { Link, Outlet, ScrollRestoration, useLocation, useNavigation } from 'react-router';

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
          VitaCatalog
        </Link>
        <p>Demo catalog</p>
      </header>
      <main id="content" ref={main} tabIndex={-1} aria-busy={busy} className={busy ? 'busy' : undefined}>
        {children}
      </main>
      <footer className="site-footer">
        <p>VitaCatalog is a demo. Every product and brand here is made up, and nothing is for sale.</p>
      </footer>
      <ScrollRestoration />
    </>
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
