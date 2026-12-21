import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import {
  BiasDistribution,
  CreateStoryRequest,
  ClusterReview,
  FeedItem,
  ManagementAccess,
  ManagementActionRequest,
  ManagementActionResult,
  ManagementActivityCategory,
  ManagementActivityDetail,
  ManagementActivityFeed,
  ManagementActivityFocus,
  ManagementActivityPage,
  ManagementActivitySeverity,
  ManagementActivitySummary,
  ManagementActivityVolume,
  ManagementArticle,
  ManagementBias,
  ManagementBucket,
  ManagementChangePreview,
  ManagementChangeRequest,
  ManagementChangeResult,
  ManagementCluster,
  ManagementClusterDetail,
  ManagementCoverageBase,
  ManagementCoverageBasis,
  ManagementCoverageFilter,
  ManagementCoverageHistory,
  ManagementCoverageMetric,
  ManagementCoveragePage,
  ManagementCoverageRange,
  ManagementCoverageView,
  ManagementDashboard,
  ManagementDashboardChart,
  ManagementDataset,
  ManagementEvaluationBatch,
  ManagementEvaluationLabelRequest,
  ManagementEvaluationLabelResult,
  ManagementEvaluationSettings,
  ManagementEvaluationSettingsRequest,
  ManagementAvailabilityReport,
  ManagementHealth,
  ManagementHealthActionResult,
  ManagementHealthConfirmRequest,
  ManagementHealthRange,
  ManagementHealthRetryRequest,
  ManagementHealthSeries,
  ManagementIncident,
  ManagementIncidentUpdateRequest,
  ManagementServiceDetail,
  ManagementLiveCounts,
  ManagementMetricCode,
  ManagementOverviewMetric,
  ManagementOverviewRange,
  ManagementNewsSourceDetail,
  ManagementSourceDraft,
  ManagementSourceHistory,
  ManagementSourcePreview,
  ManagementOverview,
  ManagementPerformance,
  ManagementPointDetail,
  ManagementPreview,
  ManagementQueue,
  ManagementRange,
  ManagementReviewAnswerRequest,
  ManagementReviewAnswerResult,
  ManagementReviewCategory,
  ManagementReviewHistoryPage,
  ManagementReviewPage,
  ManagementReviewPriority,
  ManagementSeries,
  ManagementSource,
  ManagementSourcePage,
  ManagementSourceTab,
  ManagementStoryDetail,
  ManagementStoryDevelopment,
  ManagementStoryDevelopmentMetric,
  ManagementStoryDevelopmentRange,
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
import { offCatalogStory } from './topics';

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
  priority?: ManagementReviewPriority;
  status?: 'new' | 'answered';
  q?: string;
  from?: string;
  to?: string;
  cursor?: string;
  size?: number;
}

/** Completed reviews, newest first. scope=today uses the server's local day. */
export interface ManagementReviewHistoryQuery {
  category?: ManagementReviewCategory;
  q?: string;
  from?: string;
  to?: string;
  scope?: 'today';
  corrections?: boolean;
  cursor?: string;
  size?: number;
}

/** Political coverage query. */
export interface ManagementCoverageQuery {
  view?: ManagementCoverageView;
  base?: ManagementCoverageBase;
  filter?: ManagementCoverageFilter;
  q?: string;
  sort?: 'updated' | 'articles' | 'sources' | 'unrated' | 'headline' | 'rated' | 'categories';
  source?: string;
  from?: string;
  to?: string;
  ids?: number[];
  page?: number;
  size?: number;
}

/** Political coverage history. Recorded snapshots are separate from today's ratings. */
export interface ManagementCoverageHistoryQuery {
  metric?: ManagementCoverageMetric;
  range?: ManagementCoverageRange;
  basis?: ManagementCoverageBasis;
  view?: ManagementCoverageView;
  base?: ManagementCoverageBase;
}

/** News sources query. */
export interface ManagementSourceQuery {
  tab?: ManagementSourceTab;
  q?: string;
  sort?: 'name' | 'articles' | 'published' | 'last_article' | 'last_success' | 'health';
  order?: 'asc' | 'desc';
  page?: number;
  size?: number;
}

/** Algorithm performance query. from and to are required when range is custom. baseline is rolling, previous, version, or benchmark. */
export interface ManagementPerformanceQuery {
  range?: ManagementRange;
  from?: string;
  to?: string;
  dataset?: ManagementDataset;
  baseline?: string;
}

/** Recent activity query. before is the nextCursor of the previous page. */
export interface ManagementActivityQuery {
  category?: ManagementActivityCategory;
  q?: string;
  storyRef?: string;
  automatic?: boolean;
  before?: string;
  size?: number;
  focus?: ManagementActivityFocus;
  from?: string;
  to?: string;
  severity?: ManagementActivitySeverity;
  service?: ManagementActivityCategory;
  source?: string;
  algorithm?: string;
  technical?: boolean;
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
      map((stories) => stories.filter((story) => !offCatalogStory(story.title)))
    );
  }

  searchIndex(): Observable<StorySearchHit[]> {
    return this.http.get<StorySearchHit[]>(`${this.base}/index`).pipe(
      map((stories) => stories.filter((story) => !offCatalogStory(story.title)))
    );
  }

  get(id: number): Observable<Story> {
    return this.http.get<Story>(`${this.base}/${id}`).pipe(
      map((story) => ({
        ...story,
        articles: (story.articles ?? []).filter((article) => !offCatalogStory(article.title ?? ''))
      }))
    );
  }

  distributionFor(ids: number[]): Observable<BiasDistribution> {
    return this.http.post<BiasDistribution>(`${this.base}/distribution`, { ids });
  }

  create(request: CreateStoryRequest): Observable<Story> {
    return this.http.post<Story>(this.base, request);
  }

  feed(): Observable<FeedItem[]> {
    return this.http.get<FeedItem[]>('/api/feed').pipe(
      map((items) => items.filter((item) => !offCatalogStory(item.headline)))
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

  managementDashboardChart(
    metric: ManagementOverviewMetric = 'published_stories',
    range: ManagementOverviewRange = '7d',
  ): Observable<ManagementDashboardChart> {
    return this.http.get<ManagementDashboardChart>('/api/management/dashboard/chart', {
      params: managementParams({ metric, range }),
      withCredentials: true,
    });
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

  /** Stored history for one story. Grouping confidence is never filled in by the server. */
  managementStoryDevelopment(
    ref: string,
    metric: ManagementStoryDevelopmentMetric = 'articles',
    range: ManagementStoryDevelopmentRange = 'all',
  ): Observable<ManagementStoryDevelopment> {
    return this.http.get<ManagementStoryDevelopment>(`/api/management/stories/${encodeURIComponent(ref)}/development`, {
      params: { metric, range },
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

  managementReviewHistory(query: ManagementReviewHistoryQuery = {}): Observable<ManagementReviewHistoryPage> {
    return this.http.get<ManagementReviewHistoryPage>('/api/management/review-history', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementCoverage(query: ManagementCoverageQuery = {}): Observable<ManagementCoveragePage> {
    return this.http.get<ManagementCoveragePage>('/api/management/coverage', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementCoverageHistory(query: ManagementCoverageHistoryQuery = {}): Observable<ManagementCoverageHistory> {
    return this.http.get<ManagementCoverageHistory>('/api/management/coverage/history', {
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

  managementSourceHistory(query: {
    metric?: string;
    range?: string;
    code?: string;
  } = {}): Observable<ManagementSourceHistory> {
    return this.http.get<ManagementSourceHistory>('/api/management/news-sources/history', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementNewsSource(code: string): Observable<ManagementNewsSourceDetail> {
    return this.http.get<ManagementNewsSourceDetail>(`/api/management/news-sources/${encodeURIComponent(code)}`, {
      withCredentials: true,
    });
  }

  previewNewsSource(body: ManagementSourceDraft): Observable<ManagementSourcePreview> {
    return this.http.post<ManagementSourcePreview>('/api/management/news-sources/preview', body, { withCredentials: true });
  }

  createNewsSource(body: ManagementSourceDraft): Observable<ManagementNewsSourceDetail> {
    return this.http.post<ManagementNewsSourceDetail>('/api/management/news-sources', body, { withCredentials: true });
  }

  approveNewsSource(code: string): Observable<ManagementNewsSourceDetail> {
    return this.http.post<ManagementNewsSourceDetail>(
      `/api/management/news-sources/${encodeURIComponent(code)}/approve`,
      {},
      { withCredentials: true },
    );
  }

  rejectNewsSource(code: string): Observable<ManagementNewsSourceDetail> {
    return this.http.post<ManagementNewsSourceDetail>(
      `/api/management/news-sources/${encodeURIComponent(code)}/reject`,
      {},
      { withCredentials: true },
    );
  }

  pauseNewsSource(code: string): Observable<ManagementNewsSourceDetail> {
    return this.http.post<ManagementNewsSourceDetail>(
      `/api/management/news-sources/${encodeURIComponent(code)}/pause`,
      {},
      { withCredentials: true },
    );
  }

  resumeNewsSource(code: string): Observable<ManagementNewsSourceDetail> {
    return this.http.post<ManagementNewsSourceDetail>(
      `/api/management/news-sources/${encodeURIComponent(code)}/resume`,
      {},
      { withCredentials: true },
    );
  }

  testNewsSource(code: string): Observable<ManagementSourcePreview> {
    return this.http.post<ManagementSourcePreview>(
      `/api/management/news-sources/${encodeURIComponent(code)}/test`,
      {},
      { withCredentials: true },
    );
  }

  editNewsSource(code: string, body: ManagementSourceDraft): Observable<ManagementNewsSourceDetail> {
    return this.http.put<ManagementNewsSourceDetail>(`/api/management/news-sources/${encodeURIComponent(code)}`, body, {
      withCredentials: true,
    });
  }

  rateNewsSource(code: string, body: ManagementSourceDraft): Observable<ManagementNewsSourceDetail> {
    return this.http.put<ManagementNewsSourceDetail>(
      `/api/management/news-sources/${encodeURIComponent(code)}/rating`,
      body,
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

  managementHealthSeries(service: string, metric: string, range: ManagementHealthRange): Observable<ManagementHealthSeries> {
    return this.http.get<ManagementHealthSeries>('/api/management/health/series', {
      params: { service, metric, range },
      withCredentials: true,
    });
  }

  managementHealthAvailability(): Observable<ManagementAvailabilityReport> {
    return this.http.get<ManagementAvailabilityReport>('/api/management/health/availability', { withCredentials: true });
  }

  managementHealthService(code: string): Observable<ManagementServiceDetail> {
    return this.http.get<ManagementServiceDetail>(`/api/management/health/services/${code}`, { withCredentials: true });
  }

  managementHealthCheck(body: ManagementHealthConfirmRequest): Observable<ManagementHealth> {
    return this.http.post<ManagementHealth>('/api/management/health/check', body, { withCredentials: true });
  }

  managementHealthRetry(code: string, body: ManagementHealthRetryRequest): Observable<ManagementHealthActionResult> {
    return this.http.post<ManagementHealthActionResult>(`/api/management/health/services/${code}/retry`, body, {
      withCredentials: true,
    });
  }

  managementHealthIncident(id: number, body: ManagementIncidentUpdateRequest): Observable<ManagementIncident> {
    return this.http.post<ManagementIncident>(`/api/management/health/incidents/${id}`, body, { withCredentials: true });
  }

  managementRecentActivity(query: ManagementActivityQuery = {}): Observable<ManagementActivityFeed> {
    return this.http.get<ManagementActivityFeed>('/api/management/recent-activity', {
      params: managementParams(query),
      withCredentials: true,
    });
  }

  managementActivitySummary(from?: string, to?: string): Observable<ManagementActivitySummary> {
    return this.http.get<ManagementActivitySummary>('/api/management/recent-activity/summary', {
      params: managementParams({ from, to }),
      withCredentials: true,
    });
  }

  managementActivityVolume(metric?: string, range?: string): Observable<ManagementActivityVolume> {
    return this.http.get<ManagementActivityVolume>('/api/management/recent-activity/volume', {
      params: managementParams({ metric, range }),
      withCredentials: true,
    });
  }

  managementActivityDetail(id: string): Observable<ManagementActivityDetail> {
    return this.http.get<ManagementActivityDetail>(`/api/management/recent-activity/${encodeURIComponent(id)}`, {
      withCredentials: true,
    });
  }
}
