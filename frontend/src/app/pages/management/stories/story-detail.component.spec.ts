import { TestBed, fakeAsync, flush, tick } from '@angular/core/testing';
import { Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Subject, of, throwError } from 'rxjs';
import {
  Article,
  ManagementChange,
  ManagementChangePreview,
  ManagementDecision,
  ManagementStoryDetail,
  ManagementSuggestion,
  Story,
} from '../../../models';
import { StoryApiService } from '../../../story-api.service';
import { BLOCKED_REASON_LABELS } from '../shared/copy';
import { ManagementLiveService } from '../shell/management-live.service';
import { buttonNamed, expectCleanText, linkNamed, textOf } from '../testing/dom-checks';
import {
  NOW,
  distribution,
  evidence,
  fakeApi,
  httpError,
  impact,
  ratedCoverage,
  storyActions,
  storyArticle,
  storyDetail,
  storyPage,
  storyRow,
  technical,
} from '../testing/management-fixtures';
import { StoriesComponent } from './stories.component';
import { StoryDetailComponent } from './story-detail.component';

const ROUTES: Routes = [
  {
    path: 'management/stories',
    component: StoriesComponent,
    children: [
      { path: '', children: [] },
      { path: ':ref', component: StoryDetailComponent },
    ],
  },
];

const READ_ONLY = 'Read-only mode. You can look around, but changes to the website are turned off.';

function writable(partial: Partial<ManagementStoryDetail['actions']> = {}): ManagementStoryDetail['actions'] {
  return storyActions({
    readOnly: false,
    canAddArticle: true,
    canRemoveArticle: true,
    canMoveArticle: true,
    canCombine: true,
    canSeparate: true,
    canEditHeadline: true,
    canPublish: false,
    canHide: true,
    blockedReasons: ['NOT_HIDDEN'],
    ...partial,
  });
}

function publicArticle(id: number, outletName: string, bias: string): Article {
  return {
    id,
    url: `https://example.com/${id}`,
    domain: 'example.com',
    title: `${outletName} reports the farm bill vote`,
    excerpt: null,
    imageUrl: null,
    publishedAt: NOW,
    outletName,
    bias,
    biasLabel: bias === 'CENTER' ? 'Center' : 'Lean left',
    displayBias: bias,
    fetchStatus: 'OK',
    fetchError: null,
  };
}

function publicStory(): Story {
  return {
    id: 12,
    title: 'Senate passes the farm bill',
    summary: 'The bill now goes to the House.',
    origin: 'CLUSTERED',
    createdAt: NOW,
    distribution: distribution({ left: 1, center: 1, trackedTotal: 2, leftPct: 50, centerPct: 50 }),
    articles: [publicArticle(5, 'NPR', 'LEAN_LEFT'), publicArticle(6, 'Reuters', 'CENTER')],
  };
}

function decision(partial: Partial<ManagementDecision> = {}): ManagementDecision {
  return {
    articleId: 12,
    headline: 'House takes up the farm bill',
    decision: 'ASSIGN',
    decidedAt: NOW,
    automatic: true,
    chosenEventId: 77,
    veto: null,
    objectScore: 0.85,
    similarity: null,
    entityScore: 0.5,
    timeScore: 1,
    actionScore: null,
    placeScore: 1,
    contentOverlap: null,
    identical: false,
    elapsedMs: 12,
    candidates: 3,
    algorithmVersion: 'object-rule-3',
    evidenceSource: 'TRACE',
    ...partial,
  };
}

function suggestion(partial: Partial<ManagementSuggestion> = {}): ManagementSuggestion {
  return {
    kind: 'MAY_BELONG',
    articleId: 31,
    membershipId: 41,
    headline: 'Farm bill clears the Senate',
    sourceName: 'Fox News',
    publishedAt: NOW,
    reasonCode: 'DIFFERENT_SUBJECT',
    objectScore: 0.5,
    similarity: 0.4,
    otherStoryRef: null,
    ...partial,
  };
}

function change(partial: Partial<ManagementChange> = {}): ManagementChange {
  return {
    id: 7,
    kind: 'HIDE_STORY',
    actor: 'admin@example.test',
    automatic: false,
    at: NOW,
    previousValue: 'PUBLISHED',
    updatedValue: 'HIDDEN',
    reason: 'Duplicate of another story',
    articleId: null,
    storyRef: 's1',
    reversible: true,
    reversed: false,
    ...partial,
  };
}

function removalPreview(): ManagementChangePreview {
  return {
    kind: 'REMOVE_ARTICLE',
    allowed: true,
    blockedReason: null,
    visibleToReaders: true,
    story: impact({
      ref: 's1',
      headlineBefore: 'Senate passes the farm bill',
      headlineAfter: 'Farm bill clears the Senate',
      statusBefore: 'PUBLISHED',
      statusAfter: 'REMOVED',
      articlesBefore: 3,
      articlesAfter: 2,
      sourcesBefore: 2,
      sourcesAfter: 1,
      coverageBefore: distribution({ left: 2, center: 1, untracked: 1, trackedTotal: 3, leftPct: 67, centerPct: 33 }),
      coverageAfter: distribution({ center: 1, untracked: 1, trackedTotal: 1, centerPct: 100 }),
      sourcesRemoved: ['NPR'],
    }),
    otherStory: null,
  };
}

function writableDetail(partial: Partial<ManagementStoryDetail> = {}): ManagementStoryDetail {
  return storyDetail({
    story: storyRow({ ref: 's1', storyId: 1, articleCount: 2, sourceCount: 2 }),
    articles: [
      storyArticle({ articleId: 11, membershipId: 21, headline: 'Senate passes the farm bill after a late vote' }),
      storyArticle({ articleId: 12, membershipId: 22, headline: 'House takes up the farm bill', sourceName: 'NPR', lean: 'LEAN_LEFT', leanSource: 'PROPOSAL', decision: 'ASSIGN', reasonCode: 'SAME_SUBJECT', sharedTerms: ['farm', 'bill'] }),
    ],
    suggestions: [suggestion()],
    history: [change()],
    actions: writable(),
    ...partial,
  });
}

describe('StoryDetailComponent', () => {
  let harness: RouterTestingHarness;
  let api: Record<string, jasmine.Spy>;

  function configure(overrides: Record<string, unknown>, writes: boolean | null): void {
    api = fakeApi(overrides);
    TestBed.configureTestingModule({
      providers: [provideRouter(ROUTES), ManagementLiveService, { provide: StoryApiService, useValue: api }],
    });
    TestBed.inject(ManagementLiveService).readOnly.set(writes === null ? null : !writes);
  }

  async function open(detail: ManagementStoryDetail, overrides: Record<string, unknown> = {}, writes: boolean | null = null): Promise<HTMLElement> {
    configure({ managementStory: () => of(detail), ...overrides }, writes);
    harness = await RouterTestingHarness.create(`/management/stories/${detail.story.ref}`);
    return panel();
  }

  function panel(): HTMLElement {
    return (harness.fixture.nativeElement as HTMLElement).querySelector('app-mgmt-story-detail') as HTMLElement;
  }

  function section(id: string): HTMLElement {
    return panel().querySelector(`section[aria-labelledby="${id}"]`) as HTMLElement;
  }

  function dialog(): HTMLElement | null {
    return panel().querySelector('[role="dialog"]');
  }

  function type(element: HTMLInputElement | HTMLTextAreaElement, value: string): void {
    element.value = value;
    element.dispatchEvent(new Event('input'));
    harness.detectChanges();
  }

  function press(button: HTMLButtonElement | null): void {
    expect(button).withContext('button exists').not.toBeNull();
    button?.click();
    harness.detectChanges();
  }

  it('reads plainly when almost nothing is recorded', async () => {
    const page = await open(
      storyDetail({
        story: storyRow({
          ref: 'e5',
          storyId: null,
          eventId: null,
          headline: 'Farm bill vote delayed',
          status: 'NOT_PUBLISHED',
          createdAt: null,
          updatedAt: null,
        }),
        publicStory: null,
        evidence: null,
        articles: [
          storyArticle({
            articleId: null,
            membershipId: null,
            publicArticleId: null,
            url: null,
            sourceCode: null,
            domain: null,
            publishedAt: null,
            collectedAt: null,
            lean: null,
            leanSource: null,
            state: 'WAITING',
            onWebsite: false,
            decision: null,
            decidedAutomatically: false,
            decidedAt: null,
            reasonCode: 'HELD_DIFFERENT_SUBJECT',
            sharedTerms: [],
          }),
        ],
        suggestions: [],
        history: [],
      }),
    );
    const text = textOf(page);
    expect(textOf(page.querySelector('h2'))).toBe('Farm bill vote delayed');
    expect(text).toContain('Not on the website Not published yet Grouped automatically Last update not recorded');
    expect(text).toContain("This story isn't on the website yet. None of its grouped articles comes from an approved news source.");
    expect(text).toContain("No article of this story is on the website, so there's no political coverage to show.");
    expect(text).toContain('A political leaning belongs to the news source, not to the article.');
    expect(text).toContain('Reuters (Unrated) · Publication date not recorded');
    expect(text).toContain('Waiting for review Not on the website');
    expect(text).toContain("Why it's here: Held: the subject looked different");
    expect(text).not.toContain('Original decision');
    expect(textOf(section('sd-articles'))).not.toContain('Article ID');
    expect(text).toContain('No grouping evidence was recorded for this story.');
    expect(text).toContain('No suggested changes.');
    expect(text).toContain('No changes yet.');
    expect(text).toContain(READ_ONLY);
    expect(page.querySelector('.sd-item a')).toBeNull();
    expect(linkNamed(page, 'View on website')).toBeNull();
    expectCleanText(page);
    expectCleanText(harness.fixture.nativeElement as HTMLElement);
  });

  it('shows the published story with the reader components and a link to it', async () => {
    const page = await open(storyDetail({ story: storyRow({ ref: 's12', storyId: 12 }), publicStory: publicStory(), coverage: ratedCoverage() }));
    const readers = section('sd-readers');
    expect(textOf(readers)).toContain('Senate passes the farm bill');
    expect(textOf(readers)).toContain('The bill now goes to the House.');
    expect(readers.querySelector('.sd-public app-bias-bar [role="img"]')?.getAttribute('aria-label')).toBe('Left 50%, Center 50%, Right 0%');
    expect(readers.querySelector('.sd-public app-bias-distribution')).not.toBeNull();
    expect(readers.querySelector('.sd-public app-story-article-track')).not.toBeNull();
    expect(readers.querySelector('app-story-article-track [aria-current="true"]')?.getAttribute('aria-label')).toBe('Show Reuters');
    const link = linkNamed(page, 'View on website');
    expect(link?.getAttribute('href')).toBe('/stories/12');
    expect(link?.getAttribute('target')).toBe('_blank');
    expect(link?.getAttribute('rel')).toBe('noopener');
    expect(readers.querySelector('app-mgmt-coverage-bar')).not.toBeNull();
    press(buttonNamed(readers, 'Five categories'));
    expect(textOf(readers.querySelector('app-mgmt-coverage-bar'))).toContain('Lean left');
  });

  it('explains only the reasons the evidence records and keeps the numbers collapsed', async () => {
    const page = await open(
      storyDetail({
        story: storyRow({ ref: 's1', storyId: 1 }),
        evidence: evidence({
          evidenceSource: 'TRACE',
          reasons: ['SAME_EVENT', 'SAME_PLACE'],
          sharedSubjectTerms: ['farm', 'bill'],
          sharedPlaces: ['Iowa'],
          sharedPeople: ['Chuck Grassley'],
          technical: technical({
            eventId: 77,
            algorithmVersion: 'object-rule-3',
            embedderVersion: 'hashing-v1',
            thresholds: [{ name: 'news-rater.cluster.object-threshold', value: '0.8' }],
            decisions: [decision()],
          }),
        }),
      }),
    );
    const why = section('sd-why');
    expect(Array.from(why.querySelectorAll('.se-reasons li')).map((item) => textOf(item))).toEqual([
      'These articles describe the same event. Shared subject words: farm, bill',
      'They name the same place: Iowa.',
    ]);
    expect(textOf(why)).not.toContain('people and organizations:');
    expect(textOf(why)).not.toContain('published within');
    expect(textOf(why)).toContain('Where this comes from: Recorded when the decision was made');
    const details = why.querySelector('details') as HTMLDetailsElement;
    expect(details.open).toBeFalse();
    expect(details.contains(why.querySelector('table.se-decisions'))).toBeTrue();
    const facts = textOf(details.querySelector('dl'));
    expect(facts).toContain('Story ID 1');
    expect(facts).toContain('Internal group ID 77');
    const cells = Array.from(details.querySelectorAll('table.se-decisions tbody td')).map((cell) => textOf(cell));
    expect(cells[0]).toBe('House takes up the farm bill');
    expect(cells[1]).toBe('Added automatically');
    expect(cells[4]).toBe('0.85');
    expect(cells[5]).toBe('Not recorded');
    expect(cells[12]).toBe('12 ms');
    expect(textOf(details)).toContain('Word overlap is recorded, but it is not the cutoff.');
    expect(textOf(details)).toContain('news-rater.cluster.object-threshold');
    expectCleanText(page);
  });

  it('previews a change, asks why, applies it, and offers to undo it', async () => {
    let stories = 0;
    const page = await open(
      writableDetail(),
      {
        managementStory: () => {
          stories += 1;
          return of(writableDetail());
        },
        managementPreviewChange: () => of(removalPreview()),
        managementApplyChange: () => of({ changeId: 41, reversible: true, storyRef: 's1', otherStoryRef: null }),
        managementUndoChange: () => of({ changeId: 42, reversible: false, storyRef: 's1', otherStoryRef: null }),
      },
      true,
    );
    const remove = buttonNamed(section('sd-articles'), 'Remove');
    press(remove);
    expect(api['managementPreviewChange']).toHaveBeenCalledWith({
      kind: 'REMOVE_ARTICLE',
      storyRef: 's1',
      articleId: 11,
      targetStoryRef: null,
      articleIds: [],
      headline: null,
      reason: null,
      origin: 'STORY_PAGE',
    });
    const box = dialog() as HTMLElement;
    expect(box.getAttribute('aria-modal')).toBe('true');
    expect(document.activeElement).toBe(box);
    expect(textOf(box.querySelector('h2'))).toBe('Remove an article');
    const text = textOf(box);
    expect(text).toContain('What will change on the website');
    expect(text).toContain('Readers will see this change.');
    expect(text).toContain('Headline Senate passes the farm bill → Farm bill clears the Senate');
    expect(text).toContain('Status Published → Removed from the website');
    expect(text).toContain('Articles 3 articles → 2 articles');
    expect(text).toContain('News sources 2 news sources → 1 news source');
    expect(text).toContain('News sources removed NPR');
    const bars = Array.from(box.querySelectorAll('.cd-bar'));
    expect(bars.map((bar) => textOf(bar.querySelector('p')))).toEqual(['Now', 'After this change']);
    expect(bars.map((bar) => bar.querySelectorAll('app-bias-bar').length)).toEqual([1, 1]);
    expect(Array.from(box.querySelectorAll('.cd-counts')).map((line) => textOf(line))).toEqual([
      '2 Left · 1 Center · 0 Right · 1 unrated',
      '0 Left · 1 Center · 0 Right · 1 unrated',
    ]);
    const apply = buttonNamed(box, 'Apply change') as HTMLButtonElement;
    const reason = box.querySelector('textarea') as HTMLTextAreaElement;
    expect(textOf(box.querySelector(`label[for="${reason.id}"]`))).toBe('Why are you making this change?');
    expect(reason.required).toBeTrue();
    expect(apply.disabled).toBeTrue();
    type(reason, '   ');
    expect(apply.disabled).toBeTrue();
    type(reason, 'It covers a different vote');
    expect(apply.disabled).toBeFalse();
    press(apply);
    expect(api['managementApplyChange']).toHaveBeenCalledWith(
      jasmine.objectContaining({ kind: 'REMOVE_ARTICLE', storyRef: 's1', articleId: 11, reason: 'It covers a different vote', origin: 'STORY_PAGE' }),
    );
    expect(dialog()).toBeNull();
    const toast = panel().querySelector('.sd-toast') as HTMLElement;
    expect(textOf(toast)).toContain('Done. The website is updated.');
    expect(textOf(panel().querySelector('.sd-announce'))).toBe('Done. The website is updated.');
    expect(stories).toBe(2);
    expect(api['managementCounts']).toHaveBeenCalled();
    press(buttonNamed(toast, 'Undo'));
    expect(api['managementUndoChange']).toHaveBeenCalledWith(41);
    expect(textOf(panel().querySelector('.sd-toast'))).toContain('Undone.');
    expect(buttonNamed(panel().querySelector('.sd-toast') as HTMLElement, 'Undo')).toBeNull();
    expect(stories).toBe(3);
  });

  it('shows no bar when a side has no ratings, and says whether readers will notice', async () => {
    const preview = removalPreview();
    preview.visibleToReaders = false;
    preview.story.coverageAfter = distribution({ untracked: 2 });
    await open(writableDetail(), { managementPreviewChange: () => of(preview) }, true);
    press(buttonNamed(section('sd-articles'), 'Remove'));
    const box = dialog() as HTMLElement;
    expect(textOf(box)).toContain("Readers won't see a difference.");
    const after = box.querySelectorAll('.cd-bar')[1];
    expect(after.querySelector('app-bias-bar')).toBeNull();
    expect(textOf(after)).toContain('No ratings');
    expect(textOf(after)).toContain('0 Left · 0 Center · 0 Right · 2 unrated');
    expectCleanText(after as HTMLElement, { noPercent: true });
    expectCleanText(box);
  });

  it('reloads the story when it changed after the preview', async () => {
    let stories = 0;
    const page = await open(
      writableDetail(),
      {
        managementStory: () => {
          stories += 1;
          return of(writableDetail());
        },
        managementPreviewChange: () => of(removalPreview()),
        managementApplyChange: () => throwError(() => httpError(409, 'STORY_CHANGED')),
      },
      true,
    );
    press(buttonNamed(section('sd-articles'), 'Remove'));
    type(dialog()?.querySelector('textarea') as HTMLTextAreaElement, 'Wrong story');
    press(buttonNamed(dialog() as HTMLElement, 'Apply change'));
    expect(dialog()).toBeNull();
    expect(textOf(page)).toContain(BLOCKED_REASON_LABELS.STORY_CHANGED);
    expect(page.querySelector('[role="alert"]')).not.toBeNull();
    expect(stories).toBe(2);
    expectCleanText(page);
  });

  it('keeps the dialog open with a plain sentence when applying fails for another reason', async () => {
    await open(
      writableDetail(),
      {
        managementPreviewChange: () => of(removalPreview()),
        managementApplyChange: () => throwError(() => httpError(500)),
      },
      true,
    );
    press(buttonNamed(section('sd-articles'), 'Remove'));
    type(dialog()?.querySelector('textarea') as HTMLTextAreaElement, 'Wrong story');
    press(buttonNamed(dialog() as HTMLElement, 'Apply change'));
    const box = dialog() as HTMLElement;
    expect(box).not.toBeNull();
    expect(textOf(box)).toContain('Something went wrong on the server. Try again in a moment.');
    expectCleanText(box);
  });

  it('explains a refused change and offers only Close', async () => {
    await open(
      writableDetail(),
      {
        managementPreviewChange: () =>
          of({ ...removalPreview(), allowed: false, blockedReason: 'SAME_STORY', visibleToReaders: false }),
      },
      true,
    );
    press(buttonNamed(section('sd-suggested'), 'Preview adding it'));
    expect(api['managementPreviewChange']).toHaveBeenCalledWith(jasmine.objectContaining({ kind: 'ADD_ARTICLE', articleId: 31 }));
    const box = dialog() as HTMLElement;
    expect(textOf(box)).toContain("It's already in this story.");
    expect(Array.from(box.querySelectorAll('button')).map((button) => textOf(button))).toEqual(['Close']);
    expect(box.querySelector('textarea')).toBeNull();
    press(buttonNamed(box, 'Close'));
    expect(dialog()).toBeNull();
  });

  it('closes the dialog with Escape and gives focus back to the button that opened it', async () => {
    await open(writableDetail(), { managementPreviewChange: () => of(removalPreview()) }, true);
    const remove = buttonNamed(section('sd-articles'), 'Remove') as HTMLButtonElement;
    remove.focus();
    press(remove);
    const box = dialog() as HTMLElement;
    box.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    harness.detectChanges();
    await harness.fixture.whenStable();
    expect(dialog()).toBeNull();
    expect(document.activeElement).toBe(remove);
  });

  it('sends each kind of change with what it needs', async () => {
    await open(writableDetail(), { managementPreviewChange: () => of(removalPreview()) }, true);
    const changes = section('sd-change');
    const separate = buttonNamed(changes, 'Separate selected articles') as HTMLButtonElement;
    expect(separate.disabled).toBeTrue();
    expect(textOf(changes)).toContain('Choose at least one article.');
    const boxes = Array.from(section('sd-articles').querySelectorAll<HTMLInputElement>('input[type="checkbox"]'));
    expect(boxes.length).toBe(2);
    boxes.forEach((box) => {
      box.checked = true;
      box.dispatchEvent(new Event('change'));
    });
    harness.detectChanges();
    expect(textOf(changes)).toContain('2 articles selected');
    press(separate);
    expect(api['managementPreviewChange']).toHaveBeenCalledWith(jasmine.objectContaining({ kind: 'SEPARATE_ARTICLES', articleIds: [11, 12], articleId: null }));
    press(buttonNamed(dialog() as HTMLElement, 'Cancel'));

    const add = buttonNamed(changes, 'Preview') as HTMLButtonElement;
    expect(add.disabled).toBeTrue();
    type(changes.querySelector('#sd-add-id') as HTMLInputElement, '1234');
    press(add);
    expect(api['managementPreviewChange']).toHaveBeenCalledWith(jasmine.objectContaining({ kind: 'ADD_ARTICLE', articleId: 1234 }));
    press(buttonNamed(dialog() as HTMLElement, 'Cancel'));

    type(changes.querySelector('#sd-headline') as HTMLInputElement, 'Farm bill clears the Senate');
    press(Array.from(changes.querySelectorAll<HTMLButtonElement>('button')).filter((button) => textOf(button) === 'Preview')[1]);
    expect(api['managementPreviewChange']).toHaveBeenCalledWith(
      jasmine.objectContaining({ kind: 'EDIT_HEADLINE', headline: 'Farm bill clears the Senate', articleIds: [] }),
    );
    press(buttonNamed(dialog() as HTMLElement, 'Cancel'));

    expect(buttonNamed(changes, 'Publish')?.disabled).toBeTrue();
    expect(textOf(changes)).toContain('This story is already published.');
    press(buttonNamed(changes, 'Hide'));
    expect(api['managementPreviewChange']).toHaveBeenCalledWith(jasmine.objectContaining({ kind: 'HIDE_STORY', storyRef: 's1' }));
  });

  it('finds another story to move an article to or to combine with', fakeAsync(() => {
    configure(
      {
        managementStory: () => of(writableDetail()),
        managementStories: (query: { q?: string }) =>
          of(
            storyPage(
              query.q
                ? [storyRow({ ref: 's1', headline: 'Senate passes the farm bill' }), storyRow({ ref: 's2', storyId: 2, headline: 'House takes up the farm bill', articleCount: 3, sourceCount: 2 })]
                : [],
            ),
          ),
        managementPreviewChange: () => of(removalPreview()),
      },
      true,
    );
    void RouterTestingHarness.create('/management/stories/s1').then((created) => (harness = created));
    tick();
    harness.detectChanges();
    press(buttonNamed(section('sd-articles'), 'Move'));
    const picker = section('sd-articles').querySelector('app-mgmt-story-picker') as HTMLElement;
    const input = picker.querySelector('input') as HTMLInputElement;
    expect(textOf(picker.querySelector(`label[for="${input.id}"]`))).toBe('Find a story to move it to');
    type(input, 'farm');
    tick(300);
    harness.detectChanges();
    expect(api['managementStories']).toHaveBeenCalledWith({ q: 'farm', size: 5 });
    const results = Array.from(picker.querySelectorAll('.sp-result')).map((result) => textOf(result));
    expect(results).toEqual(['House takes up the farm bill Published · 3 articles · 2 news sources']);
    press(picker.querySelector('.sp-result') as HTMLButtonElement);
    expect(api['managementPreviewChange']).toHaveBeenCalledWith(
      jasmine.objectContaining({ kind: 'MOVE_ARTICLE', storyRef: 's1', articleId: 11, targetStoryRef: 's2' }),
    );
    press(buttonNamed(dialog() as HTMLElement, 'Cancel'));

    const combine = section('sd-change').querySelector('app-mgmt-story-picker') as HTMLElement;
    const find = combine.querySelector('input') as HTMLInputElement;
    expect(textOf(combine.querySelector(`label[for="${find.id}"]`))).toBe('Find a story');
    type(find, 'house');
    tick(300);
    harness.detectChanges();
    press(combine.querySelector('.sp-result') as HTMLButtonElement);
    expect(api['managementPreviewChange']).toHaveBeenCalledWith(
      jasmine.objectContaining({ kind: 'COMBINE_STORIES', storyRef: 's1', targetStoryRef: 's2', articleId: null }),
    );
    flush();
  }));

  it('turns every change off when the story says read-only mode is on', async () => {
    const page = await open(
      storyDetail({
        story: storyRow({ ref: 's1' }),
        articles: [storyArticle()],
        suggestions: [suggestion()],
        history: [change()],
      }),
      {},
      false,
    );
    const note = page.querySelector('.m-note[role="note"]');
    expect(textOf(note)).toBe(READ_ONLY);
    const changes = section('sd-change');
    expect(Array.from(changes.querySelectorAll('button')).every((button) => button.disabled)).toBeTrue();
    expect(Array.from(changes.querySelectorAll('input')).every((input) => input.disabled)).toBeTrue();
    expect(buttonNamed(section('sd-suggested'), 'Preview adding it')?.disabled).toBeTrue();
    expect(buttonNamed(section('sd-history'), 'Undo')?.disabled).toBeTrue();
    expect(textOf(changes)).toContain('Read-only mode is on.');
    expectCleanText(page);
  });

  it('turns every change off while the site is read-only, even when the story allows changes', async () => {
    const page = await open(writableDetail(), {}, false);
    expect(textOf(page.querySelector('.m-note[role="note"]'))).toBe(READ_ONLY);
    const writes = [
      ...Array.from(section('sd-articles').querySelectorAll<HTMLButtonElement | HTMLInputElement>('button, input')),
      ...Array.from(section('sd-suggested').querySelectorAll<HTMLButtonElement>('button')),
      ...Array.from(section('sd-change').querySelectorAll<HTMLButtonElement | HTMLInputElement>('button, input')),
      ...Array.from(section('sd-history').querySelectorAll<HTMLButtonElement>('button')),
    ];
    expect(writes.length).toBeGreaterThan(10);
    expect(writes.filter((control) => !control.disabled).map((control) => textOf(control) || control.id || control.type)).toEqual([]);
    expect(textOf(section('sd-change'))).toContain('Read-only mode is on.');

    TestBed.inject(ManagementLiveService).readOnly.set(false);
    harness.detectChanges();
    expect(page.querySelector('.m-note[role="note"]')).toBeNull();
    expect(buttonNamed(section('sd-articles'), 'Remove')?.disabled).toBeFalse();
    expect(buttonNamed(section('sd-change'), 'Hide')?.disabled).toBeFalse();
  });

  it('lists changes newest first and undoes one after a confirmation', async () => {
    let stories = 0;
    const history = [
      change({ id: 5, kind: 'APPROVE_ARTICLE', automatic: true, actor: null, at: '2026-12-17T19:00:00.000Z', previousValue: 'PENDING', updatedValue: 'APPROVED', reason: null, reversible: false }),
      change({ id: 7, at: '2026-12-17T20:30:00.000Z' }),
      change({ id: 6, kind: 'EDIT_HEADLINE', at: '2026-12-17T20:00:00.000Z', previousValue: 'Old headline', updatedValue: 'New headline', reversible: false, reversed: true }),
    ];
    const page = await open(
      writableDetail({ history }),
      {
        managementStory: () => {
          stories += 1;
          return of(writableDetail({ history }));
        },
        managementUndoChange: () => of({ changeId: 8, reversible: false, storyRef: 's1', otherStoryRef: null }),
      },
      true,
    );
    const items = Array.from(section('sd-history').querySelectorAll('li')).map((item) => textOf(item));
    expect(items[0]).toContain('Hid the story');
    expect(items[0]).toContain('admin@example.test');
    expect(items[0]).toContain('Published → Hidden');
    expect(items[0]).toContain('Reason: Duplicate of another story');
    expect(items[1]).toContain('Edited the headline Undone');
    expect(items[1]).toContain('Old headline → New headline');
    expect(items[2]).toContain('Approved an article');
    expect(items[2]).toContain('Automatic');
    expect(items[2]).toContain('Waiting for review → In this story');
    expect(Array.from(section('sd-history').querySelectorAll('button')).map((button) => textOf(button))).toEqual(['Undo']);

    press(buttonNamed(section('sd-history'), 'Undo'));
    expect(textOf(section('sd-history'))).toContain('Undo this change?');
    press(buttonNamed(section('sd-history'), 'Cancel'));
    expect(textOf(section('sd-history'))).not.toContain('Undo this change?');
    expect(api['managementUndoChange']).not.toHaveBeenCalled();

    press(buttonNamed(section('sd-history'), 'Undo'));
    press(buttonNamed(section('sd-history'), 'Confirm'));
    expect(api['managementUndoChange']).toHaveBeenCalledWith(7);
    expect(textOf(page.querySelector('.sd-toast'))).toContain('Undone.');
    expect(stories).toBe(2);
    expectCleanText(page);
  });

  it('refetches the open story only when an event concerns it, keeping it on screen meanwhile', async () => {
    const replies = new Subject<ManagementStoryDetail>();
    let calls = 0;
    const page = await open(storyDetail({ story: storyRow({ ref: 's1', headline: 'Senate passes the farm bill' }) }), {
      managementStory: () => {
        calls += 1;
        return calls === 1 ? of(storyDetail({ story: storyRow({ ref: 's1', headline: 'Senate passes the farm bill' }) })) : replies;
      },
    });
    const live = TestBed.inject(ManagementLiveService);
    const event = { seq: 1, type: 'ARTICLE_JOINED' as const, category: 'GROUPING' as const, at: NOW, articleId: 11, sourceCode: 'npr' };
    live.publish({ kind: 'events', events: [{ ...event, storyRef: 's2' }, { ...event, storyRef: null }] });
    harness.detectChanges();
    expect(calls).toBe(1);
    live.publish({ kind: 'events', events: [{ ...event, storyRef: 's1' }] });
    harness.detectChanges();
    expect(calls).toBe(2);
    expect(textOf(page.querySelector('h2'))).toBe('Senate passes the farm bill');
    expect(page.querySelector('.m-skeleton')).toBeNull();
    replies.next(storyDetail({ story: storyRow({ ref: 's1', headline: 'Senate passes the farm bill, 68 to 31', articleCount: 2 }) }));
    harness.detectChanges();
    expect(textOf(page.querySelector('h2'))).toBe('Senate passes the farm bill, 68 to 31');
    expect(textOf(page.querySelector('.sd-facts'))).toContain('2 articles');
    live.publish({ kind: 'refresh', manual: true });
    expect(calls).toBe(3);
  });

  it('says plainly when the story is gone', async () => {
    configure({ managementStory: () => throwError(() => httpError(404)) }, null);
    harness = await RouterTestingHarness.create('/management/stories/s404');
    const page = panel();
    expect(textOf(page)).toContain("We couldn't find that story. It may have been removed.");
    expect(linkNamed(page, 'Back to the list of stories')?.getAttribute('href')).toBe('/management/stories');
    expectCleanText(page);
  });

  it('opens the story under its new reference when a change publishes it', async () => {
    const answer = (ref: string) =>
      writableDetail({
        story: ref.startsWith('e')
          ? storyRow({ ref, storyId: null, eventId: 9, status: 'NOT_PUBLISHED' })
          : storyRow({ ref, storyId: 40, eventId: 9, status: 'PUBLISHED' }),
      });
    await open(
      answer('e9'),
      {
        managementStory: (ref: string) => of(answer(ref)),
        managementPreviewChange: () => of({ ...removalPreview(), kind: 'ADD_ARTICLE' }),
        managementApplyChange: () => of({ changeId: 50, reversible: true, storyRef: 's40', otherStoryRef: null }),
      },
      true,
    );
    const changes = section('sd-change');
    type(changes.querySelector('#sd-add-id') as HTMLInputElement, '77');
    press(buttonNamed(changes, 'Preview'));
    type(dialog()?.querySelector('textarea') as HTMLTextAreaElement, 'Same vote');
    press(buttonNamed(dialog() as HTMLElement, 'Apply change'));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(TestBed.inject(Router).url).toBe('/management/stories/s40');
    expect(api['managementStory']).toHaveBeenCalledWith('s40');
    expect(textOf(panel().querySelector('.sd-meta'))).toContain('Story ID 40');
    expect(textOf(panel().querySelector('.sd-toast'))).toContain('Done. The website is updated.');
  });
});
