import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DatePipe } from '@angular/common';
import { ActivatedRoute, convertToParamMap, ParamMap, provideRouter, Router } from '@angular/router';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { Account, BiasDistribution, BiasSide, FeedItem, RatedSource, Story, StorySummary, WatchClip } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { storyTopic } from '../../topics';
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
    reader: Account | null = null,
    watchResult: Observable<WatchClip[]> = of([])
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
            watch: () => watchResult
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
    expect(root.textContent).toContain('No articles in the last day.');
    expect(root.querySelector('[role="status"]')?.textContent?.trim()).toBe('No stories yet.');
    expect(root.querySelector('section[aria-label="Latest"]')).not.toBeNull();
    expect(root.querySelector('[aria-label="Watch"]')).toBeNull();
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
      awaitingReview: false
    };
    const dated: FeedItem = {
      publisherName: 'WESA',
      headline: 'River talks resume',
      publishedAt: '2026-11-29T15:04:00.000Z',
      url: 'https://example.com/river',
      imageUrl: null,
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 }),
      storyId: null,
      awaitingReview: false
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

  it('lists at most eight Latest headlines', () => {
    const items: FeedItem[] = Array.from({ length: 10 }, (_, i) => ({
      publisherName: 'NPR',
      headline: `Headline ${i}`,
      publishedAt: null,
      url: `https://example.com/${i}`,
      imageUrl: null,
      distribution: bias({ untracked: 1 }),
      storyId: null,
      awaitingReview: false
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
      imageUrl: null,
      distribution: bias({ left: 1, trackedTotal: 1, leftPct: 100 }),
      storyId: null,
      awaitingReview: false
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

  it('leaves a Latest headline on review off the briefing', () => {
    const held: FeedItem = {
      publisherName: 'CNN',
      headline: 'House passes the files bill',
      publishedAt: null,
      url: 'https://cnn.com/files',
      imageUrl: null,
      distribution: bias({ left: 1, trackedTotal: 1, leftPct: 100 }),
      storyId: null,
      awaitingReview: true
    };
    setup(of<StorySummary[]>([]), of([held]));

    const latest = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-label="Latest"]'
    ) as HTMLElement;
    expect(latest.textContent).toContain(held.headline);
    expect(latest.querySelector('a')).toBeNull();
    expect(create).not.toHaveBeenCalled();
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
      storyId: null,
      awaitingReview: false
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
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.board-today')).toBeNull();
    expect(root.querySelector('.follow-row')).toBeNull();
    expect(root.querySelector('[aria-label="Lead story: Solo brief"]')).not.toBeNull();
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
      storyId: null,
      awaitingReview: false
    };
    const untracked: FeedItem = {
      publisherName: 'NPR',
      headline: quiet.title,
      publishedAt: null,
      url: 'https://www.npr.org/mike-love',
      imageUrl: null,
      distribution: bias({ untracked: 1 }),
      storyId: null,
      awaitingReview: false
    };
    const unknown: FeedItem = {
      publisherName: 'NPR',
      headline: 'Voters in Spain cast ballots in hotly contested elections',
      publishedAt: null,
      url: 'https://www.npr.org/spain-voters',
      imageUrl: null,
      distribution: bias({ right: 1, trackedTotal: 1, rightPct: 100 }),
      storyId: null,
      awaitingReview: false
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
    const root = fixture.nativeElement as HTMLElement;
    const follow = Array.from(root.querySelectorAll('.follow-row')).find((row) =>
      row.textContent?.includes(quiet.title)
    ) as HTMLElement;
    expect(follow).not.toBeNull();
    expect(follow.querySelector('app-bias-bar')).not.toBeNull();
    expect(follow.querySelector('.article-line')?.textContent?.trim()).toBe('Untracked · 1 article');
    expect(root.querySelector('section[aria-label="More stories"]')).toBeNull();
  });

  it('renders the rows under the lead and More stories through one card', () => {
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

    const root = fixture.nativeElement as HTMLElement;
    const more = root.querySelector('section[aria-label="More stories"]') as HTMLElement;
    const today = root.querySelector('.board-today') as HTMLElement;
    expect(root.querySelector('#blindspot')).toBeNull();
    expect(root.querySelector('[aria-label="Gaps"]')).toBeNull();
    expect(today.textContent).toContain('9 stories');
    expect(today.textContent).toContain('Many desks');
    expect(today.querySelector('app-bias-bar')).toBeNull();
    expect(today.textContent).not.toContain('The New York Times');

    const gapRow = rowIn(root, 'Gap story');
    const gapTitle = gapRow.querySelector('.follow-title') as HTMLAnchorElement;
    const moreCard = cardIn(more, 'One untracked');
    expect(gapTitle.tagName).toBe('A');
    expect(moreCard.tagName).toBe('A');
    expect(gapTitle.querySelectorAll('a').length).toBe(0);
    expect(moreCard.querySelectorAll('a').length).toBe(0);
    expect(gapTitle.getAttribute('href')).toBe('/stories/11');
    expect(moreCard.getAttribute('href')).toBe('/stories/12');
    expect(gapTitle.textContent?.trim()).toBe('Gap story');
    expect(moreCard.querySelector('h2.story-title')).not.toBeNull();
    expect(gapRow.querySelector('.card-dek')).toBeNull();
    expect(gapRow.querySelector('.source-line')).toBeNull();

    const surfaces = [
      gapRow,
      ...Array.from(root.querySelectorAll('.follow-row')),
      ...Array.from(today.querySelectorAll('.today-row')),
      ...Array.from(more.querySelectorAll('a.card'))
    ];
    expect(surfaces.length).toBeGreaterThanOrEqual(6);
    for (const tile of surfaces) {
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
    const pairCard = cardIn(more, 'Two untracked');
    expect(pairCard.querySelector('app-bias-bar')).not.toBeNull();
    expect(pairCard.querySelector('.article-line')?.textContent?.trim()).toBe('Untracked · 2 articles');
    expect(cardIn(more, 'One untracked').querySelector('.article-line')?.textContent?.trim()).toBe(
      'Untracked · 1 article'
    );
    expect(cardIn(more, 'Blank name').textContent).toContain('Blank name');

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

    expect(rowIn(root, 'Mixed desk').querySelector('.source-line')).toBeNull();
    expect(rowIn(root, 'Mixed desk').querySelector('app-bias-bar')).not.toBeNull();
    expect(more.textContent).not.toContain('Many desks');
    expect(more.textContent).not.toContain('Gap story');
    expect(more.textContent).toContain('Repeat wire');
    const ids = placedIds(home);
    expect(new Set(ids).size).toBe(ids.length);

    const gapBar = gapRow.querySelector('.bar') as HTMLElement;
    expect(gapBar.getAttribute('role')).toBe('img');
    expect(gapBar.getAttribute('aria-label')).toBe('Left 0%, Center 0%, Right 100%');
    expect(gapRow.querySelector('.strip-labels')).toBeNull();
    expect(gapRow.textContent).toContain('100% Right · 3 articles');
    expect(gapRow.textContent).not.toContain('Fox News, New York Post, Daily Wire');
  });

  it('fills Today and the rows under the lead before the desks that remain', () => {
    const lead = story({
      id: 1,
      title: 'Front lead',
      articleCount: 1,
      distribution: balanced()
    });
    const gaps = [2, 3, 4].map((id) =>
      story({
        id,
        title: `Gap story ${id}`,
        articleCount: 40 - id,
        summary: id === 2 ? 'The highest count keeps its summary.' : null,
        distribution: bias({ right: 3, trackedTotal: 3, rightPct: 100 }),
        sources: [rated('RIGHT', 'Fox News')]
      })
    );
    const fourthGap = story({
      id: 5,
      title: 'Gap story 5',
      articleCount: 2,
      distribution: bias({ right: 3, trackedTotal: 3, rightPct: 100 }),
      sources: [rated('RIGHT', 'Fox News')]
    });
    const electionLead = story({
      id: 6,
      title: 'Election desk 6',
      articleCount: 20,
      summary: 'The first desk keeps its summary.',
      distribution: balanced()
    });
    const ukraine = story({
      id: 7,
      title: 'Ukraine talks',
      articleCount: 19,
      distribution: balanced()
    });
    const markets = story({
      id: 8,
      title: 'Markets steady',
      articleCount: 18,
      distribution: balanced()
    });
    const nasa = story({
      id: 9,
      title: 'NASA launch',
      articleCount: 17,
      distribution: balanced()
    });
    const nfl = story({
      id: 10,
      title: 'NFL Sunday',
      articleCount: 16,
      imageUrl: 'https://example.com/nfl.jpg',
      distribution: balanced()
    });
    const centerWire = story({
      id: 11,
      title: 'Center wire',
      articleCount: 15,
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 }),
      sources: [rated('CENTER', 'Reuters')]
    });
    const harbor = story({
      id: 12,
      title: 'Harbor lights',
      articleCount: 14,
      distribution: bias({ untracked: 1 })
    });
    const school = story({
      id: 13,
      title: 'School lunch',
      articleCount: 13,
      distribution: balanced()
    });
    const elections = [14, 15, 16].map((id) =>
      story({
        id,
        title: `Election desk ${id}`,
        articleCount: 5,
        distribution: balanced()
      })
    );
    setup(
      of([
        lead,
        ...gaps,
        fourthGap,
        electionLead,
        ukraine,
        markets,
        nasa,
        nfl,
        centerWire,
        harbor,
        school,
        ...elections
      ]),
      of([])
    );

    const home = fixture.componentInstance;
    const root = fixture.nativeElement as HTMLElement;
    expect(home.todayStories.map((item) => item.title)).toEqual([
      'Gap story 2',
      'Election desk 6',
      'Ukraine talks'
    ]);
    expect(home.underLeadStories.map((item) => item.title)).toEqual(['Gap story 3', 'Gap story 4']);
    const ids = placedIds(home);
    expect(new Set(ids).size).toBe(ids.length);

    const leadLink = root.querySelector('.hero a') as HTMLAnchorElement;
    expect(leadLink.getAttribute('aria-label')).toBe('Lead story: Front lead');
    expect(leadLink.getAttribute('href')).toBe('/stories/1');
    expect(root.querySelector('#blindspot')).toBeNull();

    const today = root.querySelector('.board-today') as HTMLElement;
    expect(today.textContent).toContain('16 stories');
    expect(today.textContent).toContain('The highest count keeps its summary.');
    expect(today.textContent).not.toContain('The first desk keeps its summary.');
    expect(today.textContent).not.toContain('38 sources');
    expect(today.querySelector('app-bias-bar')).toBeNull();
    expect(today.querySelectorAll('.today-row')[1]?.textContent).toContain('20 sources');
    expect(today.querySelectorAll('.today-row')[2]?.textContent).toContain('19 sources');
    expect(getComputedStyle(today.querySelector('.today-title') as HTMLElement).fontSize).toBe('16px');

    expect(root.textContent).toContain('NFL Sunday');
    expect(root.textContent).not.toContain('Top stories');

    const politics = root.querySelector('section[aria-label="Politics"]') as HTMLElement;
    const more = root.querySelector('section[aria-label="More stories"]') as HTMLElement;
    const latest = root.querySelector('section[aria-label="Latest"]') as HTMLElement;
    expect(politics.textContent).toContain('Election desk 14');
    expect(politics.textContent).toContain('Election desk 15');
    expect(politics.textContent).toContain('Election desk 16');
    expect(politics.textContent).not.toContain('Election desk 6');
    expect(more.textContent).toContain('Gap story 5');
    expect(latest).not.toBeNull();

    const bands = Array.from(root.querySelectorAll('section.band'));
    expect(bands.map((band) => band.getAttribute('aria-label'))).toContain('Politics');
    expect(bands.map((band) => band.getAttribute('aria-label'))).toContain('More stories');
    expect(bands.map((band) => band.getAttribute('aria-label'))).toContain('Latest');
    expect(bands.map((band) => band.getAttribute('aria-label'))).toContain('Similar News Topics');
    expect(bands.filter((band) => band.getAttribute('aria-label') !== 'Similar News Topics').length).toBeLessThanOrEqual(
      6
    );
    for (const section of [politics, more, latest]) {
      expectSectionBreak(section);
    }
  });

  it('keeps the title and pill on the photo and starts the next story after a rule', () => {
    const lead = story({
      id: 1,
      title: 'Photo lead',
      imageUrl: 'https://example.com/lead.jpg',
      summary: 'This summary stays off the photo.',
      articleCount: 3,
      distribution: balanced()
    });
    const next = story({
      id: 2,
      title: 'Election follows',
      imageUrl: 'https://example.com/next.jpg',
      summary: 'A later dek.',
      articleCount: 2,
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 })
    });
    setup(of([lead, next]), of([]));

    const root = fixture.nativeElement as HTMLElement;
    const hero = heroOf(fixture);
    const title = hero.querySelector('.story-title--on-photo') as HTMLElement;
    expect(title.textContent?.trim()).toBe('Photo lead');
    expect(parseFloat(getComputedStyle(title).fontSize)).toBeLessThanOrEqual(34);
    expect(hero.querySelector('.bar.pill')).not.toBeNull();
    expect(hero.querySelector('.dek')).toBeNull();
    expect(hero.querySelector('.counts')).toBeNull();
    expect(hero.querySelector('.strip-labels')).toBeNull();
    expect(hero.textContent).not.toContain('This summary stays off the photo.');
    expect(hero.querySelector('a.hero-frame')?.getAttribute('href')).toBe('/stories/1');
    expect(root.querySelector('.board-today')).toBeNull();

    const follow = root.querySelector('.board-follow') as HTMLElement;
    const row = rowIn(root, 'Election follows');
    expect(getComputedStyle(follow).borderTopStyle).toBe('solid');
    expect(parseFloat(getComputedStyle(follow).borderTopWidth)).toBeGreaterThan(0);
    expect(row.textContent).not.toContain('A later dek.');
    expect(row.querySelector('.follow-photo img')?.getAttribute('src')).toBe('https://example.com/next.jpg');
    expect(row.querySelector('.bar.compact')).not.toBeNull();
    const kicker = row.querySelector('.kicker') as HTMLAnchorElement;
    expect(kicker.textContent?.trim()).toBe('Politics');
    expect(kicker.getAttribute('href')).toContain('topic=politics');
    expect(root.textContent).not.toContain('Top stories');
  });

  it('ranks stories by article count, then tracked total, then list order', () => {
    const lead = story({ id: 1, title: 'Lead' });
    const firstTie = story({
      id: 2,
      title: 'First tie',
      articleCount: 3,
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 })
    });
    const moreArticles = story({
      id: 3,
      title: 'More articles',
      articleCount: 5,
      distribution: bias({ untracked: 5 })
    });
    const secondTie = story({
      id: 4,
      title: 'Second tie',
      articleCount: 3,
      distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 })
    });
    const moreTracked = story({
      id: 5,
      title: 'More tracked',
      articleCount: 3,
      distribution: bias({ center: 2, trackedTotal: 2, centerPct: 100 })
    });
    setup(of([lead, firstTie, moreArticles, secondTie, moreTracked]), of([]));

    const home = fixture.componentInstance;
    expect(home.todayStories).toEqual([]);
    expect(home.underLeadStories.map((item) => item.title)).toEqual(['More articles', 'More tracked']);
  });

  it('keeps four one-sided stories in rank when Today stays empty', () => {
    const lead = story({ id: 1, title: 'Lead' });
    const gaps = [2, 3, 4, 5].map((id) =>
      story({
        id,
        title: `Gap ${id}`,
        articleCount: id,
        distribution: bias({ right: 3, trackedTotal: 3, rightPct: 100 })
      })
    );
    setup(of([lead, ...gaps]), of([]));

    const home = fixture.componentInstance;
    const root = fixture.nativeElement as HTMLElement;
    expect(home.todayStories).toEqual([]);
    expect(home.underLeadStories.map((item) => item.title)).toEqual(['Gap 5', 'Gap 4']);
    expect(root.textContent).toContain('Gap 3');
    expect(root.textContent).toContain('Gap 2');
    expect(root.querySelector('.board-gaps')).toBeNull();
    expect(placedIds(home).slice().sort((a, b) => a - b)).toEqual([1, 2, 3, 4, 5]);
  });

  it('skips Today when fewer than five stories remain outside the lead', () => {
    const lead = story({ id: 1, title: 'Front lead' });
    const rows = [2, 3, 4, 5].map((id) =>
      story({
        id,
        title: `Desk ${id}`,
        articleCount: 10 - id,
        distribution: bias({ center: 1, trackedTotal: 1, centerPct: 100 })
      })
    );
    setup(of([lead, ...rows]), of([]));

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.board-today')).toBeNull();
    expect(fixture.componentInstance.underLeadStories.map((item) => item.title)).toEqual(['Desk 2', 'Desk 3']);
  });

  it('uses two columns only when the content box is wide enough', () => {
    const lead = story({ id: 1, title: 'Front lead', articleCount: 1, distribution: balanced() });
    setup(of([lead, ...deskStories()]), of([]));

    const host = fixture.nativeElement as HTMLElement;
    host.style.display = 'block';
    host.style.width = '1100px';
    fixture.detectChanges();

    expect(host.querySelector('.board-gaps')).toBeNull();
    const wideToday = boxOf(host, '.board-today');
    const wideCenter = boxOf(host, '.board-center');
    expect(wideToday.left).toBeLessThan(wideCenter.left);
    expect(wideCenter.width).toBeGreaterThan(wideToday.width);
    expect(wideToday.width).toBeGreaterThan(190);
    expect(wideToday.width).toBeLessThan(220);
    expect(Math.abs(wideToday.top - wideCenter.top)).toBeLessThan(2);

    host.style.width = '860px';
    fixture.detectChanges();
    const midCenter = boxOf(host, '.board-center');
    const midToday = boxOf(host, '.board-today');
    expect(midCenter.top).toBeLessThan(midToday.top);
    expect(midToday.width).toBeGreaterThan(400);
    expect(Math.abs(midToday.left - midCenter.left)).toBeLessThan(2);

    host.style.width = '640px';
    fixture.detectChanges();
    const narrowToday = boxOf(host, '.board-today');
    const narrowCenter = boxOf(host, '.board-center');
    expect(narrowCenter.top).toBeLessThan(narrowToday.top);
    expect(narrowToday.width).toBeGreaterThan(400);
    expect(Math.abs(narrowToday.left - narrowCenter.left)).toBeLessThan(2);
  });

  it('leads For you with saved desks and keeps the old order otherwise', () => {
    const stories = forYouBoard();
    setup(of(stories), of([]));

    const guest = boardOf(fixture);
    expect(guest.lead).toBe('Election night');
    expect(guest.today).toEqual(['Senate scandal', 'Campaign finance', 'Bank earnings']);

    account.set(readerWith(['climate', 'technology', 'world']));
    fixture.detectChanges();

    const home = fixture.componentInstance;
    expect(storyTopic('Climate research grant')?.id).toBe('science');
    expect(home.lead?.title).toBe('Climate research grant');
    expect(home.todayStories.map((item) => item.title)).toEqual([
      'AI model release',
      'Ukraine talks continue',
      'Senate scandal'
    ]);
    const ids = placedIds(home);
    expect(new Set(ids).size).toBe(ids.length);

    account.set(null);
    fixture.detectChanges();
    expect(boardOf(fixture)).toEqual(guest);

    queryParamMap.next(convertToParamMap({ q: 'i' }));
    fixture.detectChanges();
    const guestSearch = boardOf(fixture);
    account.set(readerWith(['climate', 'technology', 'world']));
    fixture.detectChanges();
    expect(boardOf(fixture)).toEqual(guestSearch);

    account.set(null);
    queryParamMap.next(convertToParamMap({ topic: 'business' }));
    fixture.detectChanges();
    const guestDesk = boardOf(fixture);
    account.set(readerWith(['climate', 'technology', 'world']));
    fixture.detectChanges();
    expect(boardOf(fixture)).toEqual(guestDesk);

    account.set(readerWith([]));
    queryParamMap.next(convertToParamMap({}));
    fixture.detectChanges();
    expect(boardOf(fixture)).toEqual(guest);
  });

  it('promotes a followed desk to the lead and ranks the rest', () => {
    setup(of(gapLeadStories()), of([]));
    expect(boardOf(fixture).today).toEqual(['Climate disaster', 'Senate scandal', 'Campaign finance']);

    account.set(readerWith(['climate']));
    fixture.detectChanges();

    const home = fixture.componentInstance;
    expect(home.lead?.title).toBe('Climate disaster');
    expect(home.todayStories.map((item) => item.title)).toEqual([
      'Senate scandal',
      'Campaign finance',
      'Bank earnings'
    ]);
    const ids = placedIds(home);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('keeps a single rail under the lead at mid width', () => {
    const lead = story({ id: 1, title: 'Front lead', distribution: balanced() });
    setup(of([lead, ...deskStories()]), of([]));

    const host = fixture.nativeElement as HTMLElement;
    host.style.display = 'block';
    host.style.width = '860px';
    fixture.detectChanges();

    expect(host.querySelector('.board-gaps')).toBeNull();
    const center = boxOf(host, '.board-center');
    const today = boxOf(host, '.board-today');
    expect(center.top).toBeLessThan(today.top);
    expect(today.width).toBeGreaterThan(400);
    expect(Math.abs(today.left - center.left)).toBeLessThan(2);
  });

  it('shows Watch beside an empty front page and plays the clip', () => {
    setup(of<StorySummary[]>([]), of<FeedItem[]>([]), null, of([performance()]));

    const root = fixture.nativeElement as HTMLElement;
    const watch = root.querySelector('[aria-label="Watch"]') as HTMLElement;
    expect(watch.textContent).toContain('Watch');
    expect(watch.textContent).toContain('Tiny Desk');
    expect(watch.textContent).toContain('Interpol: Tiny Desk Concert');
    expect(watch.querySelector('app-bias-bar')).toBeNull();
    expect(root.querySelector('[role="status"]')?.textContent).toContain('No stories yet');
    const latest = root.querySelector('[aria-label="Latest"]') as HTMLElement;
    expect(latest.compareDocumentPosition(watch) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

    const play = watch.querySelector('button') as HTMLButtonElement;
    play.click();
    fixture.detectChanges();
    const dialog = root.querySelector('[role="dialog"]') as HTMLElement;
    expect(dialog.querySelector('iframe')?.getAttribute('src')).toContain(
      'https://www.youtube-nocookie.com/embed/5E-yIjq2U-8'
    );
    expect(dialog.textContent).toContain('Open on YouTube');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(root.querySelector('[role="dialog"]')).toBeNull();

    play.click();
    fixture.detectChanges();
    (root.querySelector('[aria-label="Close video"]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(root.querySelector('[role="dialog"]')).toBeNull();
  });

  it('places Watch under the lead and hides it on a desk', () => {
    setup(of([story({ id: 1, title: 'Election night' })]), of([]), null, of([performance()]));

    const root = fixture.nativeElement as HTMLElement;
    const hero = root.querySelector('.hero') as HTMLElement;
    const watch = root.querySelector('[aria-label="Watch"]') as HTMLElement;
    expect(hero.compareDocumentPosition(watch) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(watch.querySelector('app-bias-bar')).toBeNull();

    queryParamMap.next(convertToParamMap({ topic: 'us' }));
    fixture.detectChanges();
    expect(root.querySelector('[aria-label="Watch"]')).toBeNull();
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

function rowIn(root: ParentNode, title: string): HTMLElement {
  const found = Array.from(root.querySelectorAll('.follow-row')).find(
    (row) => row.querySelector('.follow-title')?.textContent?.trim() === title
  );
  expect(found).withContext(title).not.toBeNull();
  return found as HTMLElement;
}

function placedIds(home: HomeComponent): number[] {
  const fromSegments = home.storySegments.flatMap((segment) =>
    segment.kind === 'spread'
      ? [segment.lead.id, ...segment.side.map((item) => item.id)]
      : segment.stories.map((item) => item.id)
  );
  return [
    ...(home.lead ? [home.lead.id] : []),
    ...home.todayStories.map((item) => item.id),
    ...home.underLeadStories.map((item) => item.id),
    ...home.topicBlocks.flatMap((block) => block.storyIds),
    ...fromSegments,
    ...home.railStories.map((item) => item.id)
  ];
}

function boxOf(root: ParentNode, selector: string): DOMRect {
  const found = root.querySelector(selector) as HTMLElement | null;
  expect(found).withContext(selector).not.toBeNull();
  return found!.getBoundingClientRect();
}

function deskStories(): StorySummary[] {
  const rows: Array<[string, number]> = [
    ['Election bill', 20],
    ['Ukraine talks', 19],
    ['Markets steady', 18],
    ['NASA launch', 17],
    ['NFL Sunday', 16]
  ];
  return rows.map(([title, articleCount], index) =>
    story({
      id: 10 + index,
      title,
      articleCount,
      distribution: balanced()
    })
  );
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

function rated(side: BiasSide, outletName: string): RatedSource {
  return { side, outletName };
}

function readerWith(topicIds: string[]): Account {
  return { email: 'reader@example.test', onboarding: 'done', topicIds };
}

function boardOf(fixture: ComponentFixture<HomeComponent>): { lead?: string; today: string[] } {
  const home = fixture.componentInstance;
  return {
    lead: home.lead?.title,
    today: home.todayStories.map((item) => item.title)
  };
}

function forYouBoard(): StorySummary[] {
  const plain = (id: number, title: string, articleCount: number): StorySummary =>
    story({ id, title, articleCount, distribution: balanced() });
  const gap = (id: number, title: string, articleCount: number): StorySummary =>
    story({
      id,
      title,
      articleCount,
      distribution: bias({ right: 3, trackedTotal: 3, rightPct: 100 })
    });
  return [
    plain(1, 'Election night', 8),
    plain(2, 'Climate research grant', 2),
    gap(3, 'Senate scandal', 40),
    gap(4, 'Campaign finance', 39),
    gap(5, 'Voting rights bill', 38),
    gap(6, 'Republican primary', 10),
    plain(7, 'AI model release', 30),
    plain(8, 'Ukraine talks continue', 20),
    plain(9, 'NASA launch window', 19),
    plain(10, 'Markets steady today', 18),
    plain(11, 'NFL Sunday slate', 17),
    plain(12, 'School lunch menu', 16),
    plain(13, 'Bank earnings', 35)
  ];
}

function gapLeadStories(): StorySummary[] {
  const plain = (id: number, title: string, articleCount: number): StorySummary =>
    story({ id, title, articleCount, distribution: balanced() });
  const gap = (id: number, title: string, articleCount: number): StorySummary =>
    story({
      id,
      title,
      articleCount,
      distribution: bias({ right: 3, trackedTotal: 3, rightPct: 100 })
    });
  return [
    plain(1, 'Election night', 4),
    gap(2, 'Climate disaster', 50),
    gap(3, 'Senate scandal', 40),
    gap(4, 'Campaign finance', 39),
    gap(5, 'Voting rights bill', 38),
    plain(6, 'Bank earnings', 10),
    plain(7, 'School lunch menu', 9),
    plain(8, 'NFL Sunday slate', 8),
    plain(9, 'Markets steady today', 7),
    plain(10, 'NASA launch window', 6)
  ];
}

function performance(): WatchClip {
  return {
    videoId: '5E-yIjq2U-8',
    seriesCode: 'tiny-desk',
    seriesName: 'Tiny Desk',
    title: 'Interpol: Tiny Desk Concert',
    watchUrl: 'https://www.youtube.com/watch?v=5E-yIjq2U-8',
    embedUrl: 'https://www.youtube-nocookie.com/embed/5E-yIjq2U-8',
    imageUrl: 'https://i2.ytimg.com/vi/5E-yIjq2U-8/hqdefault.jpg',
    publishedAt: '2026-12-03T10:00:33Z'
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
