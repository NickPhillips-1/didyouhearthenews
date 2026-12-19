import { TestBed } from '@angular/core/testing';
import { Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { ManagementLiveService } from '../shell/management-live.service';
import { expectCleanText, textOf } from '../testing/dom-checks';
import { activityFeed, activityItem, fakeApi } from '../testing/management-fixtures';
import { MANAGEMENT_LOADING_MIN_MS } from '../shared/loading-hold';
import { ActivityComponent } from './activity.component';

const ROUTES: Routes = [{ path: 'management/recent-activity', component: ActivityComponent }];

describe('ActivityComponent', () => {
  let harness: RouterTestingHarness;
  let api: Record<string, jasmine.Spy>;

  async function open(url = '/management/recent-activity', overrides: Record<string, unknown> = {}): Promise<HTMLElement> {
    api = fakeApi(overrides);
    TestBed.configureTestingModule({
      providers: [provideRouter(ROUTES), ManagementLiveService, { provide: StoryApiService, useValue: api }, { provide: MANAGEMENT_LOADING_MIN_MS, useValue: 0 }],
    });
    harness = await RouterTestingHarness.create(url);
    return harness.fixture.nativeElement as HTMLElement;
  }

  it('reads plainly when nothing has happened', async () => {
    const page = await open();
    expect(textOf(page.querySelector('h1'))).toBe('Recent activity');
    expect(textOf(page)).toContain('Events today');
    expect(textOf(page)).toContain('Stories updated');
    expect(textOf(page)).toContain('Manual changes');
    expect(textOf(page)).toContain('Activity over time');
    expect(textOf(page)).toContain('Nothing has happened yet.');
    expect(page.querySelectorAll('h1').length).toBe(1);
    expectCleanText(page, { noPercent: true });
  });

  it('writes a plain sentence and keeps a new event at the top', async () => {
    const first = activityItem({ id: 'a', sourceName: 'Reuters', storyRef: 's4' });
    const second = activityItem({ id: 'b', type: 'ARTICLE_HELD', sourceName: 'NPR' });
    let calls = 0;
    const page = await open('/management/recent-activity', {
      managementRecentActivity: () => {
        calls += 1;
        return of(activityFeed(calls === 1 ? [first] : [second, first]));
      },
    });
    expect(textOf(page)).toContain('A new article from Reuters was added to an existing story.');
    expect(textOf(page)).toContain('Automatic');
    TestBed.inject(ManagementLiveService).publish({
      kind: 'events',
      events: [{ seq: 2, type: 'ARTICLE_HELD', category: 'GROUPING', at: '2026-12-17T21:05:00.000Z', storyRef: null, articleId: 3, sourceCode: 'npr' }],
    });
    harness.detectChanges();
    expect(textOf(page)).toContain('New activity available');
    expect(textOf(page)).toContain('Reuters');
    expect(textOf(page)).not.toContain('waiting for review');
    const banner = Array.from(page.querySelectorAll('button')).find((button) => textOf(button) === 'New activity available');
    banner?.click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    const items = Array.from(page.querySelectorAll('.ac-list li')).map((item) => textOf(item));
    expect(items[0]).toContain('A new article is waiting for review.');
    expect(items[1]).toContain('Reuters');
    expect(TestBed.inject(Router).url).toContain('/management/recent-activity');
  });

  it('keeps the errors tab in the address', async () => {
    const page = await open();
    const errors = Array.from(page.querySelectorAll('button')).find((button) => button.getAttribute('role') === 'tab' && textOf(button) === 'Errors');
    errors?.click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(TestBed.inject(Router).url).toContain('focus=errors');
    const request = api['managementRecentActivity'].calls.mostRecent().args[0] as { focus?: string };
    expect(request.focus).toBe('ERRORS');
  });
});
