import { InjectionToken, Injectable, inject } from '@angular/core';
import { Observable, map, of, timer } from 'rxjs';

/** How long a Management shimmer stays on screen when the response is faster than this. */
export const MANAGEMENT_LOADING_MIN_MS = new InjectionToken<number>('management loading minimum ms', {
  providedIn: 'root',
  factory: () => 200,
});

/** Holds a fast response until the shimmer has been visible for the minimum time. */
export function holdLoading<T>(result: T, startedAt: number, show: boolean, minMs: number): Observable<T> {
  if (!show || minMs <= 0) {
    return of(result);
  }
  const wait = Math.max(0, minMs - (Date.now() - startedAt));
  return wait === 0 ? of(result) : timer(wait).pipe(map(() => result));
}

@Injectable({ providedIn: 'root' })
export class ManagementLoadingHold {
  private readonly minMs = inject(MANAGEMENT_LOADING_MIN_MS);

  hold<T>(result: T, startedAt: number, show: boolean): Observable<T> {
    return holdLoading(result, startedAt, show, this.minMs);
  }
}
