import { HttpBackend, provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { App } from './app';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth/auth.interceptor';
import { Session } from './core/auth/session';
import { SessionLock } from './core/auth/session-lock';
import { FakeLock, FakeServer } from './testing/fake-server';

describe('App', () => {
  let server: FakeServer;

  beforeEach(() => {
    server = new FakeServer();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideRouter(routes),
        { provide: HttpBackend, useValue: server },
        { provide: SessionLock, useClass: FakeLock },
      ],
    });
  });

  async function visit(url: string) {
    const fixture = TestBed.createComponent(App);
    await TestBed.inject(Router).navigateByUrl(url);
    await new Promise((resolve) => setTimeout(resolve, 50));
    await fixture.whenStable();
    return { url: TestBed.inject(Router).url, page: fixture.nativeElement as HTMLElement };
  }

  it('sends a signed-out visitor to the login page', async () => {
    server.cookie = null;

    const { url, page } = await visit('/analytics');

    expect(url).toBe('/login');
    expect(page.querySelector('h1')?.textContent).toContain('Log in');
    expect(page.querySelector('nav')).toBeNull();
  });

  it('lets a signed-out visitor open the signup page directly', async () => {
    server.cookie = null;

    expect((await visit('/signup')).url).toBe('/signup');
  });

  it('keeps a signed-in user on the page they reloaded', async () => {
    const { url, page } = await visit('/api-keys');

    expect(url).toBe('/api-keys');
    expect(page.querySelector('h1')?.textContent).toContain('API keys');
  });

  it('keeps the focus on the page when the session ends under an open dialog', async () => {
    const { page } = await visit('/members');
    const add = [...page.querySelectorAll('button')].find((b) => b.textContent === 'Add member')!;
    add.focus();
    add.click();
    await new Promise((resolve) => setTimeout(resolve, 20));

    TestBed.inject(Session).end();
    await new Promise((resolve) => setTimeout(resolve, 50));

    expect(TestBed.inject(Router).url).toBe('/login');
    expect(document.activeElement).toBe(page.querySelector('main'));
  });

  it('offers a retry when the session cannot be checked', async () => {
    server.failures.set('/api/auth/refresh', 503);

    const { url, page } = await visit('/members');

    expect(url).toBe('/members');
    expect(page.textContent).toContain('cannot be reached');
    expect(page.querySelector('main button')?.textContent).toContain('Retry');
  });
});
