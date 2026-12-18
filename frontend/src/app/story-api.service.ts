import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  CreateStoryRequest,
  ClusterReview,
  FeedItem,
  ManagementAccess,
  ManagementActionRequest,
  ManagementActionResult,
  ManagementActivityPage,
  ManagementArticle,
  ManagementBias,
  ManagementCluster,
  ManagementClusterDetail,
  ManagementOverview,
  ManagementPreview,
  ManagementQueue,
  ManagementSeries,
  ManagementSource,
  OfficeRoster,
  Story,
  StorySearchHit,
  StorySummary,
} from './models';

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

  office(): Observable<OfficeRoster> {
    return this.http.get<OfficeRoster>('/api/office');
  }

  reviewQueue(): Observable<ClusterReview[]> {
    return this.http.get<ClusterReview[]>('/api/cluster/review', { withCredentials: true });
  }

  approveReview(membershipId: number): Observable<void> {
    return this.http.post<void>(`/api/cluster/review/${membershipId}/approve`, {}, { withCredentials: true });
  }

  rejectReview(membershipId: number): Observable<void> {
    return this.http.post<void>(`/api/cluster/review/${membershipId}/reject`, {}, { withCredentials: true });
  }

  reviewAll(): Observable<void> {
    return this.http.post<void>('/api/cluster/review/all', {}, { withCredentials: true });
  }

  mergeReview(survivorEventId: number, absorbedEventId: number): Observable<void> {
    return this.http.post<void>('/api/cluster/review/merge', { survivorEventId, absorbedEventId }, { withCredentials: true });
  }

  splitReview(eventId: number, articleKeys: number[]): Observable<void> {
    return this.http.post<void>('/api/cluster/review/split', { eventId, articleKeys }, { withCredentials: true });
  }

  reassignReview(membershipId: number, destinationEventId: number): Observable<void> {
    return this.http.post<void>('/api/cluster/review/reassign', { membershipId, destinationEventId }, { withCredentials: true });
  }

  managementAccess(): Observable<ManagementAccess> {
    return this.http.get<ManagementAccess>('/api/management/access', { withCredentials: true });
  }

  managementOverview(): Observable<ManagementOverview> {
    return this.http.get<ManagementOverview>('/api/management/overview', { withCredentials: true });
  }

  managementClusters(): Observable<ManagementCluster[]> {
    return this.http.get<ManagementCluster[]>('/api/management/clusters', { withCredentials: true });
  }

  managementCluster(eventId: number): Observable<ManagementClusterDetail> {
    return this.http.get<ManagementClusterDetail>(`/api/management/clusters/${eventId}`, { withCredentials: true });
  }

  managementArticle(articleId: number): Observable<ManagementArticle> {
    return this.http.get<ManagementArticle>(`/api/management/articles/${articleId}`, { withCredentials: true });
  }

  managementBias(): Observable<ManagementBias[]> {
    return this.http.get<ManagementBias[]>('/api/management/bias', { withCredentials: true });
  }

  managementSources(): Observable<ManagementSource[]> {
    return this.http.get<ManagementSource[]>('/api/management/sources', { withCredentials: true });
  }

  managementQueue(kind: string): Observable<ManagementQueue> {
    return this.http.get<ManagementQueue>('/api/management/queue', { params: { kind }, withCredentials: true });
  }

  managementActivity(before?: number | null, action?: string, q?: string): Observable<ManagementActivityPage> {
    const params: Record<string, string> = {};
    if (before != null) {
      params['before'] = String(before);
    }
    if (action) {
      params['action'] = action;
    }
    if (q) {
      params['q'] = q;
    }
    return this.http.get<ManagementActivityPage>('/api/management/activity', { params, withCredentials: true });
  }

  managementSeries(range: string, from?: string, to?: string): Observable<ManagementSeries> {
    const params: Record<string, string> = { range };
    if (from) {
      params['from'] = from;
    }
    if (to) {
      params['to'] = to;
    }
    return this.http.get<ManagementSeries>('/api/management/series', { params, withCredentials: true });
  }

  managementPreview(request: ManagementActionRequest): Observable<ManagementPreview> {
    return this.http.post<ManagementPreview>('/api/management/preview', request, { withCredentials: true });
  }

  managementApply(request: ManagementActionRequest): Observable<ManagementActionResult> {
    return this.http.post<ManagementActionResult>('/api/management/actions', request, { withCredentials: true });
  }

  managementReverse(actionKey: number): Observable<ManagementActionResult> {
    return this.http.post<ManagementActionResult>(`/api/management/actions/${actionKey}/reverse`, {}, { withCredentials: true });
  }
}
