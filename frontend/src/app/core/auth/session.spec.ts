import { HttpBackend, HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { EnvironmentInjector, createEnvironmentInjector } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { FakeBus, FakeLock, FakeServer } from '../../testing/fake-server';
import { authInterceptor } from './auth.interceptor';
import { Session } from './session';
import { SessionChannel } from './session-channel';
import { SessionLock } from './session-lock';

describe('Session', () => {
  let server: FakeServer;
  let lock: FakeLock;
  let bus: FakeBus;

  beforeEach(() => {
    server = new FakeServer();
    lock = new FakeLock();
    bus = new FakeBus();
  });

  /** Its own memory and HTTP client; the server, cookie and lock are shared, as in a browser. */
  function openTab() {
    const router = { navigated: true, url: '/routes', navigateByUrl: vi.fn(async () => true) };
    const injector = createEnvironmentInjector(
      [
        provideHttpClient(withInterceptors([authInterceptor])),
        { provide: HttpBackend, useValue: server },
        { provide: SessionLock, useValue: lock },
        { provide: SessionChannel, useValue: bus.tab() },
        { provide: Router, useValue: router },
        Session,
      ],
      TestBed.inject(EnvironmentInjector),
    );
    const http = injector.get(HttpClient);
    return {
      session: injector.get(Session),
      router,
      get: (url: string) => firstValueFrom(http.get(url)),
    };
  }

  const settle = () => new Promise((resolve) => setTimeout(resolve, 60));
  const sent = (url: string) => server.requests.filter((request) => request.url === url);

  it('restores the session after a reload from the cookie alone', async () => {
    const tab = openTab();

    await tab.session.ready();

    expect(tab.session.state()).toBe('authenticated');
    expect(tab.session.user()?.id).toBe('alice');
  });

  it('lets a refresh finish even if the page is reloaded', async () => {
    await openTab().session.ready();

    expect(sent('/api/auth/refresh')[0].keepalive).toBe(true);
  });

  it('never writes anything to browser storage', async () => {
    const write = vi.spyOn(Storage.prototype, 'setItem');
    const tab = openTab();

    await tab.session.login({ email: 'alice@example.com', password: 'a long password' });
    server.expireAccessTokens();
    await tab.get('/api/routes');
    await tab.session.logout();

    expect(write).not.toHaveBeenCalled();
    expect(localStorage.length + sessionStorage.length).toBe(0);
  });

  it('is signed out when the server refuses the cookie', async () => {
    server.cookie = null;
    const tab = openTab();

    await tab.session.ready();

    expect(tab.session.state()).toBe('anonymous');
  });

  it('stays unsure, not signed out, when the server fails, and can retry', async () => {
    server.failures.set('/api/auth/refresh', 503);
    const tab = openTab();

    await tab.session.ready();
    expect(tab.session.state()).toBe('unavailable');

    server.failures.clear();
    await tab.session.restore();
    expect(tab.session.state()).toBe('authenticated');
  });

  it('refreshes once for requests that fail together', async () => {
    const tab = openTab();
    await tab.session.ready();
    server.expireAccessTokens();
    server.refreshes = 0;

    await Promise.all([tab.get('/api/routes'), tab.get('/api/members'), tab.get('/api/api-keys')]);

    expect(server.refreshes).toBe(1);
    expect(server.reused).toBe(false);
  });

  it('never lets two tabs refresh at the same time', async () => {
    const tabs = [openTab(), openTab(), openTab()];

    await Promise.all(tabs.map((tab) => tab.session.ready()));
    server.expireAccessTokens();
    await Promise.all(tabs.map((tab) => tab.get('/api/routes')));

    expect(server.mostRefreshingAtOnce).toBe(1);
    expect(server.reused).toBe(false);
    expect(tabs.map((tab) => tab.session.state())).toEqual(Array(3).fill('authenticated'));
  });

  it('renews a token that is about to expire before using it', async () => {
    const tab = openTab();
    await tab.session.ready();
    server.refreshes = 0;
    vi.spyOn(Date, 'now').mockReturnValue(Date.now() + 880_000);

    await tab.get('/api/routes');

    expect(server.refreshes).toBe(1);
    expect(sent('/api/routes')).toHaveLength(1);
    vi.restoreAllMocks();
  });

  it('retries a rejected request only once', async () => {
    const tab = openTab();
    await tab.session.ready();
    server.failures.set('/api/routes', 401);
    server.refreshes = 0;

    await expect(tab.get('/api/routes')).rejects.toMatchObject({ status: 401 });

    expect(sent('/api/routes')).toHaveLength(2);
    expect(server.refreshes).toBe(1);
  });

  it('keeps the user signed in when analytics answers 503', async () => {
    const tab = openTab();
    await tab.session.ready();
    server.failures.set('/api/analytics/summary', 503);
    server.refreshes = 0;

    await expect(tab.get('/api/analytics/summary')).rejects.toMatchObject({ status: 503 });

    expect(tab.session.state()).toBe('authenticated');
    expect(server.refreshes).toBe(0);
    expect(tab.router.navigateByUrl).not.toHaveBeenCalled();
  });

  it('sends the token only to its own API', async () => {
    const tab = openTab();
    await tab.session.ready();

    await tab.get('https://elsewhere.example/api/routes').catch(() => undefined);

    expect(sent('https://elsewhere.example/api/routes')[0].headers.has('Authorization')).toBe(
      false,
    );
    expect(sent('/api/auth/refresh')[0].headers.has('Authorization')).toBe(false);
  });

  it('ends up signed out when logout meets a refresh in progress', async () => {
    const tab = openTab();
    await tab.session.ready();
    server.expireAccessTokens();

    const request = tab.get('/api/routes').catch(() => undefined);
    await new Promise((resolve) => setTimeout(resolve, 7));
    await tab.session.logout();
    await request;
    await settle();

    expect(tab.session.state()).toBe('anonymous');
    expect(server.cookie).toBeNull();
    expect(server.reused).toBe(false);
  });

  it('signs out the other tabs on logout', async () => {
    const first = openTab();
    const second = openTab();
    await Promise.all([first.session.ready(), second.session.ready()]);

    await first.session.logout();
    await settle();

    expect(second.session.state()).toBe('anonymous');
    expect(second.session.user()).toBeNull();
    expect(second.router.navigateByUrl).toHaveBeenCalledWith('/login');
  });

  it('switches the other tabs to whoever signed in last', async () => {
    const first = openTab();
    const second = openTab();
    await Promise.all([first.session.ready(), second.session.ready()]);

    server.user = 'bob';
    await first.session.login({ email: 'bob@example.com', password: 'a long password' });
    await settle();

    expect(second.session.user()?.id).toBe('bob');
    expect(server.reused).toBe(false);
  });

  it('does not repeat a request as a different user', async () => {
    const tab = openTab();
    await tab.session.ready();
    // Someone else signed in elsewhere and this tab has not heard yet
    server.user = 'bob';
    server.expireAccessTokens();

    await expect(tab.get('/api/routes')).rejects.toMatchObject({ status: 401 });
    await settle();

    expect(sent('/api/routes')).toHaveLength(1);
    expect(tab.session.user()?.id).toBe('bob');
  });
});

describe('SessionLock', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('uses one browser-wide lock', async () => {
    const request = vi.fn((_name: string, task: () => Promise<string>) => task());
    vi.stubGlobal('navigator', { locks: { request } });

    await expect(new SessionLock().run(async () => 'done')).resolves.toBe('done');

    expect(request).toHaveBeenCalledWith('fluxgate-session', expect.any(Function));
  });

  it('refuses to run without the Web Locks API', async () => {
    vi.stubGlobal('navigator', {});
    const task = vi.fn(async () => 'done');

    await expect(new SessionLock().run(task)).rejects.toThrow('HTTPS or localhost');

    expect(task).not.toHaveBeenCalled();
  });
});
