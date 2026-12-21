import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { EditorialNote, Story } from '../../models';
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

  function setup(excerpt: string | null, untracked = 0): ComponentFixture<StoryComponent> {
    TestBed.configureTestingModule({
      imports: [StoryComponent],
      providers: [
        provideRouter([]),
        {
          provide: StoryApiService,
          useValue: { get: () => of(story(excerpt, untracked)), list: () => of([]) },
        },
        {
          provide: ReadingHistoryService,
          useValue: { record: () => undefined },
        },
        {
          provide: ActivatedRoute,
          useValue: { paramMap: of(convertToParamMap({ id: '1' })) },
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
    expect(root.textContent).toContain('Story briefing');
    expect(root.textContent).toContain('How it’s being covered');
    expect(root.textContent).toContain('Coverage breakdown');
    expect(root.textContent).toContain('1 publication');
    expect(root.textContent).toContain('Sources and evidence');
    expect(root.textContent).toContain('All stories');
    expect(root.textContent).not.toContain('Bias Distribution');
    expect(root.textContent).not.toContain('Coverage Details');
    expect(root.querySelector('section[aria-label="Sources"]')).not.toBeNull();
    expect(root.querySelector('.source-index ol')).not.toBeNull();
    expect(root.textContent).not.toContain('What do we know?');
    expect(root.textContent).not.toContain('Documented fact');
    expect(root.textContent).not.toContain('independently verified');
    const title = root.querySelector('#story-title');
    const coverage = root.querySelector('#coverage');
    expect(title && coverage && (title.compareDocumentPosition(coverage) & Node.DOCUMENT_POSITION_FOLLOWING)).toBeTruthy();
    expect(root.querySelector('#coverage')?.textContent).toContain('All');
    expect(root.querySelector('#coverage')?.textContent).toContain('Left');
    expect(root.querySelector('#coverage')?.textContent).toContain('Untracked');
  });

  it('shows an attributed dek and photo when the report has them', () => {
    const fixture = setup('The Senate passed the aviation safety bill after a short debate.');
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.dek')?.textContent).toContain('The Senate passed the aviation safety bill after a short debate.');
    expect(root.querySelector('.dek a')?.textContent?.trim()).toBe('Reuters');
    expect(root.querySelector('.story-photo img')?.getAttribute('src')).toBe('https://example.com/aviation.jpg');
    expect(root.textContent).not.toContain('Reports on aviation safety bill.');
  });

  it('lists coverage counts with API percents after the briefing', () => {
    const fixture = setup(null, 1);
    const card = fixture.nativeElement.querySelector('.coverage-details') as HTMLElement;
    const rows = [...card.querySelectorAll('dl div')].map((item) => ({
      label: item.querySelector('dt')?.textContent?.trim(),
      value: item.querySelector('dd')?.textContent?.trim(),
    }));
    expect(rows).toContain({ label: 'Center', value: '1 · 100%' });
    expect(rows).toContain({ label: 'Rated articles', value: '1' });
    expect(rows).toContain({ label: 'Untracked', value: '1' });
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
});
