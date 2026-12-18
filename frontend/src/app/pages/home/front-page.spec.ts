import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { BiasDistribution, FeedItem, StorySummary } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { frontPageStoryIds } from './front-page';
import { HomeComponent } from './home.component';

const TITLES = [
  'Ukraine talks resume in Geneva',
  'Stock market rises on jobs data',
  'Election officials certify the count',
  'Apple ships a new phone',
  'Local festival draws record crowds',
  'China trade surplus widens',
  'Senate passes the farm bill',
  'Inflation cools for a third month',
  'Gaza aid convoy reaches the border',
  'Campaign spending hits a record',
  'Bank earnings beat forecasts',
  'NATO ministers meet in Brussels',
  'Harbor bridge reopens after repairs',
  'Republican leaders split on budget',
  'Europe weighs new energy rules',
  'Company recalls baby monitors',
  'Israel and Lebanon extend ceasefire',
  'Voting machines pass state audit',
  'Trade talks stall over tariffs',
  'War crimes court opens hearings',
  'Museum returns looted artifacts',
  'Democrat wins special election',
  'Economy adds jobs in November',
  'Congress returns from recess',
  'City council approves bike lanes',
  'China launches a weather satellite',
  'Market volatility unsettles investors',
  'Trump rally draws protesters',
  'White House outlines the agenda',
  'Library extends weekend hours',
  'Stock buybacks reach new highs',
  'Ukraine grain exports rise',
  'Federal judge blocks the rule',
  'Farmers market moves indoors',
  'Bank of Japan holds rates',
  'Campaign ads flood the airwaves',
];

function distribution(tracked: number): BiasDistribution {
  return {
    left: tracked,
    center: 0,
    right: 0,
    untracked: 0,
    trackedTotal: tracked,
    leftPct: tracked > 0 ? 100 : 0,
    centerPct: 0,
    rightPct: 0,
  };
}

/** Stories across desks with varied sizes, in list order (newest first). Past 36 the titles repeat with a part number. */
export function frontPageFixture(count = TITLES.length): StorySummary[] {
  return Array.from({ length: count }, (_, index) => index).map((index) => ({
    id: index + 1,
    title: index < TITLES.length ? TITLES[index] : `${TITLES[index % TITLES.length]}, part ${Math.floor(index / TITLES.length) + 1}`,
    createdAt: new Date(Date.UTC(2026, 11, 17, 12) - index * 3600000).toISOString(),
    articleCount: (index * 7) % 5 + 1,
    distribution: distribution((index * 3) % 4),
    imageUrl: null,
    summary: null,
    difference: [],
    sources: [],
    sides: [],
  }));
}

/** Story ids linked from each part of the rendered front page, in page order. Latest is a feed, not a story list. */
export function renderedFrontPage(root: HTMLElement): { section: string; ids: number[] }[] {
  const parts: { section: string; ids: number[] }[] = [];
  const front = root.querySelector('section.front') as HTMLElement;
  const record = (section: string, scope: Element | null): void => {
    if (!scope) {
      return;
    }
    const ids: number[] = [];
    for (const link of Array.from(scope.querySelectorAll('a[href^="/stories/"]'))) {
      if (link.closest('section[aria-label="Latest"]')) {
        continue;
      }
      const id = Number(link.getAttribute('href')?.split('/')[2]);
      if (!ids.includes(id)) {
        ids.push(id);
      }
    }
    if (ids.length > 0) {
      parts.push({ section, ids });
    }
  };
  record('lead', front.querySelector('.hero'));
  record('under lead', front.querySelector('.board-follow'));
  record('today', front.querySelector('aside[aria-label="Today"]'));
  for (const block of Array.from(front.querySelectorAll('section.topic-block'))) {
    record(block.getAttribute('aria-label') ?? 'desk', block);
  }
  record('more stories', front.querySelector('section[aria-label="More stories"]'));
  record('keep reading', front.querySelector('section[aria-label="Keep reading"]'));
  return parts;
}

describe('Home front page selection', () => {
  let fixture: ComponentFixture<HomeComponent>;

  function render(stories: StorySummary[]): HTMLElement {
    TestBed.configureTestingModule({
      imports: [HomeComponent],
      providers: [
        provideRouter([]),
        { provide: StoryApiService, useValue: { list: () => of(stories), feed: () => of<FeedItem[]>([]), create: () => of() } },
        { provide: AccountApiService, useValue: { account: signal(null), settled: signal(false) } },
        { provide: ActivatedRoute, useValue: { queryParamMap: new BehaviorSubject(convertToParamMap({})), snapshot: { fragment: null } } },
      ],
    });
    fixture = TestBed.createComponent(HomeComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('places the same stories as before for a signed-out reader on For you', () => {
    const parts = renderedFrontPage(render(frontPageFixture()));
    expect(parts).toEqual([
      { section: 'lead', ids: [1] },
      { section: 'under lead', ids: [3, 8] },
      { section: 'today', ids: [18, 23, 13] },
      { section: 'Politics', ids: [28, 10, 22, 14, 36] },
      { section: 'U.S.', ids: [33, 7, 24, 29] },
      { section: 'World', ids: [15, 20, 12, 32, 17, 9] },
      { section: 'more stories', ids: [30, 35, 5, 25, 2, 27, 34, 19, 4] },
      { section: 'keep reading', ids: [6, 26, 11, 31, 16, 21] },
    ]);
  });

  it('leaves stories off when there are more than the front page holds', () => {
    const parts = renderedFrontPage(render(frontPageFixture(60)));
    expect(parts).toEqual([
      { section: 'lead', ids: [1] },
      { section: 'under lead', ids: [58, 3] },
      { section: 'today', ids: [18, 38, 43] },
      { section: 'Business', ids: [23, 8, 35, 55, 2, 27] },
      { section: 'Politics', ids: [28, 10, 50, 22, 14, 54] },
      { section: 'World', ids: [48, 53, 15, 20, 45, 42] },
      { section: 'more stories', ids: [13, 33, 30, 40, 60, 5, 25, 7, 47] },
      { section: 'keep reading', ids: [51, 16, 36, 56, 21, 41] },
    ]);
  });

  for (const count of [0, 1, 4, 12, 36, 60]) {
    it(`names exactly the stories the page shows (${count} stories)`, () => {
      const stories = frontPageFixture(count);
      const shown = renderedFrontPage(render(stories)).flatMap((part) => part.ids);
      expect([...frontPageStoryIds(stories)].sort((a, b) => a - b)).toEqual([...shown].sort((a, b) => a - b));
    });
  }
});
