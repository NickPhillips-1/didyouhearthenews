import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { EditorialNote, Story, StorySummary } from '../../models';
import { ReadingHistoryService } from '../../reading-history.service';
import { StoryApiService } from '../../story-api.service';
import { briefingView, reportedText } from './briefing';
import { StoryComponent } from './story.component';

describe('StoryComponent', () => {
  function story(excerpt: string | null, untracked = 0): Story {
    return {
      id: 1,
      title: 'Senate passes the aviation safety bill',
      summary: 'Reports on aviation safety bill.',
      origin: 'CLUSTERED',
      createdAt: '2026-03-01T12:00:00Z',
      distribution: {
        left: 0,
        center: 1,
        right: 0,
        untracked,
        trackedTotal: 1,
        leftPct: 0,
        centerPct: 100,
        rightPct: 0,
      },
      articles: [
        {
          id: 5,
          url: 'https://www.reuters.com/cluster/aviation',
          domain: 'reuters.com',
          title: 'Senate passes the aviation safety bill',
          excerpt,
          imageUrl: excerpt ? 'https://example.com/aviation.jpg' : null,
          publishedAt: null,
          outletName: 'Reuters',
          bias: 'CENTER',
          biasLabel: 'Center',
          displayBias: 'CENTER',
          fetchStatus: 'OK',
          fetchError: null,
        },
      ],
    };
  }

  function summary(partial: Partial<StorySummary> & Pick<StorySummary, 'id' | 'title'>): StorySummary {
    return {
      createdAt: '2026-03-01T12:00:00Z',
      articleCount: 1,
      distribution: {
        left: 0,
        center: 1,
        right: 0,
        untracked: 0,
        trackedTotal: 1,
        leftPct: 0,
        centerPct: 100,
        rightPct: 0,
      },
      imageUrl: null,
      summary: null,
      difference: [],
      sources: [],
      sides: [],
      ...partial,
    };
  }

  function setup(
    excerpt: string | null,
    untracked = 0,
    options: { story?: Story; catalog?: StorySummary[] } = {},
  ): ComponentFixture<StoryComponent> {
    const current = options.story ?? story(excerpt, untracked);
    TestBed.configureTestingModule({
      imports: [StoryComponent],
      providers: [
        provideRouter([]),
        {
          provide: StoryApiService,
          useValue: { get: () => of(current), list: () => of(options.catalog ?? []) },
        },
        {
          provide: ReadingHistoryService,
          useValue: { record: () => undefined },
        },
        {
          provide: AccountApiService,
          useValue: { account: signal(null) },
        },
        {
          provide: ActivatedRoute,
          useValue: { paramMap: of(convertToParamMap({ id: String(current.id) })) },
        },
      ],
    });
    const fixture = TestBed.createComponent(StoryComponent);
    fixture.detectChanges();
    return fixture;
  }

  it('opens on the event and falls back to the headline', () => {
    const fixture = setup(null);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('#story-title')?.textContent?.trim()).toBe(
      'Senate passes the aviation safety bill',
    );
    expect(root.textContent).not.toContain('How it’s being covered');
    expect(root.querySelector('#coverage')?.getAttribute('aria-label')).toBe('Coverage comparison');
    expect(root.textContent).toContain('Coverage breakdown');
    expect(root.textContent).toContain('1 publication');
    expect(root.querySelector('.story-when')).not.toBeNull();
    expect(root.textContent).not.toContain('Bias Distribution');
    expect(root.textContent).not.toContain('Coverage Details');
    expect(root.querySelector('section[aria-label="Sources"]')).not.toBeNull();
    expect(root.textContent).not.toContain('What do we know?');
    expect(root.textContent).not.toContain('Documented fact');
    expect(root.textContent).not.toContain('independently verified');
    const title = root.querySelector('#story-title');
    const coverage = root.querySelector('#coverage');
    expect(title && coverage && (title.compareDocumentPosition(coverage) & Node.DOCUMENT_POSITION_FOLLOWING)).toBeTruthy();
    expect(root.querySelector('.coverage-chips')).toBeNull();
    expect(root.querySelector('#coverage')?.textContent).toContain('All');
    expect(root.querySelector('#coverage')?.textContent).toContain('Left');
    expect(root.querySelector('#coverage')?.textContent).toContain('Center');
    expect(root.querySelector('#coverage')?.textContent).toContain('Right');
    expect(root.querySelector('#coverage .lean-switch')?.textContent).not.toContain('Untracked');
  });

  it('opens on the headline and photo without a dek under the title', () => {
    const fixture = setup('The Senate passed the aviation safety bill after a short debate.');
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.dek')).toBeNull();
    expect(root.querySelector('.story-photo img')?.getAttribute('src')).toBe('https://example.com/aviation.jpg');
    expect(root.querySelector('.story-photo figcaption')).toBeNull();
    expect(root.querySelector('.briefing-points')).toBeNull();
    expect(root.textContent).not.toContain('Image from');
    expect(root.textContent).not.toContain('Reports on aviation safety bill.');
    const title = root.querySelector('#story-title');
    const coverage = root.querySelector('#coverage');
    const photo = root.querySelector('.story-photo');
    expect(root.querySelector('.coverage-chips')).toBeNull();
    expect(title && coverage && (title.compareDocumentPosition(coverage) & Node.DOCUMENT_POSITION_FOLLOWING)).toBeTruthy();
    expect(coverage && photo && (coverage.compareDocumentPosition(photo) & Node.DOCUMENT_POSITION_FOLLOWING)).toBeTruthy();
  });

  it('lists coverage counts with API percents after the briefing', () => {
    const fixture = setup(null, 1);
    const card = fixture.nativeElement.querySelector('.coverage-details') as HTMLElement;
    const rows = [...card.querySelectorAll('dl div')].map((item) => {
      const cells = [...item.querySelectorAll('dd')].map((cell) => cell.textContent?.replace(/\s+/g, ' ').trim());
      return {
        label: item.querySelector('dt')?.textContent?.trim(),
        count: cells[0],
        share: cells[1] || undefined,
      };
    });
    expect(card.textContent).toContain('Articles');
    expect(card.textContent).toContain('Share');
    expect(rows).toContain({ label: 'Center', count: '1 articles', share: '100%' });
    expect(rows).toContain({ label: 'Rated articles', count: '1', share: undefined });
    expect(rows).toContain({ label: 'Untracked', count: '1', share: undefined });
    expect(card.querySelector('app-bias-bar')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('app-bias-distribution')).toBeNull();
    const title = fixture.nativeElement.querySelector('#story-title');
    expect(title.compareDocumentPosition(card) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('keeps allegations separate and links a primary record only once', () => {
    const event = story(null);
    const record: EditorialNote = {
      kind: 'ALLEGATION', text: 'An allegation in a filing.', primary: true, at: null,
      url: 'https://record.example/filing', source: 'Court filing', imageUrl: null, alt: null
    };
    event.notes = [record, { ...record, kind: 'QUESTION', text: 'Which records support this?' },
      { ...record, kind: 'CORRECTION', text: 'Earlier date corrected.', at: '2025-01-01T00:00:00Z' }];
    const view = briefingView(event);
    expect(view.facts.map((note) => view.label(note))).toEqual(['Allegation']);
    expect(view.changes.map((note) => note.kind)).toEqual(['CORRECTION']);
  });

  it('keeps decimals and abbreviations intact in attributed text', () => {
    const account = 'Officials reported a new estimate for the U.S. budget of $12.5 billion.';
    const article = story(account + ' The vote is pending.').articles[0];
    expect(reportedText(article)).toBe(account);
  });

  it('does not invent coverage for an empty event', () => {
    const view = briefingView({ ...story(null), articles: [] });
    expect(view.latest).toBe(0);
    expect(view.lead).toBeUndefined();
    expect(view.summary).toBeUndefined();
    expect(view.coverage).toEqual([]);
  });

  it('keeps space between How we analyzed this story and the open panel', () => {
    const fixture = setup(null);
    const root = fixture.nativeElement as HTMLElement;
    const toggle = root.querySelector('.method-toggle') as HTMLButtonElement;
    toggle.click();
    fixture.detectChanges();

    const panel = root.querySelector('.method-panel') as HTMLElement;
    expect(panel).not.toBeNull();
    const gap = panel.getBoundingClientRect().top - toggle.getBoundingClientRect().bottom;
    expect(gap).toBeGreaterThan(8);
  });

  it('lists the matching desk under Similar News Topics', () => {
    const event = story(null);
    event.title = 'Mortgage rates stuck above 7 percent';
    const fixture = setup(null, 0, { story: event });
    const root = fixture.nativeElement as HTMLElement;
    const similar = root.querySelector('.story-similar') as HTMLElement;
    expect(similar).not.toBeNull();
    expect(similar.textContent).toContain('Similar News Topics');
    expect(similar.textContent).toContain('Economy');
    expect(similar.textContent).not.toContain('Technology');
    expect(similar.textContent).not.toContain('Business');
    expect(similar.textContent).not.toContain('Politics');
    expect(similar.textContent).not.toContain('Media');
    const stack = root.querySelector('.coverage-stack') as HTMLElement;
    const breakdown = root.querySelector('.coverage-details') as HTMLElement;
    expect(stack.contains(similar)).toBeTrue();
    expect(breakdown.compareDocumentPosition(similar) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('omits Similar News Topics when the title matches no desk', () => {
    const event = story(null);
    event.title = 'Council sets the housing vote';
    const fixture = setup(null, 0, { story: event });
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).not.toContain('Similar News Topics');
    expect(root.querySelector('.story-similar')).toBeNull();
  });

  it('lists More stories like this only when another title is similar', () => {
    const event = story(null);
    event.title = 'Federal regulators shut Indiana bank';
    const similar = summary({ id: 2, title: 'Federal regulators close another bank' });
    const unrelated = summary({ id: 3, title: 'Council sets the housing vote' });
    const withPair = setup(null, 0, { story: event, catalog: [summary({ id: 1, title: event.title }), similar, unrelated] });
    const paired = withPair.nativeElement as HTMLElement;
    expect(paired.textContent).toContain('More stories like this');
    expect(paired.textContent).toContain('Federal regulators close another bank');
    expect(paired.textContent).not.toContain('Council sets the housing vote');
    const stack = paired.querySelector('.coverage-stack') as HTMLElement;
    const related = paired.querySelector('.related') as HTMLElement;
    const breakdown = paired.querySelector('.coverage-details') as HTMLElement;
    expect(stack.contains(related)).toBeTrue();
    expect(breakdown.compareDocumentPosition(related) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

    TestBed.resetTestingModule();
    const alone = setup(null, 0, { story: event, catalog: [summary({ id: 1, title: event.title }), unrelated] });
    expect((alone.nativeElement as HTMLElement).textContent).not.toContain('More stories like this');
  });
});
