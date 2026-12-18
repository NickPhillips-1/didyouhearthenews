import { Injectable, OnDestroy, computed, inject, signal } from '@angular/core';
import { Observable, Subject, Subscription } from 'rxjs';
import { ManagementLiveCounts, ManagementLiveEvent } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { LIVE_STATE_LABELS, ManagementLiveState } from '../shared/copy';

/** What a page should refetch: the events it touches, or everything it shows. */
export type ManagementUpdate =
  | { kind: 'events'; events: ManagementLiveEvent[] }
  | { kind: 'refresh'; manual: boolean };

/** Waits between reconnect attempts. The last value repeats. */
export const RECONNECT_BACKOFF_MS = [1000, 2000, 5000, 10000, 30000] as const;
/** After this many failed attempts in a row the state is Offline. */
export const OFFLINE_AFTER_ATTEMPTS = 5;
export const OFFLINE_RETRY_MS = 30000;
/** Events that arrive close together become one update. */
export const COALESCE_MS = 1000;
/** Data older than this while not live is marked "may be out of date". */
export const STALE_AFTER_MS = 60000;
export const CLOCK_TICK_MS = 30000;
const POLL_TICK_MS = 15000;
const LIVE_COUNTS_EVERY_MS = 60000;
const POLL_AFTER_DOWN_MS = 30000;

/**
 * The one live connection for Management. It owns the server-sent event stream, shows exactly one
 * state at a time (Connecting, Live, Trying to reconnect, Offline, Paused), keeps the sidebar counts,
 * and tells pages what to refetch. Pausing stops this page from updating; collection and publishing
 * on the server keep running.
 */
@Injectable()
export class ManagementLiveService implements OnDestroy {
  private readonly api = inject(StoryApiService);

  readonly state = signal<ManagementLiveState>('connecting');
  readonly counts = signal<ManagementLiveCounts | null>(null);
  /** When the page last loaded fresh data, in epoch milliseconds. */
  readonly lastUpdated = signal<number | null>(null);
  readonly lastRefreshFailed = signal(false);
  /** Null until the server answers. */
  readonly readOnly = signal<boolean | null>(null);
  /** Ticks every 30 seconds so relative times and the stale marker stay current. */
  readonly now = signal(Date.now());
  readonly label = computed(() => LIVE_STATE_LABELS[this.state()]);
  /** While the stream is live, a quiet page is current; it can only fall behind once the stream stops. */
  private readonly currentUntil = signal<number | null>(null);
  readonly stale = computed(() => {
    if (this.lastRefreshFailed()) {
      return true;
    }
    const last = this.lastUpdated();
    if (last == null || this.state() === 'live') {
      return false;
    }
    const current = Math.max(last, this.currentUntil() ?? 0);
    return this.now() - current > STALE_AFTER_MS;
  });

  private readonly updateStream = new Subject<ManagementUpdate>();
  readonly updates: Observable<ManagementUpdate> = this.updateStream.asObservable();

  private source: EventSource | null = null;
  private started = false;
  private attempts = 0;
  private downSince: number | null = null;
  private countsAt = 0;
  private buffer: ManagementLiveEvent[] = [];
  private retryTimer: ReturnType<typeof setTimeout> | null = null;
  private coalesceTimer: ReturnType<typeof setTimeout> | null = null;
  private clockTimer: ReturnType<typeof setInterval> | null = null;
  private pollTimer: ReturnType<typeof setInterval> | null = null;
  private readonly requests = new Subscription();
  private readonly onOnline = (): void => this.wake();
  private readonly onOffline = (): void => this.goOffline();

  /** Opens the stream once. The shell calls this. */
  start(): void {
    if (this.started) {
      return;
    }
    this.started = true;
    this.loadAccess();
    this.refreshCounts();
    this.clockTimer = setInterval(() => this.now.set(Date.now()), CLOCK_TICK_MS);
    this.pollTimer = setInterval(() => this.pollTick(), POLL_TICK_MS);
    window.addEventListener('online', this.onOnline);
    window.addEventListener('offline', this.onOffline);
    this.open();
  }

  /** Closes the stream and every timer. */
  stop(): void {
    this.started = false;
    this.closeSource();
    this.clearRetry();
    this.clearCoalesce();
    if (this.clockTimer) {
      clearInterval(this.clockTimer);
      this.clockTimer = null;
    }
    if (this.pollTimer) {
      clearInterval(this.pollTimer);
      this.pollTimer = null;
    }
    window.removeEventListener('online', this.onOnline);
    window.removeEventListener('offline', this.onOffline);
    this.requests.unsubscribe();
  }

  ngOnDestroy(): void {
    this.stop();
    this.updateStream.complete();
  }

  /** Stops page updates. Nothing on the server pauses. */
  pause(): void {
    if (this.state() === 'paused') {
      return;
    }
    this.leaveLive();
    this.closeSource();
    this.clearRetry();
    this.clearCoalesce();
    this.buffer = [];
    this.state.set('paused');
  }

  /** Reconnects and refetches what the page shows. */
  resume(): void {
    if (this.state() !== 'paused') {
      return;
    }
    this.attempts = 0;
    this.downSince = null;
    this.state.set('connecting');
    this.open();
    this.refresh(false);
  }

  /** Refetches the counts and asks the page to refetch what it shows. */
  refresh(manual = true): void {
    this.refreshCounts();
    this.publish({ kind: 'refresh', manual });
  }

  /** Hands an update to the page. */
  publish(update: ManagementUpdate): void {
    this.updateStream.next(update);
  }

  /** A page loaded fresh data. */
  markUpdated(): void {
    const now = Date.now();
    this.lastUpdated.set(now);
    this.lastRefreshFailed.set(false);
    this.now.set(now);
  }

  /** A page could not load fresh data; what it shows may be out of date. */
  markFailed(): void {
    this.lastRefreshFailed.set(true);
  }

  private loadAccess(): void {
    this.requests.add(
      this.api.managementAccess().subscribe({
        next: (access) => this.readOnly.set(!access.writesEnabled),
        error: () => undefined,
      }),
    );
  }

  private refreshCounts(refreshPageOnChange = false): void {
    this.requests.add(
      this.api.managementCounts().subscribe({
        next: (counts) => {
          const changed = differs(this.counts(), counts);
          this.counts.set(counts);
          this.countsAt = Date.now();
          if (refreshPageOnChange && changed) {
            this.updateStream.next({ kind: 'refresh', manual: false });
          }
        },
        error: () => undefined,
      }),
    );
  }

  private open(): void {
    this.closeSource();
    this.clearRetry();
    let source: EventSource;
    try {
      source = this.api.managementEventSource();
    } catch {
      this.fail();
      return;
    }
    this.source = source;
    source.onopen = () => this.connected(source);
    source.addEventListener('ready', () => this.connected(source));
    source.addEventListener('change', (event) => this.receive(source, event as MessageEvent));
    source.onmessage = (event) => this.receive(source, event);
    source.onerror = () => {
      if (this.source === source) {
        this.fail();
      }
    };
  }

  private connected(source: EventSource): void {
    if (this.source !== source || this.state() === 'paused' || this.state() === 'live') {
      return;
    }
    const recovered = this.downSince != null;
    this.attempts = 0;
    this.downSince = null;
    this.clearRetry();
    this.state.set('live');
    if (recovered) {
      this.refresh(false);
    }
  }

  private receive(source: EventSource, event: MessageEvent): void {
    if (this.source !== source || this.state() === 'paused') {
      return;
    }
    if (this.state() !== 'live') {
      this.connected(source);
    }
    const parsed = parseEvent(event.data);
    if (parsed) {
      this.buffer.push(parsed);
    }
    if (this.coalesceTimer) {
      return;
    }
    this.coalesceTimer = setTimeout(() => this.flush(), COALESCE_MS);
  }

  private flush(): void {
    this.coalesceTimer = null;
    const events = this.buffer;
    this.buffer = [];
    if (this.state() === 'paused') {
      return;
    }
    this.refreshCounts();
    if (events.length > 0) {
      this.updateStream.next({ kind: 'events', events });
    } else {
      this.updateStream.next({ kind: 'refresh', manual: false });
    }
  }

  private fail(): void {
    this.closeSource();
    if (this.state() === 'paused' || !this.started) {
      return;
    }
    this.leaveLive();
    this.attempts += 1;
    if (this.downSince == null) {
      this.downSince = Date.now();
    }
    const offline = typeof navigator !== 'undefined' && navigator.onLine === false;
    if (offline || this.attempts >= OFFLINE_AFTER_ATTEMPTS) {
      this.state.set('offline');
      this.scheduleRetry(OFFLINE_RETRY_MS);
      return;
    }
    this.state.set('reconnecting');
    const wait = RECONNECT_BACKOFF_MS[Math.min(this.attempts - 1, RECONNECT_BACKOFF_MS.length - 1)];
    this.scheduleRetry(wait);
  }

  private goOffline(): void {
    if (!this.started || this.state() === 'paused') {
      return;
    }
    this.leaveLive();
    this.closeSource();
    if (this.downSince == null) {
      this.downSince = Date.now();
    }
    this.state.set('offline');
    this.scheduleRetry(OFFLINE_RETRY_MS);
  }

  private wake(): void {
    const state = this.state();
    if (!this.started || (state !== 'offline' && state !== 'reconnecting')) {
      return;
    }
    this.open();
  }

  private pollTick(): void {
    const state = this.state();
    if (state === 'paused' || state === 'connecting') {
      return;
    }
    const now = Date.now();
    if (state === 'live') {
      if (now - this.countsAt >= LIVE_COUNTS_EVERY_MS) {
        this.refreshCounts();
      }
      return;
    }
    if (this.downSince != null && now - this.downSince >= POLL_AFTER_DOWN_MS) {
      this.refreshCounts(true);
    }
  }

  private leaveLive(): void {
    if (this.state() === 'live') {
      const now = Date.now();
      this.currentUntil.set(now);
      this.now.set(now);
    }
  }

  private scheduleRetry(wait: number): void {
    this.clearRetry();
    this.retryTimer = setTimeout(() => {
      this.retryTimer = null;
      if (this.started && this.state() !== 'paused') {
        this.open();
      }
    }, wait);
  }

  private clearRetry(): void {
    if (this.retryTimer) {
      clearTimeout(this.retryTimer);
      this.retryTimer = null;
    }
  }

  private clearCoalesce(): void {
    if (this.coalesceTimer) {
      clearTimeout(this.coalesceTimer);
      this.coalesceTimer = null;
    }
  }

  private closeSource(): void {
    const source = this.source;
    this.source = null;
    if (source) {
      source.onopen = null;
      source.onmessage = null;
      source.onerror = null;
      source.close();
    }
  }
}

function parseEvent(data: unknown): ManagementLiveEvent | null {
  if (typeof data !== 'string' || data.length === 0) {
    return null;
  }
  try {
    const value = JSON.parse(data) as Partial<ManagementLiveEvent> | null;
    if (!value || typeof value !== 'object' || typeof value.type !== 'string' || typeof value.category !== 'string') {
      return null;
    }
    return {
      seq: typeof value.seq === 'number' ? value.seq : 0,
      type: value.type,
      category: value.category,
      at: typeof value.at === 'string' ? value.at : new Date().toISOString(),
      storyRef: typeof value.storyRef === 'string' ? value.storyRef : null,
      articleId: typeof value.articleId === 'number' ? value.articleId : null,
      sourceCode: typeof value.sourceCode === 'string' ? value.sourceCode : null,
    };
  } catch {
    return null;
  }
}

function differs(before: ManagementLiveCounts | null, after: ManagementLiveCounts): boolean {
  if (!before) {
    return false;
  }
  return (
    before.waitingForReview !== after.waitingForReview ||
    before.attention !== after.attention ||
    before.publishedStories !== after.publishedStories ||
    before.publishedArticles !== after.publishedArticles ||
    before.articlesCollected !== after.articlesCollected ||
    before.openAlerts !== after.openAlerts
  );
}
