import { QueryClientProvider } from '@tanstack/react-query';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router';
import { queryClient } from './api/store';
import { Layout } from './components/Layout';
import { BuildPage, BuildsPage } from './pages/BuildsPage';
import { ColoniesPage } from './pages/ColoniesPage';
import { CraftsPage } from './pages/CraftsPage';
import { MyPage } from './pages/MyPage';
import { NotFoundPage, PlayersPage } from './pages/PlayersPage';
import './styles.css';

const router = createBrowserRouter([
  {
    element: <Layout />,
    children: [
      { index: true, element: <Navigate to="/my" replace /> },
      { path: 'my', element: <MyPage /> },
      { path: 'builds', element: <BuildsPage /> },
      { path: 'builds/:id', element: <BuildPage /> },
      { path: 'colonies', element: <ColoniesPage /> },
      { path: 'crafts', element: <CraftsPage /> },
      { path: 'players', element: <PlayersPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]);

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
);
