import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { routes } from '../../app.routes';
import { StoryApiService } from '../../story-api.service';
import { MANAGEMENT_LOADING_MIN_MS } from './shared/loading-hold';
import { fakeApi } from './testing/management-fixtures';

describe('Management routes', () => {
  let harness: RouterTestingHarness;
  let access: { signedIn: boolean; admin: boolean; writesEnabled: boolean };

  beforeEach(async () => {
    access = { signedIn: true, admin: true, writesEnabled: false };
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: StoryApiService, useValue: fakeApi({ managementAccess: () => of(access) }) },
        { provide: MANAGEMENT_LOADING_MIN_MS, useValue: 0 },
      ],
    });
    harness = await RouterTestingHarness.create();
  });

  async function land(url: string): Promise<string> {
    await harness.navigateByUrl(url);
    return TestBed.inject(Router).url;
  }

  it('sends the old one-page tabs to their own pages', async () => {
    expect(await land('/management')).toBe('/management/overview');
    expect(await land('/management?tab=overview')).toBe('/management/overview');
    expect(await land('/management?tab=clustering')).toBe('/management/stories');
    expect(await land('/management?tab=bias')).toBe('/management/political-coverage');
    expect(await land('/management?tab=sources')).toBe('/management/news-sources');
    expect(await land('/management?tab=review')).toBe('/management/needs-review');
    expect(await land('/management?tab=logs')).toBe('/management/recent-activity');
    expect(await land('/management?tab=nonsense')).toBe('/management/overview');
    expect(await land('/management/not-a-page')).toBe('/management/overview');
  });

  it('opens Needs review from /review', async () => {
    expect(await land('/review')).toBe('/management/needs-review');
  });

  it('keeps every Management page behind the administrator check', async () => {
    access = { signedIn: false, admin: false, writesEnabled: false };
    expect(await land('/management/stories')).toBe('/login?next=%2Fmanagement%2Fstories');
    access = { signedIn: true, admin: false, writesEnabled: false };
    expect(await land('/management/system-health')).toBe('/administrators');
  });

  it('gives every page its own title', async () => {
    await land('/management/algorithm-performance');
    expect(document.title).toBe('Algorithm performance · Did you hear the news');
    await land('/management/needs-review');
    expect(document.title).toBe('Needs review · Did you hear the news');
  });
});
