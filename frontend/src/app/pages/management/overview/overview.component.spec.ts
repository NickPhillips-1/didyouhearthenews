import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { ManagementDashboard } from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { MORE_REVIEWS_NEEDED, NO_RATINGS_MESSAGE } from '../shared/copy';
import { MANAGEMENT_LOADING_MIN_MS } from '../shared/loading-hold';
import { ManagementLiveService } from '../shell/management-live.service';
import { expectCleanText, linkNamed, textOf } from '../testing/dom-checks';
import { dashboardChart, emptyDashboard, fakeApi, health, httpError, site } from '../testing/management-fixtures';
import { OverviewComponent } from './overview.component';

describe('OverviewComponent', () => {
  let fixture: ComponentFixture<OverviewComponent>;
  let api: Record<string, jasmine.Spy>;

  function setup(overrides: Record<string, unknown> = {}): HTMLElement {
    api = fakeApi(overrides);
    TestBed.configureTestingModule({
      imports: [OverviewComponent],
      providers: [provideRouter([]), ManagementLiveService, { provide: StoryApiService, useValue: api }, { provide: MANAGEMENT_LOADING_MIN_MS, useValue: 0 }],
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
    const text = textOf(root);
    expect(text).toContain('Website performance');
    expect(text).toContain('Published stories');
    expect(text).toContain('Published articles');
    expect(text).toContain('Active news sources');
    expect(text).toContain('Articles collected');
    expect(text).toContain('Everything is working normally.');
    expect(text).toContain(NO_RATINGS_MESSAGE);
    expect(text).toContain(MORE_REVIEWS_NEEDED);
    expect(text).not.toContain('No measurements in this period.');
    expect(text).not.toContain('0 published articles');
    expect(text).not.toContain('News processing');
    expect(text).not.toContain('Recent activity');
    expect(linkNamed(root, 'Review articles')?.getAttribute('href')).toBe('/management/needs-review?category=daily');
    expectCleanText(root, { noPercent: true });
  });

  it('does not say everything is fine until health has loaded', () => {
    const root = setup({ managementHealth: () => of(null) });
    expect(textOf(root)).toContain('Checking whether the news engine is working.');
    expect(textOf(root)).not.toContain('Everything is working normally.');
  });

  it('opens the filtered page from each attention item', () => {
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
    expect(textOf(issues[0])).toContain('Article collection is failing for 2 news sources.');
    expect(textOf(root)).not.toContain('Everything is working normally.');
    expectCleanText(root);
  });

  it('refreshes in place when the live stream reports a change', () => {
    const replies = new Subject<ManagementDashboard>();
    let calls = 0;
    const root = setup({
      managementDashboard: () => {
        calls += 1;
        return calls === 1 ? of(emptyDashboard({ site: site({ publishedStories: 4 }) })) : replies;
      },
      managementDashboardChart: () => of(dashboardChart({ current: 4 })),
    });
    expect(textOf(root)).toContain('Published stories');
    TestBed.inject(ManagementLiveService).publish({ kind: 'events', events: [] });
    fixture.detectChanges();
    expect(calls).toBe(2);
    expect(root.querySelector('.m-skeleton')).toBeNull();
    replies.next(emptyDashboard({ site: site({ publishedStories: 5 }) }));
    fixture.detectChanges();
    expect(api['managementDashboardChart']).toHaveBeenCalled();
  });

  it('shows a plain, retryable error instead of the server message', () => {
    let fail = true;
    const root = setup({ managementDashboard: () => (fail ? throwError(() => httpError(500)) : of(emptyDashboard())) });
    expect(textOf(root)).toContain('Something went wrong on the server. Try again in a moment.');
    expectCleanText(root);
    fail = false;
    (Array.from(root.querySelectorAll('button')).find((button) => textOf(button) === 'Try again') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(textOf(root)).toContain('Website performance');
  });

  it('asks the chart API for the selected metric', () => {
    const root = setup();
    const collected = Array.from(root.querySelectorAll('button.ov-kpi')).find((button) => textOf(button).includes('Articles collected'));
    (collected as HTMLButtonElement | undefined)?.click();
    fixture.detectChanges();
    expect(api['managementDashboardChart']).toHaveBeenCalledWith('articles_collected', '7d');
  });
});
