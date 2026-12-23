import {
  ApplicationRef,
  Component,
  ElementRef,
  OnDestroy,
  afterNextRender,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';

import { focusMainIfLost } from './focus';

/** A modal <dialog>: the browser traps focus in it and makes the rest of the page inert. */
@Component({
  selector: 'app-dialog',
  template: `
    <dialog
      #dialog
      aria-labelledby="dialog-title"
      (cancel)="cancel($event)"
      (close)="closedByBrowser()"
    >
      <h2 id="dialog-title">{{ heading() }}</h2>
      <ng-content />
    </dialog>
  `,
})
export class Dialog implements OnDestroy {
  readonly heading = input.required<string>();
  /** Whether Escape may close it. */
  readonly dismissible = input(true);
  readonly dismissed = output<void>();

  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');
  private readonly opener = document.activeElement as HTMLElement | null;
  /** Outlives this dialog, for the check after it has gone. */
  private readonly appInjector = inject(ApplicationRef).injector;

  constructor() {
    afterNextRender(() => this.show());
  }

  ngOnDestroy(): void {
    this.dialog().nativeElement.close?.();
    this.opener?.focus();
    // The opener may have gone, or go together with this dialog
    afterNextRender(focusMainIfLost, { injector: this.appInjector });
  }

  /**
   * The browser can close a dialog although "cancel" was refused, for example on a second Escape.
   * What must stay open is opened again; otherwise the page is told, so that it does not go on
   * believing that the dialog is there.
   */
  protected closedByBrowser(): void {
    const element = this.dialog().nativeElement;
    if (element.open || !element.isConnected) {
      return;
    }
    if (this.dismissible()) {
      this.dismissed.emit();
    } else {
      this.show();
    }
  }

  private show(): void {
    const element = this.dialog().nativeElement;
    if (element.showModal) {
      element.showModal();
    } else {
      element.setAttribute('open', '');
    }
  }

  protected cancel(event: Event): void {
    event.preventDefault();
    if (this.dismissible()) {
      this.dismissed.emit();
    }
  }
}
