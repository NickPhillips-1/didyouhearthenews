import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DatePipe } from '@angular/common';
import { ActivatedRoute, convertToParamMap, ParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { BiasDistribution, BiasSide, FeedItem, RatedSource, StorySummary } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { HomeComponent } from './home.component';

describe('HomeComponent', () => {
  let fixture: ComponentFixture<HomeComponent>;
  let queryParamMap: BehaviorSubject<ParamMap>;
  let feed: jasmine.Spy;

  function setup(listResult: Observable<StorySummary[]>, feedResult: Observable<FeedItem[]>): void {
    queryParamMap = new BehaviorSubject(convertToParamMap({}));
    feed = jasmine.createSpy('feed').and.returnValue(feedResult);
    TestBed.configureTestingModule({
      imports: [HomeComponent],
      providers: [
        provideRouter([]),
        {
          provide: StoryApiService,
          useValue: {
            list: () => listResult,
            feed
          }
        },
        {
          provide: ActivatedRoute,
          useValue: {
            queryParamMap,
            snapshot: { fragment: null }
          }
        }
      ]
    });
    fixture = TestBed.createComponent(HomeComponent);
    fixture.detectChanges();
  }

  it('shows both empty messages and a Latest region', () => {
    setup(of<StorySummary[]>([]), of<FeedItem[]>([]));

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('No stories yet');
    expect(root.textContent).toContain('No articles in the last day.');
    expect(root.querySelector('[role="status"]')?.textContent?.trim()).toBe('No stories yet.');
    expect(root.querySelector('section[aria-label="Latest"]')).not.toBeNull();
  });

  it('renders a feed link and omits time when publishedAt is null', () => {
    const undated: FeedItem = {
      publisherName: 'NPR',
      headline: 'Council sets the housing vote',
      publishedAt: null,
      url: 'https://example.com/housing'
    };
    const dated: FeedItem = {
      publisherName: 'WESA',
      headline: 'River talks resume',
      publishedAt: '2026-11-29T15:04:00.000Z',
      url: 'https://example.com/river'
    };
    setup(of<StorySummary[]>([]), of([undated, dated]));

    const latest = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="Latest"]'
    ) as HTMLElement;
    const rows = Array.from(latest.querySelectorAll('li'));
    const undatedRow = rows.find((row) => row.textContent?.includes(undated.headline)) as HTMLElement;
    const datedRow = rows.find((row) => row.textContent?.includes(dated.headline)) as HTMLElement;

    expect(undatedRow.textContent).toContain('NPR');
    const link = undatedRow.querySelector('a') as HTMLAnchorElement;
    expect(link.textContent?.trim()).toBe(undated.headline);
    expect(link.getAttribute('href')).toBe(undated.url);
    expect(link.getAttribute('target')).toBe('_blank');
    expect(link.getAttribute('rel')).toBe('noopener');
    expect(undatedRow.querySelector('time')).toBeNull();

    const formatted = new DatePipe('en-US').transform(dated.publishedAt, 'short') ?? '';
    expect(formatted).not.toBe('');
    expect(datedRow.querySelector('time')?.textContent?.trim()).toBe(formatted);
    expect(datedRow.textContent).toContain('WESA');
  });

  it('keeps the stories alert when the feed also fails', () => {
    setup(throwError(() => new Error('stories down')), throwError(() => new Error('feed down')));

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Could not load articles.');
    expect(root.textContent).toContain('Could not load stories. Is the backend running?');
    expect(root.querySelector('section.front > p[role="alert"]')?.textContent?.trim()).toBe(
      'Could not load stories. Is the backend running?'
    );
  });

  it('calls feed once when query params change', () => {
    const item: FeedItem = {
      publisherName: 'NPR',
      headline: 'Council sets the housing vote',
      publishedAt: null,
      url: 'https://example.com/housing'
    };
    setup(of<StorySummary[]>([]), of([item]));

    expect(feed).toHaveBeenCalledTimes(1);
    queryParamMap.next(convertToParamMap({ topic: 'politics', subtopic: 'elections', q: 'vote' }));
    fixture.detectChanges();
    expect(feed).toHaveBeenCalledTimes(1);

    const latest = (fixture.nativeElement as HTMLElement).querySelector('section[aria-label="Latest"]');
    expect(latest?.textContent).toContain(item.headline);
    expect(latest?.textContent).toContain(item.publisherName);
  });

  it('keeps a single untracked article quiet', () => {
    const solo = story({
      id: 1,
      title: 'Solo brief',
      articleCount: 1,
      distribution: bias({ untracked: 1 })
    });
    setup(of([solo]), of([]));

    expect(fixture.componentInstance.sourceLine(solo)).toBeNull();
    const hero = heroOf(fixture);
    expect(hero.querySelector('app-bias-bar')).toBeNull();
    expect(hero.querySelector('.source-line')).toBeNull();
    expect(hero.querySelector('.counts')).toBeNull();
    expect(hero.querySelector('.unrated')).toBeNull();
    expect(hero.textContent).not.toContain('1 source');
    expect(hero.textContent).not.toContain('No tracked sources');
    expect(hero.textContent).not.toContain('unrated');
  });

  it('uses sourceLine on an untracked lead and hides the strip', () => {
    const lead = story({
      id: 2,
      title: 'Two wires, no rating',
      articleCount: 2,
      distribution: bias({ untracked: 2 })
    });
    setup(of([lead]), of([]));

    expect(fixture.componentInstance.sourceLine(lead)).toBe('2 sources');
    const hero = heroOf(fixture);
    expect(hero.querySelector('app-bias-bar')).toBeNull();
    expect(hero.querySelector('.strip')).toBeNull();
    expect(hero.querySelector('.source-line')?.textContent?.trim()).toBe('2 sources');
    expect(hero.querySelector('.counts')).toBeNull();
    expect(hero.querySelector('.unrated')).toBeNull();
    expect(hero.textContent).not.toContain('No tracked sources');
    expect(hero.textContent).not.toContain('unrated');
  });

  it('keeps labelled percents on a tracked lead', () => {
    const lead = story({
      id: 3,
      title: 'Tracked lead',
      articleCount: 3,
      summary: 'The lead dek stays at the hero size.',
      distribution: bias({
        left: 1,
        center: 1,
        right: 1,
        trackedTotal: 3,
        leftPct: 34,
        centerPct: 33,
        rightPct: 33
      }),
      sources: [rated('LEFT', 'CNN'), rated('CENTER', 'Reuters'), rated('RIGHT', 'Fox News')]
    });
    setup(of([lead]), of([]));

    const hero = heroOf(fixture);
    const labels = hero.querySelector('.strip-labels');
    expect(hero.querySelector('.bar.strip')).not.toBeNull();
    expect(labels?.textContent).toContain('Left 34%');
    expect(labels?.textContent).toContain('Center 33%');
    expect(labels?.textContent).toContain('Right 33%');
    expect(hero.querySelector('.dek')?.textContent?.trim()).toBe('The lead dek stays at the hero size.');
    expect(hero.querySelector('.counts')?.textContent?.trim()).toBe('1 Left · 1 Center · 1 Right');
  });

  it('renders Gaps and More stories through one card', () => {
    const lead = story({
      id: 10,
      title: 'Front lead',
      articleCount: 3,
      distribution: bias({
        left: 1,
        center: 1,
        right: 1,
        trackedTotal: 3,
        leftPct: 34,
        centerPct: 33,
        rightPct: 33
      }),
      sources: [rated('LEFT', 'CNN'), rated('CENTER', 'Reuters'), rated('RIGHT', 'Fox News')]
    });
    const gap = story({
      id: 11,
      title: 'Gap story',
      articleCount: 3,
      distribution: bias({ right: 3, trackedTotal: 3, rightPct: 100 }),
      sources: [rated('RIGHT', 'Fox News'), rated('RIGHT', 'New York Post'), rated('RIGHT', 'Daily Wire')]
    });
    const solo = story({
      id: 12,
      title: 'One untracked',
      articleCount: 1,
      imageUrl: 'https://example.com/one.jpg',
      distribution: bias({ untracked: 1 })
    });
    const pair = story({
      id: 13,
      title: 'Two untracked',
      articleCount: 2,
      distribution: bias({ untracked: 2 })
    });
    const wire = story({
      id: 14,
      title: 'Wire note',
      articleCount: 1,
      summary: 'A tracked sentence for the tile.',
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 }),
      sources: [rated('CENTER', 'Reuters'), rated('CENTER', 'Reuters')]
    });
    const repeat = story({
      id: 15,
      title: 'Repeat wire',
      articleCount: 3,
      distribution: bias({ center: 3, trackedTotal: 3, centerPct: 100 }),
      sources: [rated('CENTER', 'Reuters'), rated('CENTER', 'Reuters'), rated('CENTER', 'AP')]
    });
    const mixed = story({
      id: 16,
      title: 'Mixed desk',
      articleCount: 4,
      distribution: bias({ center: 1, untracked: 3, trackedTotal: 1, centerPct: 100 }),
      sources: [rated('CENTER', 'AP')]
    });
    const many = story({
      id: 17,
      title: 'Many desks',
      articleCount: 5,
      distribution: bias({
        left: 2,
        center: 2,
        right: 1,
        trackedTotal: 5,
        leftPct: 40,
        centerPct: 40,
        rightPct: 20
      }),
      sources: [
        rated('CENTER', 'Reuters'),
        rated('CENTER', 'AP'),
        rated('LEFT', 'CNN'),
        rated('LEFT', 'The New York Times'),
        rated('RIGHT', 'Fox News')
      ]
    });
    const blankName = story({
      id: 18,
      title: 'Blank name',
      articleCount: 2,
      distribution: bias({ untracked: 2 }),
      sources: [rated('CENTER', '   ')]
    });

    setup(of([lead, gap, solo, pair, wire, repeat, mixed, many, blankName]), of([]));

    const home = fixture.componentInstance;
    expect(home.sourceLine(solo)).toBeNull();
    expect(home.sourceLine(pair)).toBe('2 sources');
    expect(home.sourceLine(blankName)).toBe('2 sources');
    expect(home.sourceLine(wire)).toBe('Reuters');
    expect(home.sourceLine(repeat)).toBe('Reuters, AP · 3 sources');
    expect(home.sourceLine(mixed)).toBe('AP · 4 sources');
    expect(home.sourceLine(many)).toBe('Reuters, AP, CNN · 5 sources');
    expect(home.sourceLine(gap)).toBe('Fox News, New York Post, Daily Wire');

    const gaps = (fixture.nativeElement as HTMLElement).querySelector('#blindspot') as HTMLElement;
    const more = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="More stories"]'
    ) as HTMLElement;
    expect(gaps.querySelector('.section-note')?.textContent?.trim()).toBe(
      'Stories covered mostly by one side.'
    );

    const gapCard = cardIn(gaps, 'Gap story');
    const moreCard = cardIn(more, 'One untracked');
    expect(gapCard.tagName).toBe('A');
    expect(moreCard.tagName).toBe('A');
    expect(gapCard.querySelectorAll('a').length).toBe(0);
    expect(moreCard.querySelectorAll('a').length).toBe(0);
    expect(gapCard.getAttribute('href')).toBe('/stories/11');
    expect(moreCard.getAttribute('href')).toBe('/stories/12');
    expect(gapCard.querySelector('h2.story-title')).not.toBeNull();
    expect(moreCard.querySelector('h2.story-title')).not.toBeNull();

    const cards = Array.from(gaps.querySelectorAll('a.card')).concat(
      Array.from(more.querySelectorAll('a.card'))
    );
    expect(cards.length).toBe(8);
    for (const tile of cards) {
      expect(tile.textContent).not.toContain('No tracked sources');
      expect(tile.textContent?.toLowerCase()).not.toContain('unrated');
      expect(tile.textContent).not.toContain('1 source');
      expect(tile.querySelector('.strip-labels')).toBeNull();
      expect(tile.querySelector('.bar.strip')).toBeNull();
    }

    expect(cardIn(more, 'One untracked').querySelector('.source-line')).toBeNull();
    expect(cardIn(more, 'One untracked').querySelector('img')?.getAttribute('src')).toBe(
      'https://example.com/one.jpg'
    );
    expect(cardIn(more, 'One untracked').querySelector('.card-dek')).toBeNull();
    expect(cardIn(more, 'Two untracked').querySelector('.source-line')?.textContent?.trim()).toBe('2 sources');
    expect(cardIn(more, 'Two untracked').querySelector('app-bias-bar')).toBeNull();
    expect(cardIn(more, 'Blank name').querySelector('.source-line')?.textContent?.trim()).toBe('2 sources');

    const wireCard = cardIn(more, 'Wire note');
    expect(wireCard.querySelector('.card-dek')?.textContent?.trim()).toBe('A tracked sentence for the tile.');
    expect(wireCard.querySelector('.dek')).toBeNull();
    const bar = wireCard.querySelector('.bar') as HTMLElement;
    expect(bar).not.toBeNull();
    expect(bar.classList.contains('compact')).toBeTrue();
    expect(bar.getAttribute('role')).toBe('img');
    expect(bar.getAttribute('aria-label')).toBe('Left 0%, Center 100%, Right 0%');
    expect(wireCard.textContent).not.toContain('Center 100%');
    expect(wireCard.querySelector('.source-line')?.textContent?.trim()).toBe('Reuters');

    expect(cardIn(more, 'Repeat wire').querySelector('.source-line')?.textContent?.trim()).toBe(
      'Reuters, AP · 3 sources'
    );
    expect(cardIn(more, 'Mixed desk').querySelector('.source-line')?.textContent?.trim()).toBe('AP · 4 sources');
    expect(cardIn(more, 'Many desks').querySelector('.source-line')?.textContent?.trim()).toBe(
      'Reuters, AP, CNN · 5 sources'
    );
    expect(cardIn(more, 'Many desks').textContent).not.toContain('The New York Times');

    const gapBar = gapCard.querySelector('.bar') as HTMLElement;
    expect(gapBar.getAttribute('role')).toBe('img');
    expect(gapBar.getAttribute('aria-label')).toBe('Left 0%, Center 0%, Right 100%');
    expect(gapCard.querySelector('.strip-labels')).toBeNull();
    expect(gapCard.querySelector('.source-line')?.textContent?.trim()).toBe(
      'Fox News, New York Post, Daily Wire'
    );
  });
});

function heroOf(fixture: ComponentFixture<HomeComponent>): HTMLElement {
  return fixture.nativeElement.querySelector('.hero') as HTMLElement;
}

function cardIn(section: ParentNode, title: string): HTMLElement {
  const found = Array.from(section.querySelectorAll('a.card')).find(
    (card) => card.querySelector('.story-title')?.textContent?.trim() === title
  );
  expect(found).withContext(title).not.toBeNull();
  return found as HTMLElement;
}

function bias(partial: Partial<BiasDistribution> = {}): BiasDistribution {
  return {
    left: 0,
    center: 0,
    right: 0,
    untracked: 0,
    trackedTotal: 0,
    leftPct: 0,
    centerPct: 0,
    rightPct: 0,
    ...partial
  };
}

function rated(side: BiasSide, outletName: string): RatedSource {
  return { side, outletName };
}

function story(partial: Partial<StorySummary> & Pick<StorySummary, 'id' | 'title'>): StorySummary {
  return {
    createdAt: '2026-11-29T12:00:00.000Z',
    articleCount: 1,
    distribution: bias({ untracked: 1 }),
    imageUrl: null,
    summary: null,
    difference: [],
    sources: [],
    sides: [],
    ...partial
  };
}
