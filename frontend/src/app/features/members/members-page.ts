import { Component, DestroyRef, ElementRef, inject, signal, viewChild } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { Api } from '../../core/api/api';
import { Member, Role } from '../../core/api/models';
import { problemMessage } from '../../core/api/problem';
import { Session } from '../../core/auth/session';
import { Dialog } from '../../shared/dialog';
import { injectFocusAfterRender } from '../../shared/focus';
import { LoadState } from '../../shared/load-state';
import { LocalTimePipe } from '../../shared/local-time';
import { PASSWORD_HINT, passwordRules } from '../../shared/password';

@Component({
  selector: 'app-members-page',
  imports: [ReactiveFormsModule, RouterLink, Dialog, LoadState, LocalTimePipe],
  template: `
    <div class="page-title">
      <h1 #title tabindex="-1">Members</h1>
      @if (session.isOwner()) {
        <button type="button" class="primary" (click)="openAdd()">Add member</button>
      }
    </div>

    @if (removed(); as email) {
      <div class="notice" role="status">
        <p>
          <strong>{{ email }}</strong> was removed. API keys keep working: revoke any key they could
          have seen on the <a routerLink="/api-keys">API keys</a> page.
        </p>
        <button type="button" (click)="removed.set(null)">Dismiss</button>
      </div>
    }

    <app-load-state
      [loading]="members.isLoading() && !members.hasValue()"
      [error]="members.error()"
      (retry)="members.reload()"
    />

    @if (members.hasValue()) {
      @if (members.value().length === 0) {
        <p class="state">No members.</p>
      } @else {
        <div class="table-scroll" tabindex="0" role="region" aria-label="Members">
          <table>
            <thead>
              <tr>
                <th scope="col">Email</th>
                <th scope="col">Role</th>
                <th scope="col">Added</th>
                @if (session.isOwner()) {
                  <th scope="col">Actions</th>
                }
              </tr>
            </thead>
            <tbody>
              @for (member of members.value(); track member.id) {
                <tr>
                  <th scope="row">{{ member.email }}</th>
                  <td>{{ member.role === 'OWNER' ? 'Owner' : 'Member' }}</td>
                  <td>{{ member.createdAt | localTime }}</td>
                  @if (session.isOwner()) {
                    <td>
                      <button
                        type="button"
                        class="danger"
                        (click)="askRemove(member)"
                        [attr.aria-label]="'Remove ' + member.email"
                      >
                        Remove
                      </button>
                    </td>
                  }
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    }

    @if (adding()) {
      <app-dialog heading="Add member" [dismissible]="!busy()" (dismissed)="adding.set(false)">
        <form [formGroup]="form" (ngSubmit)="add()">
          <label for="member-email">Email</label>
          <input
            id="member-email"
            type="email"
            formControlName="email"
            autocomplete="off"
            maxlength="254"
            required
          />
          <label for="member-password">Initial password</label>
          <input
            id="member-password"
            type="password"
            formControlName="password"
            autocomplete="new-password"
            required
            aria-describedby="member-password-hint"
          />
          <small id="member-password-hint"
            >{{ hint }} It cannot be changed later, so share it safely.</small
          >
          <label for="member-role">Role</label>
          <select id="member-role" formControlName="role">
            <option value="MEMBER">Member (read-only)</option>
            <option value="OWNER">Owner</option>
          </select>
          @if (error()) {
            <p class="alert" role="alert">{{ error() }}</p>
          }
          <div class="buttons">
            <button type="submit" class="primary" [disabled]="busy()">Add</button>
            <button type="button" [disabled]="busy()" (click)="adding.set(false)">Cancel</button>
          </div>
        </form>
      </app-dialog>
    }

    @if (removing(); as member) {
      <app-dialog heading="Remove member?" [dismissible]="!busy()" (dismissed)="removing.set(null)">
        <p>
          <strong>{{ member.email }}</strong> will lose access at once.
        </p>
        @if (member.id === session.user()?.id) {
          <p>
            This is you. You will be logged out. Ask another owner to revoke any API keys you have
            seen.
          </p>
        }
        @if (error()) {
          <p class="alert" role="alert">{{ error() }}</p>
        }
        <div class="buttons">
          <button type="button" [disabled]="busy()" (click)="removing.set(null)">Cancel</button>
          <button type="button" class="danger" [disabled]="busy()" (click)="remove(member)">
            Remove member
          </button>
        </div>
      </app-dialog>
    }
  `,
})
export class MembersPage {
  private readonly api = inject(Api);
  private readonly destroyed = inject(DestroyRef);
  protected readonly session = inject(Session);
  protected readonly hint = PASSWORD_HINT;
  private readonly title = viewChild.required<ElementRef<HTMLElement>>('title');
  private readonly focusAfterRender = injectFocusAfterRender();
  protected readonly members = rxResource({ stream: () => this.api.members() });

  protected readonly adding = signal(false);
  protected readonly removing = signal<Member | null>(null);
  protected readonly removed = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly form = inject(NonNullableFormBuilder).group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', passwordRules],
    role: ['MEMBER' as Role],
  });

  protected openAdd(): void {
    this.form.reset();
    this.error.set('');
    this.adding.set(true);
  }

  protected add(): void {
    if (this.form.invalid) {
      this.error.set(`Enter a valid email. Password: ${PASSWORD_HINT}`);
      return;
    }
    this.busy.set(true);
    this.api
      .addMember(this.form.getRawValue())
      .pipe(takeUntilDestroyed(this.destroyed))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.adding.set(false);
          this.form.reset();
          this.members.reload();
        },
        error: (error) => this.fail(error),
      });
  }

  protected askRemove(member: Member): void {
    this.error.set('');
    this.removing.set(member);
  }

  protected remove(member: Member): void {
    this.busy.set(true);
    this.api
      .removeMember(member.id)
      .pipe(takeUntilDestroyed(this.destroyed))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.removing.set(null);
          if (member.id === this.session.user()?.id) {
            this.session.end();
            return;
          }
          this.removed.set(member.email);
          this.focusAfterRender(() => this.title().nativeElement);
          this.members.reload();
        },
        error: (error) => this.fail(error),
      });
  }

  private fail(error: unknown): void {
    this.busy.set(false);
    this.error.set(problemMessage(error));
  }
}
