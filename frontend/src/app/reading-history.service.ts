import { Injectable } from '@angular/core';
import { AccountApiService } from './account-api.service';

const LIMIT = 50;

/** Stories a signed-in reader opened, newest first. Guests keep no history. */
@Injectable({ providedIn: 'root' })
export class ReadingHistoryService {
  constructor(private accounts: AccountApiService) {}

  ids(): number[] {
    if (!this.accounts.account()) {
      return [];
    }
    return this.read();
  }

  record(id: number): void {
    if (!this.accounts.account() || !Number.isFinite(id) || id <= 0) {
      return;
    }
    const next = [id, ...this.read().filter((item) => item !== id)].slice(0, LIMIT);
    this.write(next);
  }

  private key(): string {
    const email = this.accounts.account()?.email?.trim().toLowerCase() ?? '';
    return `news-rater.reading.${email}`;
  }

  private read(): number[] {
    try {
      const raw = localStorage.getItem(this.key());
      if (!raw) {
        return [];
      }
      const parsed = JSON.parse(raw) as unknown;
      if (!Array.isArray(parsed)) {
        return [];
      }
      const ids: number[] = [];
      for (const item of parsed) {
        const id = Number(item);
        if (Number.isFinite(id) && id > 0 && !ids.includes(id)) {
          ids.push(id);
        }
      }
      return ids.slice(0, LIMIT);
    } catch {
      return [];
    }
  }

  private write(ids: number[]): void {
    try {
      localStorage.setItem(this.key(), JSON.stringify(ids));
    } catch {
      // Storage can be blocked. The landing card then stays empty.
    }
  }
}
