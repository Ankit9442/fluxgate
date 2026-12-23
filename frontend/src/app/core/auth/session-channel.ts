import { DestroyRef, Injectable, inject } from '@angular/core';

/** Only says that the session changed. No tokens or user data are ever sent. */
export type SessionMessage = 'signed-in' | 'signed-out';

@Injectable({ providedIn: 'root' })
export class SessionChannel {
  private readonly channel =
    typeof BroadcastChannel === 'undefined' ? null : new BroadcastChannel('fluxgate-session');

  constructor() {
    inject(DestroyRef).onDestroy(() => this.channel?.close());
  }

  send(message: SessionMessage): void {
    this.channel?.postMessage(message);
  }

  listen(listener: (message: SessionMessage) => void): void {
    this.channel?.addEventListener('message', (event) => listener(event.data as SessionMessage));
  }
}
