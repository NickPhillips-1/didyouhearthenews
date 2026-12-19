import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { StoryApiService } from '../../../story-api.service';
import { EVALUATION_QUESTION } from '../shared/copy';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, textOf } from '../testing/dom-checks';
import { evaluationBatch, evaluationPair, fakeApi } from '../testing/management-fixtures';
import { MANAGEMENT_LOADING_MIN_MS } from '../shared/loading-hold';
import { PairReviewComponent } from './pair-review.component';

describe('PairReviewComponent', () => {
  let fixture: ComponentFixture<PairReviewComponent>;
  let api: Record<string, jasmine.Spy>;

  function setup(overrides: Record<string, unknown> = {}): HTMLElement {
    api = fakeApi(overrides);
    TestBed.configureTestingModule({
      imports: [PairReviewComponent],
      providers: [provideRouter([]), ManagementLiveService, { provide: StoryApiService, useValue: api }, { provide: MANAGEMENT_LOADING_MIN_MS, useValue: 0 }],
    });
    fixture = TestBed.createComponent(PairReviewComponent);
    fixture.componentRef.setInput('showSettings', true);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('says when there are not enough articles to review', () => {
    const root = setup();
    expect(textOf(root)).toContain("There aren't enough grouped articles to review yet.");
    expect(textOf(root)).not.toContain(EVALUATION_QUESTION);
    buttonNamed(root, 'Daily review settings')!.click();
    fixture.detectChanges();
    expect(textOf(root.querySelector('label'))).toBe('Pairs to review each day');
    expectCleanText(root, { noPercent: true });
  });

  it('hides the algorithm decision until the pair is answered', () => {
    const root = setup({
      managementEvaluationToday: () =>
        of(evaluationBatch({ status: 'READY', target: 15, answered: 0, remaining: 1, pairs: [evaluationPair()] })),
      managementLabelPair: () => of({ pairId: 1, answer: 'SAME', predictedSame: true, similarity: 0.82, remaining: 0 }),
    });
    expect(textOf(root)).toContain(EVALUATION_QUESTION);
    expect(textOf(root)).toContain('Senate passes the farm bill');
    expect(textOf(root)).toContain('House takes up the farm bill');
    expect(textOf(root)).not.toContain('had decided');
    buttonNamed(root, 'Same event')!.click();
    fixture.detectChanges();
    expect(api['managementLabelPair']).toHaveBeenCalledWith(1, { answer: 'SAME' });
    expect(textOf(root)).toContain('The algorithm had grouped these as the same event.');
    expect(textOf(root)).toContain("You're all caught up.");
    expect(textOf(root)).not.toContain('Word overlap');
    expectCleanText(root);
  });
});
