import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DatePipe } from '@angular/common';
import { ActivatedRoute, convertToParamMap, ParamMap, provideRouter, Router } from '@angular/router';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { BiasDistribution, BiasSide, FeedItem, RatedSource, Story, StorySummary } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { HomeComponent } from './home.component';

describe('HomeComponent', () => {
  let fixture: ComponentFixture<HomeComponent>;
  let queryParamMap: BehaviorSubject<ParamMap>;
  let feed: jasmine.Spy;
  let create: jasmine.Spy;

  function setup(listResult: Observable<StorySummary[]>, feedResult: Observable<FeedItem[]>): void {
    queryParamMap = new BehaviorSubject(convertToParamMap({}));
    feed = jasmine.createSpy('feed').and.returnValue(feedResult);
    create = jasmine.createSpy('create').and.returnValue(of({ id: 44 } as Story));
    TestBed.configureTestingModule({
      imports: [HomeComponent],
      providers: [
        provideRouter([]),
        {
          provide: StoryApiService,
          useValue: {
            list: () => listResult,
            feed,
            create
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
      url: 'https://example.com/housing',
      imageUrl: 'https://example.com/housing.jpg',
      distribution: bias({ untracked: 1 }),
      storyId: 12
    };
    const dated: FeedItem = {
      publisherName: 'WESA',
      headline: 'River talks resume',
      publishedAt: '2026-11-29T15:04:00.000Z',
      url: 'https://example.com/river',
      imageUrl: null,
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 }),
      storyId: null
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
    expect(link.querySelector('.latest-headline')?.textContent?.trim()).toBe(undated.headline);
    expect(link.getAttribute('href')).toBe('/stories/12');
    expect(link.getAttribute('target')).toBeNull();
    expect(link.getAttribute('rel')).toBeNull();
    expect(undatedRow.querySelector('img')?.getAttribute('src')).toBe(undated.imageUrl);
    expect(undatedRow.querySelector('time')).toBeNull();
    expect(datedRow.querySelector('img')).toBeNull();

    const formatted = new DatePipe('en-US').transform(dated.publishedAt, 'short') ?? '';
    expect(formatted).not.toBe('');
    expect(datedRow.querySelector('time')?.textContent?.trim()).toBe(formatted);
    expect(datedRow.textContent).toContain('WESA');
    expect(datedRow.querySelector('a')?.getAttribute('href')).toBeNull();
    expect(datedRow.querySelector('a')?.getAttribute('target')).toBeNull();
  });

  it('opens a new story from a Latest headline that has none', () => {
    const fresh: FeedItem = {
      publisherName: 'CNN',
      headline: 'House passes the files bill',
      publishedAt: null,
      url: 'https://cnn.com/files',
      imageUrl: null,
      distribution: bias({ left: 1, trackedTotal: 1, leftPct: 100 }),
      storyId: null
    };
    setup(of<StorySummary[]>([]), of([fresh]));
    const navigate = spyOn(TestBed.inject(Router), 'navigate');

    const link = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="Latest"] a'
    ) as HTMLAnchorElement;
    link.click();

    expect(create).toHaveBeenCalledOnceWith({
      title: fresh.headline,
      urls: [fresh.url]
    });
    expect(navigate).toHaveBeenCalledOnceWith(['/stories', 44]);
    expect(link.getAttribute('href')).not.toBe(fresh.url);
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
      url: 'https://example.com/housing',
      imageUrl: null,
      distribution: bias({ untracked: 1 }),
      storyId: null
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
    expect(hero.querySelector('app-bias-bar')).not.toBeNull();
    expect(hero.querySelector('.bar.strip')).toBeNull();
    expect(hero.querySelector('.article-line')?.textContent?.trim()).toBe('Untracked · 1 article');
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
    expect(hero.querySelector('app-bias-bar')).not.toBeNull();
    expect(hero.querySelector('.strip')).toBeNull();
    expect(hero.querySelector('.article-line')?.textContent?.trim()).toBe('Untracked · 2 articles');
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
    expect(hero.querySelector('.article-line')?.textContent?.trim()).toBe('34% Left · 3 articles');
  });

  it('puts the outlet bar under a Latest headline', () => {
    const scored = story({
      id: 13,
      title: 'NASA Science, Cargo Launch Aboard Northrop Grumman CRS-25',
      distribution: bias({ left: 1, trackedTotal: 1, leftPct: 100 })
    });
    const quiet = story({
      id: 9,
      title: 'Beach Boys co-founder Mike Love dies',
      distribution: bias({ untracked: 1 })
    });
    const matched: FeedItem = {
      publisherName: 'NASA',
      headline: scored.title,
      publishedAt: null,
      url: 'https://www.nasa.gov/crs-25',
      imageUrl: null,
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 }),
      storyId: null
    };
    const untracked: FeedItem = {
      publisherName: 'NPR',
      headline: quiet.title,
      publishedAt: null,
      url: 'https://www.npr.org/mike-love',
      imageUrl: null,
      distribution: bias({ untracked: 1 }),
      storyId: null
    };
    const unknown: FeedItem = {
      publisherName: 'NPR',
      headline: 'Voters in Spain cast ballots in hotly contested elections',
      publishedAt: null,
      url: 'https://www.npr.org/spain-voters',
      imageUrl: null,
      distribution: bias({ right: 1, trackedTotal: 1, rightPct: 100 }),
      storyId: null
    };
    setup(of([scored, quiet]), of([matched, untracked, unknown]));

    const latest = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="Latest"]'
    ) as HTMLElement;
    const row = (headline: string) =>
      Array.from(latest.querySelectorAll('li')).find((item) =>
        item.textContent?.includes(headline)
      ) as HTMLElement;

    const matchedRow = row(matched.headline);
    expect(matchedRow.querySelector('app-bias-bar')).not.toBeNull();
    expect(matchedRow.querySelector('.article-line')?.textContent?.trim()).toBe('100% Center · 1 article');
    expect(matchedRow.textContent).not.toContain('100% Left');
    expect(row(untracked.headline).querySelector('.article-line')?.textContent?.trim()).toBe(
      'Untracked · 1 article'
    );
    expect(row(unknown.headline).querySelector('.article-line')?.textContent?.trim()).toBe(
      '100% Right · 1 article'
    );

    expect(heroOf(fixture).querySelector('app-bias-bar')).not.toBeNull();
    const more = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="More stories"]'
    ) as HTMLElement;
    const card = cardIn(more, quiet.title);
    expect(card.querySelector('app-bias-bar')).not.toBeNull();
    expect(card.querySelector('.article-line')?.textContent?.trim()).toBe('Untracked · 1 article');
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
    expect(cardIn(more, 'Two untracked').querySelector('app-bias-bar')).not.toBeNull();
    expect(cardIn(more, 'Two untracked').querySelector('.article-line')?.textContent?.trim()).toBe(
      'Untracked · 2 articles'
    );
    expect(cardIn(more, 'One untracked').querySelector('.article-line')?.textContent?.trim()).toBe(
      'Untracked · 1 article'
    );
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
    expect(wireCard.textContent).toContain('100% Center · 1 article');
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
    expect(gapCard.textContent).toContain('100% Right · 3 articles');
    expect(gapCard.querySelector('.source-line')?.textContent?.trim()).toBe(
      'Fox News, New York Post, Daily Wire'
    );
  });

  it('shows three gap stories and a break before the next section', () => {
    const lead = story({
      id: 1,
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
      })
    });
    const gaps = [2, 3, 4, 5].map((id) =>
      story({
        id,
        title: `Gap story ${id}`,
        articleCount: 3,
        distribution: bias({ right: 3, trackedTotal: 3, rightPct: 100 }),
        sources: [rated('RIGHT', 'Fox News')]
      })
    );
    const centerWire = story({
      id: 6,
      title: 'Center wire',
      articleCount: 1,
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 }),
      sources: [rated('CENTER', 'Reuters')]
    });
    const elections = [7, 8, 9].map((id) =>
      story({
        id,
        title: `Election desk ${id}`,
        articleCount: 3,
        distribution: bias({
          left: 1,
          center: 1,
          right: 1,
          trackedTotal: 3,
          leftPct: 34,
          centerPct: 33,
          rightPct: 33
        })
      })
    );
    const harbor = story({
      id: 10,
      title: 'Harbor lights',
      articleCount: 1,
      distribution: bias({ untracked: 1 })
    });
    setup(of([lead, ...gaps, centerWire, ...elections, harbor]), of([]));

    const root = fixture.nativeElement as HTMLElement;
    const gapSection = root.querySelector('#blindspot') as HTMLElement;
    expect(gapSection).not.toBeNull();
    const gapTitles = Array.from(gapSection.querySelectorAll('a.card .story-title')).map((title) =>
      title.textContent?.trim()
    );
    expect(gapTitles).toEqual(['Gap story 2', 'Gap story 3', 'Gap story 4']);
    expect(gapSection.textContent).not.toContain('Gap story 5');
    expect(gapSection.textContent).not.toContain('Center wire');

    const politics = root.querySelector('section[aria-label="Politics"]') as HTMLElement;
    const more = root.querySelector('section[aria-label="More stories"]') as HTMLElement;
    const latest = root.querySelector('section[aria-label="Latest"]') as HTMLElement;
    expect(root.querySelector('.hero')).not.toBeNull();
    expect(politics).not.toBeNull();
    expect(more).not.toBeNull();
    expect(latest).not.toBeNull();
    expect(more.textContent).toContain('Center wire');
    expect(more.textContent).toContain('Harbor lights');
    expect(politics.textContent).toContain('Election desk 7');

    const bands = Array.from(root.querySelectorAll('section.band'));
    expect(bands[0]).toBe(gapSection);
    expect(bands[1]).toBe(politics);
    for (const section of [gapSection, politics, more, latest]) {
      expectSectionBreak(section);
    }
  });
});

function expectSectionBreak(section: HTMLElement): void {
  const label = section.getAttribute('aria-label') ?? 'section';
  expect(section.classList.contains('band')).withContext(label).toBeTrue();
  const rule = section.querySelector(':scope > .section-rule, :scope > .rail-head') as HTMLElement | null;
  expect(rule).withContext(label).not.toBeNull();
  const ruleStyle = getComputedStyle(rule as HTMLElement);
  expect(ruleStyle.borderTopStyle).withContext(label).toBe('solid');
  expect(parseFloat(ruleStyle.borderTopWidth)).withContext(label).toBeGreaterThan(0);
  expect(ruleAlpha(ruleStyle.borderTopColor)).withContext(label).toBeGreaterThan(0.15);
  expect(parseFloat(ruleStyle.paddingTop)).withContext(label).toBeGreaterThanOrEqual(20);
  expect(parseFloat(getComputedStyle(section).marginTop)).withContext(label).toBeGreaterThanOrEqual(56);
}

function ruleAlpha(color: string): number {
  const slash = color.match(/\/\s*([\d.]+%?)\s*\)/);
  if (slash) {
    return slash[1].endsWith('%') ? Number(slash[1].slice(0, -1)) / 100 : Number(slash[1]);
  }
  const match = color.match(/rgba?\(([^)]+)\)/i);
  if (!match) {
    return 1;
  }
  const parts = match[1].split(',').map((part) => part.trim());
  if (parts.length < 4) {
    return 1;
  }
  const alpha = parts[3];
  return alpha.endsWith('%') ? Number(alpha.slice(0, -1)) / 100 : Number(alpha);
}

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
