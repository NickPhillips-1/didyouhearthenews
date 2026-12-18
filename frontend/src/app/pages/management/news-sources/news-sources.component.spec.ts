import { TestBed } from '@angular/core/testing';
import { Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, linkNamed, textOf } from '../testing/dom-checks';
import { fakeApi, newsSource, sourceCounts, sourceDetail, sourcePage, storyArticle } from '../testing/management-fixtures';
import { NewsSourcesComponent } from './news-sources.component';

const ROUTES: Routes = [
  {
    path: 'management/news-sources',
    component: NewsSourcesComponent,
    children: [{ path: ':code', children: [] }],
  },
];

describe('NewsSourcesComponent', () => {
  let harness: RouterTestingHarness;

  async function open(url = '/management/news-sources', overrides: Record<string, unknown> = {}): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      providers: [provideRouter(ROUTES), ManagementLiveService, { provide: StoryApiService, useValue: fakeApi(overrides) }],
    });
    harness = await RouterTestingHarness.create(url);
    return harness.fixture.nativeElement as HTMLElement;
  }

  it('reads plainly when no publications are configured', async () => {
    const page = await open();
    expect(textOf(page.querySelector('h1'))).toBe('News sources');
    expect(textOf(page)).toContain('No news sources yet');
    expect(page.querySelector('.ns-panel')).toBeNull();
    expect(textOf(page)).not.toContain('publishing grant');
    expect(page.querySelectorAll('h1').length).toBe(1);
    expectCleanText(page, { noPercent: true });
  });

  it('lists a publication and opens its ratings without merging duplicates', async () => {
    const reuters = newsSource({
      code: 'reuters',
      name: 'Reuters',
      websites: ['reuters.com'],
      approval: 'APPROVED',
      collecting: true,
      articlesCollected: 12,
      articlesPublished: 4,
      health: 'WORKING',
      possibleDuplicates: ['axios'],
    });
    const axios = newsSource({ code: 'axios', name: 'Axios', websites: ['axios.com'] });
    const page = await open('/management/news-sources', {
      managementNewsSources: () => of(sourcePage([reuters, axios], { total: 2, counts: sourceCounts({ all: 2, approved: 1, waiting: 1 }) })),
      managementNewsSource: () =>
        of(
          sourceDetail({
            source: reuters,
            ratings: [{ domain: 'reuters.com', outletName: 'Reuters', lean: 'CENTER', leanSource: 'CATALOG', proposedLean: null }],
            recentArticles: [storyArticle({ headline: 'Senate passes the farm bill' })],
            recentRuns: [
              {
                runKey: 1,
                feedCode: 'main',
                status: 'SUCCEEDED',
                startedAt: '2026-12-18T11:58:00.000Z',
                finishedAt: '2026-12-18T11:58:01.000Z',
                durationMs: 272,
                updated: null,
                unchanged: 1,
                rejected: null,
                newArticles: 20,
                failureCode: null,
              },
            ],
          }),
        ),
    });
    expect(textOf(page)).toContain('Reuters');
    expect(textOf(page)).toContain('Possible duplicate of Axios');
    expect(textOf(page)).toContain('Nothing is merged automatically.');
    expect(textOf(page)).toContain('Working normally');
    expect(Array.from(page.querySelectorAll('a')).filter((link) => textOf(link) === 'Axios').length).toBe(1);
    expect(Array.from(page.querySelectorAll('thead th')).map((cell) => textOf(cell))).toEqual([
      'Name',
      'Website',
      'Political leaning',
      'Approval',
      'Collecting articles',
      'Articles collected',
      'Articles published',
      'Last article received',
      'Collection health',
    ]);
    const link = linkNamed(page, 'Reuters');
    expect(link?.getAttribute('href')).toContain('/management/news-sources/reuters');
    await harness.navigateByUrl(link!.getAttribute('href')!);
    const shown = harness.fixture.nativeElement as HTMLElement;
    expect(textOf(shown)).toContain('Center');
    expect(textOf(shown)).toContain('Senate passes the farm bill');
    expect(textOf(shown)).not.toContain('news-rater.ingest.sources');
    expect(textOf(shown)).not.toContain('publishing grant');
    const rows = Array.from(shown.querySelectorAll('tbody tr'));
    const reutersRow = rows.findIndex((row) => textOf(row.querySelector('a')).includes('Reuters'));
    expect(rows[reutersRow + 1]?.classList.contains('ns-expand')).toBe(true);
    const details = rows[reutersRow + 1]?.querySelector('details');
    expect(details).not.toBeNull();
    expect((details as HTMLDetailsElement).open).toBe(false);
    expect(textOf(details)).toContain('View technical details');
    expect(textOf(shown)).not.toContain('Approve this news source');
    const axiosRow = rows.findIndex((row) => textOf(row.querySelector('a')) === 'Axios');
    expect(axiosRow).toBeGreaterThan(reutersRow + 1);
    buttonNamed(shown, 'View collection feeds');
    expectCleanText(shown);
  });

  it('approves a waiting publication from the expanded row', async () => {
    const waiting = newsSource({ code: 'ap', name: 'Associated Press', approval: 'WAITING', collecting: false });
    const approved = newsSource({ code: 'ap', name: 'Associated Press', approval: 'APPROVED', collecting: true });
    let current = waiting;
    let approvedCode = '';
    const page = await open('/management/news-sources/ap', {
      managementNewsSources: () => of(sourcePage([current], { total: 1, counts: sourceCounts({ all: 1, waiting: current.approval === 'WAITING' ? 1 : 0, approved: current.approval === 'APPROVED' ? 1 : 0 }) })),
      managementNewsSource: () => of(sourceDetail({ source: current })),
      approveNewsSource: (code: string) => {
        approvedCode = code;
        current = approved;
        return of(sourceDetail({ source: current }));
      },
    });
    TestBed.inject(ManagementLiveService).readOnly.set(false);
    harness.detectChanges();
    expect(textOf(page)).toContain('Approve this news source');
    buttonNamed(page, 'Approve this news source')!.click();
    harness.detectChanges();
    expect(approvedCode).toBe('ap');
    expect(textOf(page.querySelector('.ns-facts'))).toContain('Approved');
    expect(textOf(page)).not.toContain('Approve this news source');
  });
});
