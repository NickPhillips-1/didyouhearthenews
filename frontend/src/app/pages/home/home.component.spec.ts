import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DatePipe } from '@angular/common';
import { ActivatedRoute, convertToParamMap, ParamMap, provideRouter, Router } from '@angular/router';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { Account, BiasDistribution, FeedItem, Reading, Story, StorySummary } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { HomeComponent } from './home.component';

describe('HomeComponent', () => {
  let fixture: ComponentFixture<HomeComponent>;
  let queryParamMap: BehaviorSubject<ParamMap>;
  let account: WritableSignal<Account | null>;
  let feed: jasmine.Spy;
  let create: jasmine.Spy;

  function setup(
    listResult: Observable<StorySummary[]>,
    feedResult: Observable<FeedItem[]>,
    reader: Account | null = null
  ): void {
    queryParamMap = new BehaviorSubject(convertToParamMap({}));
    account = signal(reader);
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
            create,
            distributionFor: () => of({
              left: 0,
              center: 0,
              right: 0,
              untracked: 0,
              trackedTotal: 0,
              leftPct: 0,
              centerPct: 0,
              rightPct: 0
            })
          }
        },
        {
          provide: AccountApiService,
          useValue: {
            account,
            settled: signal(true)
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
    expect(root.textContent).toContain('Latest News Stories');
    expect(root.textContent).toContain('No articles in the last day.');
    expect(root.textContent).not.toContain('Read the briefing');
    expect(root.querySelector('[role="status"]')?.textContent?.trim()).toBe('No stories yet.');
    expect(root.querySelector('section[aria-label="Latest"]')).not.toBeNull();
    expect(root.textContent).not.toContain('My News Bias');
    expect(root.textContent).toContain('Similar News Topics');
    expect(root.textContent).toContain('Business');
    expect(root.textContent).toContain('Technology');
    expect(root.textContent).toContain('Economy');
    expect(root.textContent).toContain('Politics');
    expect(root.textContent).toContain('Media');
  });

  it('shows My News Bias for a signed-in reader', () => {
    setup(of<StorySummary[]>([]), of<FeedItem[]>([]), {
      email: 'linda@example.test',
      onboarding: 'done',
      topicIds: ['technology', 'economy', 'business']
    });

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('My News Bias');
    expect(root.textContent).toContain('linda');
    expect(root.textContent).toContain('0 Stories');
    expect(root.textContent).toContain('0 Articles');
    expect(root.querySelector('.empty-bar')?.textContent).toContain('?');
    expect(root.textContent).toContain("See what you're reading");
  });

  it('renders a feed link and omits time when publishedAt is null', () => {
    const undated: FeedItem = {
      publisherName: 'NPR',
      headline: 'Council sets the housing vote',
      publishedAt: null,
      url: 'https://example.com/housing',
      imageUrl: 'https://example.com/housing.jpg',
      distribution: bias({ untracked: 1 }),
      storyId: 12,
    };
    const dated: FeedItem = {
      publisherName: 'WESA',
      headline: 'River talks resume',
      publishedAt: '2026-11-29T15:04:00.000Z',
      url: 'https://example.com/river',
      imageUrl: 'https://example.com/river.jpg',
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 }),
      storyId: null,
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
    expect(datedRow.querySelector('img')?.getAttribute('src')).toBe(dated.imageUrl);

    const formatted = new DatePipe('en-US').transform(dated.publishedAt, 'short') ?? '';
    expect(formatted).not.toBe('');
    expect(datedRow.querySelector('time')?.textContent?.trim()).toBe(formatted);
    expect(datedRow.textContent).toContain('WESA');
    expect(datedRow.querySelector('a')?.getAttribute('href')).toBeNull();
    expect(datedRow.querySelector('a')?.getAttribute('target')).toBeNull();
  });

  it('lists at most eight Latest headlines', () => {
    const items: FeedItem[] = Array.from({ length: 10 }, (_, i) => ({
      publisherName: 'NPR',
      headline: `Headline ${i}`,
      publishedAt: null,
      url: `https://example.com/${i}`,
      imageUrl: `https://example.com/${i}.jpg`,
      distribution: bias({ untracked: 1 }),
      storyId: null,
    }));
    setup(of<StorySummary[]>([]), of(items));

    const latest = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="Latest"]'
    ) as HTMLElement;
    expect(latest.querySelectorAll('li').length).toBe(8);
    expect(latest.textContent).toContain('Headline 7');
    expect(latest.textContent).not.toContain('Headline 8');
  });

  it('opens a new story from a Latest headline that has none', () => {
    const fresh: FeedItem = {
      publisherName: 'CNN',
      headline: 'House passes the files bill',
      publishedAt: null,
      url: 'https://cnn.com/files',
      imageUrl: 'https://example.com/files.jpg',
      distribution: bias({ left: 1, trackedTotal: 1, leftPct: 100 }),
      storyId: null,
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
      imageUrl: 'https://example.com/housing.jpg',
      distribution: bias({ untracked: 1 }),
      storyId: null,
    };
    setup(of<StorySummary[]>([]), of([item]));

    expect(feed).toHaveBeenCalledTimes(1);
    queryParamMap.next(convertToParamMap({ topic: 'technology', subtopic: 'artificial-intelligence', q: 'chip' }));
    fixture.detectChanges();
    expect(feed).toHaveBeenCalledTimes(1);

    const latest = (fixture.nativeElement as HTMLElement).querySelector('section[aria-label="Latest"]');
    expect(latest?.textContent).toContain(item.headline);
    expect(latest?.textContent).toContain(item.publisherName);
  });

  it('leads with the event, attributed dek, and publication count', () => {
    const lead = story({
      id: 1,
      title: 'Federal Reserve holds interest rates',
      articleCount: 4,
      imageUrl: 'https://example.com/lead.jpg',
      distribution: balanced(),
      reading: reading(5)
    });
    setup(of([lead]), of([]));

    const hero = heroOf(fixture);
    expect(hero.querySelector('[aria-label="Lead story: Federal Reserve holds interest rates"]')).not.toBeNull();
    expect(hero.querySelector('h1')?.textContent?.trim()).toBe('Federal Reserve holds interest rates');
    expect(hero.querySelector('.dek')?.textContent).toContain('The Senate voted after a short debate.');
    expect(hero.querySelector('.dek a')?.textContent?.trim()).toBe('Reuters');
    expect(hero.textContent).toContain('5 publications');
    expect(hero.textContent).not.toContain('4 publications');
    expect(hero.querySelector('img')?.getAttribute('src')).toBe('https://example.com/lead.jpg');
    expect(hero.querySelector('app-bias-bar')).not.toBeNull();
    expect(hero.querySelector('.story-title--on-photo')).toBeNull();
    const copy = hero.querySelector('.hero-copy');
    const photo = hero.querySelector('.hero-photo');
    expect(copy && photo && (copy.compareDocumentPosition(photo) & Node.DOCUMENT_POSITION_FOLLOWING)).toBeTruthy();
  });

  it('leads with a story that has an image', () => {
    const first = story({ id: 10, title: 'OpenAI releases a new model' });
    const pictured = story({
      id: 11,
      title: 'NASA schedules a satellite launch',
      imageUrl: 'https://example.com/nasa.jpg'
    });
    setup(of([first, pictured]), of([]));
    const hero = heroOf(fixture);
    expect(hero.querySelector('h1')?.textContent?.trim()).toBe('NASA schedules a satellite launch');
    expect(hero.querySelector('img')?.getAttribute('src')).toBe('https://example.com/nasa.jpg');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('OpenAI releases a new model');
  });

  it('keeps stories and Latest rows without images off the landing page', () => {
    setup(
      of([story({ id: 12, title: 'OpenAI releases a new model' })]),
      of([{
        publisherName: 'NPR',
        headline: 'Council sets the housing vote',
        publishedAt: null,
        url: 'https://example.com/housing',
        imageUrl: null,
        distribution: bias({ untracked: 1 }),
        storyId: null,
      }])
    );
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.hero')).toBeNull();
    expect(root.textContent).not.toContain('OpenAI releases a new model');
    expect(root.textContent).not.toContain('Council sets the housing vote');
    expect(root.textContent).toContain('No articles in the last day.');
  });

  it('does not print article volume as publications', () => {
    const lead = story({
      id: 2,
      title: 'Two wires, no rating',
      articleCount: 2,
      imageUrl: 'https://example.com/wires.jpg',
      distribution: bias({ untracked: 2 })
    });
    setup(of([lead]), of([]));

    const hero = heroOf(fixture);
    expect(hero.textContent).not.toContain('2 publications');
    expect(hero.querySelector('[aria-label="Lead story: Two wires, no rating"]')).not.toBeNull();
    expect(hero.querySelector('app-bias-bar')).not.toBeNull();
  });

  it('keeps a compact bar on the lead and on Latest', () => {
    const lead = story({
      id: 3,
      title: 'Tracked lead',
      articleCount: 3,
      imageUrl: 'https://example.com/lead.jpg',
      distribution: balanced()
    });
    const item: FeedItem = {
      publisherName: 'NASA',
      headline: 'Cargo launch',
      publishedAt: null,
      url: 'https://www.nasa.gov/crs-25',
      imageUrl: 'https://example.com/cargo.jpg',
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 }),
      storyId: null,
    };
    setup(of([lead]), of([item]));

    const hero = heroOf(fixture);
    expect(hero.querySelector('app-bias-bar')).not.toBeNull();
    expect(hero.querySelector('.bar.strip')).toBeNull();
    const latest = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="Latest"]'
    ) as HTMLElement;
    expect(latest.querySelector('app-bias-bar')).not.toBeNull();
    expect(latest.querySelector('.article-line')).toBeNull();
    expect(latest.textContent).not.toContain('100% Center');
  });

  it('hides a clustered overview dek', () => {
    const lead = story({
      id: 8,
      title: 'Farah Griffin on the TPUSA event',
      imageUrl: 'https://example.com/tpusa.jpg',
      summary: 'Reports on griffin tpusa event conservative farah movement disgrace.'
    });
    setup(of([lead]), of([]));
    const hero = heroOf(fixture);
    expect(hero.querySelector('.dek')).toBeNull();
    expect(hero.textContent).not.toContain('Reports on griffin');
  });

  it('explains headline emphasis in coverage differences', () => {
    const lead = story({
      id: 4,
      title: 'Jury convicts a soldier',
      imageUrl: 'https://example.com/jury.jpg',
      distribution: balanced(),
      sides: [
        { side: 'LEFT', outletName: 'ABC News', title: 'Jury splits the verdict' },
        { side: 'CENTER', outletName: 'AP', title: 'Soldier convicted of wire fraud' },
        { side: 'RIGHT', outletName: 'Fox News', title: 'Bets paid more than $400,000' }
      ]
    });
    setup(of([lead]), of([]));

    const root = fixture.nativeElement as HTMLElement;
    const differences = root.querySelector('[aria-label="Coverage differences"]') as HTMLElement;
    expect(differences).not.toBeNull();
    expect(differences.textContent).toContain('3 headlines emphasize different parts of the same event.');
    expect(differences.textContent).toContain('ABC News');
    expect(differences.textContent).toContain('cannot establish what an entire group reported');
  });

  it('filters by topic and search query', () => {
    const chips = story({ id: 5, title: 'Nvidia ships a new AI chip', imageUrl: 'https://example.com/chip.jpg', createdAt: '2026-12-18T12:00:00.000Z' });
    const markets = story({ id: 6, title: 'Stock market rises on jobs data', imageUrl: 'https://example.com/market.jpg', createdAt: '2026-12-17T12:00:00.000Z' });
    setup(of([chips, markets]), of([]));

    queryParamMap.next(convertToParamMap({ topic: 'technology' }));
    fixture.detectChanges();
    let root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Nvidia ships a new AI chip');
    expect(root.textContent).not.toContain('Stock market rises on jobs data');

    queryParamMap.next(convertToParamMap({ q: 'market' }));
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Stock market rises on jobs data');
    expect(root.textContent).not.toContain('Nvidia ships a new AI chip');
  });

  it('says when stories exist and none match', () => {
    setup(of([story({ id: 7, title: 'OpenAI releases a new model', imageUrl: 'https://example.com/openai.jpg' })]), of([]));
    queryParamMap.next(convertToParamMap({ topic: 'business' }));
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('No stories match');
  });

  it('shows publication count on a Latest row when the briefing is known', () => {
    const lead = story({
      id: 9,
      title: 'Romania blames Russia',
      imageUrl: 'https://example.com/romania-story.jpg',
      reading: reading(3)
    });
    const item: FeedItem = {
      publisherName: 'BBC',
      headline: 'Romania blames Russia',
      publishedAt: '2026-12-19T09:04:00.000Z',
      url: 'https://example.com/romania',
      imageUrl: 'https://example.com/romania.jpg',
      distribution: bias({ untracked: 1 }),
      storyId: 9,
    };
    setup(of([lead]), of([item]));
    const latest = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="Latest"]'
    ) as HTMLElement;
    expect(latest.textContent).toContain('3 publications');
    expect(latest.querySelector('img')?.getAttribute('src')).toBe(item.imageUrl);
  });

  it('keeps desk, publisher, and time apart on a Latest row', () => {
    const item: FeedItem = {
      publisherName: 'HuffPost',
      headline: 'OpenAI releases a new model',
      publishedAt: '2026-12-20T19:55:00.000Z',
      url: 'https://example.com/nvidia',
      imageUrl: 'https://example.com/nvidia.jpg',
      distribution: bias({ left: 1, trackedTotal: 1, leftPct: 100 }),
      storyId: null,
    };
    setup(of<StorySummary[]>([]), of([item]));

    const meta = (fixture.nativeElement as HTMLElement).querySelector('.latest-meta') as HTMLElement;
    const parts = Array.from(meta.children) as HTMLElement[];
    expect(parts.map((part) => part.textContent?.trim())).toEqual([
      'Technology',
      'HuffPost',
      new DatePipe('en-US').transform(item.publishedAt, 'short') ?? ''
    ]);
    for (let i = 1; i < parts.length; i++) {
      const previous = parts[i - 1].getBoundingClientRect();
      const next = parts[i].getBoundingClientRect();
      expect(next.left - previous.right).toBeGreaterThan(4);
    }
  });
});

function heroOf(fixture: ComponentFixture<HomeComponent>): HTMLElement {
  return fixture.nativeElement.querySelector('.hero') as HTMLElement;
}

function balanced(): BiasDistribution {
  return bias({
    left: 1,
    center: 1,
    right: 1,
    trackedTotal: 3,
    leftPct: 34,
    centerPct: 33,
    rightPct: 33
  });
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

function reading(publicationCount: number): Reading {
  return {
    origin: 'CLUSTERED',
    publicationCount,
    ratedPublicationCount: publicationCount,
    latestReportAt: '2026-12-18T17:17:00.000Z',
    developmentAt: null,
    hasImpact: false,
    hasEvidence: false,
    headlineOnly: false,
    summary: 'The Senate voted after a short debate.',
    source: 'Reuters',
    url: 'https://www.reuters.com/budget',
    imageSource: 'AP',
    imageArticleUrl: 'https://apnews.com/budget',
    photo: null
  };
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
