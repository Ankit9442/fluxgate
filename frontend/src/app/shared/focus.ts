import { Injector, afterNextRender, inject } from '@angular/core';

/** The app's <main>, which is there on every page. */
export function focusMainIfLost(): void {
  if (document.activeElement === null || document.activeElement === document.body) {
    document.getElementById('main')?.focus();
  }
}

/**
 * For when the button that opened a dialog is about to go: focuses something that stays, once the
 * dialog is gone and has tried to give the focus back to that button.
 */
export function injectFocusAfterRender(): (target: () => HTMLElement | undefined) => void {
  const injector = inject(Injector);
  return (target) => void afterNextRender(() => target()?.focus(), { injector });
}
