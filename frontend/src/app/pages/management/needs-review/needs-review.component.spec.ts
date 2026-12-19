import { TestBed } from '@angular/core/testing';
import { Params, Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { ManagementReviewAnswerResult } from '../../../models';
import { ManagementReviewQuery, StoryApiService } from '../../../story-api.service';
import { EVALUATION_QUESTION } from '../shared/copy';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, textOf } from '../testing/dom-checks';
import { evaluationBatch, fakeApi, reviewCounts, reviewItem, reviewPage, reviewSide } from '../testing/management-fixtures';
import { MANAGEMENT_LOADING_MIN_MS } from '../shared/loading-hold';
import { NeedsReviewComponent } from './needs-review.component';

const URL = '/management/needs-review';
const ROUTES: Routes = [{ path: 'management/needs-review', component: NeedsReviewComponent }];

describe('NeedsReviewComponent', () => {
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
    return harness.fixture.nativeElement as HTMLElement;
  }

  function params(): Params {
    const router = TestBed.inject(Router);
    return router.parseUrl(router.url).queryParams;
  }

  function press(key: string): void {
    document.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
    harness.detectChanges();
  }

  function row(): HTMLButtonElement {
    return harness.fixture.nativeElement.querySelector('.nr-row') as HTMLButtonElement;
  }

  it('reads plainly when nothing is waiting and still offers the daily check', async () => {
    const page = await open();
    expect(textOf(page.querySelector('h1'))).toBe('Needs review');
    expect(textOf(page)).toContain("You're all caught up.");
    expect(textOf(page)).toContain('No flagged items are waiting for review.');
    expect(textOf(page)).toContain('An empty list does not mean every story is grouped correctly.');
    expect(buttonNamed(page, 'Daily accuracy check')).not.toBeNull();
    expect(page.querySelectorAll('h1').length).toBe(1);
    const request = api['managementReviewItems'].calls.mostRecent().args[0] as ManagementReviewQuery;
    expect(request.category).toBeUndefined();
    expect(request.priority).toBeUndefined();
    expect(request.size).toBe(20);
    expectCleanText(page, { noPercent: true });
  });

  it('opens an item, confirms a change, and moves to the next one', async () => {
    const first = reviewItem({ id: 'held-1', left: reviewSide({ headline: 'First bill' }) });
    const second = reviewItem({
      id: 'held-2',
      left: reviewSide({ headline: 'Second bill' }),
      right: reviewSide({ headline: 'House version', kind: 'STORY', articleId: null, storyRef: 's9', articleCount: 2 }),
    });
    const result: ManagementReviewAnswerResult = {
      itemId: 'held-1',
      answer: 'BELONG_TOGETHER',
      outcome: 'APPLIED',
      changeId: 4,
      counts: reviewCounts({ total: 1, mayBelongTogether: 1 }),
    };
    const page = await open(URL, {
      managementReviewItems: () => of(reviewPage([first, second], { counts: reviewCounts({ total: 2, mayBelongTogether: 2 }) })),
      managementAnswerReview: () => of(result),
    });
    expect(textOf(page)).toContain('First bill');
    expect(textOf(page)).toContain('Second bill');
    row().click();
    harness.detectChanges();
    expect(textOf(page)).toContain('Why it was flagged.');
    buttonNamed(page, 'Group them')!.click();
    harness.detectChanges();
    expect(api['managementAnswerReview']).not.toHaveBeenCalled();
    buttonNamed(page, 'Confirm')!.click();
    harness.detectChanges();
    expect(api['managementAnswerReview']).toHaveBeenCalledWith('held-1', { answer: 'BELONG_TOGETHER', note: null });
    expect(textOf(page.querySelector('#nr-panel-title'))).toContain('Second bill');
    expect(textOf(page)).toContain('Done. The website is updated.');
    expectCleanText(page);
  });

  it('skips without saving and keeps the item for later', async () => {
    const first = reviewItem({ id: 'held-1', left: reviewSide({ headline: 'First bill' }) });
    const second = reviewItem({ id: 'held-2', left: reviewSide({ headline: 'Second bill' }) });
    const page = await open(URL, {
      managementReviewItems: () => of(reviewPage([first, second])),
    });
    row().click();
    harness.detectChanges();
    buttonNamed(page, 'Skip')!.click();
    harness.detectChanges();
    expect(api['managementAnswerReview']).not.toHaveBeenCalled();
    expect(textOf(page.querySelector('#nr-panel-title'))).toContain('Second bill');
    expect(textOf(page)).toContain('Skipped. Nothing was saved.');
  });

  it('appends a newly arrived item without moving the selection', async () => {
    const first = reviewItem({ id: 'held-1', left: reviewSide({ headline: 'First bill' }) });
    const second = reviewItem({ id: 'held-2', left: reviewSide({ headline: 'Second bill' }) });
    const third = reviewItem({ id: 'held-3', left: reviewSide({ headline: 'Third bill' }) });
    let calls = 0;
    const page = await open(URL, {
      managementReviewItems: () => {
        calls += 1;
        const items = calls === 1 ? [first, second] : [second, first, third];
        return of(reviewPage(items, { counts: reviewCounts({ total: items.length, mayBelongTogether: items.length }) }));
      },
    });
    expect(textOf(page.querySelector('#nr-current'))).toContain('First bill');
    TestBed.inject(ManagementLiveService).publish({ kind: 'refresh', manual: false });
    harness.detectChanges();
    expect(textOf(page)).toContain('New items are waiting.');
    expect(textOf(page.querySelector('#nr-current'))).toContain('First bill');
    press('j');
    expect(textOf(page.querySelector('#nr-current'))).toContain('Second bill');
    press('j');
    expect(textOf(page.querySelector('#nr-current'))).toContain('Third bill');
  });

  it('blocks answers that change the website while read-only mode is on', async () => {
    const page = await open(URL, {
      managementReviewItems: () => of(reviewPage([reviewItem()])),
      managementAnswerReview: () =>
        of({ itemId: 'held-21', answer: 'NOT_SURE' as const, outcome: 'RECORDED' as const, changeId: null, counts: reviewCounts() }),
    });
    row().click();
    harness.detectChanges();
    TestBed.inject(ManagementLiveService).readOnly.set(true);
    harness.detectChanges();
    const keep = buttonNamed(page, 'Group them');
    const unsure = buttonNamed(page, "I'm not sure");
    expect(keep?.disabled).toBeTrue();
    expect(unsure?.disabled).toBeFalse();
    keep!.click();
    expect(api['managementAnswerReview']).not.toHaveBeenCalled();
    expect(textOf(page)).toContain('Read-only mode is on.');
    unsure!.click();
    harness.detectChanges();
    expect(api['managementAnswerReview']).toHaveBeenCalled();
  });

  it('lays out a news source without an empty second column', async () => {
    const page = await open(URL, {
      managementReviewItems: () =>
        of(
          reviewPage(
            [
              reviewItem({
                id: 'rating-wesa',
                category: 'NEEDS_RATING',
                reasonCode: 'NO_RATING',
                priority: 'LOW',
                right: null,
                sourceCode: 'wesa',
                answers: [],
                left: reviewSide({
                  kind: 'SOURCE',
                  articleId: null,
                  headline: 'WESA',
                  sourceName: 'WESA',
                  lean: null,
                  url: null,
                  articleCount: 0,
                }),
              }),
            ],
            { counts: reviewCounts({ total: 1, needsRating: 1 }) },
          ),
        ),
    });
    row().click();
    harness.detectChanges();
    const pair = page.querySelector('.nr-pair') as HTMLElement;
    expect(pair.querySelectorAll('.nr-side').length).toBe(1);
    pair.style.width = '800px';
    expect(getComputedStyle(pair).gridTemplateColumns.split(' ').length).toBe(1);
    const note = page.querySelector('.m-note') as HTMLElement;
    expect(textOf(note)).toContain('demo catalog label');
    expectCleanText(page);
  });

  it("opens today's pairs when the overview link asks for them", async () => {
    const page = await open(`${URL}?category=daily`, {
      managementEvaluationToday: () => of(evaluationBatch()),
    });
    expect(textOf(page)).toContain("There aren't enough grouped articles to review yet.");
    expect(textOf(page)).not.toContain(EVALUATION_QUESTION);
    const request = api['managementReviewItems'].calls.mostRecent().args[0] as ManagementReviewQuery;
    expect(request.category).toBeUndefined();
    expect(params()['category']).toBe('daily');
    expectCleanText(page, { noPercent: true });
  });

  it('filters to high priority from the metric', async () => {
    const page = await open();
    const high = Array.from(page.querySelectorAll<HTMLButtonElement>('.nr-metric')).find((button) => textOf(button).includes('High priority'));
    high!.click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(params()['priority']).toBe('HIGH');
    expect(params()['tab']).toBeUndefined();
    const request = api['managementReviewItems'].calls.mostRecent().args[0] as ManagementReviewQuery;
    expect(request.priority).toBe('HIGH');
  });
});
