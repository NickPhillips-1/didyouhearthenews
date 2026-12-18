import { TestBed } from '@angular/core/testing';
import { Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, linkNamed, textOf } from '../testing/dom-checks';
import { fakeApi, newsSource, sourceCounts, sourceDetail, sourcePage, storyArticle } from '../testing/management-fixtures';
import { NewsSourceDetailComponent } from './news-source-detail.component';
import { NewsSourcesComponent } from './news-sources.component';

const ROUTES: Routes = [
  {
    path: 'management/news-sources',
    component: NewsSourcesComponent,
    children: [{ path: ':code', component: NewsSourceDetailComponent }],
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
    expect(textOf(page)).toContain('Choose a news source');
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
          }),
        ),
    });
    expect(textOf(page)).toContain('Reuters');
    expect(textOf(page)).toContain('Possible duplicate of Axios');
    expect(textOf(page)).toContain('Nothing is merged automatically.');
    expect(textOf(page)).toContain('Working normally');
    const link = linkNamed(page, 'Reuters');
    expect(link?.getAttribute('href')).toContain('/management/news-sources/reuters');
    await harness.navigateByUrl(link!.getAttribute('href')!);
    expect(textOf(harness.fixture.nativeElement as HTMLElement)).toContain('Approval is set in news-rater.ingest.sources');
    expect(textOf(harness.fixture.nativeElement as HTMLElement)).toContain("Changing it from this page isn't available yet.");
    expect(textOf(harness.fixture.nativeElement as HTMLElement)).toContain('Center');
    expect(textOf(harness.fixture.nativeElement as HTMLElement)).toContain('Senate passes the farm bill');
    buttonNamed(harness.fixture.nativeElement as HTMLElement, 'View collection feeds');
    expectCleanText(harness.fixture.nativeElement as HTMLElement);
  });
});
