import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DatePipe } from '@angular/common';
import { ActivatedRoute, convertToParamMap, ParamMap } from '@angular/router';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { FeedItem, StorySummary } from '../../models';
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
});
