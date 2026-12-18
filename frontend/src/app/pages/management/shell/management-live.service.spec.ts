import { TestBed, discardPeriodicTasks, fakeAsync, tick } from '@angular/core/testing';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { LIVE_STATE_LABELS } from '../shared/copy';
import { FakeEventSource, fakeApi, liveCounts } from '../testing/management-fixtures';
import { ManagementLiveService, ManagementUpdate, OFFLINE_AFTER_ATTEMPTS, RECONNECT_BACKOFF_MS } from './management-live.service';

describe('ManagementLiveService', () => {
  let live: ManagementLiveService;
  let api: Record<string, jasmine.Spy>;
  let updates: ManagementUpdate[];

  beforeEach(() => {
    FakeEventSource.created = [];
    api = fakeApi({ managementCounts: () => of(liveCounts({ waitingForReview: 3 })) });
    TestBed.configureTestingModule({
      providers: [ManagementLiveService, { provide: StoryApiService, useValue: api }],
    });
    live = TestBed.inject(ManagementLiveService);
    updates = [];
    live.updates.subscribe((update) => updates.push(update));
  });

  afterEach(() => live.stop());

  it('says Connecting until the server answers, then Live', fakeAsync(() => {
    live.start();
    expect(live.label()).toBe('Connecting');
    FakeEventSource.latest().emit('ready');
    expect(live.state()).toBe('live');
    expect(live.label()).toBe('Live');
    expect(live.counts()?.waitingForReview).toBe(3);
    expect(live.readOnly()).toBeTrue();
    discardPeriodicTasks();
  }));

  it('only ever has one of the five labels', () => {
    const labels = Object.values(LIVE_STATE_LABELS);
    expect(new Set(labels).size).toBe(5);
    expect(labels).toEqual(['Connecting', 'Live', 'Trying to reconnect', 'Offline', 'Paused']);
  });

  it('tries to reconnect with a growing wait, then reports Live again and refreshes', fakeAsync(() => {
    live.start();
    FakeEventSource.latest().emit('ready');
    FakeEventSource.latest().fail();
    expect(live.label()).toBe('Trying to reconnect');
    expect(FakeEventSource.created.length).toBe(1);
    tick(RECONNECT_BACKOFF_MS[0]);
    expect(FakeEventSource.created.length).toBe(2);
    FakeEventSource.latest().fail();
    tick(RECONNECT_BACKOFF_MS[0]);
    expect(FakeEventSource.created.length).toBe(2);
    tick(RECONNECT_BACKOFF_MS[1] - RECONNECT_BACKOFF_MS[0]);
    expect(FakeEventSource.created.length).toBe(3);
    FakeEventSource.latest().emit('ready');
    expect(live.label()).toBe('Live');
    expect(updates).toContain({ kind: 'refresh', manual: false });
    discardPeriodicTasks();
  }));

  it('reports Offline after repeated failures', fakeAsync(() => {
    live.start();
    for (let attempt = 0; attempt < OFFLINE_AFTER_ATTEMPTS; attempt += 1) {
      FakeEventSource.latest().fail();
      tick(RECONNECT_BACKOFF_MS[RECONNECT_BACKOFF_MS.length - 1]);
    }
    expect(live.label()).toBe('Offline');
    discardPeriodicTasks();
  }));

  it('reports Offline as soon as the browser loses its connection', fakeAsync(() => {
    live.start();
    FakeEventSource.latest().emit('ready');
    window.dispatchEvent(new Event('offline'));
    expect(live.label()).toBe('Offline');
    expect(FakeEventSource.latest().closed).toBeTrue();
    discardPeriodicTasks();
  }));

  it('pauses only the page: closes the stream, stops retrying, and resumes with a refresh', fakeAsync(() => {
    live.start();
    FakeEventSource.latest().emit('ready');
    live.pause();
    expect(live.label()).toBe('Paused');
    expect(FakeEventSource.latest().closed).toBeTrue();
    tick(60000);
    expect(FakeEventSource.created.length).toBe(1);
    live.resume();
    expect(live.label()).toBe('Connecting');
    expect(FakeEventSource.created.length).toBe(2);
    expect(updates).toContain({ kind: 'refresh', manual: false });
    FakeEventSource.latest().emit('ready');
    expect(live.label()).toBe('Live');
    discardPeriodicTasks();
  }));

  it('groups changes that arrive together into one update and refetches the counts', fakeAsync(() => {
    live.start();
    const source = FakeEventSource.latest();
    source.emit('ready');
    const counts = api['managementCounts'].calls.count();
    source.emit('change', { seq: 1, type: 'ARTICLE_HELD', category: 'GROUPING', at: '2026-12-17T21:00:00Z', storyRef: 's4', articleId: 9, sourceCode: null });
    source.emit('change', { seq: 2, type: 'ARTICLE_JOINED', category: 'GROUPING', at: '2026-12-17T21:00:01Z', storyRef: 's5', articleId: 10, sourceCode: null });
    expect(updates.length).toBe(0);
    tick(1000);
    expect(updates.length).toBe(1);
    const update = updates[0];
    expect(update.kind).toBe('events');
    expect(update.kind === 'events' ? update.events.map((event) => event.storyRef) : []).toEqual(['s4', 's5']);
    expect(api['managementCounts'].calls.count()).toBe(counts + 1);
    discardPeriodicTasks();
  }));

  it('ignores changes while paused', fakeAsync(() => {
    live.start();
    const source = FakeEventSource.latest();
    source.emit('ready');
    live.pause();
    source.emit('change', { seq: 1, type: 'ARTICLE_HELD', category: 'GROUPING', at: '2026-12-17T21:00:00Z', storyRef: null, articleId: null, sourceCode: null });
    tick(2000);
    expect(updates.length).toBe(0);
    discardPeriodicTasks();
  }));

  it('marks data as possibly out of date only when not live for a minute', fakeAsync(() => {
    live.start();
    FakeEventSource.latest().emit('ready');
    live.markUpdated();
    tick(120000);
    expect(live.stale()).toBeFalse();
    FakeEventSource.latest().fail();
    live.now.set(Date.now());
    expect(live.stale()).toBeFalse();
    tick(61000);
    live.now.set(Date.now());
    expect(live.stale()).toBeTrue();
    live.markFailed();
    expect(live.stale()).toBeTrue();
    discardPeriodicTasks();
  }));

  it('asks the page to refetch on a manual refresh', () => {
    live.refresh();
    expect(updates).toEqual([{ kind: 'refresh', manual: true }]);
  });
});
