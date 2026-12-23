import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { Type, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { Api } from '../core/api/api';
import { ApiKey, Route, Stats } from '../core/api/models';
import { problemMessage } from '../core/api/problem';
import { Session } from '../core/auth/session';
import { formatLocalTime } from '../shared/local-time';
import { RANGES, latency, routeLabel } from './analytics/analytics-data';
import { AnalyticsPage } from './analytics/analytics-page';
import { ApiKeysPage } from './api-keys/api-keys-page';
import { MembersPage } from './members/members-page';
import { RoutesPage } from './routes/routes-page';

const WHEN = '2026-12-01T10:00:00Z';
const ORDERS: Route = {
  id: 'aaaaaaaa-0000-0000-0000-000000000000',
  path: '/orders',
  targetUrl: 'https://api.example.com',
  methods: ['GET'],
  rateLimitPerMinute: 60,
  enabled: true,
  version: 3,
  createdAt: WHEN,
  updatedAt: WHEN,
};
const DELETED_ID = 'bcdef123-0000-0000-0000-000000000000';
const STATS: Stats = {
  requests: 10,
  clientErrors: 4,
  serverErrors: 1,
  rateLimited: 3,
  errorRate: 0.1,
  p50Ms: 20,
  p95Ms: 90,
  p99Ms: 120,
};
const NONE: Stats = { ...STATS, requests: 0, clientErrors: 0, serverErrors: 0, rateLimited: 0 };

function fakeApi() {
  return {
    routes: vi.fn(() => of([ORDERS])),
    route: vi.fn(() => of({ ...ORDERS, version: 4, targetUrl: 'https://new.example.com' })),
    updateRoute: vi.fn(() =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { detail: 'Route was changed by someone else; reload it and try again' },
          }),
      ),
    ),
    apiKeys: vi.fn(() => of<ApiKey[]>([])),
    createApiKey: vi.fn(() =>
      of({ id: 'k', name: 'ci', prefix: 'fg_1', key: 'fg_1_SECRET', createdAt: WHEN }),
    ),
    members: vi.fn(() =>
      of([{ id: 'm1', email: 'sam@example.com', role: 'MEMBER', createdAt: WHEN }]),
    ),
    removeMember: vi.fn(() => of(undefined)),
    addMember: vi.fn(() => of(undefined)),
    revokeApiKey: vi.fn(() => of(undefined)),
    deleteRoute: vi.fn(() => of(undefined)),
    summary: vi.fn(() =>
      of({
        from: WHEN,
        to: WHEN,
        totals: STATS,
        routes: [
          { routeId: ORDERS.id, stats: STATS },
          { routeId: DELETED_ID, stats: STATS },
        ],
      }),
    ),
    timeseries: vi.fn((_from: string, _to: string, _interval: string, _routeId: string | null) =>
      of({
        from: WHEN,
        to: WHEN,
        interval: '1m',
        points: [
          { start: WHEN, stats: STATS },
          { start: WHEN, stats: NONE },
        ],
      }),
    ),
  };
}

describe('pages', () => {
  let api: ReturnType<typeof fakeApi>;
  const owner = signal(true);

  beforeEach(() => {
    api = fakeApi();
    owner.set(true);
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: Api, useValue: api },
        {
          provide: Session,
          useValue: { isOwner: owner, user: signal({ id: 'me' }), end: vi.fn() },
        },
      ],
    });
  });

  async function open<T>(type: Type<T>) {
    const fixture = TestBed.createComponent(type);
    await fixture.whenStable();
    return { fixture, page: fixture.nativeElement as HTMLElement };
  }

  async function click(fixture: ComponentFixture<unknown>, label: string) {
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      (candidate) => candidate.textContent?.trim() === label,
    );
    expect(button, `button "${label}"`).toBeDefined();
    // As in a browser, where pressing a button focuses it; click() alone does not
    button!.focus();
    button!.click();
    await fixture.whenStable();
  }

  it('shows a member everything without any way to change it', async () => {
    owner.set(false);

    for (const type of [RoutesPage, ApiKeysPage, MembersPage]) {
      const { page } = await open(type as Type<unknown>);
      expect(page.querySelectorAll('button')).toHaveLength(0);
    }
  });

  describe('focus after a dialog closes', () => {
    const KEY = { id: 'k', name: 'ci', prefix: 'fg_1', createdAt: WHEN, revokedAt: null };
    const focused = () => {
      const element = document.activeElement!;
      expect(element).not.toBe(document.body);
      return element.textContent?.trim();
    };

    it('goes to the heading after revoking a key, whose button disappears', async () => {
      api.apiKeys.mockReturnValueOnce(of([KEY])).mockReturnValue(of([{ ...KEY, revokedAt: WHEN }]));
      const { fixture } = await open(ApiKeysPage);
      await click(fixture, 'Revoke');

      await click(fixture, 'Revoke key');

      expect(focused()).toBe('API keys');
    });

    it('goes back to the opening button when a dialog is cancelled', async () => {
      api.apiKeys.mockReturnValue(of([KEY]));
      const { fixture } = await open(ApiKeysPage);

      for (const opener of ['Revoke', 'New API key']) {
        await click(fixture, opener);
        await click(fixture, 'Cancel');
        expect(focused()).toBe(opener);
      }
    });

    it('goes to "New API key" after the new key is stored', async () => {
      const { fixture, page } = await open(ApiKeysPage);
      await click(fixture, 'New API key');
      const name = page.querySelector<HTMLInputElement>('#key-name')!;
      name.value = 'ci';
      name.dispatchEvent(new Event('input'));
      await click(fixture, 'Create key');

      await click(fixture, 'I have stored it');

      expect(focused()).toBe('New API key');
    });

    it('goes to the heading after deleting a route', async () => {
      api.routes.mockReturnValueOnce(of([ORDERS])).mockReturnValue(of([]));
      const { fixture } = await open(RoutesPage);
      await click(fixture, 'Delete');

      await click(fixture, 'Delete route');

      expect(focused()).toBe('Routes');
    });

    it('returns to Edit after saving, or to the heading if the row may move', async () => {
      api.updateRoute.mockReturnValue(of(ORDERS) as never);
      const { fixture, page } = await open(RoutesPage);
      await click(fixture, 'Edit');
      await click(fixture, 'Save');
      expect(focused()).toBe('Edit');

      await click(fixture, 'Edit');
      const path = page.querySelector<HTMLInputElement>('#path')!;
      path.value = '/zebra';
      path.dispatchEvent(new Event('input'));
      await click(fixture, 'Save');
      expect(focused()).toBe('Routes');
    });

    it('goes to the heading after removing a member', async () => {
      const { fixture } = await open(MembersPage);
      await click(fixture, 'Remove');

      await click(fixture, 'Remove member');

      expect(focused()).toBe('Members');
    });

    it('returns to "Add member" after adding one', async () => {
      const { fixture, page } = await open(MembersPage);
      await click(fixture, 'Add member');
      for (const [id, value] of [
        ['#member-email', 'new@example.com'],
        ['#member-password', 'a long password'],
      ]) {
        const input = page.querySelector<HTMLInputElement>(id)!;
        input.value = value;
        input.dispatchEvent(new Event('input'));
      }

      await click(fixture, 'Add');

      expect(focused()).toBe('Add member');
    });
  });

  it('reopens the new key if the browser forces its dialog closed', async () => {
    const { fixture, page } = await open(ApiKeysPage);
    await click(fixture, 'New API key');
    const name = page.querySelector<HTMLInputElement>('#key-name')!;
    name.value = 'ci';
    name.dispatchEvent(new Event('input'));
    await click(fixture, 'Create key');
    const dialog = page.querySelector('dialog')!;

    dialog.removeAttribute('open');
    dialog.dispatchEvent(new Event('close'));
    await fixture.whenStable();

    expect(dialog.hasAttribute('open')).toBe(true);
    expect(dialog.textContent).toContain('fg_1_SECRET');
  });

  it('notices when the browser closes a dialog that may be dismissed', async () => {
    const { fixture, page } = await open(ApiKeysPage);
    await click(fixture, 'New API key');
    const dialog = page.querySelector('dialog')!;

    dialog.removeAttribute('open');
    dialog.dispatchEvent(new Event('close'));
    await fixture.whenStable();

    expect(page.querySelector('dialog')).toBeNull();
  });

  it('offers the latest version after an edit conflict', async () => {
    const { fixture, page } = await open(RoutesPage);
    await click(fixture, 'Edit');
    await click(fixture, 'Save');
    expect(page.textContent).toContain('changed by someone else');

    await click(fixture, 'Load latest version');

    expect(page.querySelector<HTMLInputElement>('#target')?.value).toBe('https://new.example.com');
    expect(page.textContent).not.toContain('changed by someone else');
  });

  it('shows a new key once, with a copy button', async () => {
    const { fixture, page } = await open(ApiKeysPage);
    await click(fixture, 'New API key');
    const name = page.querySelector<HTMLInputElement>('#key-name')!;
    name.value = 'ci';
    name.dispatchEvent(new Event('input'));
    await click(fixture, 'Create key');
    expect(page.textContent).toContain('fg_1_SECRET');
    expect(page.querySelector('app-copy-button')).not.toBeNull();

    await click(fixture, 'I have stored it');

    expect(page.innerHTML).not.toContain('fg_1_SECRET');
  });

  it('reminds the owner to revoke keys after removing a member', async () => {
    const { fixture, page } = await open(MembersPage);
    await click(fixture, 'Remove');

    await click(fixture, 'Remove member');

    expect(api.removeMember).toHaveBeenCalledWith('m1');
    expect(page.querySelector('.notice')?.textContent).toContain('revoke any key');
  });

  it('shows paths, labels deleted routes and never adds rate limited to client errors', async () => {
    const { page } = await open(AnalyticsPage);

    const rows = [...page.querySelectorAll('[aria-label="By route"] tbody th')].map((cell) =>
      cell.textContent?.trim(),
    );
    expect(rows).toEqual(['/orders', 'Deleted route bcdef1']);
    const tile = [...page.querySelectorAll('.tiles .card')][1].textContent;
    expect(tile).toContain('4');
    expect(tile).toContain('of which rate limited: 3');
    expect(tile).not.toContain('7');
    expect(page.textContent).toContain('can be incomplete');
  });

  it('asks for the agreed interval for each period', async () => {
    const { fixture } = await open(AnalyticsPage);

    for (const range of RANGES) {
      await click(fixture, range.label);
    }

    const asked = api.timeseries.mock.calls.map(([from, to, interval]) => [
      Date.parse(to) - Date.parse(from),
      interval,
    ]);
    expect(asked).toEqual([
      [3_600_000, '1m'],
      [86_400_000, '15m'],
      [7 * 86_400_000, '1h'],
      [30 * 86_400_000, '6h'],
    ]);
  });

  it('offers a retry when analytics is unavailable', async () => {
    api.summary.mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 503,
            error: { detail: 'Statistics are not available right now' },
          }),
      ),
    );
    const { fixture, page } = await open(AnalyticsPage);
    expect(page.textContent).toContain('Statistics are not available right now');

    await click(fixture, 'Retry');

    expect(page.textContent).toContain('/orders');
  });

  it('says when there was no traffic', async () => {
    api.summary.mockReturnValue(of({ from: WHEN, to: WHEN, totals: NONE, routes: [] }));

    const { page } = await open(AnalyticsPage);

    expect(page.textContent).toContain('No requests in this period');
  });
});

describe('formatting', () => {
  it('does not call a route deleted when the route list is unknown', () => {
    expect(routeLabel(DELETED_ID, undefined)).toBe('Route bcdef1');
  });

  it('has no latency where there were no requests', () => {
    expect(latency(NONE, 'p95Ms')).toBeNull();
    expect(latency(STATS, 'p95Ms')).toBe(90);
  });

  it("formats times in the browser's time zone", () => {
    const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
    const expected = new Intl.DateTimeFormat(undefined, {
      dateStyle: 'medium',
      timeStyle: 'short',
      timeZone: zone,
    }).format(new Date(WHEN));

    expect(formatLocalTime(WHEN)).toBe(expected);
  });

  it('words validation and rate limit errors', () => {
    const invalid = new HttpErrorResponse({
      status: 400,
      error: { detail: 'Validation failed', errors: { email: 'must be valid' } },
    });
    const limited = new HttpErrorResponse({
      status: 429,
      headers: new HttpHeaders({ 'Retry-After': '30' }),
      error: { detail: 'Too many failed logins; try again later' },
    });

    expect(problemMessage(invalid)).toBe('email: must be valid');
    expect(problemMessage(limited)).toContain('30 seconds');
  });
});
