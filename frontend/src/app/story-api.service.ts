import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import {
  CreateStoryRequest,
  ClusterReview,
  FeedItem,
  ManagementAccess,
  ManagementActionRequest,
  ManagementActionResult,
  ManagementActivityCategory,
  ManagementActivityFeed,
  ManagementActivityPage,
  ManagementArticle,
  ManagementBias,
  ManagementBucket,
  ManagementChangePreview,
  ManagementChangeRequest,
  ManagementChangeResult,
  ManagementCluster,
  ManagementClusterDetail,
  ManagementCoverageFilter,
  ManagementCoveragePage,
  ManagementCoverageView,
  ManagementDashboard,
  ManagementDataset,
  ManagementEvaluationBatch,
  ManagementEvaluationLabelRequest,
  ManagementEvaluationLabelResult,
  ManagementEvaluationSettings,
  ManagementEvaluationSettingsRequest,
  ManagementHealth,
  ManagementLiveCounts,
  ManagementMetricCode,
  ManagementNewsSourceDetail,
  ManagementOverview,
  ManagementPerformance,
  ManagementPointDetail,
  ManagementPreview,
  ManagementQueue,
  ManagementRange,
  ManagementReviewAnswerRequest,
  ManagementReviewAnswerResult,
  ManagementReviewCategory,
  ManagementReviewPage,
  ManagementSeries,
  ManagementSource,
  ManagementSourcePage,
  ManagementSourceTab,
  ManagementStoryDetail,
  ManagementStoryFilter,
  ManagementStoryPage,
  ManagementStorySort,
  ManagementVersion,
  ManagementVersionComparison,
  OfficeRoster,
  Story,
  StorySearchHit,
  StorySummary,
} from './models';
import { retiredLifeStory } from './topics';

/** Stories page query. from and to are ISO date-times on last updated. ids narrows to story ids. */
export interface ManagementStoryQuery {
  filter?: ManagementStoryFilter;
  q?: string;
  sort?: ManagementStorySort;
  order?: 'asc' | 'desc';
  from?: string;
  to?: string;
  source?: string;
  ids?: number[];
  page?: number;
  size?: number;
}

/** Needs review query. cursor comes from the previous page. */
export interface ManagementReviewQuery {
  category?: ManagementReviewCategory;
  cursor?: string;
  size?: number;
}

/** Political coverage query. */
export interface ManagementCoverageQuery {
  view?: ManagementCoverageView;
  filter?: ManagementCoverageFilter;
  q?: string;
  sort?: 'updated' | 'articles' | 'sources' | 'unrated';
  page?: number;
  size?: number;
}

/** News sources query. */
export interface ManagementSourceQuery {
  tab?: ManagementSourceTab;
  q?: string;
  sort?: 'name' | 'articles' | 'published' | 'last_article' | 'health';
  order?: 'asc' | 'desc';
  page?: number;
  size?: number;
}

/** Algorithm performance query. from and to are required when range is custom. */
export interface ManagementPerformanceQuery {
  range?: ManagementRange;
  from?: string;
  to?: string;
  dataset?: ManagementDataset;
}

/** Recent activity query. before is the nextCursor of the previous page. */
export interface ManagementActivityQuery {
  category?: ManagementActivityCategory;
  q?: string;
  storyRef?: string;
  automatic?: boolean;
  before?: string;
  size?: number;
}

type ManagementParam = string | number | boolean | number[] | null | undefined;

/** Drops empty values and joins arrays with commas. */
function managementParams(query: object): Record<string, string> {
  const params: Record<string, string> = {};
  for (const [key, value] of Object.entries(query as Record<string, ManagementParam>)) {
    if (value === undefined || value === null || value === '') {
      continue;
    }
    if (Array.isArray(value)) {
      if (value.length > 0) {
        params[key] = value.join(',');
      }
      continue;
    }
    params[key] = String(value);
  }
  return params;
}

/** Thin wrapper over the backend API. Components depend on this, not HttpClient. */
@Injectable({ providedIn: 'root' })
export class StoryApiService {
  private readonly base = '/api/stories';

  constructor(private http: HttpClient) {}

  list(): Observable<StorySummary[]> {
    return this.http.get<StorySummary[]>(this.base).pipe(
      map((stories) => stories.filter((story) => !retiredLifeStory(story.title)))
    );
  }

  searchIndex(): Observable<StorySearchHit[]> {
    return this.http.get<StorySearchHit[]>(`${this.base}/index`).pipe(
      map((stories) => stories.filter((story) => !retiredLifeStory(story.title)))
    );
  }

  get(id: number): Observable<Story> {
    return this.http.get<Story>(`${this.base}/${id}`).pipe(
      map((story) => ({
        ...story,
        articles: (story.articles ?? []).filter((article) => !retiredLifeStory(article.title ?? ''))
      }))
    );
  }

  create(request: CreateStoryRequest): Observable<Story> {
    return this.http.post<Story>(this.base, request);
  }

  feed(): Observable<FeedItem[]> {
    return this.http.get<FeedItem[]>('/api/feed').pipe(
      map((items) => items.filter((item) => !retiredLifeStory(item.headline)))
    );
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

  managementDashboard(): Observable<ManagementDashboard> {
    return this.http.get<ManagementDashboard>('/api/management/dashboard', { withCredentials: true });
  }

  managementCounts(): Observable<ManagementLiveCounts> {
    return this.http.get<ManagementLiveCounts>('/api/management/counts', { withCredentials: true });
  }

  /** The live stream. One "ready" event, then "change" events whose data is ManagementLiveEvent JSON. */
  managementEventSource(): EventSource {
    return new EventSource('/api/management/events', { withCredentials: true });
  }

  managementStories(query: ManagementStoryQuery = {}): Observable<ManagementStoryPage> {
    return this.http.get<ManagementStoryPage>('/api/management/stories', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementStory(ref: string): Observable<ManagementStoryDetail> {
    return this.http.get<ManagementStoryDetail>(`/api/management/stories/${encodeURIComponent(ref)}`, {
      withCredentials: true,
    });
  }

  managementPreviewChange(request: ManagementChangeRequest): Observable<ManagementChangePreview> {
    return this.http.post<ManagementChangePreview>('/api/management/changes/preview', request, { withCredentials: true });
  }

  managementApplyChange(request: ManagementChangeRequest): Observable<ManagementChangeResult> {
    return this.http.post<ManagementChangeResult>('/api/management/changes', request, { withCredentials: true });
  }

  managementUndoChange(changeId: number): Observable<ManagementChangeResult> {
    return this.http.post<ManagementChangeResult>(`/api/management/changes/${changeId}/undo`, {}, { withCredentials: true });
  }

  managementReviewItems(query: ManagementReviewQuery = {}): Observable<ManagementReviewPage> {
    return this.http.get<ManagementReviewPage>('/api/management/review-items', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementAnswerReview(itemId: string, body: ManagementReviewAnswerRequest): Observable<ManagementReviewAnswerResult> {
    return this.http.post<ManagementReviewAnswerResult>(
      `/api/management/review-items/${encodeURIComponent(itemId)}/answer`,
      body,
      { withCredentials: true }
    );
  }

  managementCoverage(query: ManagementCoverageQuery = {}): Observable<ManagementCoveragePage> {
    return this.http.get<ManagementCoveragePage>('/api/management/coverage', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementNewsSources(query: ManagementSourceQuery = {}): Observable<ManagementSourcePage> {
    return this.http.get<ManagementSourcePage>('/api/management/news-sources', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementNewsSource(code: string): Observable<ManagementNewsSourceDetail> {
    return this.http.get<ManagementNewsSourceDetail>(`/api/management/news-sources/${encodeURIComponent(code)}`, {
      withCredentials: true,
    });
  }

  approveNewsSource(code: string): Observable<ManagementNewsSourceDetail> {
    return this.http.post<ManagementNewsSourceDetail>(
      `/api/management/news-sources/${encodeURIComponent(code)}/approve`,
      {},
      { withCredentials: true },
    );
  }

  managementPerformance(query: ManagementPerformanceQuery = {}): Observable<ManagementPerformance> {
    return this.http.get<ManagementPerformance>('/api/management/performance', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementMetricPoint(
    code: ManagementMetricCode,
    at: string,
    bucket: ManagementBucket,
    page = 0
  ): Observable<ManagementPointDetail> {
    return this.http.get<ManagementPointDetail>(`/api/management/performance/metrics/${code}/points`, {
      params: managementParams({ at, bucket, page }),
      withCredentials: true,
    });
  }

  managementVersions(): Observable<ManagementVersion[]> {
    return this.http.get<ManagementVersion[]>('/api/management/performance/versions', { withCredentials: true });
  }

  managementCompareVersions(first: string, second: string): Observable<ManagementVersionComparison> {
    return this.http.get<ManagementVersionComparison>('/api/management/performance/versions/compare', {
      params: managementParams({ first, second }),
      withCredentials: true,
    });
  }

  managementEvaluationToday(): Observable<ManagementEvaluationBatch> {
    return this.http.get<ManagementEvaluationBatch>('/api/management/evaluation/today', { withCredentials: true });
  }

  managementLabelPair(pairId: number, body: ManagementEvaluationLabelRequest): Observable<ManagementEvaluationLabelResult> {
    return this.http.post<ManagementEvaluationLabelResult>(`/api/management/evaluation/pairs/${pairId}/label`, body, {
      withCredentials: true,
    });
  }

  managementEvaluationSettings(): Observable<ManagementEvaluationSettings> {
    return this.http.get<ManagementEvaluationSettings>('/api/management/evaluation/settings', { withCredentials: true });
  }

  managementUpdateEvaluationSettings(body: ManagementEvaluationSettingsRequest): Observable<ManagementEvaluationSettings> {
    return this.http.put<ManagementEvaluationSettings>('/api/management/evaluation/settings', body, {
      withCredentials: true,
    });
  }

  managementHealth(): Observable<ManagementHealth> {
    return this.http.get<ManagementHealth>('/api/management/health', { withCredentials: true });
  }

  managementRecentActivity(query: ManagementActivityQuery = {}): Observable<ManagementActivityFeed> {
    return this.http.get<ManagementActivityFeed>('/api/management/recent-activity', {
      params: managementParams(query),
      withCredentials: true,
    });
  }
}
