import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { CreateStoryRequest, ClusterReview, FeedItem, OfficeRoster, Story, StorySearchHit, StorySummary, WatchClip } from './models';

/** Thin wrapper over the backend API. Components depend on this, not HttpClient. */
@Injectable({ providedIn: 'root' })
export class StoryApiService {
  private readonly base = '/api/stories';

  constructor(private http: HttpClient) {}

  list(): Observable<StorySummary[]> {
    return this.http.get<StorySummary[]>(this.base);
  }

  searchIndex(): Observable<StorySearchHit[]> {
    return this.http.get<StorySearchHit[]>(`${this.base}/index`);
  }

  get(id: number): Observable<Story> {
    return this.http.get<Story>(`${this.base}/${id}`);
  }

  create(request: CreateStoryRequest): Observable<Story> {
    return this.http.post<Story>(this.base, request);
  }

  feed(): Observable<FeedItem[]> {
    return this.http.get<FeedItem[]>('/api/feed');
  }

  watch(): Observable<WatchClip[]> {
    return this.http.get<WatchClip[]>('/api/watch');
  }

  office(): Observable<OfficeRoster> {
    return this.http.get<OfficeRoster>('/api/office');
  }

  reviewQueue(): Observable<ClusterReview[]> {
    return this.http.get<ClusterReview[]>('/api/cluster/review');
  }

  approveReview(membershipId: number): Observable<void> {
    return this.http.post<void>(`/api/cluster/review/${membershipId}/approve`, {});
  }

  rejectReview(membershipId: number): Observable<void> {
    return this.http.post<void>(`/api/cluster/review/${membershipId}/reject`, {});
  }

  reviewAll(): Observable<void> {
    return this.http.post<void>('/api/cluster/review/all', {});
  }

  mergeReview(survivorEventId: number, absorbedEventId: number): Observable<void> {
    return this.http.post<void>('/api/cluster/review/merge', { survivorEventId, absorbedEventId });
  }

  splitReview(eventId: number, articleKeys: number[]): Observable<void> {
    return this.http.post<void>('/api/cluster/review/split', { eventId, articleKeys });
  }

  reassignReview(membershipId: number, destinationEventId: number): Observable<void> {
    return this.http.post<void>('/api/cluster/review/reassign', { membershipId, destinationEventId });
  }
}
