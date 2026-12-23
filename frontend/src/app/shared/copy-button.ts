import { Component, input, signal } from '@angular/core';

@Component({
  selector: 'app-copy-button',
  template: `
    <button type="button" (click)="copy()">Copy</button>
    <span role="status">{{ status() }}</span>
  `,
})
export class CopyButton {
  readonly value = input.required<string>();
  protected readonly status = signal('');

  protected async copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.value());
      this.status.set('Copied');
    } catch {
      this.status.set('Could not copy. Select the text and copy it yourself.');
    }
  }
}
