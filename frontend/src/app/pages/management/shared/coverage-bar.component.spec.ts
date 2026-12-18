import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ManagementCoverage } from '../../../models';
import { expectCleanText, textOf } from '../testing/dom-checks';
import { coverage, distribution, ratedCoverage } from '../testing/management-fixtures';
import { NO_RATINGS_MESSAGE, ONE_RATED_SOURCE_MESSAGE, ONE_RATED_SOURCE_SITE_MESSAGE } from './copy';
import { CoverageBarComponent, CoverageMode } from './coverage-bar.component';

describe('CoverageBarComponent', () => {
  let fixture: ComponentFixture<CoverageBarComponent>;

  function render(value: ManagementCoverage, inputs: { mode?: CoverageMode; view?: 'by_article' | 'by_source'; scope?: 'story' | 'site' } = {}): HTMLElement {
    fixture = TestBed.createComponent(CoverageBarComponent);
    fixture.componentRef.setInput('coverage', value);
    for (const [name, input] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, input);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function legend(root: HTMLElement): string[] {
    return Array.from(root.querySelectorAll('.cov-legend li')).map((item) => textOf(item));
  }

  it('prints the percents the API sent, never ones worked out from counts', () => {
    const root = render(
      coverage({
        threeWay: distribution({ left: 1, center: 1, right: 1, trackedTotal: 3, leftPct: 34, centerPct: 33, rightPct: 33 }),
        ratedArticles: 3,
        articles: 3,
        state: 'COMPARABLE',
      }),
    );
    expect(legend(root)).toEqual(['Left 34% 1 article', 'Center 33% 1 article', 'Right 33% 1 article']);
    expect(root.querySelector('[role="img"]')?.getAttribute('aria-label')).toBe('Political coverage: Left 34%, Center 33%, Right 33%');
    expectCleanText(root);
  });

  it('shows a side with no articles as 0% and draws no segment for it', () => {
    const root = render(
      coverage({
        threeWay: distribution({ left: 2, center: 1, right: 0, trackedTotal: 3, leftPct: 67, centerPct: 33, rightPct: 0 }),
        state: 'COMPARABLE',
      }),
    );
    expect(legend(root)).toContain('Right 0% 0 articles');
    expect(root.querySelectorAll('.cov-seg').length).toBe(2);
  });

  it('says when no news source is rated and keeps unrated articles apart', () => {
    const root = render(coverage({ articles: 3, unratedArticles: 3, sources: 2, unratedSources: 2 }));
    expect(textOf(root)).toContain(NO_RATINGS_MESSAGE);
    expect(textOf(root)).toContain('3 unrated articles');
    expect(root.querySelector('.cov-bar')).toBeNull();
    expectCleanText(root, { noPercent: true });
  });

  it('adds the one-source message under the bar', () => {
    const one = coverage({
      threeWay: distribution({ center: 2, trackedTotal: 2, centerPct: 100 }),
      threeWayBySource: distribution({ center: 1, trackedTotal: 1, centerPct: 100 }),
      ratedArticles: 2,
      ratedSources: 1,
      state: 'ONE_RATED_SOURCE',
    });
    expect(textOf(render(one))).toContain(ONE_RATED_SOURCE_MESSAGE);
    expect(textOf(render(one, { scope: 'site' }))).toContain(ONE_RATED_SOURCE_SITE_MESSAGE);
  });

  it('lists five leans when expanded and keeps unrated outside the percentages', () => {
    const root = render(ratedCoverage(), { mode: 'five' });
    expect(legend(root)).toEqual([
      'Left 25% 1 article',
      'Lean left 25% 1 article',
      'Center 25% 1 article',
      'Lean right 0% 0 articles',
      'Right 25% 1 article',
    ]);
    expect(textOf(root)).toContain('1 unrated article, not counted in the percentages');
    expectCleanText(root);
  });

  it('counts each news source once in the by-source view', () => {
    const value = ratedCoverage();
    value.threeWayBySource = distribution({ left: 1, center: 1, right: 0, untracked: 0, trackedTotal: 2, leftPct: 50, centerPct: 50, rightPct: 0 });
    value.unratedSources = 0;
    const root = render(value, { view: 'by_source' });
    expect(legend(root)).toEqual(['Left 50% 1 news source', 'Center 50% 1 news source', 'Right 0% 0 news sources']);
    expect(textOf(root)).not.toContain('unrated');
  });
});
