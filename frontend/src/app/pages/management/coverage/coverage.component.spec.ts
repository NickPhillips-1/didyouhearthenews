import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { Params, Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Subject, of, throwError } from 'rxjs';
import { ManagementCoverage, ManagementCoveragePage, ManagementCoverageRow } from '../../../models';
import { ManagementCoverageQuery, StoryApiService } from '../../../story-api.service';
import { COVERAGE_UPDATES, NO_RATINGS_MESSAGE, ONE_RATED_SOURCE_MESSAGE } from '../shared/copy';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, linkNamed, textOf } from '../testing/dom-checks';
import { NOW, coverage, coveragePage, coverageRow, distribution, fakeApi, httpError, ratedCoverage } from '../testing/management-fixtures';
import { CoverageComponent } from './coverage.component';

const URL = '/management/political-coverage';
const ROUTES: Routes = [{ path: 'management/political-coverage', component: CoverageComponent }];

/** Six articles from four news sources: three from NPR, so the two views give different numbers. */
function sixArticles(): ManagementCoverage {
  return coverage({
    threeWay: distribution({ left: 3, center: 1, right: 1, untracked: 1, trackedTotal: 5, leftPct: 60, centerPct: 20, rightPct: 20 }),
    fiveWay: [
      { lean: 'LEFT', count: 0, pct: 0, sources: [] },
      { lean: 'LEAN_LEFT', count: 3, pct: 60, sources: ['NPR'] },
      { lean: 'CENTER', count: 1, pct: 20, sources: ['Reuters'] },
      { lean: 'LEAN_RIGHT', count: 0, pct: 0, sources: [] },
      { lean: 'RIGHT', count: 1, pct: 20, sources: ['Fox News'] },
    ],
    threeWayBySource: distribution({ left: 1, center: 1, right: 1, untracked: 1, trackedTotal: 3, leftPct: 33, centerPct: 33, rightPct: 34 }),
    fiveWayBySource: [
      { lean: 'LEFT', count: 0, pct: 0, sources: [] },
      { lean: 'LEAN_LEFT', count: 1, pct: 33, sources: ['NPR'] },
      { lean: 'CENTER', count: 1, pct: 33, sources: ['Reuters'] },
      { lean: 'LEAN_RIGHT', count: 0, pct: 0, sources: [] },
      { lean: 'RIGHT', count: 1, pct: 34, sources: ['Fox News'] },
    ],
    articles: 6,
    ratedArticles: 5,
    unratedArticles: 1,
    sources: 4,
    ratedSources: 3,
    unratedSources: 1,
    unratedSourceNames: ['WESA'],
    state: 'COMPARABLE',
  });
}

function rowsOf(count: number, total = count): ManagementCoverageRow[] {
  return Array.from({ length: Math.min(count, total) }, (_, index) =>
    coverageRow({ ref: `s${index + 1}`, storyId: index + 1, headline: `Story ${index + 1}`, coverage: ratedCoverage() }),
  );
}

describe('CoverageComponent', () => {
  let harness: RouterTestingHarness;
  let api: Record<string, jasmine.Spy>;

  function configure(overrides: Record<string, unknown> = {}): void {
    api = fakeApi(overrides);
    TestBed.configureTestingModule({
      providers: [provideRouter(ROUTES), ManagementLiveService, { provide: StoryApiService, useValue: api }],
    });
  }

  async function open(url = URL, overrides: Record<string, unknown> = {}): Promise<HTMLElement> {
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

  function lastRequest(): ManagementCoverageQuery {
    return api['managementCoverage'].calls.mostRecent().args[0] as ManagementCoverageQuery;
  }

  function button(name: string): HTMLButtonElement {
    const found = buttonNamed(root(), name);
    if (!found) {
      throw new Error(`no button ${name}`);
    }
    return found;
  }

  function rows(): HTMLElement[] {
    return Array.from(root().querySelectorAll<HTMLElement>('.cv-row'));
  }

  function headlines(): string[] {
    return rows().map((row) => textOf(row.querySelector('.cv-headline')));
  }

  function legend(element: Element): string[] {
    return Array.from(element.querySelectorAll('.cov-legend li')).map((item) => textOf(item));
  }

  function how(element: Element): string[] {
    return Array.from(element.querySelectorAll('.cv-how li')).map((item) => textOf(item));
  }

  function one(value: ManagementCoverage, partial: Partial<ManagementCoverageRow> = {}): Record<string, unknown> {
    return { managementCoverage: () => of(coveragePage([coverageRow({ ref: 's7', storyId: 7, coverage: value, ...partial })])) };
  }

  it('reads plainly on a fresh database', async () => {
    const page = await open();
    expect(textOf(page.querySelector('h1'))).toBe('Political coverage');
    expect(textOf(page.querySelector('.mgmt-page-header p'))).toBe(
      'See which political perspectives are represented across the news sources covering each story.',
    );
    const text = textOf(page);
    expect(text).toContain('No published stories yet');
    expect(text).toContain('Political coverage appears here once stories are on the website.');
    expect(text).toContain('By article: Counts every article. A news source with three articles counts three times.');
    expect(text).toContain('By unique news source: Counts each news source once, however many articles it published.');
    expect(text).toContain(COVERAGE_UPDATES);
    expect(text).toContain('Left combines Left and Lean left. Right combines Lean right and Right.');
    expect(text).toContain('A political leaning belongs to the news source, not to the article.');
    expect(button('By article').getAttribute('aria-pressed')).toBe('true');
    expect(button('By unique news source').getAttribute('aria-pressed')).toBe('false');
    expect(buttonNamed(page, 'Show five categories')).not.toBeNull();
    expect(page.querySelector('.m-skeleton')).toBeNull();
    expect(page.querySelector('.cv-paging')).toBeNull();
    expect(page.querySelectorAll('h1').length).toBe(1);
    expect(lastRequest()).toEqual({ view: 'by_article', filter: 'all', q: undefined, sort: 'updated', page: 0, size: 25 });
    expectCleanText(page, { noPercent: true });
  });

  it('shows the whole website first, then each story with its own facts and news sources', async () => {
    const site = coverage({
      threeWay: distribution({ left: 5, center: 2, right: 2, untracked: 3, trackedTotal: 9, leftPct: 56, centerPct: 22, rightPct: 22 }),
      articles: 12,
      ratedArticles: 9,
      unratedArticles: 3,
      sources: 6,
      ratedSources: 4,
      unratedSources: 2,
      unratedSourceNames: ['WESA', 'NASA'],
      state: 'COMPARABLE',
    });
    const page = await open(URL, {
      managementCoverage: () =>
        of(coveragePage([coverageRow({ ref: 's7', storyId: 7, headline: 'Senate passes the farm bill', coverage: ratedCoverage() })], { site })),
    });
    const titles = Array.from(page.querySelectorAll('h2')).map((heading) => textOf(heading));
    expect(titles).toEqual(['All published stories', 'Each story']);
    const siteSection = page.querySelector('section[aria-labelledby="cv-site-title"]') as HTMLElement;
    expect(textOf(siteSection.querySelector('.cv-facts'))).toBe('12 published articles 6 news sources 9 rated articles 3 unrated articles');
    expect(siteSection.querySelector('[role="img"]')?.getAttribute('aria-label')).toBe('Political coverage: Left 56%, Center 22%, Right 22%');
    expect(textOf(siteSection)).toContain('Unrated news sources: WESA, NASA');

    const [row] = rows();
    expect(linkNamed(row, 'Senate passes the farm bill')?.getAttribute('href')).toBe('/management/stories/s7');
    expect(textOf(row.querySelector('.cv-facts'))).toContain('5 articles 5 news sources 4 rated articles 1 unrated article Updated');
    expect(row.querySelector('.cv-facts time')?.getAttribute('title')).toBeTruthy();
    expect(legend(row)).toEqual([
      'Left 50% 2 articles The Nation and NPR',
      'Center 25% 1 article Reuters',
      'Right 25% 1 article Fox News',
    ]);
    expect(textOf(row)).toContain('Unrated news sources: WESA');
    expect(textOf(page.querySelector('.cv-paging p'))).toBe('Showing 1 of 1');
    expectCleanText(page);
  });

  it('prints only the percents the API sent, never ones worked out from counts', async () => {
    const page = await open(
      URL,
      one(
        coverage({
          threeWay: distribution({ left: 1, center: 1, right: 1, trackedTotal: 3, leftPct: 34, centerPct: 33, rightPct: 33 }),
          fiveWay: [
            { lean: 'LEFT', count: 0, pct: 0, sources: [] },
            { lean: 'LEAN_LEFT', count: 1, pct: 34, sources: ['NPR'] },
            { lean: 'CENTER', count: 1, pct: 33, sources: ['Reuters'] },
            { lean: 'LEAN_RIGHT', count: 1, pct: 33, sources: ['The Dispatch'] },
            { lean: 'RIGHT', count: 0, pct: 0, sources: [] },
          ],
          articles: 3,
          ratedArticles: 3,
          sources: 3,
          ratedSources: 3,
          state: 'COMPARABLE',
        }),
      ),
    );
    const [row] = rows();
    expect(legend(row)).toEqual(['Left 34% 1 article NPR', 'Center 33% 1 article Reuters', 'Right 33% 1 article The Dispatch']);
    expect(how(row)).toContain('Left 34%: 1 of 3 rated articles (NPR).');
    expect(how(row)).toContain('Center 33%: 1 of 3 rated articles (Reuters).');
    expect(how(row)).toContain('Right 33%: 1 of 3 rated articles (The Dispatch).');
    expect(textOf(page)).not.toMatch(/33\.3|66\.7/);
    expectCleanText(page);
  });

  it('shows a category with no articles as 0%', async () => {
    await open(
      URL,
      one(
        coverage({
          threeWay: distribution({ left: 2, center: 1, right: 0, trackedTotal: 3, leftPct: 67, centerPct: 33, rightPct: 0 }),
          articles: 3,
          ratedArticles: 3,
          sources: 2,
          ratedSources: 2,
          state: 'COMPARABLE',
        }),
      ),
    );
    const [row] = rows();
    expect(legend(row)).toContain('Right 0% 0 articles');
    expect(how(row)).toContain('Right 0%: 0 of 3 rated articles.');
  });

  it('explains how the numbers were reached with the row’s own numbers', async () => {
    await open(URL, one(ratedCoverage()));
    const [row] = rows();
    const details = row.querySelector('details') as HTMLDetailsElement;
    expect(textOf(details.querySelector('summary'))).toBe('How is this calculated?');
    expect(details.open).toBeFalse();
    expect(how(row)).toEqual([
      '5 articles from 5 news sources.',
      '4 articles come from a rated news source.',
      '1 article is unrated, so it is left out of the percentages.',
      'Left 50%: 2 of 4 rated articles (The Nation, NPR).',
      'Center 25%: 1 of 4 rated articles (Reuters).',
      'Right 25%: 1 of 4 rated articles (Fox News).',
      'Left includes Lean left. Right includes Lean right.',
      'Percentages are rounded to whole numbers so they add up to 100.',
    ]);
  });

  it('shows three categories by default and five when asked, without asking the server again', async () => {
    const page = await open(URL, one(ratedCoverage()));
    const calls = api['managementCoverage'].calls.count();
    expect(legend(rows()[0]).length).toBe(3);
    button('Show five categories').click();
    await settle();
    expect(params()['breakdown']).toBe('five');
    expect(api['managementCoverage'].calls.count()).toBe(calls);
    expect(legend(rows()[0])).toEqual([
      'Left 25% 1 article The Nation',
      'Lean left 25% 1 article NPR',
      'Center 25% 1 article Reuters',
      'Lean right 0% 0 articles',
      'Right 25% 1 article Fox News',
    ]);
    expect(how(rows()[0])).toEqual([
      '5 articles from 5 news sources.',
      '4 articles come from a rated news source.',
      '1 article is unrated, so it is left out of the percentages.',
      'Left 25%: 1 of 4 rated articles (The Nation).',
      'Lean left 25%: 1 of 4 rated articles (NPR).',
      'Center 25%: 1 of 4 rated articles (Reuters).',
      'Lean right 0%: 0 of 4 rated articles.',
      'Right 25%: 1 of 4 rated articles (Fox News).',
      'In three categories, Left and Lean left make up Left, and Lean right and Right make up Right.',
      'Percentages are rounded to whole numbers so they add up to 100.',
    ]);
    expect(textOf(page)).not.toContain('Left combines Left and Lean left.');
    button('Show three categories').click();
    await settle();
    expect(params()['breakdown']).toBeUndefined();
    expect(legend(rows()[0]).length).toBe(3);
  });

  it('counts each news source once in the by-source view and says so', async () => {
    const page = await open(URL, one(sixArticles()));
    const [before] = rows();
    expect(legend(before)).toEqual(['Left 60% 3 articles NPR', 'Center 20% 1 article Reuters', 'Right 20% 1 article Fox News']);
    expect(textOf(page.querySelector('.cv-explain'))).toBe('By article: Counts every article. A news source with three articles counts three times.');

    button('By unique news source').click();
    await settle();
    expect(params()['view']).toBe('by_source');
    expect(lastRequest()).toEqual({ view: 'by_source', filter: 'all', q: undefined, sort: 'updated', page: 0, size: 25 });
    expect(button('By unique news source').getAttribute('aria-pressed')).toBe('true');
    expect(textOf(page.querySelector('.cv-explain'))).toBe(
      'By unique news source: Counts each news source once, however many articles it published.',
    );
    expect(textOf(page.querySelector('.cv-explain-other'))).toBe(
      'By article: Counts every article. A news source with three articles counts three times.',
    );
    const [row] = rows();
    expect(textOf(row.querySelector('.cv-facts'))).toContain('6 articles 4 news sources 3 rated news sources 1 unrated news source');
    expect(legend(row)).toEqual(['Left 33% 1 news source NPR', 'Center 33% 1 news source Reuters', 'Right 34% 1 news source Fox News']);
    expect(how(row)).toEqual([
      '6 articles from 4 news sources.',
      'Each news source is counted once, using the rating of its first article in the story.',
      '3 news sources are rated.',
      '1 news source is unrated, so it is left out of the percentages.',
      'Left 33%: 1 of 3 rated news sources (NPR).',
      'Center 33%: 1 of 3 rated news sources (Reuters).',
      'Right 34%: 1 of 3 rated news sources (Fox News).',
      'Left includes Lean left. Right includes Lean right.',
      'Percentages are rounded to whole numbers so they add up to 100.',
    ]);
    expectCleanText(page);
  });

  it('says plainly when nothing is rated and never prints a percent of nothing', async () => {
    const page = await open(
      URL,
      one(coverage({ articles: 2, unratedArticles: 2, sources: 2, unratedSources: 2, unratedSourceNames: ['WESA', 'NASA'] })),
    );
    const [row] = rows();
    expect(textOf(row)).toContain(NO_RATINGS_MESSAGE);
    expect(row.querySelector('.cov-bar')).toBeNull();
    expect(how(row)).toEqual([
      '2 articles from 2 news sources.',
      'No article comes from a rated news source.',
      '2 articles are unrated, so they are left out of the percentages.',
      NO_RATINGS_MESSAGE,
    ]);
    expect(textOf(row)).toContain('Unrated news sources: WESA, NASA');
    expectCleanText(page, { noPercent: true });
  });

  it('says when only one rated news source covers the story', async () => {
    await open(
      URL,
      one(
        coverage({
          threeWay: distribution({ center: 2, untracked: 1, trackedTotal: 2, centerPct: 100 }),
          fiveWay: [
            { lean: 'LEFT', count: 0, pct: 0, sources: [] },
            { lean: 'LEAN_LEFT', count: 0, pct: 0, sources: [] },
            { lean: 'CENTER', count: 2, pct: 100, sources: ['Reuters'] },
            { lean: 'LEAN_RIGHT', count: 0, pct: 0, sources: [] },
            { lean: 'RIGHT', count: 0, pct: 0, sources: [] },
          ],
          threeWayBySource: distribution({ center: 1, untracked: 1, trackedTotal: 1, centerPct: 100 }),
          articles: 3,
          ratedArticles: 2,
          unratedArticles: 1,
          sources: 2,
          ratedSources: 1,
          unratedSources: 1,
          unratedSourceNames: ['WESA'],
          state: 'ONE_RATED_SOURCE',
        }),
      ),
    );
    const [row] = rows();
    expect(textOf(row.querySelector('.cv-row-coverage'))).toContain(ONE_RATED_SOURCE_MESSAGE);
    expect(how(row)).toContain('Center 100%: 2 of 2 rated articles (Reuters).');
    expect(how(row)[how(row).length - 1]).toBe(ONE_RATED_SOURCE_MESSAGE);
  });

  it('puts the view, filter, sort, and page in the URL and the request', async () => {
    const all = rowsOf(60);
    await open(URL, {
      managementCoverage: (query: ManagementCoverageQuery) => {
        const number = query.page ?? 0;
        return of(coveragePage(all.slice(number * 25, number * 25 + 25), { page: number, total: 60 }));
      },
    });
    expect(textOf(root().querySelector('.cv-paging p'))).toBe('Showing 1–25 of 60');
    expect(button('Previous').disabled).toBeTrue();
    button('Next').click();
    await settle();
    expect(params()['page']).toBe('1');
    expect(lastRequest()).toEqual(jasmine.objectContaining({ page: 1, size: 25 }));
    expect(textOf(root().querySelector('.cv-paging p'))).toBe('Showing 26–50 of 60');

    button('One rated news source').click();
    await settle();
    expect(params()['filter']).toBe('one_rated_source');
    expect(params()['page']).toBeUndefined();
    expect(button('One rated news source').getAttribute('aria-pressed')).toBe('true');
    expect(button('All stories').getAttribute('aria-pressed')).toBe('false');

    const sort = root().querySelector('#cv-sort') as HTMLSelectElement;
    expect(textOf(root().querySelector('label[for="cv-sort"]'))).toBe('Sort by');
    expect(Array.from(sort.options).map((option) => option.text)).toEqual(['Last updated', 'Most articles', 'Most news sources', 'Most unrated']);
    sort.value = 'unrated';
    sort.dispatchEvent(new Event('change'));
    await settle();
    expect(params()['sort']).toBe('unrated');

    button('By unique news source').click();
    await settle();
    expect(lastRequest()).toEqual({ view: 'by_source', filter: 'one_rated_source', q: undefined, sort: 'unrated', page: 0, size: 25 });

    button('All stories').click();
    await settle();
    expect(params()).toEqual({ sort: 'unrated', view: 'by_source' });
  });

  it('restores the whole page from the URL', async () => {
    const page = await open(`${URL}?view=by_source&breakdown=five&filter=has_unrated&q=farm&sort=articles&page=2`);
    expect(lastRequest()).toEqual({ view: 'by_source', filter: 'has_unrated', q: 'farm', sort: 'articles', page: 2, size: 25 });
    expect((page.querySelector('#cv-search') as HTMLInputElement).value).toBe('farm');
    expect((page.querySelector('#cv-sort') as HTMLSelectElement).value).toBe('articles');
    expect(button('Has unrated news sources').getAttribute('aria-pressed')).toBe('true');
    expect(button('By unique news source').getAttribute('aria-pressed')).toBe('true');
    expect(buttonNamed(page, 'Show three categories')).not.toBeNull();
    expect(textOf(page)).toContain('No stories match these filters.');
  });

  it('waits until typing stops before it searches', fakeAsync(() => {
    configure();
    void RouterTestingHarness.create(URL + '?filter=comparable').then((created) => (harness = created));
    tick();
    const input = root().querySelector('#cv-search') as HTMLInputElement;
    expect(textOf(root().querySelector('label[for="cv-search"]'))).toBe('Search stories');
    const before = api['managementCoverage'].calls.count();
    input.value = 'farm';
    input.dispatchEvent(new Event('input'));
    tick(299);
    input.value = 'farm bill';
    input.dispatchEvent(new Event('input'));
    tick(299);
    expect(params()['q']).toBeUndefined();
    expect(api['managementCoverage'].calls.count()).toBe(before);
    tick(1);
    tick();
    harness.detectChanges();
    expect(params()['q']).toBe('farm bill');
    expect(api['managementCoverage'].calls.count()).toBe(before + 1);
    expect(lastRequest()).toEqual(jasmine.objectContaining({ q: 'farm bill', filter: 'comparable', page: 0 }));
    expect(input.value).toBe('farm bill');
  }));

  it('offers to clear the filters when nothing matches, and keeps how the page is read', async () => {
    const page = await open(`${URL}?filter=no_ratings&q=farm&view=by_source&breakdown=five&sort=articles`);
    expect(textOf(page)).toContain('No stories match these filters.');
    expect(textOf(page)).not.toContain('No published stories yet');
    button('Clear filters').click();
    await settle();
    expect(params()).toEqual({ view: 'by_source', breakdown: 'five', sort: 'articles' });
    expect(lastRequest()).toEqual({ view: 'by_source', filter: 'all', q: undefined, sort: 'articles', page: 0, size: 25 });
    expect(textOf(page)).toContain('No published stories yet');
  });

  it('updates rows in place when the live stream reports a change', async () => {
    const replies = new Subject<ManagementCoveragePage>();
    let calls = 0;
    const page = await open(URL, {
      managementCoverage: () => {
        calls += 1;
        return calls === 1
          ? of(coveragePage(['Alpha', 'Bravo', 'Charlie'].map((headline, index) => coverageRow({ ref: `s${index + 1}`, headline }))))
          : replies;
      },
    });
    expect(headlines()).toEqual(['Alpha', 'Bravo', 'Charlie']);
    const alpha = rows()[0];
    const first = lastRequest();
    TestBed.inject(ManagementLiveService).publish({
      kind: 'events',
      events: [{ seq: 1, type: 'COVERAGE_UPDATED', category: 'COVERAGE', at: NOW, storyRef: 's3', articleId: null, sourceCode: null }],
    });
    harness.detectChanges();
    expect(calls).toBe(2);
    expect(lastRequest()).toEqual(first);
    expect(headlines()).toEqual(['Alpha', 'Bravo', 'Charlie']);
    expect(page.querySelector('.m-skeleton')).toBeNull();
    replies.next(
      coveragePage([
        coverageRow({ ref: 's3', headline: 'Charlie, updated' }),
        coverageRow({ ref: 's1', headline: 'Alpha', coverage: ratedCoverage() }),
        coverageRow({ ref: 's4', headline: 'Delta' }),
      ]),
    );
    harness.detectChanges();
    expect(headlines()).toEqual(['Alpha', 'Charlie, updated', 'Delta']);
    expect(rows()[0]).toBe(alpha);
    expect(textOf(alpha)).toContain('5 articles');
    expect(TestBed.inject(ManagementLiveService).lastUpdated()).not.toBeNull();
  });

  it('keeps the rows on screen when a refresh fails', async () => {
    let calls = 0;
    const page = await open(URL, {
      managementCoverage: () => {
        calls += 1;
        return calls === 1 ? of(coveragePage([coverageRow()])) : throwError(() => httpError(503));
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
    const page = await open(URL, {
      managementCoverage: () => (fail ? throwError(() => httpError(500)) : of(coveragePage([coverageRow()]))),
    });
    expect(textOf(page)).toContain("Political coverage couldn't load.");
    expect(textOf(page)).toContain('Something went wrong on the server. Try again in a moment.');
    expectCleanText(page);
    fail = false;
    button('Try again').click();
    harness.detectChanges();
    expect(headlines()).toEqual(['Senate passes the farm bill']);
  });

  it('writes honest words when the API leaves things out', async () => {
    const page = await open(URL, {
      managementCoverage: () =>
        of(
          coveragePage(
            [
              coverageRow({ ref: 'e9', storyId: null, headline: '  ', updatedAt: null, coverage: coverage() }),
              coverageRow({
                ref: 's10',
                headline: 'House debates the budget',
                updatedAt: null,
                coverage: coverage({ articles: 1, unratedArticles: 1, sources: 1, unratedSources: 1, unratedSourceNames: [' '] }),
              }),
            ],
            { site: coverage() },
          ),
        ),
    });
    const [sparse, unrated] = rows();
    expect(textOf(sparse)).toContain('Untitled story');
    expect(textOf(sparse)).toContain('Last update not recorded');
    expect(textOf(sparse)).toContain('No article of this story is on the website.');
    expect(how(sparse)).toEqual(['No article of this story is on the website, so there is nothing to count.']);
    expect(textOf(unrated)).not.toContain('Unrated news sources:');
    expect(textOf(page.querySelector('section[aria-labelledby="cv-site-title"]'))).toContain('No articles are on the website yet.');
    expect(textOf(page)).not.toMatch(/\b1 (articles|news sources)\b/);
    expectCleanText(page, { noPercent: true });
  });
});
