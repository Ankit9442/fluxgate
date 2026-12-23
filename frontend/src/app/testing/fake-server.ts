import {
  HttpBackend,
  HttpErrorResponse,
  HttpEvent,
  HttpRequest,
  HttpResponse,
} from '@angular/common/http';
import { Observable } from 'rxjs';

import { SessionChannel, SessionMessage } from '../core/auth/session-channel';

export const token = (sub: string, serial: number) =>
  `h.${btoa(JSON.stringify({ sub, serial }))}.s`;

/**
 * Behaves like user-service where it matters: the refresh cookie rotates on every use, and
 * presenting an old one ends the session. All tabs share this "cookie jar".
 */
export class FakeServer implements HttpBackend {
  user = 'alice';
  cookie: number | null = 1;
  private valid: number | null = 1;
  private serial = 1;
  private accepted = new Set<string>();

  refreshes = 0;
  refreshing = 0;
  mostRefreshingAtOnce = 0;
  reused = false;
  /** Status to answer with instead, by URL. */
  failures = new Map<string, number>();
  requests: HttpRequest<unknown>[] = [];

  expireAccessTokens(): void {
    this.accepted.clear();
  }

  handle(request: HttpRequest<unknown>): Observable<HttpEvent<unknown>> {
    return new Observable((subscriber) => {
      this.requests.push(request);
      // The browser attaches the cookie when the request leaves, not when it is answered
      const sent = this.cookie;
      const refresh = request.url === '/api/auth/refresh';
      if (refresh) {
        this.refreshes++;
        this.mostRefreshingAtOnce = Math.max(this.mostRefreshingAtOnce, ++this.refreshing);
      }
      setTimeout(() => {
        if (refresh) {
          this.refreshing--;
        }
        const [status, body] = this.answer(request, sent);
        if (status >= 400) {
          subscriber.error(new HttpErrorResponse({ status, url: request.url, error: body }));
        } else {
          subscriber.next(new HttpResponse({ status, body }));
          subscriber.complete();
        }
      }, 5);
    });
  }

  private answer(request: HttpRequest<unknown>, sent: number | null): [number, unknown] {
    const forced = this.failures.get(request.url);
    if (forced) {
      return [forced, { detail: 'Forced failure' }];
    }
    switch (request.url) {
      case '/api/auth/refresh':
        if (sent === null || sent !== this.valid) {
          this.reused ||= sent !== null && this.valid !== null;
          this.valid = null;
          return [401, {}];
        }
        return [200, this.issue()];
      case '/api/auth/login':
        return [200, this.issue()];
      case '/api/auth/logout':
        this.valid = this.cookie = null;
        return [204, null];
    }
    const bearer = request.headers.get('Authorization')?.slice('Bearer '.length) ?? '';
    if (!this.accepted.has(bearer)) {
      return [401, {}];
    }
    if (request.url === '/api/me') {
      return [200, { id: this.user, email: `${this.user}@example.com`, role: 'OWNER' }];
    }
    return [200, []];
  }

  private issue() {
    this.valid = this.cookie = ++this.serial;
    const accessToken = token(this.user, this.serial);
    this.accepted.add(accessToken);
    return { accessToken, tokenType: 'Bearer', expiresIn: 900 };
  }
}

/** Stands in for the Web Locks API: one holder at a time, in order of arrival. */
export class FakeLock {
  private last: Promise<unknown> = Promise.resolve();

  run<T>(task: () => Promise<T>): Promise<T> {
    const result = this.last.then(task);
    this.last = result.catch(() => undefined);
    return result;
  }
}

/** Stands in for BroadcastChannel: a message reaches every tab but the sender. */
export class FakeBus {
  private readonly tabs: ((message: SessionMessage) => void)[] = [];

  tab(): Pick<SessionChannel, 'send' | 'listen'> {
    let own: ((message: SessionMessage) => void) | undefined;
    return {
      listen: (listener) => {
        own = listener;
        this.tabs.push(listener);
      },
      send: (message) =>
        this.tabs.filter((tab) => tab !== own).forEach((tab) => setTimeout(() => tab(message))),
    };
  }
}
