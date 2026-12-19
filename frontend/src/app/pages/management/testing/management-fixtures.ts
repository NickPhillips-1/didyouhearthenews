/* Test-only builders for Management specs. Never imported by product code. */
import { of } from 'rxjs';
import {
  BiasDistribution,
  ManagementAccuracy,
  ManagementActivityFeed,
  ManagementActivityItem,
  ManagementCoverage,
  ManagementCoverageHistory,
  ManagementCoveragePage,
  ManagementCoveragePrecise,
  ManagementCoverageRow,
  ManagementDashboard,
  ManagementDashboardChart,
  ManagementEstimate,
  ManagementEvaluationBatch,
  ManagementEvaluationPair,
  ManagementEvaluationSettings,
  ManagementEvidence,
  ManagementGroupingSummary,
  ManagementHealth,
  ManagementLiveCounts,
  ManagementMetric,
  ManagementMetricCode,
  ManagementNewsSource,
  ManagementNewsSourceDetail,
  ManagementPerformance,
  ManagementPoint,
  ManagementPointDetail,
  ManagementAvailabilityReport,
  ManagementHealthSeries,
  ManagementProcessCode,
  ManagementServiceDetail,
  ManagementRate,
  ManagementReviewCounts,
  ManagementReviewItem,
  ManagementReviewPage,
  ManagementReviewSide,
  ManagementSite,
  ManagementSourceCounts,
  ManagementSourceComposition,
  ManagementSourcePage,
  ManagementStoryActions,
  ManagementStoryArticle,
  ManagementStoryCounts,
  ManagementStoryDetail,
  ManagementStoryDevelopment,
  ManagementStoryImpact,
  ManagementStoryPage,
  ManagementStoryRow,
  ManagementTechnical,
  ManagementVersion,
} from '../../../models';

export const NOW = '2026-12-17T21:00:00.000Z';

export function distribution(partial: Partial<BiasDistribution> = {}): BiasDistribution {
  return { left: 0, center: 0, right: 0, untracked: 0, trackedTotal: 0, leftPct: 0, centerPct: 0, rightPct: 0, ...partial };
}

export function emptyPrecise(): ManagementCoveragePrecise {
  return { threeRated: [], fiveRated: [], threeAll: [], fiveAll: [] };
}

export function coverage(partial: Partial<ManagementCoverage> = {}): ManagementCoverage {
  return {
    threeWay: distribution(),
    fiveWay: [
      { lean: 'LEFT', count: 0, pct: null, sources: [] },
      { lean: 'LEAN_LEFT', count: 0, pct: null, sources: [] },
      { lean: 'CENTER', count: 0, pct: null, sources: [] },
      { lean: 'LEAN_RIGHT', count: 0, pct: null, sources: [] },
      { lean: 'RIGHT', count: 0, pct: null, sources: [] },
    ],
    threeWayBySource: distribution(),
    fiveWayBySource: [
      { lean: 'LEFT', count: 0, pct: null, sources: [] },
      { lean: 'LEAN_LEFT', count: 0, pct: null, sources: [] },
      { lean: 'CENTER', count: 0, pct: null, sources: [] },
      { lean: 'LEAN_RIGHT', count: 0, pct: null, sources: [] },
      { lean: 'RIGHT', count: 0, pct: null, sources: [] },
    ],
    articles: 0,
    ratedArticles: 0,
    unratedArticles: 0,
    sources: 0,
    ratedSources: 0,
    unratedSources: 0,
    unratedSourceNames: [],
    state: 'NO_RATINGS',
    precise: emptyPrecise(),
    preciseBySource: emptyPrecise(),
    ...partial,
  };
}

/** Five articles from four news sources: two left (one lean left), one center, one right, one unrated. */
export function ratedCoverage(): ManagementCoverage {
  return coverage({
    threeWay: distribution({ left: 2, center: 1, right: 1, untracked: 1, trackedTotal: 4, leftPct: 50, centerPct: 25, rightPct: 25 }),
    fiveWay: [
      { lean: 'LEFT', count: 1, pct: 25, sources: ['The Nation'] },
      { lean: 'LEAN_LEFT', count: 1, pct: 25, sources: ['NPR'] },
      { lean: 'CENTER', count: 1, pct: 25, sources: ['Reuters'] },
      { lean: 'LEAN_RIGHT', count: 0, pct: 0, sources: [] },
      { lean: 'RIGHT', count: 1, pct: 25, sources: ['Fox News'] },
    ],
    threeWayBySource: distribution({ left: 2, center: 1, right: 1, untracked: 1, trackedTotal: 4, leftPct: 50, centerPct: 25, rightPct: 25 }),
    fiveWayBySource: [
      { lean: 'LEFT', count: 1, pct: 25, sources: ['The Nation'] },
      { lean: 'LEAN_LEFT', count: 1, pct: 25, sources: ['NPR'] },
      { lean: 'CENTER', count: 1, pct: 25, sources: ['Reuters'] },
      { lean: 'LEAN_RIGHT', count: 0, pct: 0, sources: [] },
      { lean: 'RIGHT', count: 1, pct: 25, sources: ['Fox News'] },
    ],
    articles: 5,
    ratedArticles: 4,
    unratedArticles: 1,
    sources: 5,
    ratedSources: 4,
    unratedSources: 1,
    unratedSourceNames: ['WESA'],
    state: 'COMPARABLE',
  });
}

export function rate(partial: Partial<ManagementRate> = {}): ManagementRate {
  return { numerator: 0, denominator: 0, ratio: null, ...partial };
}

export function estimate(partial: Partial<ManagementEstimate> = {}): ManagementEstimate {
  return { numerator: 0, denominator: 0, value: null, low: null, high: null, minimum: 30, enoughData: false, ...partial };
}

export function metric(code: ManagementMetricCode, partial: Partial<ManagementMetric> = {}): ManagementMetric {
  return {
    code,
    category: 'GROUPING',
    unit: 'RATIO',
    available: true,
    unavailableReason: null,
    current: null,
    currentNumerator: null,
    currentSample: null,
    baseline: null,
    baselineNumerator: null,
    baselineSample: null,
    change: null,
    direction: null,
    status: 'MORE_DATA_NEEDED',
    series: [],
    ...partial,
  };
}

export function point(at: string, value: number | null, partial: Partial<ManagementPoint> = {}): ManagementPoint {
  return { at, value, numerator: null, sample: null, backfilled: false, ...partial };
}

export function liveCounts(partial: Partial<ManagementLiveCounts> = {}): ManagementLiveCounts {
  return {
    asOf: NOW,
    waitingForReview: 0,
    attention: 0,
    publishedStories: 0,
    publishedArticles: 0,
    articlesCollected: 0,
    openAlerts: 0,
    ...partial,
  };
}

export function site(partial: Partial<ManagementSite> = {}): ManagementSite {
  return {
    publishedStories: 0,
    publishedArticles: 0,
    hiddenStories: 0,
    unpublishedStories: 0,
    singleArticleStories: 0,
    multiArticleStories: 0,
    multiSourceStories: 0,
    articlesCollected: 0,
    articlesCollectedLast24h: 0,
    articlesGrouped: 0,
    articlesWaitingForReview: 0,
    articlesLeftOut: 0,
    newsSources: 0,
    approvedNewsSources: 0,
    activeNewsSources: 0,
    ...partial,
  };
}

export function grouping(partial: Partial<ManagementGroupingSummary> = {}): ManagementGroupingSummary {
  return {
    status: 'MORE_DATA_NEEDED',
    completedReviews: 0,
    precision: estimate(),
    recall: estimate(),
    f1: estimate(),
    metrics: [
      metric('single_article_share'),
      metric('average_story_size', { unit: 'ARTICLES' }),
      metric('stories_corrected'),
    ],
    periodFrom: '2026-12-10T21:00:00.000Z',
    periodTo: NOW,
    baselineFrom: '2026-12-03T21:00:00.000Z',
    baselineTo: '2026-12-10T21:00:00.000Z',
    ...partial,
  };
}

/** A fresh database: zeros, empty lists, no ratings, no reviews. */
export function dashboardChart(partial: Partial<ManagementDashboardChart> = {}): ManagementDashboardChart {
  return {
    metric: 'published_stories',
    range: '7d',
    bucket: 'DAY',
    unit: 'COUNT',
    asOf: NOW,
    current: 0,
    previous: 0,
    change: 0,
    changePct: null,
    direction: 'FLAT',
    series: [],
    left: [],
    center: [],
    right: [],
    ...partial,
  };
}

export function emptyDashboard(partial: Partial<ManagementDashboard> = {}): ManagementDashboard {
  return {
    asOf: NOW,
    readOnly: true,
    site: site(),
    attention: [],
    coverage: coverage(),
    grouping: grouping(),
    recent: [],
    ...partial,
  };
}

export function activityItem(partial: Partial<ManagementActivityItem> = {}): ManagementActivityItem {
  return {
    id: 'audit-1',
    type: 'ARTICLE_JOINED',
    category: 'GROUPING',
    at: NOW,
    automatic: true,
    actor: null,
    storyRef: null,
    storyId: null,
    storyHeadline: null,
    articleId: null,
    articleHeadline: null,
    sourceName: null,
    count: null,
    previousValue: null,
    updatedValue: null,
    severity: null,
    reason: null,
    correlationId: null,
    jobId: null,
    algorithmVersion: null,
    related: null,
    sources: null,
    entityType: null,
    service: null,
    sourceCode: null,
    ...partial,
  } as ManagementActivityItem;
}

export function activityFeed(items: ManagementActivityItem[] = [], nextCursor: string | null = null): ManagementActivityFeed {
  return { items, nextCursor };
}

export function storyCounts(partial: Partial<ManagementStoryCounts> = {}): ManagementStoryCounts {
  return {
    all: 0,
    published: 0,
    hidden: 0,
    notPublished: 0,
    waitingForReview: 0,
    singleArticle: 0,
    multiArticle: 0,
    multiSource: 0,
    possibleMistakes: 0,
    recentlyUpdated: 0,
    ...partial,
  };
}

export function storyRow(partial: Partial<ManagementStoryRow> = {}): ManagementStoryRow {
  return {
    ref: 's1',
    storyId: 1,
    eventId: 1,
    headline: 'Senate passes the farm bill',
    origin: 'CLUSTERED',
    status: 'PUBLISHED',
    articleCount: 1,
    sourceCount: 1,
    waitingCount: 0,
    coverage: distribution(),
    createdAt: NOW,
    updatedAt: NOW,
    possibleMistake: false,
    leftShare: null,
    centerShare: null,
    rightShare: null,
    ...partial,
  };
}

export function storyPage(items: ManagementStoryRow[] = [], partial: Partial<ManagementStoryPage> = {}): ManagementStoryPage {
  return { items, page: 0, size: 25, total: items.length, counts: storyCounts({ all: items.length }), ...partial };
}

export function storyArticle(partial: Partial<ManagementStoryArticle> = {}): ManagementStoryArticle {
  return {
    articleId: 11,
    membershipId: 21,
    publicArticleId: 31,
    headline: 'Senate passes the farm bill after a late vote',
    url: 'https://example.com/farm-bill',
    sourceCode: 'reuters',
    sourceName: 'Reuters',
    domain: 'example.com',
    publishedAt: NOW,
    collectedAt: NOW,
    lean: null,
    leanSource: null,
    state: 'GROUPED',
    onWebsite: true,
    duplicateCopy: false,
    decision: 'CREATE',
    decidedAutomatically: true,
    decidedAt: NOW,
    reasonCode: 'STARTED_STORY',
    sharedTerms: [],
    storyRef: null,
    ...partial,
  };
}

export function technical(partial: Partial<ManagementTechnical> = {}): ManagementTechnical {
  return { eventId: null, algorithmVersion: null, embedderVersion: null, thresholds: [], decisions: [], ...partial };
}

export function evidence(partial: Partial<ManagementEvidence> = {}): ManagementEvidence {
  return {
    coreHeadline: null,
    evidenceSource: 'NONE',
    reasons: [],
    sharedSubjectTerms: [],
    sharedPeople: [],
    sharedOrganizations: [],
    sharedPlaces: [],
    action: null,
    sameAction: false,
    firstPublishedAt: null,
    lastPublishedAt: null,
    spanMinutes: null,
    technical: technical(),
    ...partial,
  };
}

export function storyActions(partial: Partial<ManagementStoryActions> = {}): ManagementStoryActions {
  return {
    readOnly: true,
    canAddArticle: false,
    canRemoveArticle: false,
    canMoveArticle: false,
    canCombine: false,
    canSeparate: false,
    canEditHeadline: false,
    canPublish: false,
    canHide: false,
    blockedReasons: ['READ_ONLY'],
    ...partial,
  };
}

export function storyDetail(partial: Partial<ManagementStoryDetail> = {}): ManagementStoryDetail {
  return {
    story: storyRow(),
    publicStory: null,
    coverage: coverage(),
    articles: [],
    evidence: null,
    suggestions: [],
    history: [],
    actions: storyActions(),
    ...partial,
  };
}

export function storyDevelopment(partial: Partial<ManagementStoryDevelopment> = {}): ManagementStoryDevelopment {
  return {
    metric: 'articles',
    range: 'all',
    available: false,
    unavailable: 'NO_HISTORY',
    unit: 'COUNT',
    series: [],
    left: [],
    center: [],
    right: [],
    ...partial,
  };
}

export function impact(partial: Partial<ManagementStoryImpact> = {}): ManagementStoryImpact {
  return {
    ref: 's1',
    headlineBefore: 'Senate passes the farm bill',
    headlineAfter: 'Senate passes the farm bill',
    statusBefore: 'PUBLISHED',
    statusAfter: 'PUBLISHED',
    articlesBefore: 1,
    articlesAfter: 1,
    sourcesBefore: 1,
    sourcesAfter: 1,
    coverageBefore: distribution(),
    coverageAfter: distribution(),
    sourcesAdded: [],
    sourcesRemoved: [],
    ...partial,
  };
}

export function reviewCounts(partial: Partial<ManagementReviewCounts> = {}): ManagementReviewCounts {
  return {
    total: 0,
    mayBelongTogether: 0,
    mayBeWrong: 0,
    possibleDuplicates: 0,
    waitingForApproval: 0,
    needsRating: 0,
    highPriority: 0,
    reviewedToday: 0,
    correctionsToday: 0,
    ...partial,
  };
}

export function reviewSide(partial: Partial<ManagementReviewSide> = {}): ManagementReviewSide {
  return {
    kind: 'ARTICLE',
    articleId: 11,
    storyRef: null,
    headline: 'Senate passes the farm bill',
    sourceName: 'Reuters',
    publishedAt: NOW,
    lean: null,
    url: 'https://example.com/farm-bill',
    articleCount: null,
    ...partial,
  };
}

export function reviewItem(partial: Partial<ManagementReviewItem> = {}): ManagementReviewItem {
  return {
    id: 'held-21',
    category: 'MAY_BELONG_TOGETHER',
    reasonCode: 'DIFFERENT_SUBJECT',
    flaggedAt: NOW,
    left: reviewSide(),
    right: reviewSide({ kind: 'STORY', articleId: null, storyRef: 's2', headline: 'Farm bill heads to the House', articleCount: 3 }),
    sharedTerms: [],
    objectScore: null,
    similarity: null,
    membershipId: 21,
    sourceCode: null,
    previousAnswer: null,
    answers: ['BELONG_TOGETHER', 'DIFFERENT', 'NOT_SURE'],
    priority: 'MEDIUM',
    ...partial,
  };
}

export function reviewPage(items: ManagementReviewItem[] = [], partial: Partial<ManagementReviewPage> = {}): ManagementReviewPage {
  return { items, counts: reviewCounts({ total: items.length, mayBelongTogether: items.length }), nextCursor: null, ...partial };
}

export function evaluationPair(partial: Partial<ManagementEvaluationPair> = {}): ManagementEvaluationPair {
  return {
    pairId: 1,
    left: reviewSide(),
    right: reviewSide({ articleId: 12, headline: 'House takes up the farm bill', sourceName: 'NPR' }),
    samplingMethod: 'RANDOM_GROUPED',
    representative: true,
    answer: null,
    answeredAt: null,
    predictedSame: null,
    similarity: null,
    algorithmVersion: null,
    ...partial,
  };
}

export function evaluationBatch(partial: Partial<ManagementEvaluationBatch> = {}): ManagementEvaluationBatch {
  return {
    date: '2026-12-17',
    status: 'NO_DATA',
    target: 20,
    answered: 0,
    remaining: 0,
    matched: 0,
    differed: 0,
    unsure: 0,
    skipped: 0,
    pairs: [],
    ...partial,
  };
}

export function evaluationSettings(partial: Partial<ManagementEvaluationSettings> = {}): ManagementEvaluationSettings {
  return {
    dailyPairs: 20,
    minimumDailyPairs: 10,
    maximumDailyPairs: 20,
    minimumReviews: 30,
    benchmarkSize: 200,
    benchmarkPairs: 0,
    benchmarkFrozenAt: null,
    ...partial,
  };
}

export function coverageRow(partial: Partial<ManagementCoverageRow> = {}): ManagementCoverageRow {
  return {
    ref: 's1',
    storyId: 1,
    headline: 'Senate passes the farm bill',
    updatedAt: NOW,
    coverage: coverage(),
    categories: 0,
    completeness: null,
    concentrated: false,
    topSource: null,
    ...partial,
  };
}

export function coveragePage(items: ManagementCoverageRow[] = [], partial: Partial<ManagementCoveragePage> = {}): ManagementCoveragePage {
  return {
    items,
    page: 0,
    size: 25,
    total: items.length,
    site: coverage(),
    census: {
      stories: items.length,
      articles: 0,
      sources: 0,
      ratedArticles: 0,
      unratedArticles: 0,
      ratedSources: 0,
      unratedSources: 0,
      completeness: null,
      method: 'precise-v1',
    },
    byStory: emptyPrecise(),
    includedStories: 0,
    omittedStories: 0,
    gaps: [],
    sources: [],
    ...partial,
  };
}

export function coverageHistory(partial: Partial<ManagementCoverageHistory> = {}): ManagementCoverageHistory {
  return {
    metric: 'distribution',
    range: '1m',
    basis: 'recorded',
    view: 'by_article',
    base: 'rated',
    method: 'precise-v1',
    liveOnly: false,
    unavailable: 'NOT_ENOUGH_DATA',
    points: [],
    change: [],
    ...partial,
  };
}

export function newsSource(partial: Partial<ManagementNewsSource> = {}): ManagementNewsSource {
  return {
    code: 'reuters',
    name: 'Reuters',
    websites: ['reuters.com'],
    lean: null,
    leanSource: null,
    approval: 'WAITING',
    collecting: false,
    feeds: 1,
    articlesCollected: 0,
    articlesPublished: 0,
    lastArticleAt: null,
    health: 'NOT_CONFIGURED',
    lastSuccessAt: null,
    failuresLast24h: 0,
    possibleDuplicates: [],
    articlesDiscovered: null,
    duplicatesSkipped: null,
    articlesRejected: null,
    articlesAttributed: 0,
    articlesUnpublished: 0,
    distinctStories: 0,
    contributionPct: null,
    duplicateRatePct: null,
    failureRatePct: null,
    pollIntervalSeconds: null,
    lastAttemptAt: null,
    nextCollectionAt: null,
    sparkline: [],
    ...partial,
  };
}

export function sourceCounts(partial: Partial<ManagementSourceCounts> = {}): ManagementSourceCounts {
  return {
    all: 0,
    approved: 0,
    waiting: 0,
    disabled: 0,
    unrated: 0,
    possibleDuplicates: 0,
    collecting: 0,
    issues: 0,
    paused: 0,
    rejected: 0,
    topSharePct: null,
    topSourceName: null,
    sourcesForHalf: null,
    ...partial,
  };
}

function emptyComposition(scope: 'ALL' | 'APPROVED'): ManagementSourceComposition {
  return {
    scope,
    total: 0,
    rated: 0,
    unrated: 0,
    three: { left: 0, center: 0, right: 0, untracked: 0, trackedTotal: 0, leftPct: 0, centerPct: 0, rightPct: 0 },
    five: [],
  };
}

export function sourcePage(items: ManagementNewsSource[] = [], partial: Partial<ManagementSourcePage> = {}): ManagementSourcePage {
  return {
    items,
    page: 0,
    size: 25,
    total: items.length,
    counts: sourceCounts({ all: items.length }),
    allSources: emptyComposition('ALL'),
    approvedSources: emptyComposition('APPROVED'),
    ...partial,
  };
}

export function sourceDetail(partial: Partial<ManagementNewsSourceDetail> = {}): ManagementNewsSourceDetail {
  return { source: newsSource(), feeds: [], ratings: [], recentArticles: [], recentRuns: [], approvalHistory: [], ratingHistory: [], ...partial };
}

export function accuracy(partial: Partial<ManagementAccuracy> = {}): ManagementAccuracy {
  return {
    dataset: 'ROLLING',
    completedReviews: 0,
    notSureReviews: 0,
    skippedReviews: 0,
    targetedReviews: 0,
    minimumReviews: 30,
    precision: estimate(),
    recall: estimate(),
    f1: estimate(),
    incorrectMerges: estimate(),
    incorrectSplits: estimate(),
    storiesCorrected: rate(),
    correctionActions: 0,
    precisionSeries: [],
    recallSeries: [],
    ...partial,
  };
}

export function performance(partial: Partial<ManagementPerformance> = {}): ManagementPerformance {
  return {
    from: '2026-12-10T21:00:00.000Z',
    to: NOW,
    bucket: 'DAY',
    baselineFrom: '2026-11-12T21:00:00.000Z',
    baselineTo: '2026-12-10T21:00:00.000Z',
    status: 'MORE_DATA_NEEDED',
    historyStartsAt: null,
    incoming: [],
    grouping: [],
    accuracy: accuracy(),
    alerts: [],
    markers: [],
    algorithmVersion: null,
    baseline: {
      method: 'ROLLING',
      methodology: 'ROLLING_WINDOW',
      requestedFrom: '2026-11-12T21:00:00.000Z',
      requestedTo: '2026-12-10T21:00:00.000Z',
      measuredFrom: null,
      measuredTo: null,
      requestedDays: 28,
      measuredDays: 0,
      observations: 0,
      complete: false,
      versionScope: 'NONE',
      versionId: null,
    },
    targets: {
      precision: null,
      recall: null,
      f1: null,
      maxIncorrectGrouping: null,
      maxMissedConnection: null,
      maxCorrectionRate: null,
    },
    sizeBins: [],
    accuracyMetrics: [],
    ...partial,
  };
}

export function pointDetail(partial: Partial<ManagementPointDetail> = {}): ManagementPointDetail {
  return {
    metricCode: 'single_article_share',
    at: NOW,
    bucket: 'DAY',
    value: null,
    numerator: null,
    sample: null,
    stories: [],
    totalStories: 0,
    ...partial,
  };
}

export function version(partial: Partial<ManagementVersion> = {}): ManagementVersion {
  return {
    versionId: 'object-rule-3+hashing-v1',
    engineVersion: 'object-rule-3',
    embedderVersion: 'hashing-v1',
    configHash: 'abc123',
    thresholds: [],
    firstSeenAt: NOW,
    lastSeenAt: NOW,
    current: true,
    backfilled: false,
    decisions: null,
    averageDecisionMs: null,
    averagePassMs: null,
    benchmarkPrecision: null,
    benchmarkRecall: null,
    changedFromPrevious: [],
    ...partial,
  };
}

const PROCESSES: ManagementProcessCode[] = [
  'COLLECTION',
  'PROCESSING',
  'EMBEDDING',
  'GROUPING',
  'COVERAGE',
  'PUBLISHING',
  'LIVE_UPDATES',
  'DATABASE',
];

/** Every process waiting for data with nothing recorded. */
export function health(partial: Partial<ManagementHealth> = {}): ManagementHealth {
  return {
    asOf: NOW,
    processes: PROCESSES.map((code) => ({
      code,
      status: 'WAITING_FOR_DATA',
      lastSuccessAt: null,
      completed: null,
      failed: null,
      waiting: null,
      averageMs: null,
      recentErrors: [],
      technical: null,
      reason: null,
      oldestPendingMs: null,
      lastDurationMs: null,
      lastCheckedAt: null,
      errorRate: null,
      inProgress: null,
      window: null,
      countUnit: null,
      critical: false,
    })),
    summary: {
      status: 'OPERATIONAL',
      reason: 'Checks are current. Some steps are still waiting for work.',
      healthy: PROCESSES.length,
      degraded: 0,
      failed: 0,
      unknown: 0,
      paused: 0,
      failedJobs: null,
      pendingJobs: null,
      lastCheckAt: NOW,
      checksFresh: true,
    },
    review: { waiting: 0, oldestMs: null },
    incidents: [],
    infrastructure: [],
    ...partial,
  };
}

export function healthSeries(): ManagementHealthSeries {
  return {
    service: 'COLLECTION',
    metric: 'succeeded',
    range: '24h',
    unit: 'COUNT',
    bucket: 'HOUR',
    points: [],
    previous: [],
    current: null,
    previousTotal: null,
    change: null,
    p50: null,
    p95: null,
    p99: null,
    percentileSample: 0,
    note: null,
    incidents: [],
  };
}

export function healthAvailability(): ManagementAvailabilityReport {
  return { asOf: NOW, rangeLabel: 'Last 14 days', services: [] };
}

export function healthDetail(code = 'COLLECTION'): ManagementServiceDetail {
  return { code, version: null, configuration: null, upstream: [], downstream: [], jobs: [], jobsNote: null };
}

/** A stand-in for the browser EventSource that a spec can drive. */
export class FakeEventSource {
  static created: FakeEventSource[] = [];
  onopen: ((event: Event) => void) | null = null;
  onmessage: ((event: MessageEvent) => void) | null = null;
  onerror: ((event: Event) => void) | null = null;
  closed = false;
  private readonly listeners = new Map<string, ((event: Event) => void)[]>();

  constructor() {
    FakeEventSource.created.push(this);
  }

  static latest(): FakeEventSource {
    return FakeEventSource.created[FakeEventSource.created.length - 1];
  }

  addEventListener(type: string, listener: (event: Event) => void): void {
    this.listeners.set(type, [...(this.listeners.get(type) ?? []), listener]);
  }

  close(): void {
    this.closed = true;
  }

  emit(type: string, data?: unknown): void {
    const event = new MessageEvent(type, { data: data === undefined ? '' : JSON.stringify(data) });
    for (const listener of this.listeners.get(type) ?? []) {
      listener(event);
    }
  }

  fail(): void {
    this.onerror?.(new Event('error'));
  }
}

/** Every StoryApiService method Management calls, answering like a fresh database. Override per spec. */
export function fakeApi(overrides: Record<string, unknown> = {}): Record<string, jasmine.Spy> {
  const defaults: Record<string, () => unknown> = {
    list: () => of([]),
    managementAccess: () => of({ signedIn: true, admin: true, writesEnabled: false }),
    managementCounts: () => of(liveCounts()),
    managementEventSource: () => new FakeEventSource(),
    managementDashboard: () => of(emptyDashboard()),
    managementDashboardChart: () => of(dashboardChart()),
    managementStories: () => of(storyPage()),
    managementStory: () => of(storyDetail()),
    managementStoryDevelopment: () => of(storyDevelopment()),
    managementPreviewChange: () => of(null),
    managementApplyChange: () => of({ changeId: 1, reversible: true, storyRef: 's1', otherStoryRef: null }),
    managementUndoChange: () => of({ changeId: 2, reversible: false, storyRef: 's1', otherStoryRef: null }),
    managementReviewItems: () => of(reviewPage()),
    managementAnswerReview: () => of(null),
    managementReviewHistory: () => of({ items: [], nextCursor: null }),
    managementCoverage: () => of(coveragePage()),
    managementCoverageHistory: () => of(coverageHistory()),
    managementNewsSources: () => of(sourcePage()),
    managementNewsSource: () => of(sourceDetail()),
    approveNewsSource: () => of(sourceDetail({ source: newsSource({ approval: 'APPROVED', collecting: true }) })),
    managementSourceHistory: () => of({
      metric: 'articles_collected',
      range: '1M',
      bucket: 'DAY',
      unit: 'COUNT',
      code: null,
      available: false,
      unavailable: 'NO_HISTORY',
      changePct: null,
      points: [],
      previous: [],
    }),
    previewNewsSource: () => of({ ok: false, website: null, feedUrl: null, errors: [], status: null, duplicate: false, articles: [] }),
    createNewsSource: () => of(sourceDetail()),
    rejectNewsSource: () => of(sourceDetail()),
    pauseNewsSource: () => of(sourceDetail()),
    resumeNewsSource: () => of(sourceDetail()),
    testNewsSource: () => of({ ok: false, website: null, feedUrl: null, errors: [], status: null, duplicate: false, articles: [] }),
    editNewsSource: () => of(sourceDetail()),
    rateNewsSource: () => of(sourceDetail()),
    managementPerformance: () => of(performance()),
    managementMetricPoint: () => of(pointDetail()),
    managementVersions: () => of([]),
    managementCompareVersions: () => of(null),
    managementEvaluationToday: () => of(evaluationBatch()),
    managementLabelPair: () => of(null),
    managementEvaluationSettings: () => of(evaluationSettings()),
    managementUpdateEvaluationSettings: () => of(evaluationSettings()),
    managementHealth: () => of(health()),
    managementHealthSeries: () => of(healthSeries()),
    managementHealthAvailability: () => of(healthAvailability()),
    managementHealthService: () => of(healthDetail()),
    managementHealthCheck: () => of(health()),
    managementHealthRetry: () => of({ outcome: 'DONE', message: 'The collection finished.', jobId: null }),
    managementHealthIncident: () => of(null),
    managementRecentActivity: () => of(activityFeed()),
    managementActivitySummary: () => of({
      from: NOW, to: NOW, events: 0, storiesUpdated: 0, articlesAdded: 0, manualCorrections: 0, errors: 0,
    }),
    managementActivityVolume: () => of({
      metric: 'AUTOMATIC', range: '7d', bucket: 'DAY', total: 0, previousTotal: 0, points: [],
    }),
    managementActivityDetail: () => of({ item: activityItem(), events: [], trace: [], technical: [] }),
  };
  const api: Record<string, jasmine.Spy> = {};
  for (const [name, implementation] of Object.entries(defaults)) {
    api[name] = jasmine.createSpy(name).and.callFake(implementation);
  }
  for (const [name, value] of Object.entries(overrides)) {
    api[name] = typeof value === 'function'
      ? jasmine.createSpy(name).and.callFake(value as (...args: unknown[]) => unknown)
      : jasmine.createSpy(name).and.returnValue(value);
  }
  return api;
}

/** An HTTP failure shaped like HttpErrorResponse, carrying internal text the page must never show. */
export function httpError(status: number, code?: string): unknown {
  return {
    status,
    message: `Http failure response for /api/management: ${status} Internal Server Error`,
    error: code ? { message: code } : { message: 'java.lang.NullPointerException: row was null' },
  };
}
