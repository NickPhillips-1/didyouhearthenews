import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { AccountApiService } from '../../account-api.service';
import { BiasDistribution, FeedItem, StorySummary } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { frontPageStoryIds, supportingTopStories } from './front-page';
import { HomeComponent } from './home.component';

const TITLES = [
  'Nvidia ships a new AI chip',
  'Stock market rises on jobs data',
  'OpenAI releases a new model',
  'Apple ships a new phone',
  'Startup raises a Series B round',
  'Microsoft expands cloud computing',
  'Semiconductor foundry adds capacity',
  'Inflation cools for a third month',
  'Google faces a privacy complaint',
  'Venture capital fundraising slows',
  'Bank earnings beat forecasts',
  'Robotics startup unveils a humanoid',
  'Harbor bridge reopens after repairs',
  'Amazon reports quarterly earnings',
  'Quantum computing lab hits a milestone',
  'Company recalls baby monitors',
  'Cybersecurity firm stops a ransomware attack',
  'NASA schedules a satellite launch',
  'Trade talks stall over tariffs',
  'Biotech company reports longevity data',
  'Museum returns looted artifacts',
  'Software makers ship a cloud patch',
  'US economy adds jobs in November',
  'Federal Reserve holds interest rates',
  'City council approves bike lanes',
  'SpaceX launches a weather satellite',
  'Market volatility unsettles investors',
  'Bitcoin climbs as crypto trading rises',
  'Mortgage rates ease in the housing market',
  'Library extends weekend hours',
  'Stock buybacks reach new highs',
  'Chipmaker expands a new foundry',
  'IPO market reopens for startups',
  'Farmers market moves indoors',
  'Unemployment falls as wages rise',
  'Merger talks resume between two chipmakers',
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
    imageUrl: `https://example.com/${index + 1}.jpg`,
    summary: null,
    difference: [],
    sources: [],
    sides: [],
  }));
}

/** Story ids linked from the rendered front page. Latest is a feed, not a story list. */
export function renderedFrontPage(root: HTMLElement): number[] {
  const ids: number[] = [];
  const front = root.querySelector('section.front') as HTMLElement;
  const scopes = [
    front.querySelector('.hero'),
    front.querySelector('.support'),
    front
  ];
  for (const scope of scopes) {
    if (!scope) {
      continue;
    }
    for (const link of Array.from(scope.querySelectorAll('a[href^="/stories/"]'))) {
      if (link.closest('section[aria-label="Latest"]')) {
        continue;
      }
      const id = Number(link.getAttribute('href')?.split('/')[2]);
      if (Number.isFinite(id) && !ids.includes(id)) {
        ids.push(id);
      }
    }
  }
  return ids;
}

describe('supportingTopStories', () => {
  it('skips the lead and caps at four', () => {
    const stories = frontPageFixture(8);
    const lead = stories[0];
    const support = supportingTopStories(stories, lead.id);
    expect(support.map((story) => story.id)).toEqual([2, 3, 4, 5]);
    expect(support.some((story) => story.id === lead.id)).toBeFalse();
  });
});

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

  it('prefers recency when only article counts vary', () => {
    const shown = renderedFrontPage(render(frontPageFixture()));
    expect(shown[0]).toBe(1);
    expect(shown).toContain(2);
    expect(shown).toContain(3);
    expect(new Set(shown).size).toBe(shown.length);
  });

  it('caps subject groups and keeps a finite page', () => {
    const root = render(frontPageFixture(60));
    expect(root.querySelectorAll('.topic-block').length).toBeLessThanOrEqual(6);
    expect(renderedFrontPage(root).length).toBeLessThanOrEqual(29);
  });

  it('keeps stories without images off the front page', () => {
    const pictured = frontPageFixture(3);
    const hidden = { ...frontPageFixture(1)[0], id: 99, title: 'OpenAI releases a new model', imageUrl: null };
    const shown = renderedFrontPage(render([...pictured, hidden]));
    expect(shown).not.toContain(99);
    expect(shown.length).toBe(3);
  });

  it('shows a coverage bar on topic stories', () => {
    const root = render(frontPageFixture(20));
    const topic = root.querySelector('.topic-block');
    expect(topic).not.toBeNull();
    expect(topic!.querySelector('app-bias-bar')).not.toBeNull();
    expect(topic!.querySelector('.coverage-line')).toBeNull();
    expect(topic!.textContent).not.toMatch(/\d+% (?:Left|Center|Right) coverage/);
  });

  it('places different desks in one topic grid', () => {
    const root = render(frontPageFixture(20));
    const front = root.querySelector('section.front') as HTMLElement;
    const blocks = Array.from(front.querySelectorAll('.topic-grid .topic-block'));
    const labels = blocks.map((block) => block.getAttribute('aria-label'));
    expect(labels.length).toBeGreaterThan(1);
    expect(new Set(labels).size).toBe(labels.length);
    expect(front.querySelector('.topic-block .topic-block')).toBeNull();
    expect(blocks[0].classList.contains('topic-block--featured')).toBeTrue();
    expect(blocks[0].querySelector('.desk-story--lead')).not.toBeNull();
    if (blocks.length > 1) {
      expect(blocks[1].classList.contains('topic-block--support')).toBeTrue();
    }
    if (blocks.length > 2) {
      expect(blocks.some((block) => block.classList.contains('topic-block--rail'))).toBeTrue();
    }
  });

  for (const count of [0, 1, 4, 12, 36, 60]) {
    it(`names exactly the stories the page shows (${count} stories)`, () => {
      const stories = frontPageFixture(count);
      const shown = renderedFrontPage(render(stories));
      expect([...frontPageStoryIds(stories)].sort((a, b) => a - b)).toEqual([...shown].sort((a, b) => a - b));
    });
  }
});
