import { Injectable } from '@angular/core';

const LOCK_NAME = 'fluxgate-session';

/**
 * Serializes everything that reads or replaces the refresh cookie, across all tabs. The server
 * ends the whole session if a rotated refresh token is presented again.
 */
@Injectable({ providedIn: 'root' })
export class SessionLock {
  async run<T>(task: () => Promise<T>): Promise<T> {
    if (!navigator.locks) {
      // Going on without the lock could end the session, so refuse instead
      throw new Error('This browser cannot keep your session safe here. Use HTTPS or localhost.');
    }
    return await navigator.locks.request(LOCK_NAME, task);
  }
}
