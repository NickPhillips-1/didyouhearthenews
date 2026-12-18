import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { ManagementDashboard } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { MORE_REVIEWS_NEEDED, NO_RATINGS_MESSAGE } from '../shared/copy';
import { ManagementLiveService } from '../shell/management-live.service';
import { expectCleanText, linkNamed, textOf } from '../testing/dom-checks';
import {
  activityItem,
  emptyDashboard,
  estimate,
  fakeApi,
  grouping,
  httpError,
  metric,
  ratedCoverage,
  site,
} from '../testing/management-fixtures';
import { OverviewComponent } from './overview.component';

describe('OverviewComponent', () => {
  let fixture: ComponentFixture<OverviewComponent>;
  let api: Record<string, jasmine.Spy>;

  function setup(overrides: Record<string, unknown> = {}): HTMLElement {
    api = fakeApi(overrides);
    TestBed.configureTestingModule({
      imports: [OverviewComponent],
      providers: [provideRouter([]), ManagementLiveService, { provide: StoryApiService, useValue: api }],
    });
    fixture = TestBed.createComponent(OverviewComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function dashboard(value: ManagementDashboard): Record<string, unknown> {
    return { managementDashboard: () => of(value) };
  }

  it('reads plainly on a fresh database', () => {
    const root = setup();
    expect(textOf(root.querySelector('h1'))).toBe('Overview');
    expect(textOf(root.querySelector('.mgmt-page-header p'))).toBe("See what's on the website and what needs your attention.");
    const text = textOf(root);
    expect(text).toContain("What's on the website?");
    expect(text).toContain('Everything is working normally.');
    expect(text).toContain(NO_RATINGS_MESSAGE);
    expect(text).toContain(MORE_REVIEWS_NEEDED);
    expect(text).toContain('0 reviews completed · 30 needed');
    expect(text).toContain('Nothing has happened yet.');
    expect(linkNamed(root, 'Review articles')?.getAttribute('href')).toBe('/management/needs-review?category=daily');
    expectCleanText(root, { noPercent: true });
  });

  it('keeps every count as its own fact with the right plural', () => {
    const root = setup(
      dashboard(
        emptyDashboard({
          site: site({
            publishedStories: 1,
            publishedArticles: 1,
            articlesCollected: 3041,
            articlesCollectedLast24h: 1,
            articlesGrouped: 343,
            articlesWaitingForReview: 122,
            articlesLeftOut: 2576,
            singleArticleStories: 1,
            newsSources: 42,
            approvedNewsSources: 37,
            activeNewsSources: 30,
          }),
        }),
      ),
    );
    const metrics = Array.from(root.querySelectorAll('.ov-metric')).map((item) => textOf(item));
    expect(metrics).toContain('Published stories 1 0 on the front page');
    expect(metrics).toContain('Published articles 1 In 1 published story');
    expect(metrics).toContain('Articles collected 3,041 1 in the last 24 hours');
    expect(metrics).toContain('Articles waiting for review 122');
    expect(metrics).toContain('Active news sources 30 37 approved of 42 news sources');
    const funnel = Array.from(root.querySelectorAll('.ov-funnel ol li')).map((item) => textOf(item));
    expect(funnel).toEqual([
      'Collected 3,041 articles',
      'Grouped into stories 343 articles',
      'Waiting for review 122 articles',
      'Left out 2,576 articles',
      'On the website 1 article',
    ]);
    expect(textOf(root)).toContain('1 story with one article');
    expect(textOf(root)).not.toMatch(/\b1 (articles|stories|news sources)\b/);
    expectCleanText(root, { noPercent: true });
  });

  it('opens the filtered page from each metric', () => {
    const root = setup();
    const waiting = Array.from(root.querySelectorAll('a.ov-metric')).find((link) => textOf(link).startsWith('Articles waiting'));
    expect(waiting?.getAttribute('href')).toBe('/management/needs-review?category=MAY_BELONG_TOGETHER');
    const multi = Array.from(root.querySelectorAll('a.ov-metric')).find((link) => textOf(link).startsWith('Stories with multiple'));
    expect(multi?.getAttribute('href')).toBe('/management/stories?filter=multi_source');
  });

  it('explains each issue: what happened, why it matters, how many, and what to do', () => {
    const root = setup(
      dashboard(
        emptyDashboard({
          attention: [
            { code: 'ARTICLES_WAITING', severity: 'INFO', count: 1, since: null, exampleRefs: [], target: 'NEEDS_REVIEW', targetFilter: 'MAY_BELONG_TOGETHER' },
            { code: 'COLLECTION_FAILING', severity: 'CRITICAL', count: 2, since: '2026-12-17T18:00:00Z', exampleRefs: ['washington-post'], target: 'SYSTEM_HEALTH', targetFilter: null },
          ],
        }),
      ),
    );
    const issues = Array.from(root.querySelectorAll('.ov-issue'));
    expect(issues.length).toBe(2);
    expect(textOf(issues[0])).toContain('Needs attention now');
    expect(textOf(issues[0])).toContain('Article collection is failing for 2 news sources.');
    expect(textOf(issues[0])).toContain("New articles from them aren't arriving.");
    expect(textOf(issues[1])).toContain('1 article is waiting for review.');
    expect(linkNamed(issues[1] as HTMLElement, 'Review articles')?.getAttribute('href')).toBe('/management/needs-review?category=MAY_BELONG_TOGETHER');
    expect(textOf(root)).not.toContain('Everything is working normally.');
    expectCleanText(root);
  });

  it('shows accuracy only when there are enough reviews, never a percent of nothing', () => {
    const root = setup(
      dashboard(
        emptyDashboard({
          coverage: ratedCoverage(),
          grouping: grouping({
            status: 'NORMAL',
            completedReviews: 64,
            precision: estimate({ numerator: 60, denominator: 64, value: 0.94, low: 0.85, high: 0.98, enoughData: true }),
            recall: estimate({ numerator: 30, denominator: 40, value: 0.75, low: 0.6, high: 0.86, enoughData: true }),
            f1: estimate({ numerator: 0, denominator: 64, value: 0.83, enoughData: true }),
            metrics: [
              metric('single_article_share', { current: 0.99, currentNumerator: 338, currentSample: 340, baseline: 0.98, baselineSample: 300, change: 0.01, direction: 'UP' }),
              metric('average_story_size', { unit: 'ARTICLES', current: 1.01, currentSample: 340, baseline: null }),
              metric('stories_corrected', { current: null, currentSample: 0, baseline: null }),
            ],
          }),
        }),
      ),
    );
    const text = textOf(root);
    expect(text).toContain('Working normally');
    expect(text).toContain('Correctly grouped articles 94%');
    expect(text).toContain('95% range 85% to 98%');
    expect(text).toContain('Based on 64 reviews');
    expect(text).not.toContain(MORE_REVIEWS_NEEDED);
    expect(text).toContain('Stories with only one article 99% 338 of 340 stories Before: 98% · +1 point (up)');
    expect(text).toContain('Average articles per story 1 article');
    expect(text).toContain('Stories I corrected No data yet');
    expectCleanText(root);
  });

  it('writes recent activity in sentences with a link to the story', () => {
    const root = setup(
      dashboard(
        emptyDashboard({
          recent: [
            activityItem({ id: 'a1', type: 'ARTICLE_JOINED', sourceName: 'Reuters', storyRef: 's9' }),
            activityItem({ id: 'a2', type: 'ARTICLE_APPROVED', automatic: false, actor: 'admin@example.test' }),
          ],
        }),
      ),
    );
    const events = Array.from(root.querySelectorAll('.ov-event')).map((item) => textOf(item));
    expect(events[0]).toContain('A new article from Reuters was added to an existing story.');
    expect(events[0]).toContain('Automatic');
    expect(events[1]).toContain('admin@example.test approved an article for a story.');
    expect(events[1]).toContain('Manual');
    expect(linkNamed(root, 'Open story')?.getAttribute('href')).toBe('/management/stories/s9');
  });

  it('refreshes in place when the live stream reports a change', () => {
    const replies = new Subject<ManagementDashboard>();
    let calls = 0;
    const root = setup({
      managementDashboard: () => {
        calls += 1;
        return calls === 1 ? of(emptyDashboard({ site: site({ publishedStories: 4 }) })) : replies;
      },
    });
    expect(textOf(root.querySelector('.ov-metric'))).toContain('Published stories 4');
    TestBed.inject(ManagementLiveService).publish({ kind: 'events', events: [] });
    fixture.detectChanges();
    expect(calls).toBe(2);
    expect(textOf(root.querySelector('.ov-metric'))).toContain('Published stories 4');
    expect(root.querySelector('.m-skeleton')).toBeNull();
    replies.next(emptyDashboard({ site: site({ publishedStories: 5 }) }));
    fixture.detectChanges();
    expect(textOf(root.querySelector('.ov-metric'))).toContain('Published stories 5');
  });

  it('shows a plain, retryable error instead of the server message', () => {
    let fail = true;
    const root = setup({ managementDashboard: () => (fail ? throwError(() => httpError(500)) : of(emptyDashboard())) });
    expect(textOf(root)).toContain('Something went wrong on the server. Try again in a moment.');
    expectCleanText(root);
    fail = false;
    (Array.from(root.querySelectorAll('button')).find((button) => textOf(button) === 'Try again') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(textOf(root)).toContain("What's on the website?");
  });

  it('counts the front page with the home page selection', () => {
    const root = setup({
      list: () =>
        of([1, 2, 3].map((id) => ({
          id,
          title: `Story ${id}`,
          createdAt: '2026-12-17T00:00:00Z',
          articleCount: 1,
          distribution: { left: 0, center: 0, right: 0, untracked: 1, trackedTotal: 0, leftPct: 0, centerPct: 0, rightPct: 0 },
          imageUrl: null,
          summary: null,
          difference: [],
          sources: [],
          sides: [],
        }))),
    });
    expect(textOf(root.querySelector('.ov-metric'))).toContain('3 on the front page');
    expect(api['list']).toHaveBeenCalled();
  });
});
