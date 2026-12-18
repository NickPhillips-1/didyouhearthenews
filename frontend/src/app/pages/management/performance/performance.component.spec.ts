import { TestBed } from '@angular/core/testing';
import { Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { MORE_REVIEWS_NEEDED } from '../shared/copy';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, textOf } from '../testing/dom-checks';
import { fakeApi, metric, performance } from '../testing/management-fixtures';
import { PerformanceComponent } from './performance.component';

const ROUTES: Routes = [{ path: 'management/algorithm-performance', component: PerformanceComponent }];

describe('PerformanceComponent', () => {
  let harness: RouterTestingHarness;

  async function open(url = '/management/algorithm-performance', overrides: Record<string, unknown> = {}): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      providers: [provideRouter(ROUTES), ManagementLiveService, { provide: StoryApiService, useValue: fakeApi(overrides) }],
    });
    harness = await RouterTestingHarness.create(url);
    return harness.fixture.nativeElement as HTMLElement;
  }

  it('says more reviews are needed before accuracy is shown', async () => {
    const page = await open();
    expect(textOf(page.querySelector('h1'))).toBe('Algorithm performance');
    expect(textOf(page)).toContain(MORE_REVIEWS_NEEDED);
    expect(textOf(page)).toContain('0 reviews completed · 30 needed');
    expect(buttonNamed(page, 'Review articles')).not.toBeNull();
    expect(textOf(page)).toContain('No data yet');
    expect(page.querySelector('app-mgmt-trend-chart')).toBeNull();
    expect(page.querySelectorAll('h1').length).toBe(1);
    expectCleanText(page, { noPercent: true });
  });

  it('shows an unavailable measurement as not available', async () => {
    const page = await open('/management/algorithm-performance?tab=changes', {
      managementPerformance: () =>
        of(
          performance({
            incoming: [metric('article_length', { category: 'INCOMING', available: false, unavailableReason: 'NOT_COLLECTED', unit: 'COUNT' })],
          }),
        ),
    });
    expect(textOf(page)).toContain('Article length');
    expect(textOf(page)).toContain('Not available');
    expect(textOf(page)).toContain("We don't collect this");
    expect(page.querySelector('app-mgmt-trend-chart')).toBeNull();
    expectCleanText(page, { noPercent: true });
  });

  it('says when no algorithm versions have been recorded', async () => {
    const page = await open('/management/algorithm-performance?tab=versions');
    expect(textOf(page)).toContain('No algorithm versions are recorded yet.');
    expectCleanText(page, { noPercent: true });
  });
});
