import type { RouteObject } from 'react-router';
import { ApiError, checkSession, withLogin } from './api.ts';
import { ErrorPage } from './ErrorPage.tsx';
import { Layout, Loading } from './Layout.tsx';
import { LoginPage } from './LoginPage.tsx';
import { ProductFormPage, productFormLoader } from './ProductFormPage.tsx';
import { ProductListPage, productListLoader } from './ProductListPage.tsx';
import { productLoader, ProductPage } from './ProductPage.tsx';
import { VariantFormPage, variantFormLoader } from './VariantFormPage.tsx';

// The keys keep React from carrying what was typed over from an "edit" to a "new" form, or back.
export const routes: RouteObject[] = [
  { path: '/login', element: <LoginPage /> },
  {
    element: <Layout />,
    errorElement: <ErrorPage />,
    hydrateFallbackElement: <Loading />,
    children: [
      { path: '/', element: <ProductListPage />, loader: productListLoader },
      { path: '/products/new', element: <ProductFormPage key="new" />, loader: productFormLoader },
      { path: '/products/:productId', element: <ProductPage />, loader: productLoader },
      { path: '/products/:productId/edit', element: <ProductFormPage key="edit" />, loader: productFormLoader },
      { path: '/products/:productId/variants/new', element: <VariantFormPage key="new" />, loader: variantFormLoader },
      { path: '/products/:productId/variants/:variantId', element: <VariantFormPage key="edit" />, loader: variantFormLoader },
      // Without a login, an unknown address leads to the login page like any other.
      {
        path: '*',
        element: null,
        loader: withLogin(async ({ request }) => {
          await checkSession(request.signal);
          throw new ApiError(404);
        }),
      },
    ],
  },
];
