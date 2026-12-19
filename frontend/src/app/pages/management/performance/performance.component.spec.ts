import { TestBed } from '@angular/core/testing';
import { Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { MORE_REVIEWS_NEEDED } from '../shared/copy';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, textOf } from '../testing/dom-checks';
import { fakeApi, metric, performance } from '../testing/management-fixtures';
import { MANAGEMENT_LOADING_MIN_MS } from '../shared/loading-hold';
import { PerformanceComponent } from './performance.component';

const ROUTES: Routes = [{ path: 'management/algorithm-performance', component: PerformanceComponent }];

describe('PerformanceComponent', () => {
  let harness: RouterTestingHarness;

  async function open(url = '/management/algorithm-performance', overrides: Record<string, unknown> = {}): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      providers: [provideRouter(ROUTES), ManagementLiveService, { provide: StoryApiService, useValue: fakeApi(overrides) }, { provide: MANAGEMENT_LOADING_MIN_MS, useValue: 0 }],
    });
    harness = await RouterTestingHarness.create(url);
    return harness.fixture.nativeElement as HTMLElement;
  }

  it('says more reviews are needed before accuracy is shown', async () => {
    const page = await open();
    expect(textOf(page.querySelector('h1'))).toBe('Algorithm performance');
    expect(textOf(page)).not.toContain('News processing');
    expect(textOf(page)).toContain('Model drift');
    expect(textOf(page)).toContain('Clustering performance');
    expect(textOf(page)).toContain('Evaluation results');
    expect(textOf(page)).toContain('Story size distribution');
    expect(textOf(page)).toContain(MORE_REVIEWS_NEEDED);
    expect(textOf(page)).toContain('Not enough reviewed data.');
    expect(textOf(page)).toContain('0 reviews completed · 30 needed');
    expect(buttonNamed(page, 'Review articles')).not.toBeNull();
    expect(textOf(page)).toContain('Insufficient data');
    expect(page.querySelector('app-mgmt-trend-chart')).toBeNull();
    expect(page.querySelectorAll('h1').length).toBe(1);
    expectCleanText(page, { noPercent: true });
  });

  it('shows drift metrics against the baseline', async () => {
    const page = await open('/management/algorithm-performance?tab=drift', {
      managementPerformance: () =>
        of(
          performance({
            grouping: [metric('average_story_size', { available: false, unavailableReason: 'NOT_ENOUGH_DATA', unit: 'ARTICLES' })],
          }),
        ),
    });
    expect(textOf(page)).toContain('Average articles per story');
    expect(textOf(page)).toContain('No data yet');
    expect(page.querySelector('app-mgmt-trend-chart')).toBeNull();
    expectCleanText(page, { noPercent: true });
  });

  it('says when no algorithm versions have been recorded', async () => {
    const page = await open('/management/algorithm-performance?tab=versions');
    expect(textOf(page)).toContain('Algorithm versions');
    expect(textOf(page)).toContain('No algorithm versions are recorded yet.');
    expectCleanText(page, { noPercent: true });
  });
});
