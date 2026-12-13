import type { RouteObject } from 'react-router';
import { ErrorPage } from './ErrorPage.tsx';
import { Layout, Loading } from './Layout.tsx';
import { ProductListPage, productListLoader } from './ProductListPage.tsx';
import { productLoader, ProductPage } from './ProductPage.tsx';

// An unknown path matches no route, which React Router also reports to ErrorPage as a 404.
export const routes: RouteObject[] = [
  {
    element: <Layout />,
    errorElement: <ErrorPage />,
    hydrateFallbackElement: <Loading />,
    children: [
      { path: '/', element: <ProductListPage />, loader: productListLoader },
      { path: '/products/:slug', element: <ProductPage />, loader: productLoader },
    ],
  },
];
