import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { Params, Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Subject, of, throwError } from 'rxjs';
import { ManagementLiveEvent, ManagementStoryPage, StorySummary } from '../../../models';
import { ManagementStoryQuery, StoryApiService } from '../../../story-api.service';
import { frontPageStoryIds } from '../../home/front-page';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, textOf } from '../testing/dom-checks';
import {
  NOW,
  distribution,
  fakeApi,
  httpError,
  newsSource,
  sourcePage,
  storyCounts,
  storyDetail,
  storyPage,
  storyRow,
} from '../testing/management-fixtures';
import { MANAGEMENT_LOADING_MIN_MS } from '../shared/loading-hold';
import { StoriesComponent } from './stories.component';
import { mergeRows, readStoriesQuery, storiesApiQuery } from './stories-query';
import { StoryDetailComponent } from './story-detail.component';

const ROUTES: Routes = [
  {
    path: 'management/stories',
    component: StoriesComponent,
    children: [
      { path: '', children: [] },
      { path: ':ref', component: StoryDetailComponent },
    ],
  },
];

function summary(id: number): StorySummary {
  return {
    id,
    title: `Story ${id}`,
    createdAt: '2026-12-17T00:00:00Z',
    articleCount: 1,
    distribution: distribution({ untracked: 1 }),
    imageUrl: null,
    summary: null,
    difference: [],
    sources: [],
    sides: [],
  };
}

function liveEvent(storyRef: string | null): ManagementLiveEvent {
  return { seq: 1, type: 'ARTICLE_JOINED', category: 'GROUPING', at: NOW, storyRef, articleId: 11, sourceCode: 'reuters' };
}

describe('StoriesComponent', () => {
  let harness: RouterTestingHarness;
  let api: Record<string, jasmine.Spy>;

  function configure(overrides: Record<string, unknown> = {}): void {
    api = fakeApi(overrides);
    TestBed.configureTestingModule({
      providers: [provideRouter(ROUTES), ManagementLiveService, { provide: StoryApiService, useValue: api }, { provide: MANAGEMENT_LOADING_MIN_MS, useValue: 0 }],
    });
  }

  async function open(url = '/management/stories', overrides: Record<string, unknown> = {}): Promise<HTMLElement> {
    configure(overrides);
    harness = await RouterTestingHarness.create(url);
    return root();
  }

  function root(): HTMLElement {
    return harness.fixture.nativeElement as HTMLElement;
  }

  async function settle(): Promise<void> {
    await harness.fixture.whenStable();
    harness.detectChanges();
  }

  function params(): Params {
    const router = TestBed.inject(Router);
    return router.parseUrl(router.url).queryParams;
  }

  function lastRequest(): ManagementStoryQuery {
    return api['managementStories'].calls.mostRecent().args[0] as ManagementStoryQuery;
  }

  function chip(label: string): HTMLButtonElement {
    const found = Array.from(root().querySelectorAll<HTMLButtonElement>('.m-chip')).find((button) =>
      textOf(button).startsWith(label),
    );
    if (!found) {
      throw new Error(`no chip ${label}`);
    }
    return found;
  }

  function metric(label: string): HTMLButtonElement {
    const found = Array.from(root().querySelectorAll<HTMLButtonElement>('.sl-metric')).find((button) => textOf(button).includes(label));
    if (!found) {
      throw new Error(`no metric ${label}`);
    }
    return found;
  }

  function field<T extends HTMLElement>(id: string): T {
    return root().querySelector(`#${id}`) as T;
  }

  function change(id: string, value: string): void {
    const element = field<HTMLInputElement | HTMLSelectElement>(id);
    element.value = value;
    element.dispatchEvent(new Event('change'));
  }

  function rowLinks(): HTMLAnchorElement[] {
    return Array.from(root().querySelectorAll<HTMLAnchorElement>('a.sl-row'));
  }

  function headlines(): string[] {
    return rowLinks().map((row) => textOf(row.querySelector('.sl-headline')));
  }

  it('reads plainly on a fresh database', async () => {
    const page = await open();
    expect(textOf(page.querySelector('h1'))).toBe('Stories');
    expect(textOf(page.querySelector('.mgmt-page-header p'))).toBe(
      'See which articles have been grouped together and what readers can see.',
    );
    const text = textOf(page);
    expect(text).toContain('No stories yet');
    expect(text).toContain('Stories appear here when articles are grouped or when a reader opens a link.');
    expect(text).not.toContain('Choose a story');
    expect(Array.from(page.querySelectorAll('.sl-metric')).map((item) => textOf(item))).toEqual([
      'Total stories 0',
      'Published stories 0',
      'On the front page 0',
      'Needs review 0 None waiting',
      'Potential grouping mistakes 0',
    ]);
    expect(Array.from(page.querySelectorAll('[role="tab"]')).map((item) => textOf(item))).toEqual([
      'All stories',
      'Published',
      'Needs review',
      'Hidden',
    ]);
    expect(chip('All stories').getAttribute('aria-pressed')).toBe('true');
    expect(textOf(field('sl-source'))).toBe('All news sources');
    expect(page.querySelector('.m-skeleton')).toBeNull();
    expect(page.querySelector('.sl-paging')).toBeNull();
    expect(lastRequest()).toEqual(storiesApiQuery(readStoriesQuery(TestBed.inject(Router).parseUrl('/').queryParamMap)));
    expect(lastRequest()).toEqual(jasmine.objectContaining({ filter: 'all', sort: 'updated', order: 'desc', page: 0, size: 25 }));
    expect(api['managementNewsSources']).toHaveBeenCalledWith({ tab: 'all', size: 100, sort: 'name', order: 'asc' });
    expectCleanText(page, { noPercent: true });
  });

  it('labels every control so it can be found by name', async () => {
    const page = await open();
    for (const [id, label] of [
      ['sl-search', 'Search stories'],
      ['sl-sort', 'Sort by'],
      ['sl-from', 'From'],
      ['sl-to', 'To'],
      ['sl-source', 'News source'],
    ]) {
      expect(textOf(page.querySelector(`label[for="${id}"]`))).withContext(id).toBe(label);
    }
    expect(buttonNamed(page, 'Order: Most recent first')).not.toBeNull();
  });

  it('puts the filter, sort, order, dates, and news source in the URL and the request', async () => {
    await open('/management/stories', {
      managementNewsSources: () => of(sourcePage([newsSource({ code: 'npr', name: 'NPR' }), newsSource()])),
    });
    chip('Hidden').click();
    await settle();
    expect(params()['filter']).toBe('hidden');
    expect(lastRequest()).toEqual(jasmine.objectContaining({ filter: 'hidden', page: 0, size: 25 }));
    expect(chip('Hidden').getAttribute('aria-pressed')).toBe('true');
    expect(chip('All stories').getAttribute('aria-pressed')).toBe('false');

    change('sl-sort', 'articles');
    await settle();
    expect(params()['sort']).toBe('articles');
    expect(lastRequest()).toEqual(jasmine.objectContaining({ filter: 'hidden', sort: 'articles', order: 'desc' }));

    buttonNamed(root(), 'Order: Most first')?.click();
    await settle();
    expect(params()['order']).toBe('asc');
    expect(lastRequest()).toEqual(jasmine.objectContaining({ sort: 'articles', order: 'asc' }));
    expect(buttonNamed(root(), 'Order: Fewest first')).not.toBeNull();

    change('sl-from', '2026-12-01');
    await settle();
    change('sl-to', '2026-12-17');
    await settle();
    expect(params()['from']).toBe('2026-12-01');
    expect(params()['to']).toBe('2026-12-17');
    expect(lastRequest()).toEqual(
      jasmine.objectContaining({ from: '2026-12-01T00:00:00.000Z', to: '2026-12-17T23:59:59.999Z' }),
    );

    expect(Array.from(field<HTMLSelectElement>('sl-source').options).map((option) => option.text)).toEqual([
      'All news sources',
      'NPR',
      'Reuters',
    ]);
    change('sl-source', 'npr');
    await settle();
    expect(params()['source']).toBe('npr');
    expect(lastRequest()).toEqual({
      filter: 'hidden',
      q: undefined,
      sort: 'articles',
      order: 'asc',
      from: '2026-12-01T00:00:00.000Z',
      to: '2026-12-17T23:59:59.999Z',
      source: 'npr',
      page: 0,
      size: 25,
    });

    chip('All stories').click();
    await settle();
    expect(params()['filter']).toBeUndefined();
    expect(params()['source']).toBe('npr');
  });

  it('restores the whole list from the URL', async () => {
    const page = await open(
      '/management/stories?filter=multi_source&q=farm&sort=sources&order=asc&from=2026-12-01&to=2026-12-02&source=npr&page=2',
      { managementNewsSources: () => of(sourcePage([newsSource({ code: 'npr', name: 'NPR' })])) },
    );
    expect(lastRequest()).toEqual({
      filter: 'multi_source',
      q: 'farm',
      sort: 'sources',
      order: 'asc',
      from: '2026-12-01T00:00:00.000Z',
      to: '2026-12-02T23:59:59.999Z',
      source: 'npr',
      page: 2,
      size: 25,
    });
    expect(field<HTMLInputElement>('sl-search').value).toBe('farm');
    expect(field<HTMLSelectElement>('sl-sort').value).toBe('sources');
    expect(field<HTMLInputElement>('sl-from').value).toBe('2026-12-01');
    expect(field<HTMLInputElement>('sl-to').value).toBe('2026-12-02');
    expect(field<HTMLSelectElement>('sl-source').value).toBe('npr');
    expect(chip('Multiple news sources').getAttribute('aria-pressed')).toBe('true');
    expect(textOf(page)).toContain('No stories match these filters.');
  });

  it('waits until typing stops before it searches', fakeAsync(() => {
    configure();
    void RouterTestingHarness.create('/management/stories').then((created) => (harness = created));
    tick();
    const input = field<HTMLInputElement>('sl-search');
    const before = api['managementStories'].calls.count();
    input.value = 'farm';
    input.dispatchEvent(new Event('input'));
    tick(299);
    expect(params()['q']).toBeUndefined();
    input.value = 'farm bill';
    input.dispatchEvent(new Event('input'));
    tick(299);
    expect(params()['q']).toBeUndefined();
    expect(api['managementStories'].calls.count()).toBe(before);
    input.value = 'farm bill';
    input.dispatchEvent(new Event('input'));
    tick(300);
    tick();
    harness.detectChanges();
    expect(params()['q']).toBe('farm bill');
    expect(api['managementStories'].calls.count()).toBe(before + 1);
    expect(lastRequest()).toEqual(jasmine.objectContaining({ q: 'farm bill', page: 0 }));
    expect(input.value).toBe('farm bill');
  }));

  it('pages on the server and says which stories it shows', async () => {
    const all = Array.from({ length: 60 }, (_, index) =>
      storyRow({ ref: `s${index + 1}`, storyId: index + 1, headline: `Story ${index + 1}` }),
    );
    const page = await open('/management/stories', {
      managementStories: (query: ManagementStoryQuery) => {
        const number = query.page ?? 0;
        return of(
          storyPage(all.slice(number * 25, number * 25 + 25), { page: number, total: 60, counts: storyCounts({ all: 60 }) }),
        );
      },
    });
    expect(textOf(page.querySelector('.sl-paging p'))).toBe('Showing 1–25 of 60');
    expect(buttonNamed(page, 'Previous')?.disabled).toBeTrue();
    buttonNamed(page, 'Next')?.click();
    await settle();
    expect(params()['page']).toBe('1');
    expect(lastRequest()).toEqual(jasmine.objectContaining({ page: 1 }));
    expect(textOf(page.querySelector('.sl-paging p'))).toBe('Showing 26–50 of 60');
    buttonNamed(page, 'Next')?.click();
    await settle();
    expect(textOf(page.querySelector('.sl-paging p'))).toBe('Showing 51–60 of 60');
    expect(buttonNamed(page, 'Next')?.disabled).toBeTrue();
    expect(headlines()[0]).toBe('Story 51');
    buttonNamed(page, 'Previous')?.click();
    await settle();
    expect(params()['page']).toBe('1');
    chip('Hidden').click();
    await settle();
    expect(params()['page']).toBeUndefined();
  });

  it('asks for the front page with the ids the home page would show', async () => {
    const stories = [1, 2, 3, 4, 5, 6, 7].map(summary);
    const ids = frontPageStoryIds(stories);
    expect(ids.length).toBeGreaterThan(0);
    await open('/management/stories', { list: () => of(stories) });
    expect(textOf(metric('On the front page'))).toBe(`On the front page ${ids.length}`);
    metric('On the front page').click();
    await settle();
    expect(params()['filter']).toBe('front_page');
    expect(lastRequest()).toEqual(jasmine.objectContaining({ filter: 'front_page', ids }));
  });

  it('turns the front page filter off when the home page selection cannot load', async () => {
    const page = await open('/management/stories', { list: () => throwError(() => httpError(500)) });
    expect(metric('On the front page').disabled).toBeTrue();
    expect(metric('On the front page').getAttribute('title')).toBe("The front page couldn't be loaded.");
    expect(textOf(metric('On the front page'))).toContain('On the front page');
    expect(textOf(metric('On the front page'))).not.toMatch(/\d/);
    expectCleanText(page);
  });

  it('shows each story as a compact row with plain counts and the public bar', async () => {
    const rows = [
      storyRow({
        ref: 's12',
        storyId: 12,
        headline: 'Senate passes the farm bill',
        articleCount: 3,
        sourceCount: 2,
        waitingCount: 2,
        possibleMistake: true,
        coverage: distribution({ left: 2, center: 1, right: 1, trackedTotal: 4, leftPct: 50, centerPct: 25, rightPct: 25 }),
      }),
      storyRow({
        ref: 'e7',
        storyId: null,
        eventId: 7,
        headline: 'House debates the budget',
        status: 'NOT_PUBLISHED',
        coverage: distribution({ untracked: 1 }),
        updatedAt: null,
      }),
    ];
    const page = await open('/management/stories?filter=published', { managementStories: () => of(storyPage(rows)) });
    const [first, second] = Array.from(page.querySelectorAll('tbody tr'));
    expect(textOf(first)).toContain('Senate passes the farm bill');
    expect(textOf(first)).toContain('3 articles');
    expect(textOf(first)).toContain('2 news sources');
    expect(textOf(first)).toContain('2 waiting');
    expect(textOf(first)).toContain('Grouping issue');
    expect(textOf(first)).toContain('Published');
    expect(textOf(first)).not.toContain('Story ID');
    expect(first.querySelector('[role="img"]')?.getAttribute('aria-label')).toBe('Left 50%, Center 25%, Right 25%');
    expect(first.querySelector('time')?.getAttribute('title')).toBeTruthy();
    expect(textOf(second)).toContain('House debates the budget');
    expect(textOf(second)).toContain('1 article');
    expect(textOf(second)).toContain('1 news source');
    expect(textOf(second)).toContain('Not on the website');
    expect(textOf(second)).toContain('Not enough data');
    expect(textOf(second)).toContain('Last update not recorded');
    expect(textOf(second)).toContain('Not reviewed');
    expect(textOf(second)).not.toContain('Story ID');
    expect(first.querySelector('a.sl-row')?.getAttribute('href')).toBe('/management/stories/s12?filter=published');
    expect(second.querySelector('a.sl-row')?.getAttribute('href')).toBe('/management/stories/e7?filter=published');
    expect(textOf(page)).not.toMatch(/\b1 (articles|news sources)\b/);
    expectCleanText(page);
  });

  it('opens a story beside the list, keeps the query, and marks the open row', async () => {
    const rows = [storyRow({ ref: 's12', storyId: 12, headline: 'Senate passes the farm bill' }), storyRow({ ref: 's13', storyId: 13, headline: 'House debates the budget' })];
    const page = await open('/management/stories?filter=published', {
      managementStories: () => of(storyPage(rows)),
      managementStory: (ref: string) => of(storyDetail({ story: rows.find((row) => row.ref === ref) ?? rows[0] })),
    });
    expect(page.querySelector('.sl-drawer.is-open')).toBeNull();
    rowLinks()[0].click();
    await settle();
    expect(TestBed.inject(Router).url).toBe('/management/stories/s12?filter=published');
    expect(api['managementStory']).toHaveBeenCalledWith('s12');
    expect(rowLinks()[0].getAttribute('aria-current')).toBe('true');
    expect(rowLinks()[1].getAttribute('aria-current')).toBeNull();
    expect(page.querySelector('.sl-drawer.is-open')).not.toBeNull();
    expect(document.body.style.overflow).toBe('hidden');
    expect(textOf(page.querySelector('app-mgmt-story-detail h2'))).toBe('Senate passes the farm bill');
    const calls = api['managementStories'].calls.count();
    await harness.navigateByUrl('/management/stories?filter=published');
    expect(page.querySelector('.sl-drawer.is-open')).toBeNull();
    expect(page.querySelector('[aria-current="true"]')).toBeNull();
    expect(api['managementStories'].calls.count()).toBe(calls);

    rowLinks()[0].click();
    await settle();
    buttonNamed(page.querySelector('.sl-drawer') as HTMLElement, 'Close')?.click();
    await settle();
    expect(page.querySelector('.sl-drawer.is-open')).toBeNull();
    expect(document.body.style.overflow).toBe('');
    expect(TestBed.inject(Router).url).toBe('/management/stories?filter=published');
  });

  it('offers to clear the filters when nothing matches, and keeps the sort', async () => {
    const page = await open('/management/stories?filter=hidden&q=farm&sort=articles&source=npr&from=2026-12-01');
    expect(textOf(page)).toContain('No stories match these filters.');
    expect(textOf(page)).not.toContain('No stories yet');
    buttonNamed(page, 'Clear filters')?.click();
    await settle();
    expect(params()).toEqual({ sort: 'articles' });
    expect(field<HTMLInputElement>('sl-search').value).toBe('');
    expect(lastRequest()).toEqual(jasmine.objectContaining({ filter: 'all', q: undefined, source: undefined, from: undefined, sort: 'articles' }));
    expect(textOf(page)).toContain('No stories yet');
  });

  it('updates rows in place when the live stream reports a change', async () => {
    const replies = new Subject<ManagementStoryPage>();
    let calls = 0;
    const page = await open('/management/stories', {
      managementStories: () => {
        calls += 1;
        return calls === 1
          ? of(storyPage([storyRow({ ref: 's1', headline: 'Alpha' }), storyRow({ ref: 's2', headline: 'Bravo' }), storyRow({ ref: 's3', headline: 'Charlie' })]))
          : replies;
      },
    });
    expect(headlines()).toEqual(['Alpha', 'Bravo', 'Charlie']);
    const alpha = rowLinks()[0];
    TestBed.inject(ManagementLiveService).publish({ kind: 'events', events: [liveEvent('s3')] });
    harness.detectChanges();
    expect(calls).toBe(2);
    expect(headlines()).toEqual(['Alpha', 'Bravo', 'Charlie']);
    expect(page.querySelector('.m-skeleton')).toBeNull();
    replies.next(
      storyPage([
        storyRow({ ref: 's3', headline: 'Charlie, updated' }),
        storyRow({ ref: 's1', headline: 'Alpha', articleCount: 2 }),
        storyRow({ ref: 's4', headline: 'Delta' }),
      ]),
    );
    harness.detectChanges();
    expect(headlines()).toEqual(['Alpha', 'Charlie, updated', 'Delta']);
    expect(rowLinks()[0]).toBe(alpha);
    expect(textOf(alpha.closest('tr'))).toContain('2 articles');
    expect(textOf(page)).toContain('New stories match these filters.');
    buttonNamed(page, 'Show the latest order')?.click();
    harness.detectChanges();
    expect(headlines()).toEqual(['Charlie, updated', 'Alpha', 'Delta']);
  });

  it('keeps the rows on screen when a refresh fails', async () => {
    let calls = 0;
    const page = await open('/management/stories', {
      managementStories: () => {
        calls += 1;
        return calls === 1 ? of(storyPage([storyRow()])) : throwError(() => httpError(503));
      },
    });
    const live = TestBed.inject(ManagementLiveService);
    live.refresh(false);
    harness.detectChanges();
    expect(headlines()).toEqual(['Senate passes the farm bill']);
    expect(live.lastRefreshFailed()).toBeTrue();
    expect(textOf(page)).not.toContain('Try again');
  });

  it('shows a plain, retryable error instead of the server message', async () => {
    let fail = true;
    const page = await open('/management/stories', {
      managementStories: () => (fail ? throwError(() => httpError(500)) : of(storyPage([storyRow()]))),
    });
    expect(textOf(page)).toContain("The stories couldn't load.");
    expect(textOf(page)).toContain('Something went wrong on the server. Try again in a moment.');
    expectCleanText(page);
    fail = false;
    buttonNamed(page, 'Try again')?.click();
    harness.detectChanges();
    expect(headlines()).toEqual(['Senate passes the farm bill']);
  });

  it('merges rows without moving the ones already on screen', () => {
    const a = storyRow({ ref: 's1', headline: 'A' });
    const b = storyRow({ ref: 's2', headline: 'B' });
    const c = storyRow({ ref: 's3', headline: 'C' });
    const d = storyRow({ ref: 's4', headline: 'D' });
    expect(mergeRows([a, b, c], [d, c, a]).map((row) => row.ref)).toEqual(['s1', 's3', 's4']);
    expect(mergeRows([], [b, a]).map((row) => row.ref)).toEqual(['s2', 's1']);
  });
});
