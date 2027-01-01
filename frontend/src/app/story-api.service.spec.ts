import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { StoryApiService } from './story-api.service';

describe('StoryApiService', () => {
  let service: StoryApiService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(StoryApiService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('GET /api/stories for the list', () => {
    service.list().subscribe((stories) => expect(stories).toEqual([]));
    const req = http.expectOne('/api/stories');
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });

  it('GET /api/stories/index for search', () => {
    service.searchIndex().subscribe((hits) => expect(hits).toEqual([]));
    const req = http.expectOne('/api/stories/index');
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });

  it('GET /api/stories/:id for one story', () => {
    service.get(4).subscribe((story) => expect(story.id).toBe(4));
    const req = http.expectOne('/api/stories/4');
    expect(req.request.method).toBe('GET');
    req.flush({ id: 4 });
  });

  it('POST /api/stories/distribution for opened stories', () => {
    const distribution = {
      left: 1,
      center: 0,
      right: 1,
      untracked: 0,
      trackedTotal: 2,
      leftPct: 50,
      centerPct: 0,
      rightPct: 50
    };
    service.distributionFor([11, 12]).subscribe((value) => expect(value).toEqual(distribution));
    const req = http.expectOne('/api/stories/distribution');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ ids: [11, 12] });
    req.flush(distribution);
  });

  it('POST /api/stories to create', () => {
    const body = { title: 'City housing plan', urls: ['https://example.com/a'] };
    service.create(body).subscribe((story) => expect(story.id).toBe(9));
    const req = http.expectOne('/api/stories');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(body);
    req.flush({ id: 9 });
  });

  it('GET /api/feed for the latest articles', () => {
    const item = {
      publisherName: 'Example',
      headline: 'City housing plan',
      publishedAt: null,
      url: 'https://example.com/a',
      imageUrl: null,
      distribution: {
        left: 0,
        center: 0,
        right: 0,
        untracked: 1,
        trackedTotal: 0,
        leftPct: 0,
        centerPct: 0,
        rightPct: 0
      },
      storyId: null
    };
    service.feed().subscribe((items) => expect(items).toEqual([item]));
    const req = http.expectOne('/api/feed');
    expect(req.request.method).toBe('GET');
    req.flush([item]);
  });

  it('GET /api/cluster/review for the queue', () => {
    service.reviewQueue().subscribe((items) => expect(items).toEqual([]));
    const req = http.expectOne('/api/cluster/review');
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });

  it('POST /api/cluster/review/all for the whole queue', () => {
    service.reviewAll().subscribe();
    const req = http.expectOne('/api/cluster/review/all');
    expect(req.request.method).toBe('POST');
    req.flush(null);
  });
});
