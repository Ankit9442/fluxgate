import { Component, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { problemMessage } from '../../core/api/problem';
import { Session } from '../../core/auth/session';
import { PASSWORD_HINT, passwordRules } from '../../shared/password';

@Component({
  selector: 'app-signup',
  imports: [ReactiveFormsModule, RouterLink],
  template: `
    <section class="card narrow">
      <h1>Create your organization</h1>
      <form [formGroup]="form" (ngSubmit)="submit()">
        <label for="organization">Organization name</label>
        <input
          id="organization"
          formControlName="organizationName"
          autocomplete="organization"
          maxlength="100"
          required
        />
        <label for="email">Email</label>
        <input
          id="email"
          type="email"
          formControlName="email"
          autocomplete="username"
          maxlength="254"
          required
        />
        <label for="password">Password</label>
        <input
          id="password"
          type="password"
          formControlName="password"
          autocomplete="new-password"
          required
          aria-describedby="password-hint"
        />
        <small id="password-hint">{{ hint }}</small>
        @if (error()) {
          <p class="alert" role="alert">{{ error() }}</p>
        }
        <button type="submit" class="primary" [disabled]="busy()">Sign up</button>
      </form>
      <p>Already registered? <a routerLink="/login">Log in</a></p>
    </section>
  `,
})
export class Signup {
  private readonly session = inject(Session);
  protected readonly hint = PASSWORD_HINT;
  protected readonly form = inject(NonNullableFormBuilder).group({
    organizationName: ['', Validators.required],
    email: ['', [Validators.required, Validators.email]],
    password: ['', passwordRules],
  });
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  protected async submit(): Promise<void> {
    if (this.form.invalid) {
      this.error.set(`Fill in every field with a valid email. Password: ${PASSWORD_HINT}`);
      return;
    }
    this.busy.set(true);
    this.error.set('');
    try {
      await this.session.signup(this.form.getRawValue());
    } catch (error) {
      this.error.set(problemMessage(error));
    } finally {
      this.busy.set(false);
    }
  }
}
