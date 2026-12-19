import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { Params, Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of, throwError } from 'rxjs';
import { ManagementCoverageQuery, StoryApiService } from '../../../story-api.service';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, textOf } from '../testing/dom-checks';
import { coverage, coveragePage, coverageRow, distribution, emptyPrecise, fakeApi, httpError } from '../testing/management-fixtures';
import { MANAGEMENT_LOADING_MIN_MS } from '../shared/loading-hold';
import { CoverageComponent } from './coverage.component';

const URL = '/management/political-coverage';
const ROUTES: Routes = [{ path: 'management/political-coverage', component: CoverageComponent }];

function equalPrecise() {
  const share = (lean: string, count: number, value: number | null) => ({ lean, count, share: value });
  const third = 100 / 3;
  return {
    threeRated: [share('LEFT', 1, third), share('CENTER', 1, third), share('RIGHT', 1, third)],
    fiveRated: [
      share('LEFT', 1, third),
      share('LEAN_LEFT', 0, 0),
      share('CENTER', 1, third),
      share('LEAN_RIGHT', 0, 0),
      share('RIGHT', 1, third),
    ],
    threeAll: [share('LEFT', 1, 25), share('CENTER', 1, 25), share('RIGHT', 1, 25), share('UNRATED', 1, 25)],
    fiveAll: [],
  };
}

describe('CoverageComponent', () => {
  let harness: RouterTestingHarness;
  let api: Record<string, jasmine.Spy>;

  function configure(overrides: Record<string, unknown> = {}): void {
    api = fakeApi(overrides);
    TestBed.configureTestingModule({
      providers: [provideRouter(ROUTES), ManagementLiveService, { provide: StoryApiService, useValue: api }, { provide: MANAGEMENT_LOADING_MIN_MS, useValue: 0 }],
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
    return TestBed.inject(Router).parseUrl(TestBed.inject(Router).url).queryParams;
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

  it('reads plainly on a fresh database and keeps the method in one place', async () => {
    const page = await open();
    expect(textOf(page.querySelector('h1'))).toBe('Political coverage');
    expect(textOf(page)).toContain('No published stories yet');
    expect(textOf(page)).toContain('How coverage is calculated');
    expect(textOf(page)).toContain('An even mix is not evidence of neutrality');
    expect(page.querySelectorAll('.cv-table').length).toBe(0);
    expect(lastRequest()).toEqual(jasmine.objectContaining({ view: 'by_article', base: 'rated', filter: 'all', page: 0, size: 25 }));
    expectCleanText(page, { noPercent: true });
  });

  it('shows equal shares as equal and names the denominator', async () => {
    const precise = equalPrecise();
    const site = coverage({
      articles: 4,
      ratedArticles: 3,
      unratedArticles: 1,
      sources: 4,
      ratedSources: 3,
      unratedSources: 1,
      state: 'COMPARABLE',
      threeWay: distribution({ left: 1, center: 1, right: 1, untracked: 1, trackedTotal: 3, leftPct: 33, centerPct: 33, rightPct: 34 }),
      precise,
      preciseBySource: precise,
    });
    const page = await open(URL, {
      managementCoverage: () =>
        of(
          coveragePage([coverageRow({ coverage: site, categories: 3, completeness: 75, topSource: 'Reuters' })], {
            site,
            total: 1,
            census: {
              stories: 1,
              articles: 4,
              sources: 4,
              ratedArticles: 3,
              unratedArticles: 1,
              ratedSources: 3,
              unratedSources: 1,
              completeness: 75,
              method: 'precise-v1',
            },
            byStory: emptyPrecise(),
          }),
        ),
    });
    const text = textOf(page);
    expect(text).toContain('33.3%');
    expect(text).not.toContain('34%');
    expect(text).toContain('Percent of articles from rated sources');
    expect(text).toContain('4');
    expect(text).toContain('75%');
    expectCleanText(page);
  });

  it('says not enough data when nothing is rated', async () => {
    const page = await open(URL, {
      managementCoverage: () => of(coveragePage([coverageRow()], { total: 1, site: coverage({ articles: 2, unratedArticles: 2 }) })),
    });
    expect(textOf(page)).toContain('Not enough data');
    expect(textOf(page)).not.toMatch(/\d\s?%/);
  });

  it('puts the view, denominator, filter, and page in the URL', async () => {
    const rows = Array.from({ length: 30 }, (_, index) => coverageRow({ ref: `s${index + 1}`, headline: `Story ${index + 1}` }));
    await open(URL, {
      managementCoverage: (query: ManagementCoverageQuery) => {
        const number = query.page ?? 0;
        return of(coveragePage(rows.slice(number * 25, number * 25 + 25), { page: number, total: 30 }));
      },
    });
    button('By story').click();
    await settle();
    expect(params()['view']).toBe('by_story');
    expect(lastRequest().view).toBe('by_story');
    button('Next').click();
    await settle();
    expect(params()['page']).toBe('1');
    expect(textOf(root())).toContain('Showing 26–30 of 30');
  });

  it('keeps the request when a refresh fails', async () => {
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
    expect(textOf(page)).toContain('Senate passes the farm bill');
    expect(live.lastRefreshFailed()).toBeTrue();
    expect(textOf(page)).not.toContain('Try again');
  });

  it('waits until typing stops before it searches', fakeAsync(() => {
    configure();
    void RouterTestingHarness.create(URL + '?filter=comparable').then((created) => (harness = created));
    tick();
    const input = root().querySelector('#cv-search') as HTMLInputElement;
    const before = api['managementCoverage'].calls.count();
    input.value = 'farm';
    input.dispatchEvent(new Event('input'));
    tick(299);
    expect(params()['q']).toBeUndefined();
    tick(1);
    tick();
    harness.detectChanges();
    expect(params()['q']).toBe('farm');
    expect(api['managementCoverage'].calls.count()).toBe(before + 1);
  }));

  it('shows a retryable error instead of the server message', async () => {
    const page = await open(URL, { managementCoverage: () => throwError(() => httpError(500)) });
    expect(textOf(page)).toContain("Political coverage couldn't load.");
    expect(textOf(page)).not.toContain('Internal Server Error');
    expectCleanText(page);
  });
});
