import { HttpErrorResponse } from '@angular/common/http';

/** A sentence for the user from a failed request. The services answer with ProblemDetail. */
export function problemMessage(error: unknown): string {
  // rxResource wraps errors that are not Error instances
  if (error instanceof Error && error.cause instanceof HttpErrorResponse) {
    error = error.cause;
  }
  if (!(error instanceof HttpErrorResponse)) {
    return error instanceof Error ? error.message : 'Something went wrong.';
  }
  if (error.status === 0) {
    return 'Cannot reach the server. Check your connection and try again.';
  }
  const problem = (error.error ?? {}) as { detail?: unknown; errors?: Record<string, string> };
  if (error.status === 429) {
    const seconds = error.headers.get('Retry-After');
    const wait = seconds ? ` Try again in ${seconds} seconds.` : '';
    return `${typeof problem.detail === 'string' ? problem.detail : 'Too many requests'}.${wait}`;
  }
  if (problem.errors) {
    return Object.entries(problem.errors)
      .map(([field, message]) => `${field}: ${message}`)
      .join('; ');
  }
  return typeof problem.detail === 'string'
    ? problem.detail
    : `The server could not handle the request (${error.status}).`;
}
