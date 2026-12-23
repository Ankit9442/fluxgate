import { Routes } from '@angular/router';

import { signedIn, signedOut } from './core/auth/guards';

export const routes: Routes = [
  {
    path: 'login',
    title: 'Log in - FluxGate',
    canActivate: [signedOut],
    loadComponent: () => import('./features/auth/login').then((m) => m.Login),
  },
  {
    path: 'signup',
    title: 'Sign up - FluxGate',
    canActivate: [signedOut],
    loadComponent: () => import('./features/auth/signup').then((m) => m.Signup),
  },
  {
    path: 'routes',
    title: 'Routes - FluxGate',
    canActivate: [signedIn],
    loadComponent: () => import('./features/routes/routes-page').then((m) => m.RoutesPage),
  },
  {
    path: 'api-keys',
    title: 'API keys - FluxGate',
    canActivate: [signedIn],
    loadComponent: () => import('./features/api-keys/api-keys-page').then((m) => m.ApiKeysPage),
  },
  {
    path: 'members',
    title: 'Members - FluxGate',
    canActivate: [signedIn],
    loadComponent: () => import('./features/members/members-page').then((m) => m.MembersPage),
  },
  {
    path: 'analytics',
    title: 'Analytics - FluxGate',
    canActivate: [signedIn],
    loadComponent: () => import('./features/analytics/analytics-page').then((m) => m.AnalyticsPage),
  },
  { path: '**', redirectTo: 'routes' },
];
