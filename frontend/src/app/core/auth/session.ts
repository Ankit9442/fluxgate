import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom, timeout } from 'rxjs';

import { Me } from '../api/models';
import { SessionChannel } from './session-channel';
import { SessionLock } from './session-lock';

export type SessionState = 'loading' | 'authenticated' | 'anonymous' | 'unavailable';

interface AccessToken {
  accessToken: string;
  expiresIn: number;
}

/** A token this close to expiry is replaced before it is used. */
const EXPIRY_MARGIN_MS = 30_000;
/** So that one hanging request cannot hold the lock, and with it every tab, for ever. */
const AUTH_TIMEOUT_MS = 30_000;

/** The access token exists only in this object: it is never written to any storage. */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly http = inject(HttpClient);
  private readonly lock = inject(SessionLock);
  private readonly channel = inject(SessionChannel);
  private readonly router = inject(Router);

  private token: { value: string; expiresAt: number } | null = null;
  private refreshing: Promise<string | null> | null = null;
  private starting: Promise<void> | null = null;
  /** Grows whenever the identity is dropped, so that older answers are thrown away. */
  private epoch = 0;

  private readonly stateSignal = signal<SessionState>('loading');
  private readonly userSignal = signal<Me | null>(null);
  readonly state = this.stateSignal.asReadonly();
  readonly user = this.userSignal.asReadonly();
  readonly isOwner = computed(() => this.userSignal()?.role === 'OWNER');

  constructor() {
    this.channel.listen((message) => {
      if (message === 'signed-out') {
        this.end();
      } else {
        void this.reload();
      }
    });
  }

  /** Resolves once the first attempt to restore the session is over. */
  ready(): Promise<void> {
    return (this.starting ??= this.restore());
  }

  /** Gets a new access token from the refresh cookie, after a page load or a failure. */
  async restore(): Promise<void> {
    this.stateSignal.set('loading');
    const epoch = this.epoch;
    try {
      if ((await this.refresh()) === null) {
        return;
      }
      await this.loadUser(epoch);
    } catch {
      if (epoch === this.epoch) {
        this.stateSignal.set('unavailable');
      }
    }
  }

  async signup(body: { organizationName: string; email: string; password: string }): Promise<void> {
    await this.start('/api/auth/signup', body);
  }

  async login(body: { email: string; password: string }): Promise<void> {
    await this.start('/api/auth/login', body);
  }

  /** Fails, and stays signed in, if the server could not end the session. */
  async logout(): Promise<void> {
    await this.lock.run(async () => {
      await firstValueFrom(this.http.post('/api/auth/logout', null).pipe(timeout(AUTH_TIMEOUT_MS)));
      this.end();
      this.channel.send('signed-out');
    });
  }

  /** Drops everything this tab knows about the user. */
  end(): void {
    this.forget();
    this.stateSignal.set('anonymous');
    // During the first navigation the guards decide, so that /signup stays reachable
    if (this.router.navigated && !/^\/(login|signup)/.test(this.router.url)) {
      void this.router.navigateByUrl('/login');
    }
  }

  /** The token to send, renewed first if it has nearly expired. Null when signed out. */
  async accessToken(): Promise<string | null> {
    if (this.token && this.token.expiresAt - Date.now() > EXPIRY_MARGIN_MS) {
      return this.token.value;
    }
    return this.refresh();
  }

  /** After a 401: the token to retry with, or null if the request must not be retried. */
  async tokenAfterRejection(rejected: string): Promise<string | null> {
    // Another request may already have replaced it
    if (this.token && this.token.value !== rejected) {
      return this.token.value;
    }
    return this.refresh();
  }

  /** At most one refresh runs: callers in this tab share it, and the lock orders the tabs. */
  private refresh(): Promise<string | null> {
    if (this.refreshing) {
      return this.refreshing;
    }
    const attempt: Promise<string | null> = this.requestToken(this.epoch).finally(() => {
      if (this.refreshing === attempt) {
        this.refreshing = null;
      }
    });
    return (this.refreshing = attempt);
  }

  private async requestToken(epoch: number): Promise<string | null> {
    const outcome = await this.lock.run(async () => {
      if (epoch !== this.epoch) {
        return 'stale';
      }
      let response: AccessToken;
      // keepalive: a reload must not abort this and lose the rotated cookie. See README for limits.
      try {
        response = await firstValueFrom(
          this.http
            .post<AccessToken>('/api/auth/refresh', null, { keepalive: true })
            .pipe(timeout(AUTH_TIMEOUT_MS)),
        );
      } catch (error) {
        // Only a 401 means the session is over. Anything else may work next time.
        if (error instanceof HttpErrorResponse && error.status === 401) {
          if (epoch === this.epoch) {
            this.end();
          }
          return 'stale';
        }
        throw error;
      }
      if (epoch !== this.epoch) {
        return 'stale';
      }
      const user = this.userSignal();
      if (user && subject(response.accessToken) !== user.id) {
        return 'other-user';
      }
      this.keep(response);
      return 'renewed';
    });

    if (outcome === 'other-user') {
      // Another tab signed in as someone else: nothing of the old user may act as the new one
      void this.reload();
    }
    return outcome === 'renewed' ? (this.token?.value ?? null) : null;
  }

  private async start(url: string, body: object): Promise<void> {
    await this.lock.run(async () => {
      const response = await firstValueFrom(
        this.http.post<AccessToken>(url, body).pipe(timeout(AUTH_TIMEOUT_MS)),
      );
      this.forget();
      this.keep(response);
      this.channel.send('signed-in');
    });
    this.starting ??= Promise.resolve();
    try {
      await this.loadUser(this.epoch);
    } catch {
      this.stateSignal.set('unavailable');
    }
    await this.router.navigateByUrl('/routes');
  }

  private async reload(): Promise<void> {
    const wasAnonymous = this.stateSignal() === 'anonymous';
    this.forget();
    await this.restore();
    if (wasAnonymous && this.stateSignal() === 'authenticated') {
      await this.router.navigateByUrl('/routes');
    }
  }

  private async loadUser(epoch: number): Promise<void> {
    const user = await firstValueFrom(this.http.get<Me>('/api/me'));
    if (epoch === this.epoch) {
      this.userSignal.set(user);
      this.stateSignal.set('authenticated');
    }
  }

  private keep(response: AccessToken): void {
    this.token = {
      value: response.accessToken,
      expiresAt: Date.now() + response.expiresIn * 1000,
    };
  }

  private forget(): void {
    this.epoch++;
    this.token = null;
    this.refreshing = null;
    this.userSignal.set(null);
  }
}

/** The user id in a token. Only compared, never trusted: the server verifies the token. */
function subject(token: string): string | null {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return (JSON.parse(atob(payload)) as { sub?: string }).sub ?? null;
  } catch {
    return null;
  }
}
