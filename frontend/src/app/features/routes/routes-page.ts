import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, inject, signal, viewChild } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable } from 'rxjs';

import { Api } from '../../core/api/api';
import { ROUTE_METHODS, Route, RouteMethod } from '../../core/api/models';
import { problemMessage } from '../../core/api/problem';
import { Session } from '../../core/auth/session';
import { Dialog } from '../../shared/dialog';
import { injectFocusAfterRender } from '../../shared/focus';
import { LoadState } from '../../shared/load-state';
import { LocalTimePipe } from '../../shared/local-time';

@Component({
  selector: 'app-routes-page',
  imports: [ReactiveFormsModule, Dialog, LoadState, LocalTimePipe],
  templateUrl: './routes-page.html',
})
export class RoutesPage {
  private readonly api = inject(Api);
  private readonly destroyed = inject(DestroyRef);
  private readonly forms = inject(NonNullableFormBuilder);
  protected readonly session = inject(Session);
  protected readonly methods = ROUTE_METHODS;
  private readonly title = viewChild.required<ElementRef<HTMLElement>>('title');
  private readonly focusAfterRender = injectFocusAfterRender();

  protected readonly routes = rxResource({ stream: () => this.api.routes() });

  /** Null while the form is closed; 'new' or the route being edited while open. */
  protected readonly editing = signal<Route | 'new' | null>(null);
  protected readonly deleting = signal<Route | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly conflict = signal(false);
  protected readonly chosen = signal<ReadonlySet<RouteMethod>>(new Set());

  protected readonly form = this.forms.group({
    path: ['', Validators.required],
    targetUrl: ['', Validators.required],
    rateLimitPerMinute: [60, [Validators.required, Validators.min(1), Validators.max(100_000)]],
    enabled: [true],
  });

  protected open(route: Route | 'new'): void {
    this.editing.set(route);
    this.error.set('');
    this.conflict.set(false);
    const value = route === 'new' ? null : route;
    this.form.reset({
      path: value?.path ?? '',
      targetUrl: value?.targetUrl ?? '',
      rateLimitPerMinute: value?.rateLimitPerMinute ?? 60,
      enabled: value?.enabled ?? true,
    });
    this.chosen.set(new Set(value?.methods ?? ['GET']));
  }

  protected toggleMethod(method: RouteMethod): void {
    const next = new Set(this.chosen());
    if (!next.delete(method)) {
      next.add(method);
    }
    this.chosen.set(next);
  }

  protected save(): void {
    const editing = this.editing();
    if (editing === null) {
      return;
    }
    if (this.form.invalid || this.chosen().size === 0) {
      this.error.set(
        'Enter a path, a target URL, at least one method and a limit from 1 to 100000.',
      );
      return;
    }
    const route = { ...this.form.getRawValue(), methods: [...this.chosen()] };
    this.send(
      editing === 'new'
        ? this.api.createRoute(route)
        : this.api.updateRoute(editing.id, { ...route, version: editing.version }),
      () => {
        this.editing.set(null);
        // Rows are ordered by path, and moving a row takes the focus off its button
        if (editing !== 'new' && editing.path !== route.path) {
          this.focusAfterRender(() => this.title().nativeElement);
        }
      },
    );
  }

  /** After a conflict: replaces the form with what is on the server now. */
  protected loadLatest(): void {
    const editing = this.editing();
    if (editing === null || editing === 'new') {
      return;
    }
    this.api
      .route(editing.id)
      .pipe(takeUntilDestroyed(this.destroyed))
      .subscribe({
        next: (latest) => {
          this.open(latest);
          this.routes.reload();
        },
        error: (error) => this.error.set(problemMessage(error)),
      });
  }

  protected setEnabled(route: Route, enabled: boolean): void {
    const { path, targetUrl, methods, rateLimitPerMinute, version } = route;
    this.error.set('');
    this.send(
      this.api.updateRoute(route.id, {
        path,
        targetUrl,
        methods,
        rateLimitPerMinute,
        version,
        enabled,
      }),
      () => undefined,
    );
  }

  protected askDelete(route: Route): void {
    this.error.set('');
    this.deleting.set(route);
  }

  protected remove(route: Route): void {
    this.send(this.api.deleteRoute(route.id), () => {
      this.deleting.set(null);
      this.focusAfterRender(() => this.title().nativeElement);
    });
  }

  private send(request: Observable<unknown>, done: () => void): void {
    this.busy.set(true);
    this.conflict.set(false);
    request.pipe(takeUntilDestroyed(this.destroyed)).subscribe({
      next: () => {
        this.busy.set(false);
        this.error.set('');
        done();
        this.routes.reload();
      },
      error: (error: unknown) => {
        this.busy.set(false);
        this.error.set(problemMessage(error));
        this.conflict.set(error instanceof HttpErrorResponse && error.status === 409);
      },
    });
  }
}
