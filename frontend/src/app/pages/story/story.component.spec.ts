import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { Story } from '../../models';
import { StoryApiService } from '../../story-api.service';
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
          imageUrl: null,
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
          provide: ActivatedRoute,
          useValue: { paramMap: of(convertToParamMap({ id: '1' })) },
        },
      ],
    });
    const fixture = TestBed.createComponent(StoryComponent);
    fixture.detectChanges();
    return fixture;
  }

  it('shows the overview and falls back to the headline', () => {
    const fixture = setup(null);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('#story-title')?.textContent?.trim()).toBe(
      'Senate passes the aviation safety bill',
    );
    expect(fixture.componentInstance.briefing()[0].text).toBe(
      'Senate passes the aviation safety bill',
    );
    expect(fixture.componentInstance.emptyOverview()).toBe('No center coverage to compare yet.');
  });

  it('quotes the excerpt when the side has one', () => {
    const fixture = setup('The Senate passed the aviation safety bill after a short debate.');
    expect(fixture.componentInstance.briefing()[0].text).toContain('aviation safety bill');
  });

  it('shows an untracked count on the coverage card', () => {
    const fixture = setup(null, 1);
    const card = fixture.nativeElement.querySelector('.coverage-details') as HTMLElement;
    const row = [...card.querySelectorAll('div')].find(
      (item) => item.querySelector('dt')?.textContent?.trim() === 'Untracked',
    );
    expect(row?.querySelector('dd')?.textContent?.trim()).toBe('1');
  });
});
