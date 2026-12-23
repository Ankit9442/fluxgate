import { Component, Injector, afterNextRender, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, skip } from 'rxjs';

import { problemMessage } from './core/api/problem';
import { Session } from './core/auth/session';
import { focusMainIfLost } from './shared/focus';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    <a class="skip-link" href="#main" (click)="skip($event, main)">Skip to content</a>
    @if (session.user(); as user) {
      <header class="app-header">
        <span class="brand">FluxGate</span>
        <nav aria-label="Main">
          <a routerLink="/routes" routerLinkActive="active" ariaCurrentWhenActive="page">Routes</a>
          <a routerLink="/api-keys" routerLinkActive="active" ariaCurrentWhenActive="page"
            >API keys</a
          >
          <a routerLink="/members" routerLinkActive="active" ariaCurrentWhenActive="page"
            >Members</a
          >
          <a routerLink="/analytics" routerLinkActive="active" ariaCurrentWhenActive="page"
            >Analytics</a
          >
        </nav>
        <span class="who">
          {{ user.organizationName }} · {{ user.email }} ({{
            user.role === 'OWNER' ? 'Owner' : 'Member, read-only'
          }})
        </span>
        <button type="button" [disabled]="leaving()" (click)="logout()">Log out</button>
      </header>
    }
    <main id="main" #main tabindex="-1">
      @if (logoutError()) {
        <p class="alert" role="alert">Could not log out. {{ logoutError() }}</p>
      }
      @switch (session.state()) {
        @case ('loading') {
          <p class="state" role="status">Loading…</p>
        }
        @case ('unavailable') {
          <div class="state">
            <p role="alert">FluxGate cannot be reached right now.</p>
            <button type="button" class="primary" (click)="session.restore()">Retry</button>
          </div>
        }
        @default {
          <router-outlet />
        }
      }
    </main>
  `,
})
export class App {
  protected readonly session = inject(Session);
  protected readonly leaving = signal(false);
  protected readonly logoutError = signal('');

  constructor() {
    const injector = inject(Injector);
    // Leaving a page removes whatever had the focus, for example when the session ends while a
    // dialog is open. Not on the first page, where nothing has been focused yet.
    inject(Router)
      .events.pipe(
        filter((event) => event instanceof NavigationEnd),
        skip(1),
        takeUntilDestroyed(),
      )
      .subscribe(() => afterNextRender(focusMainIfLost, { injector }));
  }

  protected skip(event: Event, main: HTMLElement): void {
    // With <base href="/">, a plain #main link would leave the current page
    event.preventDefault();
    main.focus();
  }

  protected async logout(): Promise<void> {
    this.leaving.set(true);
    this.logoutError.set('');
    try {
      await this.session.logout();
    } catch (error) {
      this.logoutError.set(problemMessage(error));
    } finally {
      this.leaving.set(false);
    }
  }
}
