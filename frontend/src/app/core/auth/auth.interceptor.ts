import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, from, switchMap, throwError } from 'rxjs';

import { Session } from './session';

/** Adds the token to our own API calls, and after a 401 refreshes and retries once. */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  // Relative URLs only: the token must never go to another origin
  if (!request.url.startsWith('/api/') || request.url.startsWith('/api/auth/')) {
    return next(request);
  }
  const session = inject(Session);
  const authorized = (token: string): HttpRequest<unknown> =>
    request.clone({ setHeaders: { Authorization: `Bearer ${token}` } });

  return from(session.accessToken()).pipe(
    switchMap((token) => {
      if (token === null) {
        return throwError(() => new HttpErrorResponse({ status: 401, url: request.url }));
      }
      return next(authorized(token)).pipe(
        catchError((error: unknown) => {
          if (!(error instanceof HttpErrorResponse) || error.status !== 401) {
            return throwError(() => error);
          }
          return from(session.tokenAfterRejection(token)).pipe(
            switchMap((fresh) =>
              fresh === null ? throwError(() => error) : next(authorized(fresh)),
            ),
          );
        }),
      );
    }),
  );
};
