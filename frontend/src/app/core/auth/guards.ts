import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Session } from './session';

export const signedIn: CanActivateFn = async () => {
  const session = inject(Session);
  const router = inject(Router);
  await session.ready();
  // When the server is unavailable the app shows Retry instead of the page
  return session.state() !== 'anonymous' || router.parseUrl('/login');
};

export const signedOut: CanActivateFn = async () => {
  const session = inject(Session);
  const router = inject(Router);
  await session.ready();
  return session.state() !== 'authenticated' || router.parseUrl('/routes');
};
