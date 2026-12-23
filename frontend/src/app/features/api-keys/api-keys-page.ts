import { Component, DestroyRef, ElementRef, inject, signal, viewChild } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';

import { Api } from '../../core/api/api';
import { ApiKey, CreatedApiKey } from '../../core/api/models';
import { problemMessage } from '../../core/api/problem';
import { Session } from '../../core/auth/session';
import { CopyButton } from '../../shared/copy-button';
import { Dialog } from '../../shared/dialog';
import { injectFocusAfterRender } from '../../shared/focus';
import { LoadState } from '../../shared/load-state';
import { LocalTimePipe } from '../../shared/local-time';

@Component({
  selector: 'app-api-keys-page',
  imports: [FormsModule, CopyButton, Dialog, LoadState, LocalTimePipe],
  template: `
    <div class="page-title">
      <h1 #title tabindex="-1">API keys</h1>
      @if (session.isOwner()) {
        <button #newKey type="button" class="primary" (click)="openCreate()">New API key</button>
      }
    </div>

    <app-load-state
      [loading]="keys.isLoading() && !keys.hasValue()"
      [error]="keys.error()"
      (retry)="keys.reload()"
    />

    @if (keys.hasValue()) {
      @if (keys.value().length === 0) {
        <p class="state">No API keys yet.</p>
      } @else {
        <div class="table-scroll" tabindex="0" role="region" aria-label="API keys">
          <table>
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">Starts with</th>
                <th scope="col">Created</th>
                <th scope="col">Status</th>
                @if (session.isOwner()) {
                  <th scope="col">Actions</th>
                }
              </tr>
            </thead>
            <tbody>
              @for (key of keys.value(); track key.id) {
                <tr>
                  <th scope="row">{{ key.name }}</th>
                  <td>
                    <code>{{ key.prefix }}</code>
                  </td>
                  <td>{{ key.createdAt | localTime }}</td>
                  <td>{{ key.revokedAt ? 'Revoked ' + (key.revokedAt | localTime) : 'Active' }}</td>
                  @if (session.isOwner()) {
                    <td>
                      @if (!key.revokedAt) {
                        <button
                          type="button"
                          class="danger"
                          (click)="askRevoke(key)"
                          [attr.aria-label]="'Revoke ' + key.name"
                        >
                          Revoke
                        </button>
                      }
                    </td>
                  }
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    }

    @if (creating()) {
      <app-dialog heading="New API key" [dismissible]="!busy()" (dismissed)="creating.set(false)">
        <form (ngSubmit)="create()">
          <label for="key-name">Name</label>
          <input id="key-name" name="name" [(ngModel)]="name" maxlength="100" required />
          @if (error()) {
            <p class="alert" role="alert">{{ error() }}</p>
          }
          <div class="buttons">
            <button type="submit" class="primary" [disabled]="busy()">Create key</button>
            <button type="button" [disabled]="busy()" (click)="creating.set(false)">Cancel</button>
          </div>
        </form>
      </app-dialog>
    }

    @if (created(); as key) {
      <!-- Escape does not close this: the key cannot be shown again -->
      <app-dialog heading="Copy your new key" [dismissible]="false">
        <p>
          This is the only time <strong>{{ key.name }}</strong> is shown in full. Store it somewhere
          safe.
        </p>
        <p>
          <code class="secret">{{ key.key }}</code>
        </p>
        <app-copy-button [value]="key.key" />
        <div class="buttons">
          <button type="button" class="primary" (click)="closeCreated()">I have stored it</button>
        </div>
      </app-dialog>
    }

    @if (revoking(); as key) {
      <app-dialog
        heading="Revoke API key?"
        [dismissible]="!busy()"
        (dismissed)="revoking.set(null)"
      >
        <p>
          Requests using <strong>{{ key.name }}</strong> will be refused. This cannot be undone.
        </p>
        @if (error()) {
          <p class="alert" role="alert">{{ error() }}</p>
        }
        <div class="buttons">
          <button type="button" [disabled]="busy()" (click)="revoking.set(null)">Cancel</button>
          <button type="button" class="danger" [disabled]="busy()" (click)="revoke(key)">
            Revoke key
          </button>
        </div>
      </app-dialog>
    }
  `,
})
export class ApiKeysPage {
  private readonly api = inject(Api);
  private readonly destroyed = inject(DestroyRef);
  protected readonly session = inject(Session);
  protected readonly keys = rxResource({ stream: () => this.api.apiKeys() });

  protected readonly creating = signal(false);
  /** The only place the full key is ever held. */
  protected readonly created = signal<CreatedApiKey | null>(null);
  protected readonly revoking = signal<ApiKey | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected name = '';
  private readonly title = viewChild.required<ElementRef<HTMLElement>>('title');
  private readonly newKey = viewChild<ElementRef<HTMLButtonElement>>('newKey');
  private readonly focusAfterRender = injectFocusAfterRender();

  protected openCreate(): void {
    this.name = '';
    this.error.set('');
    this.creating.set(true);
  }

  protected create(): void {
    if (!this.name.trim()) {
      this.error.set('Give the key a name.');
      return;
    }
    this.busy.set(true);
    this.api
      .createApiKey(this.name.trim())
      .pipe(takeUntilDestroyed(this.destroyed))
      .subscribe({
        next: (key) => {
          this.busy.set(false);
          this.creating.set(false);
          this.created.set(key);
          this.keys.reload();
        },
        error: (error) => this.fail(error),
      });
  }

  protected closeCreated(): void {
    this.created.set(null);
    // What opened this dialog was a button in the one before it
    this.focusAfterRender(() => this.newKey()?.nativeElement);
  }

  protected askRevoke(key: ApiKey): void {
    this.error.set('');
    this.revoking.set(key);
  }

  protected revoke(key: ApiKey): void {
    this.busy.set(true);
    this.api
      .revokeApiKey(key.id)
      .pipe(takeUntilDestroyed(this.destroyed))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.revoking.set(null);
          this.focusAfterRender(() => this.title().nativeElement);
          this.keys.reload();
        },
        error: (error) => this.fail(error),
      });
  }

  private fail(error: unknown): void {
    this.busy.set(false);
    this.error.set(problemMessage(error));
  }
}
