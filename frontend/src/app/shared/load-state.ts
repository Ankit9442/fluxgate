import { Component, computed, input, output } from '@angular/core';

import { problemMessage } from '../core/api/problem';

/** The loading and error states of a page. Each page words its own empty state. */
@Component({
  selector: 'app-load-state',
  template: `
    @if (error(); as failure) {
      <div class="state">
        <p role="alert">{{ message() }}</p>
        <button type="button" (click)="retry.emit()">Retry</button>
      </div>
    } @else if (loading()) {
      <p class="state" role="status">Loading…</p>
    }
  `,
})
export class LoadState {
  readonly loading = input(false);
  readonly error = input<unknown>();
  readonly retry = output<void>();
  protected readonly message = computed(() => problemMessage(this.error()));
}
