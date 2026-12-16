import { isRouteErrorResponse, Link, useRevalidator, useRouteError } from 'react-router';
import { ApiError } from './api.ts';
import { Layout } from './Layout.tsx';

export function ErrorPage() {
  const error = useRouteError();
  const notFound = (isRouteErrorResponse(error) || error instanceof ApiError) && error.status === 404;
  return <Layout>{notFound ? <NotFound /> : <Unavailable />}</Layout>;
}

function NotFound() {
  return (
    <div className="message">
      <title>Page not found | VitaCatalog admin</title>
      <h1>We can’t find that page</h1>
      <p>The address may be wrong, or the product was deleted.</p>
      <p>
        <Link className="button" to="/">
          See all products
        </Link>
      </p>
    </div>
  );
}

function Unavailable() {
  const { revalidate, state } = useRevalidator();
  return (
    <div className="message" role="alert">
      <title>Something went wrong | VitaCatalog admin</title>
      <h1>We can’t load this page right now</h1>
      <p>The catalog isn’t answering. Wait a moment, then try again.</p>
      <p>
        <button type="button" className="button" disabled={state !== 'idle'} onClick={() => void revalidate()}>
          {state === 'idle' ? 'Try again' : 'Trying…'}
        </button>
      </p>
    </div>
  );
}
