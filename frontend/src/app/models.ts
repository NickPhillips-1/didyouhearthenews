export type BiasSide = 'LEFT' | 'CENTER' | 'RIGHT';

export interface BiasDistribution {
  left: number;
  center: number;
  right: number;
  untracked: number;
  trackedTotal: number;
  leftPct: number;
  centerPct: number;
  rightPct: number;
}

/** Story ids a reader has opened. Matches `StoryIdsRequest`. */
export interface StoryIdsRequest {
  ids: number[];
}

export interface Article {
  id: number;
  url: string;
  domain: string;
  title: string | null;
  excerpt: string | null;
  imageUrl: string | null;
  publishedAt: string | null;
  outletName: string;
  /** Catalog rating. Stays Untracked when the outlet is not in the catalog. */
  bias: string;
  biasLabel: string;
  /** Five-point lean for the spectrum mark. Null when the article was not counted. */
  displayBias: string | null;
  fetchStatus: 'OK' | 'FAILED';
  fetchError: string | null;
}

export type EditorialNoteKind =
  | 'SUMMARY'
  | 'IMPACT'
  | 'CONTEXT'
  | 'FACT'
  | 'ALLEGATION'
  | 'DISPUTE'
  | 'QUESTION'
  | 'ANALYSIS'
  | 'UPDATE'
  | 'CORRECTION'
  | 'PHOTO';

/** One editor-approved statement with its public citation. */
export interface EditorialNote {
  kind: EditorialNoteKind;
  text: string;
  source: string;
  url: string;
  at: string | null;
  primary: boolean;
  imageUrl: string | null;
  alt: string | null;
}

/** Public list metadata, built from the same visible article rows as the detail. */
export interface Reading {
  origin: string;
  publicationCount: number;
  ratedPublicationCount: number;
  latestReportAt: string | null;
  developmentAt: string | null;
  hasImpact: boolean;
  hasEvidence: boolean;
  headlineOnly: boolean;
  summary: string | null;
  source: string | null;
  url: string | null;
  imageSource: string | null;
  imageArticleUrl: string | null;
  photo: EditorialNote | null;
}

export interface Story {
  id: number;
  title: string;
  summary: string | null;
  origin: string;
  createdAt: string;
  distribution: BiasDistribution;
  articles: Article[];
  /** Reviewed notes. Absent on older responses. */
  notes?: EditorialNote[];
}

export interface SideHeadline {
  side: BiasSide;
  outletName: string;
  title: string;
}

export interface CoveragePoint {
  side: BiasSide;
  outletName: string;
  text: string;
  url: string;
}

export interface RatedSource {
  side: BiasSide;
  outletName: string;
}

export interface StorySummary {
  id: number;
  title: string;
  createdAt: string;
  articleCount: number;
  distribution: BiasDistribution;
  imageUrl: string | null;
  /** One sentence from the reporting. Null when nothing was fetched. */
  summary: string | null;
  /** Two sourced ledes when the sides emphasize different facts. Otherwise empty. */
  difference: CoveragePoint[];
  /** Rated outlets behind the bar, one per tracked article. */
  sources: RatedSource[];
  sides: SideHeadline[];
  /** Publication counts and attributed reading. Absent on older responses. */
  reading?: Reading;
}

/** One briefing in the search panel. No coverage curve. */
export interface StorySearchHit {
  id: number;
  title: string;
  createdAt: string;
  articleCount: number;
  imageUrl: string | null;
  /** Cluster overview, or the fetched lede for a manual briefing. */
  summary: string | null;
  /** Rated outlet names, in article order. Untracked domains are omitted. */
  outletNames: string[];
}

export interface CreateStoryRequest {
  title?: string;
  urls: string[];
}

export interface FeedItem {
  publisherName: string;
  headline: string;
  publishedAt: string | null;
  url: string;
  /** Briefing photo, or the feed photo when the opened story has none. */
  imageUrl: string | null;
  /** This outlet's lean. One untracked article when the domain is off the catalog. */
  distribution: BiasDistribution;
  /**
   * Published clustered briefing when this headline is an approved member.
   * Otherwise the briefing whose title is this headline. Null when neither exists.
   * A headline still on review does not use the candidate event.
   */
  storyId: number | null;
}

/** One headline waiting in the editorial cluster queue. */
export interface ClusterReview {
  membershipId: number;
  eventId: number;
  storyId: number | null;
  headline: string;
  candidateTitle: string;
  objectTokens: string;
  veto: string | null;
  objectScore: number;
  cosine: number;
  entityScore: number;
  timeScore: number;
  lemmaScore: number;
  placeScore: number;
  sharedEntities: string[];
}

/** Clustering lag, assignment drift, recent runs, and the newest decisions. */
export interface ClusterWatch {
  enabled: boolean;
  lagAlert: boolean;
  driftAlert: boolean;
  unlabeled: number;
  oldestLagMs: number;
  corrections: number;
  decisions: number;
  correctionRate: number;
  reviewRate: number;
  recent: ClusterWatchDecision[];
  runs: ClusterWatchRun[];
  series: ClusterWatchRun[];
}

/** One recent cluster audit row, with the scores stored for that headline. */
export interface ClusterWatchDecision {
  action: string;
  headline: string;
  occurredAt: string;
  veto: string | null;
  objectTokens: string;
  candidateTitle: string | null;
  lemma: string | null;
  objectScore: number;
  cosine: number;
  entityScore: number;
  timeScore: number;
  lemmaScore: number;
  placeScore: number;
}

/** One clustering pass. */
export interface ClusterWatchRun {
  startedAt: string;
  seen: number;
  cacheHits: number;
  scored: number;
  assigned: number;
  created: number;
  reviewed: number;
  elapsedMs: number;
}

/** Seated federal roster. Party is the official label, not an outlet lean. */
export interface OfficeRoster {
  syncedAt: string | null;
  holders: OfficeHolder[];
  chambers: OfficeChamber[];
}

/** Senate or House counts. Majority is null unless the snapshot is complete and one party clears the threshold. */
export interface OfficeChamber {
  body: string;
  votingSeats: number;
  seatedVoting: number;
  vacant: number;
  nonVoting: number;
  complete: boolean;
  majorityParty: string | null;
  majorityThreshold: number;
  parties: OfficePartyCount[];
  nonVotingParties: OfficePartyCount[];
}

/** One roster party. Not a caucus and not an outlet lean. */
export interface OfficePartyCount {
  party: string;
  count: number;
}

export interface OfficeHolder {
  id: string;
  body: string;
  office: string;
  name: string;
  party: string | null;
  state: string | null;
  district: string | null;
  since: string | null;
  imageUrl: string | null;
}

/** Signed-in reader. topicIds are top-level desks, in topics.ts order. */
export interface Account {
  email: string;
  onboarding: 'choose' | 'ready' | 'done';
  topicIds: string[];
}

export interface ManagementAccess {
  signedIn: boolean;
  admin: boolean;
  writesEnabled: boolean;
}

export interface ManagementKpi {
  articlesIngested: number;
  articlesToday: number;
  activeClusters: number;
  awaitingClustering: number;
  clusteredArticles: number;
  unclusteredArticles: number;
  verifiedPublications: number;
  untrackedPublications: number;
  storiesWithBias: number;
  pendingReviews: number;
  processingFailures: number;
  averageProcessingMs: number | null;
  lastIngestion: string | null;
  lastClustering: string | null;
  lastBias: string | null;
  clusterEnabled: boolean;
  asOf: string;
}

export interface ManagementStage {
  id: string;
  label: string;
  status: string;
  volume: number | null;
  queueSize: number | null;
  successRate: number | null;
  failureRate: number | null;
  latencyMs: number | null;
  lastExecution: string | null;
  note: string;
}

export interface ManagementLeanSlice {
  id: string;
  label: string;
  count: number;
  pct: number | null;
}

export interface ManagementShownStory {
  storyId: number;
  title: string;
  articleCount: number;
  createdAt: string;
}

export interface ManagementClustering {
  enabled: boolean;
  joined: number;
  waiting: number;
  held: number;
  rejected: number;
  unpublishable: number;
  ingestFailures: number;
  accuracy: string;
  runState: string;
}

export interface ManagementBrief {
  articlesOnSite: number;
  storiesShown: number;
  headlinesStored: number;
  lean: ManagementLeanSlice[];
  shown: ManagementShownStory[];
  clustering: ManagementClustering;
}

export interface ManagementOverview {
  kpis: ManagementKpi;
  brief: ManagementBrief;
  stages: ManagementStage[];
  writesEnabled: boolean;
}

export interface ManagementCluster {
  eventId: number;
  storyId: number | null;
  headline: string;
  articleCount: number;
  publicationCount: number;
  openedAt: string | null;
  updatedAt: string | null;
  distribution: BiasDistribution;
  pendingMismatches: number;
}

export interface ManagementMember {
  membershipId: number;
  articleId: number;
  headline: string;
  publication: string;
  publishedAt: string | null;
  state: string;
  veto: string | null;
  objectScore: number;
  cosine: number;
  entityScore: number;
  timeScore: number;
  lemmaScore: number;
  placeScore: number;
  duplicate: boolean;
}

export interface ManagementClusterDetail {
  cluster: ManagementCluster;
  articles: ManagementMember[];
  previousSummary: string | null;
}

export interface ManagementCandidate {
  eventId: number | null;
  rank: number;
  chosen: boolean;
  objectScore: number;
  cosine: number;
  entityScore: number;
  timeScore: number;
  lemmaScore: number;
  placeScore: number;
  contentOverlap: number;
  identical: boolean;
  assign: boolean;
  hold: boolean;
  veto: string | null;
  duplicate: boolean;
  elapsedMs: number | null;
}

export interface ManagementArticle {
  articleId: number;
  headline: string;
  publication: string;
  publishedAt: string | null;
  eventId: number | null;
  storyHeadline: string;
  decision: string;
  decidedAt: string | null;
  rule: string;
  elapsedMs: number | null;
  candidates: ManagementCandidate[];
  traceAvailable: boolean;
}

export interface ManagementBias {
  eventId: number;
  storyId: number | null;
  headline: string;
  totalArticles: number;
  uniquePublications: number;
  leftCount: number;
  leanLeftCount: number;
  centerCount: number;
  leanRightCount: number;
  rightCount: number;
  untrackedCount: number;
  distribution: BiasDistribution;
  ratingCoverage: number;
  calculatedAt: string | null;
  status: string;
  reason: string;
  previousSummary: string | null;
}

export interface ManagementSource {
  code: string;
  name: string;
  approved: boolean;
  enabled: boolean;
  domains: string | null;
  catalogBias: string | null;
  proposalBias: string | null;
}

export interface ManagementQueueItem {
  kind: string;
  title: string;
  detail: string;
  membershipId: number | null;
  eventId: number | null;
  articleId: number | null;
  storyId: number | null;
  domain: string | null;
}

export interface ManagementQueue {
  accuracyNote: string | null;
  items: ManagementQueueItem[];
}

export interface ManagementActivity {
  auditKey: number;
  action: string;
  headline: string;
  occurredAt: string;
  eventId: number | null;
  articleId: number | null;
  actor: string;
}

export interface ManagementActivityPage {
  items: ManagementActivity[];
  nextBefore: number | null;
}

export interface ManagementSeriesPoint {
  bucket: string;
  value: number;
}

export interface ManagementSeries {
  accuracy: string;
  clusteringPrecision: string;
  clusteringRecall: string;
  f1Score: string;
  averageSimilarity: number | null;
  incorrectGrouping: string;
  missedGrouping: string;
  duplicateDetectionRate: number | null;
  manualCorrectionRate: number | null;
  averageProcessingMs: number | null;
  calculationCorrectness: string;
  sourceMatchingAccuracy: string;
  verifiedSourceCoverage: number | null;
  unknownSourceRate: number | null;
  distributionDiscrepancies: string;
  recalculationLatency: string;
  staleDistributions: number;
  manualClassificationCorrections: number;
  queueDepth: number | null;
  failedJobs: number;
  successfulJobs: number;
  retryCount: number | null;
  databaseQueryMs: number | null;
  eventSyncLatencyMs: number | null;
  runs: ManagementSeriesPoint[];
  failures: ManagementSeriesPoint[];
}

export interface ManagementPreview {
  action: string;
  before: BiasDistribution;
  after: BiasDistribution;
  otherBefore: BiasDistribution;
  otherAfter: BiasDistribution;
  summary: string;
}

export interface ManagementActionRequest {
  action: string;
  reason: string;
  membershipId?: number | null;
  eventId?: number | null;
  destinationEventId?: number | null;
  absorbedEventId?: number | null;
  articleKeys?: number[] | null;
  domain?: string | null;
  bias?: string | null;
  storyId?: number | null;
}

export interface ManagementActionResult {
  actionKey: number;
  reversible: boolean;
  summary: string;
}

// ---------------------------------------------------------------------------
// Management contract (phase 1). Raw enum values travel on the wire; the UI maps
// every value to plain English. Nullable fields mean "not available".
// ---------------------------------------------------------------------------

export type ManagementLean = 'LEFT' | 'LEAN_LEFT' | 'CENTER' | 'LEAN_RIGHT' | 'RIGHT';
export type ManagementLeanSource = 'CATALOG' | 'PROPOSAL';
export type ManagementCoverageState = 'NO_RATINGS' | 'ONE_RATED_SOURCE' | 'COMPARABLE';
export type ManagementCoverageView = 'by_article' | 'by_source' | 'by_story';
export type ManagementCoverageBase = 'rated' | 'all';
export type ManagementCoverageFilter =
  | 'all' | 'no_ratings' | 'one_rated_source' | 'comparable' | 'has_unrated'
  | 'one_category' | 'two_categories' | 'three_categories' | 'multiple_categories'
  | 'high_concentration' | 'front_page';
export type ManagementCoverageGap =
  | 'no_ratings' | 'one_category' | 'two_categories' | 'three_categories' | 'has_unrated' | 'high_concentration';
export type ManagementCoverageMetric = 'distribution' | 'volume' | 'sources' | 'completeness';
export type ManagementCoverageRange = '1d' | '1w' | '1m' | '3m' | '1y' | 'all';
export type ManagementCoverageBasis = 'recorded' | 'current_ratings';
export type ManagementCoverageSourceSort = 'articles' | 'name' | 'lean' | 'stories';
export type ManagementMonitorStatus =
  | 'NORMAL' | 'WORTH_CHECKING' | 'NEEDS_ATTENTION' | 'MORE_DATA_NEEDED' | 'NOT_AVAILABLE';
export type ManagementMetricCategory = 'INCOMING' | 'GROUPING' | 'ACCURACY' | 'INFRASTRUCTURE';
export type ManagementMetricUnit = 'COUNT' | 'RATIO' | 'ARTICLES' | 'MILLISECONDS' | 'WORDS' | 'SCORE';
export type ManagementMetricCode =
  | 'articles_collected' | 'headline_words' | 'article_length' | 'source_mix_change' | 'top_source_share'
  | 'active_sources' | 'topic_mix' | 'vocabulary_change' | 'embedding_distribution' | 'missing_headlines'
  | 'missing_content' | 'missing_photos' | 'duplicate_articles' | 'articles_per_source'
  | 'average_story_size' | 'median_story_size' | 'single_article_share' | 'multi_source_share'
  | 'largest_story' | 'similarity_within' | 'similarity_between' | 'joined_existing' | 'started_new'
  | 'held_for_review_share' | 'moved_between' | 'decision_confidence' | 'borderline_share'
  | 'possible_incorrect_merges' | 'possible_missed_matches' | 'processing_failures' | 'decision_time'
  | 'precision' | 'recall' | 'f1' | 'incorrect_merges' | 'incorrect_splits' | 'stories_corrected'
  | 'collection_failures' | 'grouping_lag';
export type ManagementUnavailableReason =
  | 'NOT_COLLECTED' | 'NO_TOPICS' | 'HASHING_EMBEDDER' | 'NO_CONFIDENCE' | 'NO_HISTORY' | 'NOT_ENOUGH_DATA';
export type ManagementDirection = 'UP' | 'DOWN' | 'FLAT';
export type ManagementAttentionCode =
  | 'POSSIBLE_WRONG_GROUPING' | 'SIMILAR_STORIES' | 'ARTICLES_WAITING' | 'SOURCES_WAITING_FOR_APPROVAL'
  | 'UNRATED_SOURCES' | 'DUPLICATE_SOURCES' | 'COLLECTION_FAILING' | 'GROUPING_FAILING' | 'GROUPING_DELAYED'
  | 'PERFORMANCE_CHANGE' | 'PUBLISHING_FAILING';
export type ManagementSeverity = 'INFO' | 'WARNING' | 'CRITICAL';
export type ManagementTarget =
  | 'STORIES' | 'NEEDS_REVIEW' | 'POLITICAL_COVERAGE' | 'NEWS_SOURCES' | 'ALGORITHM_PERFORMANCE'
  | 'SYSTEM_HEALTH' | 'RECENT_ACTIVITY';
export type ManagementStoryStatus = 'PUBLISHED' | 'HIDDEN' | 'NOT_PUBLISHED';
export type ManagementImpactStatus = 'PUBLISHED' | 'HIDDEN' | 'NOT_PUBLISHED' | 'REMOVED';
export type ManagementStoryOrigin = 'CLUSTERED' | 'MANUAL';
export type ManagementStoryFilter =
  | 'all' | 'published' | 'front_page' | 'hidden' | 'not_published' | 'waiting_for_review'
  | 'single_article' | 'multi_article' | 'multi_source' | 'possible_mistakes' | 'recently_updated';
export type ManagementStorySort = 'updated' | 'created' | 'articles' | 'sources' | 'waiting';
export type ManagementArticleState = 'GROUPED' | 'WAITING' | 'REJECTED' | 'NOT_PROCESSED' | 'PASTED';
export type ManagementDecisionKind = 'CREATE' | 'ASSIGN' | 'REVIEW' | 'DEDUPE';
export type ManagementGroupingReason =
  | 'STARTED_STORY' | 'IDENTICAL_HEADLINE' | 'SAME_SUBJECT_AND_ACTION' | 'SAME_SUBJECT' | 'DUPLICATE_COPY'
  | 'HELD_DIFFERENT_SUBJECT' | 'HELD_PLACE_CONFLICT' | 'HELD_PERSON_ONLY' | 'HELD_DIFFERENT_ACTION'
  | 'APPROVED_BY_ADMIN' | 'ADDED_BY_ADMIN' | 'MOVED_BY_ADMIN' | 'SEPARATED_BY_ADMIN' | 'REJECTED_BY_ADMIN'
  | 'PASTED' | 'NOT_PROCESSED';
export type ManagementEvidenceReason =
  | 'SAME_EVENT' | 'IDENTICAL_HEADLINES' | 'SAME_PEOPLE_AND_ORGANIZATIONS' | 'SAME_PLACE' | 'SAME_ACTION'
  | 'PUBLISHED_CLOSE_TOGETHER' | 'PASTED_TOGETHER' | 'SINGLE_ARTICLE';
export type ManagementEvidenceSource = 'TRACE' | 'MEMBERSHIP' | 'FEATURES' | 'NONE';
export type ManagementSuggestionKind = 'MAY_BELONG' | 'MAY_NOT_BELONG';
export type ManagementChangeKind =
  | 'ADD_ARTICLE' | 'REMOVE_ARTICLE' | 'MOVE_ARTICLE' | 'COMBINE_STORIES' | 'SEPARATE_ARTICLES'
  | 'EDIT_HEADLINE' | 'PUBLISH_STORY' | 'HIDE_STORY' | 'APPROVE_ARTICLE' | 'REJECT_ARTICLE'
  | 'CONFIRM_ARTICLE' | 'MARK_DIFFERENT' | 'NOT_SURE' | 'SET_LEAN' | 'UNDO' | 'RECALCULATE' | 'RETRY';
export type ManagementChangeOrigin = 'STORY_PAGE' | 'NEEDS_REVIEW' | 'NEWS_SOURCES';
export type ManagementBlockedReason =
  | 'READ_ONLY' | 'MANUAL_STORY' | 'SOURCE_NOT_APPROVED' | 'NOT_PUBLISHED' | 'ALREADY_HIDDEN' | 'NOT_HIDDEN'
  | 'NOT_PROCESSED' | 'SAME_STORY' | 'STORY_CHANGED' | 'NOT_IN_STORY' | 'ALREADY_IN_STORY'
  | 'EMPTY_HEADLINE' | 'NO_ARTICLES_SELECTED' | 'NOT_REVERSIBLE';
export type ManagementReviewCategory =
  | 'MAY_BELONG_TOGETHER' | 'MAY_BE_WRONG' | 'POSSIBLE_DUPLICATES' | 'WAITING_FOR_APPROVAL' | 'NEEDS_RATING';
export type ManagementReviewPriority = 'HIGH' | 'MEDIUM' | 'LOW';
export type ManagementReviewReason =
  | 'DIFFERENT_SUBJECT' | 'PLACE_CONFLICT' | 'PERSON_ONLY' | 'DIFFERENT_ACTION' | 'BORDERLINE_MATCH'
  | 'SAME_SUBJECT_DIFFERENT_ACTION' | 'SIMILAR_HEADLINES' | 'NO_APPROVAL' | 'NO_RATING';
export type ManagementReviewAnswer = 'BELONG_TOGETHER' | 'DIFFERENT' | 'APPROVE' | 'REJECT' | 'NOT_SURE';
export type ManagementReviewOutcome = 'APPLIED' | 'RECORDED' | 'BLOCKED_READ_ONLY' | 'ALREADY_RESOLVED';
export type ManagementReviewSideKind = 'ARTICLE' | 'STORY' | 'SOURCE';
export type ManagementSamplingMethod =
  | 'RANDOM_GROUPED' | 'RANDOM_SEPARATED' | 'BORDERLINE' | 'LOW_CONFIDENCE' | 'POSSIBLE_MISSED_MATCH';
export type ManagementEvaluationAnswer = 'SAME' | 'DIFFERENT' | 'NOT_SURE' | 'SKIP';
export type ManagementBatchStatus = 'READY' | 'NOT_READY' | 'NO_DATA';
export type ManagementDataset = 'ROLLING' | 'BENCHMARK';
export type ManagementRange = '24h' | '7d' | '30d' | '90d' | 'all' | 'custom';
export type ManagementBaselineMethod = 'ROLLING' | 'PREVIOUS' | 'VERSION' | 'BENCHMARK';
export type ManagementBaselineMethodology =
  | 'ROLLING_WINDOW' | 'PREVIOUS_PERIOD' | 'VERSION_WINDOW' | 'FROZEN_BENCHMARK';
export type ManagementBaselineVersion = 'ONE' | 'MIXED' | 'NONE';
export type ManagementSizeBinCode =
  | 'ONE' | 'TWO_TO_THREE' | 'FOUR_TO_FIVE' | 'SIX_TO_TEN' | 'ELEVEN_TO_TWENTY' | 'TWENTY_ONE_PLUS';
export type ManagementOverviewRange = '24h' | '7d' | '30d' | '90d' | '365d' | 'all';
export type ManagementOverviewMetric =
  | 'published_stories' | 'published_articles' | 'active_news_sources' | 'articles_collected' | 'political_coverage';
export type ManagementBucket = 'HOUR' | 'DAY';
export type ManagementFactorCode =
  | 'VOLUME_CHANGED' | 'SOURCE_MIX_CHANGED' | 'SOURCE_STOPPED' | 'SOURCE_STARTED' | 'COLLECTION_FAILURES'
  | 'VERSION_CHANGED' | 'VOCABULARY_CHANGED' | 'FEWER_REVIEWS';
export type ManagementSourceApproval = 'APPROVED' | 'WAITING' | 'REJECTED';
export type ManagementSourceHealth = 'HEALTHY' | 'DELAYED' | 'FAILING' | 'PAUSED' | 'NOT_CONFIGURED' | 'NOT_ENOUGH_DATA';
export type ManagementSourceTab =
  | 'all' | 'approved' | 'waiting' | 'disabled' | 'unrated' | 'collecting' | 'issues' | 'paused' | 'rejected';
export type ManagementSourceHistoryMetric =
  | 'articles_collected' | 'articles_published' | 'success_rate' | 'failed_attempts' | 'active_sources';
export type ManagementSourceHistoryRange = '1D' | '1W' | '1M' | '3M' | '1Y' | 'ALL';
export type ManagementRunStatus = 'SUCCEEDED' | 'FAILED' | 'RUNNING';
export type ManagementProcessCode =
  | 'COLLECTION' | 'PROCESSING' | 'EMBEDDING' | 'GROUPING' | 'COVERAGE' | 'PUBLISHING' | 'LIVE_UPDATES'
  | 'DATABASE';
export type ManagementProcessStatus =
  | 'WORKING' | 'RUNNING' | 'DELAYED' | 'PAUSED' | 'FAILED' | 'WAITING_FOR_DATA';
export type ManagementOverallStatus =
  | 'OPERATIONAL' | 'DEGRADED' | 'PARTIAL_OUTAGE' | 'MAJOR_OUTAGE' | 'UNKNOWN';
export type ManagementIncidentStatus = 'INVESTIGATING' | 'IDENTIFIED' | 'MONITORING' | 'RESOLVED';
export type ManagementIncidentSeverity = 'CRITICAL' | 'WARNING';
export type ManagementHealthMetric =
  | 'succeeded' | 'failed' | 'throughput' | 'pending' | 'error_rate' | 'latency' | 'e2e' | 'availability';
export type ManagementHealthRange = '1h' | '24h' | '7d' | '30d' | '90d' | 'all';
export type ManagementAvailabilityStatus = 'HEALTHY' | 'DEGRADED' | 'FAILED' | 'UNKNOWN';
export type ManagementActivityType =
  | 'ARTICLES_COLLECTED' | 'COLLECTION_FAILED' | 'SOURCE_STOPPED' | 'STORY_STARTED' | 'ARTICLE_JOINED'
  | 'DUPLICATE_JOINED' | 'ARTICLE_HELD' | 'ARTICLE_APPROVED' | 'ARTICLE_REJECTED' | 'STORIES_COMBINED'
  | 'STORY_SEPARATED' | 'ARTICLE_MOVED' | 'HEADLINE_WITHDRAWN' | 'STORY_UPDATED' | 'STORY_UNPUBLISHED'
  | 'COVERAGE_UPDATED' | 'HEADLINE_EDITED' | 'STORY_HIDDEN' | 'STORY_SHOWN' | 'LEAN_CHANGED'
  | 'SOURCE_APPROVAL_CHANGED' | 'SOURCE_REGISTERED' | 'SOURCE_EDITED' | 'ALGORITHM_CHANGED'
  | 'PERFORMANCE_ALERT' | 'PERFORMANCE_ALERT_CLEARED' | 'EVALUATION_RECORDED' | 'JOB_FAILED' | 'CONFIG_CHANGED';
export type ManagementActivityCategory =
  | 'COLLECTION' | 'GROUPING' | 'PUBLISHING' | 'COVERAGE' | 'CORRECTIONS' | 'SOURCES' | 'ALGORITHM'
  | 'ERRORS' | 'CONFIG';
export type ManagementActivityFocus = 'ALL' | 'IMPORTANT' | 'MANUAL' | 'ERRORS' | 'STORIES' | 'ARTICLES';
export type ManagementActivitySeverity = 'ERROR' | 'WARNING';
export type ManagementActivityMetric = 'AUTOMATIC' | 'MANUAL' | 'ARTICLES' | 'STORIES' | 'CORRECTIONS' | 'ERRORS';
export type ManagementActivityRange = '1h' | '24h' | '7d' | '30d' | 'all';
export type ManagementActivityBucket = 'FIVE_MINUTES' | 'HOUR' | 'DAY' | 'WEEK';
export type ManagementActivityTraceCode =
  | 'DISCOVERED' | 'COLLECTED' | 'PROCESSED' | 'EMBEDDING' | 'GROUPED' | 'COVERAGE' | 'REVIEWED' | 'PUBLISHED';

/**
 * A rate with its sample. ratio is numerator / denominator in [0, 1].
 * ratio is null when denominator is 0. Never NaN.
 */
export interface ManagementRate {
  numerator: number;
  denominator: number;
  ratio: number | null;
}

/**
 * An accuracy estimate from reviewed article pairs. numerator and denominator are the raw
 * reviewed counts in scope; "I'm not sure" answers are excluded from both. value is the
 * estimate in [0, 1] (stratum-weighted where docs/management.md says so) and is null unless
 * enoughData. low and high are a 95% Wilson interval on numerator / denominator, or null.
 * minimum is the configured number of reviews required before value is shown.
 */
export interface ManagementEstimate {
  numerator: number;
  denominator: number;
  value: number | null;
  low: number | null;
  high: number | null;
  minimum: number;
  enoughData: boolean;
}

/**
 * One chart point. at is the ISO-8601 start of the bucket. value is null when the bucket has
 * no data (draw a gap, never a zero). numerator is set for ratio and average metrics. sample is
 * how many items the value is based on, or null for plain counts. backfilled is true when the
 * point was computed later from timestamped records rather than measured at the time.
 */
export interface ManagementPoint {
  at: string;
  value: number | null;
  numerator: number | null;
  sample: number | null;
  backfilled: boolean;
}

/**
 * One algorithm setting, for technical details. name is the constant or property name.
 */
export interface ManagementThreshold {
  name: string;
  value: string;
}

/**
 * A possible contributing factor for a change. code is a ManagementFactorCode. subject is a news
 * source name or version id when the code needs one. count and at are optional numbers for the sentence.
 */
export interface ManagementFactor {
  code: ManagementFactorCode;
  subject: string | null;
  count: number | null;
  at: string | null;
}

/**
 * One of the five leans. count is articles (or unique news sources in the by-source view).
 * pct is an integer percent of rated items, nested inside the three-way percents, 0 when count is 0,
 * and null only when nothing is rated. sources are the news source names counted in this lean.
 */
export interface ManagementCoverageSlice {
  lean: ManagementLean;
  count: number;
  pct: number | null;
  sources: string[];
}

/**
 * One category as a precise percent of its denominator. share is null when that denominator is 0.
 * It is not rounded and does not borrow a point from another category. lean may be UNRATED.
 */
export interface ManagementCoverageShare {
  lean: string;
  count: number;
  share: number | null;
}

/**
 * Precise percents beside the public whole-number bar. Rated lists leave unrated items out.
 * All lists include them. method precise-v1.
 */
export interface ManagementCoveragePrecise {
  threeRated: ManagementCoverageShare[];
  fiveRated: ManagementCoverageShare[];
  threeAll: ManagementCoverageShare[];
  fiveAll: ManagementCoverageShare[];
}

/**
 * Political coverage for one story or for the whole site. threeWay is exactly what
 * BiasDistributionService returns for the same articles, so it equals the public bar. threeWayBySource
 * uses the same rounding with one count per unique news source. Both keep the public shape: percents
 * are 0 when trackedTotal is 0, so the UI shows the no-ratings state instead of printing them.
 * fiveWay and fiveWayBySource list LEFT, LEAN_LEFT, CENTER, LEAN_RIGHT, RIGHT in that order.
 * state is NO_RATINGS, ONE_RATED_SOURCE, or COMPARABLE.
 */
export interface ManagementCoverage {
  threeWay: BiasDistribution;
  fiveWay: ManagementCoverageSlice[];
  threeWayBySource: BiasDistribution;
  fiveWayBySource: ManagementCoverageSlice[];
  articles: number;
  ratedArticles: number;
  unratedArticles: number;
  sources: number;
  ratedSources: number;
  unratedSources: number;
  unratedSourceNames: string[];
  state: ManagementCoverageState;
  precise: ManagementCoveragePrecise;
  preciseBySource: ManagementCoveragePrecise;
}

/**
 * One story on the Political coverage page. ref is the story ref used by /stories/{ref}.
 */
export interface ManagementCoverageRow {
  ref: string;
  storyId: number | null;
  headline: string;
  updatedAt: string | null;
  coverage: ManagementCoverage;
  categories: number;
  completeness: number | null;
  concentrated: boolean;
  topSource: string | null;
}

/**
 * Totals for the stories in scope. completeness is a precise percent, null when there are no articles.
 */
export interface ManagementCoverageCensus {
  stories: number;
  articles: number;
  sources: number;
  ratedArticles: number;
  unratedArticles: number;
  ratedSources: number;
  unratedSources: number;
  completeness: number | null;
  method: string;
}

/** A coverage characteristic. A story may be counted in more than one. */
export interface ManagementCoverageGapCount {
  code: ManagementCoverageGap;
  stories: number;
}

/** One news source in scope. share is its articles as a precise percent of articles in scope. */
export interface ManagementCoverageSource {
  identity: string;
  name: string;
  sourceCode: string | null;
  lean: ManagementLean | null;
  articles: number;
  share: number | null;
  stories: number;
  rated: boolean;
}

export interface ManagementCoveragePage {
  items: ManagementCoverageRow[];
  page: number;
  size: number;
  total: number;
  site: ManagementCoverage;
  census: ManagementCoverageCensus;
  byStory: ManagementCoveragePrecise;
  includedStories: number;
  omittedStories: number;
  gaps: ManagementCoverageGapCount[];
  sources: ManagementCoverageSource[];
}

/**
 * One historical reading. Category fields are precise percents, or counts when the metric is volume.
 * value is rating completeness. Null is a gap, not zero. live history is not backfilled.
 */
export interface ManagementCoverageHistoryPoint {
  at: string;
  left: number | null;
  leanLeft: number | null;
  center: number | null;
  leanRight: number | null;
  right: number | null;
  leftGroup: number | null;
  rightGroup: number | null;
  unrated: number | null;
  value: number | null;
  sample: number;
  backfilled: boolean;
}

/** Percentage-point change from the first recorded point in the range to the last. */
export interface ManagementCoverageDelta {
  lean: string;
  points: number | null;
}

/**
 * Historical political coverage. recorded uses snapshots stored at the time. current_ratings is
 * today's publication ratings and is liveOnly when earlier days were not stored.
 */
export interface ManagementCoverageHistory {
  metric: ManagementCoverageMetric;
  range: ManagementCoverageRange;
  basis: ManagementCoverageBasis;
  view: ManagementCoverageView;
  base: ManagementCoverageBase;
  method: string;
  liveOnly: boolean;
  unavailable: 'NOT_RECORDED' | 'NOT_ENOUGH_DATA' | null;
  points: ManagementCoverageHistoryPoint[];
  change: ManagementCoverageDelta[];
}

/**
 * What is on the website and what was collected. Predicates are in docs/management.md.
 * Story counts are published stories unless the name says otherwise.
 */
export interface ManagementSite {
  publishedStories: number;
  publishedArticles: number;
  hiddenStories: number;
  unpublishedStories: number;
  singleArticleStories: number;
  multiArticleStories: number;
  multiSourceStories: number;
  articlesCollected: number;
  articlesCollectedLast24h: number;
  articlesGrouped: number;
  articlesWaitingForReview: number;
  articlesLeftOut: number;
  newsSources: number;
  approvedNewsSources: number;
  activeNewsSources: number;
}

/**
 * One actionable issue. code is a ManagementAttentionCode and drives the copy. count is the number
 * of items affected. since is when the oldest affected item started, or null. exampleRefs are up to
 * three story refs or news source codes. target and targetFilter say which page and filter to open.
 */
export interface ManagementAttention {
  code: ManagementAttentionCode;
  severity: ManagementSeverity;
  count: number;
  since: string | null;
  exampleRefs: string[];
  target: ManagementTarget;
  targetFilter: string | null;
}

/**
 * One monitored measurement with its comparison. available is false when the data does not exist
 * (unavailableReason says why); then every number is null and series is empty. current and baseline
 * are null when their window has no data. currentNumerator and baselineNumerator are set for ratio
 * and average units. currentSample and baselineSample count the items behind each value (for a ratio
 * this is the denominator). change is current minus baseline in the metric unit, or null. status is
 * a ManagementMonitorStatus. series is the chart for the selected range, oldest first.
 */
export interface ManagementMetric {
  code: ManagementMetricCode;
  category: ManagementMetricCategory;
  unit: ManagementMetricUnit;
  available: boolean;
  unavailableReason: ManagementUnavailableReason | null;
  current: number | null;
  currentNumerator: number | null;
  currentSample: number | null;
  baseline: number | null;
  baselineNumerator: number | null;
  baselineSample: number | null;
  change: number | null;
  direction: ManagementDirection | null;
  status: ManagementMonitorStatus;
  series: ManagementPoint[];
}

/**
 * Overview section D. precision, recall, and f1 come from the rolling evaluation set only.
 * metrics holds single_article_share, average_story_size, and stories_corrected with the previous
 * period as baseline. status is the overall monitoring status.
 */
export interface ManagementGroupingSummary {
  status: ManagementMonitorStatus;
  completedReviews: number;
  precision: ManagementEstimate;
  recall: ManagementEstimate;
  f1: ManagementEstimate;
  metrics: ManagementMetric[];
  periodFrom: string;
  periodTo: string;
  baselineFrom: string;
  baselineTo: string;
}

/**
 * The Overview page. readOnly is true while news-rater.flags.management-writes is false.
 * attention is empty when nothing needs attention. recent is the newest ten activity items.
 */
export interface ManagementDashboard {
  asOf: string;
  readOnly: boolean;
  site: ManagementSite;
  attention: ManagementAttention[];
  coverage: ManagementCoverage;
  grouping: ManagementGroupingSummary;
  recent: ManagementActivityItem[];
}

/**
 * One Overview chart. current is the live total (or the latest measured value). previous is the
 * value at the start of the range. change is current minus previous. changePct is change / previous
 * when previous is not zero. series is oldest first; a null point is a gap, never a zero. left,
 * center, and right are set for political_coverage and empty otherwise. Percents are of rated
 * news sources, never of articles classified one by one.
 */
export interface ManagementDashboardChart {
  metric: string;
  range: string;
  bucket: ManagementBucket;
  unit: ManagementMetricUnit;
  asOf: string;
  current: number | null;
  previous: number | null;
  change: number | null;
  changePct: number | null;
  direction: ManagementDirection | null;
  series: ManagementPoint[];
  left: ManagementPoint[];
  center: ManagementPoint[];
  right: ManagementPoint[];
}

/**
 * One activity entry. The UI writes the sentence from type plus these fields; the server sends no
 * prose. id is stable and sortable within its source table. automatic is false for an administrator
 * action, and actor is then the account email. count is set when one entry stands for several
 * articles. related is how many stored records a grouped row combines, or null for one record.
 * previousValue and updatedValue are stored values. severity is ERROR, WARNING, or null.
 * correlationId and jobId are null when that relationship was not recorded.
 */
export interface ManagementActivityItem {
  id: string;
  type: ManagementActivityType;
  category: ManagementActivityCategory;
  at: string;
  automatic: boolean;
  actor: string | null;
  storyRef: string | null;
  storyId: number | null;
  storyHeadline: string | null;
  articleId: number | null;
  articleHeadline: string | null;
  sourceName: string | null;
  count: number | null;
  previousValue: string | null;
  updatedValue: string | null;
  severity: ManagementActivitySeverity | null;
  reason: string | null;
  correlationId: string | null;
  jobId: string | null;
  algorithmVersion: string | null;
  related: number | null;
  sources: number | null;
  entityType: string | null;
  service: string | null;
  sourceCode: string | null;
}

/** Underlying event counts for one window. These are stored records, not grouped timeline rows. */
export interface ManagementActivitySummary {
  from: string;
  to: string;
  events: number;
  storiesUpdated: number;
  articlesAdded: number;
  manualCorrections: number;
  errors: number;
}

/** One chart bucket. value is the selected metric. grouped is null when grouping does not apply. */
export interface ManagementActivityVolumePoint {
  at: string;
  automatic: number;
  manual: number;
  value: number;
  grouped: number | null;
}

/** Activity volume. previousTotal is null for all history. */
export interface ManagementActivityVolume {
  metric: ManagementActivityMetric;
  range: ManagementActivityRange;
  bucket: ManagementActivityBucket;
  total: number;
  previousTotal: number | null;
  points: ManagementActivityVolumePoint[];
}

/** One recorded step. at is null when the row has no timestamp. */
export interface ManagementActivityTrace {
  code: ManagementActivityTraceCode;
  at: string | null;
  activityId: string | null;
}

/** One technical field. value is a stored id or code. */
export interface ManagementActivityField {
  name: string;
  value: string;
}

/** One activity entry plus the stored records and trace steps behind it. */
export interface ManagementActivityDetail {
  item: ManagementActivityItem;
  events: ManagementActivityItem[];
  trace: ManagementActivityTrace[];
  technical: ManagementActivityField[];
}

/**
 * A page of activity, newest first. nextCursor is null on the last page.
 */
export interface ManagementActivityFeed {
  items: ManagementActivityItem[];
  nextCursor: string | null;
}

/**
 * Cheap counters for the sidebar badge and the live header. attention is the number of open attention items.
 */
export interface ManagementLiveCounts {
  asOf: string;
  waitingForReview: number;
  attention: number;
  publishedStories: number;
  publishedArticles: number;
  articlesCollected: number;
  openAlerts: number;
}

/**
 * The JSON data of one server-sent event named "change" on /api/management/events. seq is the
 * cluster audit key when the event came from that table, else 0. type and category match the activity
 * feed. The client refetches only what the event touches.
 */
export interface ManagementLiveEvent {
  seq: number;
  type: ManagementActivityType;
  category: ManagementActivityCategory;
  at: string;
  storyRef: string | null;
  articleId: number | null;
  sourceCode: string | null;
}

/**
 * One story in the Stories list. ref is "s<storyId>" for a story readers can open or once could,
 * and "e<eventId>" for a grouped event that is not on the website. coverage is the public bar for
 * the published articles. waitingCount is articles held for review on this story.
 */
export interface ManagementStoryRow {
  ref: string;
  storyId: number | null;
  eventId: number | null;
  headline: string;
  origin: ManagementStoryOrigin;
  status: ManagementStoryStatus;
  articleCount: number;
  sourceCount: number;
  waitingCount: number;
  coverage: BiasDistribution;
  createdAt: string | null;
  updatedAt: string | null;
  possibleMistake: boolean;
  leftShare: number | null;
  centerShare: number | null;
  rightShare: number | null;
}

/**
 * Counts for every Stories filter, ignoring paging and the search text.
 */
export interface ManagementStoryCounts {
  all: number;
  published: number;
  hidden: number;
  notPublished: number;
  waitingForReview: number;
  singleArticle: number;
  multiArticle: number;
  multiSource: number;
  possibleMistakes: number;
  recentlyUpdated: number;
}

/**
 * A server-side page of stories. page is zero-based.
 */
export interface ManagementStoryPage {
  items: ManagementStoryRow[];
  page: number;
  size: number;
  total: number;
  counts: ManagementStoryCounts;
}

/**
 * One article associated with a story, in any state. articleId is the collected-article key and is
 * null for a pasted article; publicArticleId is set while the article is on the public story. lean is
 * the lean that counted it (null when unrated) and leanSource says where it came from. decision is the
 * algorithm's original decision, kept even after a correction. reasonCode says why it is here.
 */
export interface ManagementStoryArticle {
  articleId: number | null;
  membershipId: number | null;
  publicArticleId: number | null;
  headline: string;
  url: string | null;
  sourceCode: string | null;
  sourceName: string;
  domain: string | null;
  publishedAt: string | null;
  collectedAt: string | null;
  lean: ManagementLean | null;
  leanSource: ManagementLeanSource | null;
  state: ManagementArticleState;
  onWebsite: boolean;
  duplicateCopy: boolean;
  decision: ManagementDecisionKind | null;
  decidedAutomatically: boolean;
  decidedAt: string | null;
  reasonCode: ManagementGroupingReason;
  sharedTerms: string[];
  storyRef: string | null;
}

/**
 * The stored algorithm decision for one article, for technical details. Scores are null when they
 * were not recorded. similarity is the hashing-v1 cosine and is not the cutoff. actionScore is the
 * lemma score. evidenceSource is TRACE (cluster.fact_trace), MEMBERSHIP (scores still on the
 * membership row), or FEATURES (only stored token sets).
 */
export interface ManagementDecision {
  articleId: number | null;
  headline: string;
  decision: ManagementDecisionKind | null;
  decidedAt: string | null;
  automatic: boolean;
  chosenEventId: number | null;
  veto: string | null;
  objectScore: number | null;
  similarity: number | null;
  entityScore: number | null;
  timeScore: number | null;
  actionScore: number | null;
  placeScore: number | null;
  contentOverlap: number | null;
  identical: boolean;
  elapsedMs: number | null;
  candidates: number;
  algorithmVersion: string | null;
  evidenceSource: ManagementEvidenceSource;
}

/**
 * Expandable technical section of a story. eventId is the internal group id.
 */
export interface ManagementTechnical {
  eventId: number | null;
  algorithmVersion: string | null;
  embedderVersion: string | null;
  thresholds: ManagementThreshold[];
  decisions: ManagementDecision[];
}

/**
 * Why these articles are together. reasons only lists what stored algorithm evidence supports.
 * The shared lists are intersections of stored token sets. action is the shared action lemma, or null.
 * spanMinutes is the time between the first and last publication, or null.
 */
export interface ManagementEvidence {
  coreHeadline: string | null;
  evidenceSource: ManagementEvidenceSource;
  reasons: ManagementEvidenceReason[];
  sharedSubjectTerms: string[];
  sharedPeople: string[];
  sharedOrganizations: string[];
  sharedPlaces: string[];
  action: string | null;
  sameAction: boolean;
  firstPublishedAt: string | null;
  lastPublishedAt: string | null;
  spanMinutes: number | null;
  technical: ManagementTechnical;
}

/**
 * A suggested change. MAY_BELONG is an article held for this story or a near candidate. MAY_NOT_BELONG
 * is an automatic member flagged by the borderline rule. otherStoryRef is where the article is now.
 */
export interface ManagementSuggestion {
  kind: ManagementSuggestionKind;
  articleId: number | null;
  membershipId: number | null;
  headline: string;
  sourceName: string;
  publishedAt: string | null;
  reasonCode: ManagementReviewReason;
  objectScore: number | null;
  similarity: number | null;
  otherStoryRef: string | null;
}

/**
 * One recorded change, automatic or administrative. id is the change key used by undo. actor is the
 * administrator email, or null for an automatic change.
 */
export interface ManagementChange {
  id: number;
  kind: ManagementChangeKind;
  actor: string | null;
  automatic: boolean;
  at: string;
  previousValue: string | null;
  updatedValue: string | null;
  reason: string | null;
  articleId: number | null;
  storyRef: string | null;
  reversible: boolean;
  reversed: boolean;
}

/**
 * Which administrative actions the server will accept for this story right now. blockedReasons lists
 * ManagementBlockedReason codes that explain disabled actions; READ_ONLY disables every story change.
 */
export interface ManagementStoryActions {
  readOnly: boolean;
  canAddArticle: boolean;
  canRemoveArticle: boolean;
  canMoveArticle: boolean;
  canCombine: boolean;
  canSeparate: boolean;
  canEditHeadline: boolean;
  canPublish: boolean;
  canHide: boolean;
  blockedReasons: ManagementBlockedReason[];
}

/**
 * One story in full. publicStory is exactly what StoryService.get returns to a reader and is null
 * when readers cannot open the story. coverage is computed from those same public articles.
 */
export interface ManagementStoryDetail {
  story: ManagementStoryRow;
  publicStory: Story | null;
  coverage: ManagementCoverage;
  articles: ManagementStoryArticle[];
  evidence: ManagementEvidence | null;
  suggestions: ManagementSuggestion[];
  history: ManagementChange[];
  actions: ManagementStoryActions;
}

/** Stored history for one story. confidence is never filled in. unit is COUNT or RATIO. */
export type ManagementStoryDevelopmentMetric = 'articles' | 'sources' | 'coverage' | 'confidence';
export type ManagementStoryDevelopmentRange = '1h' | '24h' | '7d' | 'all';
export type ManagementStoryDevelopmentGap = 'NO_HISTORY' | 'NO_CONFIDENCE' | 'NONE_IN_RANGE';

export interface ManagementStoryDevelopment {
  metric: ManagementStoryDevelopmentMetric;
  range: ManagementStoryDevelopmentRange;
  available: boolean;
  unavailable: ManagementStoryDevelopmentGap | null;
  unit: ManagementMetricUnit;
  series: ManagementPoint[];
  left: ManagementPoint[];
  center: ManagementPoint[];
  right: ManagementPoint[];
}

/**
 * Body of a preview or an apply. kind is a ManagementChangeKind. storyRef is the story the change is
 * made on. articleId is the collected-article key for single-article changes. targetStoryRef is the
 * destination of a move, or the story absorbed by a combine. articleIds are the articles that leave
 * in a separate. headline is the new headline for EDIT_HEADLINE. reason is required on apply.
 * origin says which page sent it.
 */
export interface ManagementChangeRequest {
  kind: ManagementChangeKind;
  storyRef: string | null;
  articleId: number | null;
  targetStoryRef: string | null;
  articleIds: number[];
  headline: string | null;
  reason: string | null;
  origin: ManagementChangeOrigin | null;
}

/**
 * One story before and after a change, as readers would see it. Status after is REMOVED when the
 * story would disappear. coverageBefore and coverageAfter are public bars from BiasDistributionService.
 */
export interface ManagementStoryImpact {
  ref: string | null;
  headlineBefore: string | null;
  headlineAfter: string | null;
  statusBefore: ManagementImpactStatus;
  statusAfter: ManagementImpactStatus;
  articlesBefore: number;
  articlesAfter: number;
  sourcesBefore: number;
  sourcesAfter: number;
  coverageBefore: BiasDistribution;
  coverageAfter: BiasDistribution;
  sourcesAdded: string[];
  sourcesRemoved: string[];
}

/**
 * What a change would do. allowed is false with blockedReason set when the server would refuse it.
 * visibleToReaders is true when the public website would look different. otherStory is the source of
 * a move, the absorbed story of a combine, or the new story of a separate, and null otherwise.
 */
export interface ManagementChangePreview {
  kind: ManagementChangeKind;
  allowed: boolean;
  blockedReason: ManagementBlockedReason | null;
  visibleToReaders: boolean;
  story: ManagementStoryImpact;
  otherStory: ManagementStoryImpact | null;
}

/**
 * An applied change. storyRef and otherStoryRef are the refs after the change.
 */
export interface ManagementChangeResult {
  changeId: number;
  reversible: boolean;
  storyRef: string | null;
  otherStoryRef: string | null;
}

/**
 * One side of a review item. kind is ARTICLE, STORY, or SOURCE. lean is the counted lean of the
 * article or source, or null when unrated. articleCount is set for a story.
 */
export interface ManagementReviewSide {
  kind: ManagementReviewSideKind;
  articleId: number | null;
  storyRef: string | null;
  headline: string;
  sourceName: string | null;
  publishedAt: string | null;
  lean: ManagementLean | null;
  url: string | null;
  articleCount: number | null;
}

/**
 * One item that needs a person. id is stable ("held-<membershipId>", "borderline-<membershipId>",
 * "similar-<eventId>-<eventId>", "approval-<code>", "rating-<code>"). Items keep their order:
 * flaggedAt ascending. right is null for a news source item. previousAnswer is the last "I'm not
 * sure" or similar answer recorded on this item, or null. answers lists the answers the server accepts.
 * priority is HIGH, MEDIUM, or LOW from the documented impact rules, not a similarity score.
 * Items are ordered by priority, then flaggedAt, then id.
 */
export interface ManagementReviewItem {
  id: string;
  category: ManagementReviewCategory;
  reasonCode: ManagementReviewReason;
  flaggedAt: string | null;
  left: ManagementReviewSide;
  right: ManagementReviewSide | null;
  sharedTerms: string[];
  objectScore: number | null;
  similarity: number | null;
  membershipId: number | null;
  sourceCode: string | null;
  previousAnswer: ManagementReviewAnswer | null;
  answers: ManagementReviewAnswer[];
  priority: ManagementReviewPriority;
}

/**
 * Outstanding items per category. total is the sidebar badge. highPriority counts items whose
 * documented priority is HIGH. reviewedToday and correctionsToday count stored rows since local
 * midnight: a review verdict, and a grouping correction. A reversed row is left out of both.
 */
export interface ManagementReviewCounts {
  total: number;
  mayBelongTogether: number;
  mayBeWrong: number;
  possibleDuplicates: number;
  waitingForApproval: number;
  needsRating: number;
  highPriority: number;
  reviewedToday: number;
  correctionsToday: number;
}

/**
 * A page of review items in stable order. nextCursor is null on the last page.
 */
export interface ManagementReviewPage {
  items: ManagementReviewItem[];
  counts: ManagementReviewCounts;
  nextCursor: string | null;
}

/**
 * Body of a review answer. answer is a ManagementReviewAnswer. note is optional.
 */
export interface ManagementReviewAnswerRequest {
  answer: ManagementReviewAnswer;
  note: string | null;
}

/**
 * Outcome of a review answer. outcome is APPLIED (the website changed), RECORDED (only the verdict was
 * stored), BLOCKED_READ_ONLY, or ALREADY_RESOLVED. changeId is set when a change was recorded.
 */
export interface ManagementReviewAnswerResult {
  itemId: string;
  answer: ManagementReviewAnswer;
  outcome: ManagementReviewOutcome;
  changeId: number | null;
  counts: ManagementReviewCounts;
}

/**
 * One stored review verdict. Rows are never rewritten: a later decision is a new row, and
 * reversedAt is set when an undo marks this one. category, answer, and originalDecision are
 * codes. headline is the stored headline, or empty when none was stored. algorithmVersion is
 * null when the decision predates version recording.
 */
export interface ManagementReviewHistoryItem {
  id: number;
  category: ManagementReviewCategory | null;
  reviewItem: string | null;
  headline: string;
  storyRef: string | null;
  originalDecision: string | null;
  answer: string | null;
  correctionApplied: boolean;
  occurredAt: string;
  algorithmVersion: string | null;
  note: string | null;
  reversedAt: string | null;
}

/** Completed reviews, newest first. nextCursor is null on the last page. */
export interface ManagementReviewHistoryPage {
  items: ManagementReviewHistoryItem[];
  nextCursor: string | null;
}

/**
 * One article pair to check. predictedSame, similarity, and algorithmVersion are null until the pair
 * is answered, so the algorithm's decision does not steer the answer. representative is true only for
 * the random strata that feed accuracy.
 */
export interface ManagementEvaluationPair {
  pairId: number;
  left: ManagementReviewSide;
  right: ManagementReviewSide;
  samplingMethod: ManagementSamplingMethod;
  representative: boolean;
  answer: ManagementEvaluationAnswer | null;
  answeredAt: string | null;
  predictedSame: boolean | null;
  similarity: number | null;
  algorithmVersion: string | null;
}

/**
 * Today's pairs. date is the local sampling date (yyyy-MM-dd). status is READY, NOT_READY, or NO_DATA.
 * matched and differed compare a SAME or DIFFERENT answer with the prediction stored when the pair
 * was drawn. They describe today's sample only. They are not precision or recall. unsure and skipped
 * stay out of both.
 */
export interface ManagementEvaluationBatch {
  date: string;
  status: ManagementBatchStatus;
  target: number;
  answered: number;
  remaining: number;
  matched: number;
  differed: number;
  unsure: number;
  skipped: number;
  pairs: ManagementEvaluationPair[];
}

/**
 * Body of a pair answer: SAME, DIFFERENT, or NOT_SURE.
 */
export interface ManagementEvaluationLabelRequest {
  answer: ManagementEvaluationAnswer;
}

/**
 * A stored answer, with the algorithm decision revealed. remaining counts unanswered pairs today.
 */
export interface ManagementEvaluationLabelResult {
  pairId: number;
  answer: ManagementEvaluationAnswer;
  predictedSame: boolean | null;
  similarity: number | null;
  remaining: number;
}

/**
 * Daily review settings. dailyPairs is between minimumDailyPairs and maximumDailyPairs. minimumReviews
 * is the sample needed before accuracy is shown. benchmarkFrozenAt is null until the benchmark is full.
 */
export interface ManagementEvaluationSettings {
  dailyPairs: number;
  minimumDailyPairs: number;
  maximumDailyPairs: number;
  minimumReviews: number;
  benchmarkSize: number;
  benchmarkPairs: number;
  benchmarkFrozenAt: string | null;
}

/**
 * Body of a settings update. The server rejects a value outside 10 to 20.
 */
export interface ManagementEvaluationSettingsRequest {
  dailyPairs: number;
}

/**
 * Verified grouping accuracy for one dataset (ROLLING or BENCHMARK). completedReviews counts
 * representative SAME and DIFFERENT answers in scope. notSureReviews, skippedReviews, and
 * targetedReviews are counted apart and never enter the estimates. storiesCorrected is distinct
 * reviewed stories that needed a
 * grouping correction over distinct reviewed stories in the window. correctionActions counts every
 * correction action in the window.
 */
export interface ManagementAccuracy {
  dataset: ManagementDataset;
  completedReviews: number;
  notSureReviews: number;
  skippedReviews: number;
  targetedReviews: number;
  minimumReviews: number;
  precision: ManagementEstimate;
  recall: ManagementEstimate;
  f1: ManagementEstimate;
  incorrectMerges: ManagementEstimate;
  incorrectSplits: ManagementEstimate;
  storiesCorrected: ManagementRate;
  correctionActions: number;
  precisionSeries: ManagementPoint[];
  recallSeries: ManagementPoint[];
}

/**
 * One change in performance. status is WORTH_CHECKING or NEEDS_ATTENTION. clearedAt is null while it
 * is open. versionBefore and versionAfter are set when the algorithm version changed in the window.
 */
export interface ManagementAlert {
  id: number;
  metricCode: ManagementMetricCode;
  category: ManagementMetricCategory;
  status: ManagementMonitorStatus;
  startedAt: string;
  lastSeenAt: string;
  clearedAt: string | null;
  previousValue: number | null;
  currentValue: number | null;
  previousSample: number | null;
  currentSample: number | null;
  affectedArticles: number | null;
  factors: ManagementFactor[];
  exampleStoryRefs: string[];
  versionBefore: string | null;
  versionAfter: string | null;
}

/**
 * A deployment marker for charts: when an algorithm version first started.
 */
export interface ManagementVersionMarker {
  versionId: string;
  at: string;
}

/**
 * The baseline a comparison asked for, and the part that was actually measured.
 * complete is false when measurements do not cover the requested span.
 */
export interface ManagementBaseline {
  method: ManagementBaselineMethod;
  methodology: ManagementBaselineMethodology;
  requestedFrom: string | null;
  requestedTo: string | null;
  measuredFrom: string | null;
  measuredTo: string | null;
  requestedDays: number;
  measuredDays: number;
  observations: number;
  complete: boolean;
  versionScope: ManagementBaselineVersion;
  versionId: string | null;
}

/** Optional performance targets. A null field is not configured and is not a pass. */
export interface ManagementTargets {
  precision: number | null;
  recall: number | null;
  f1: number | null;
  maxIncorrectGrouping: number | null;
  maxMissedConnection: number | null;
  maxCorrectionRate: number | null;
}

/** One bar of the story-size histogram. maxSize is null for the open top bin. */
export interface ManagementSizeBin {
  code: ManagementSizeBinCode;
  minSize: number;
  maxSize: number | null;
  stories: number;
}

/**
 * The Algorithm performance page for one range. bucket is HOUR for 24 hours and DAY otherwise.
 * historyStartsAt is the first genuine data point, or null when there is none.
 * accuracyMetrics are the verified-accuracy comparisons. sizeBins describe grouping behavior.
 */
export interface ManagementPerformance {
  from: string;
  to: string;
  bucket: ManagementBucket;
  baselineFrom: string;
  baselineTo: string;
  status: ManagementMonitorStatus;
  historyStartsAt: string | null;
  incoming: ManagementMetric[];
  grouping: ManagementMetric[];
  accuracy: ManagementAccuracy;
  alerts: ManagementAlert[];
  markers: ManagementVersionMarker[];
  algorithmVersion: string | null;
  baseline: ManagementBaseline;
  targets: ManagementTargets;
  sizeBins: ManagementSizeBin[];
  accuracyMetrics: ManagementMetric[];
}

/**
 * The stories behind one chart point. stories is the first page; totalStories is the full count.
 */
export interface ManagementPointDetail {
  metricCode: ManagementMetricCode;
  at: string;
  bucket: ManagementBucket;
  value: number | null;
  numerator: number | null;
  sample: number | null;
  stories: ManagementStoryRow[];
  totalStories: number;
}

/**
 * One algorithm version. firstSeenAt is when a process first started with it (the deployment time
 * on this machine). backfilled is true when the row was reconstructed. benchmarkPrecision and
 * benchmarkRecall are null when this version never ran on the benchmark. changedFromPrevious lists the
 * threshold names that differ from the previous version.
 */
export interface ManagementVersion {
  versionId: string;
  engineVersion: string;
  embedderVersion: string;
  configHash: string;
  thresholds: ManagementThreshold[];
  firstSeenAt: string;
  lastSeenAt: string;
  current: boolean;
  backfilled: boolean;
  decisions: number | null;
  averageDecisionMs: number | null;
  averagePassMs: number | null;
  benchmarkPrecision: ManagementEstimate | null;
  benchmarkRecall: ManagementEstimate | null;
  changedFromPrevious: string[];
}

/**
 * Two versions on the same benchmark pairs. sharedPairs are labeled pairs both versions decided.
 * examples are pairs where the two versions disagree.
 */
export interface ManagementVersionComparison {
  first: ManagementVersion;
  second: ManagementVersion;
  sharedPairs: number;
  agreements: number;
  disagreements: number;
  firstPrecision: ManagementEstimate;
  secondPrecision: ManagementEstimate;
  firstRecall: ManagementEstimate;
  secondRecall: ManagementEstimate;
  examples: ManagementEvaluationPair[];
}

/**
 * One publication (ingest publisher), not one feed. lean is the publication rating, or null when
 * unrated. articlesPublished counts public articles whose collected copy belongs to this publication.
 * articlesAttributed counts public articles matched only by website. Nullable counts were not recorded.
 */
export interface ManagementNewsSource {
  code: string;
  name: string;
  websites: string[];
  lean: ManagementLean | null;
  leanSource: ManagementLeanSource | null;
  approval: ManagementSourceApproval;
  collecting: boolean;
  feeds: number;
  articlesCollected: number;
  articlesPublished: number;
  lastArticleAt: string | null;
  health: ManagementSourceHealth;
  lastSuccessAt: string | null;
  failuresLast24h: number;
  possibleDuplicates: string[];
  articlesDiscovered: number | null;
  duplicatesSkipped: number | null;
  articlesRejected: number | null;
  articlesAttributed: number;
  articlesUnpublished: number;
  distinctStories: number;
  contributionPct: number | null;
  duplicateRatePct: number | null;
  failureRatePct: number | null;
  pollIntervalSeconds: number | null;
  lastAttemptAt: string | null;
  nextCollectionAt: string | null;
  sparkline: number[];
}

/**
 * Counts for each News sources tab.
 */
export interface ManagementSourceCounts {
  all: number;
  approved: number;
  waiting: number;
  disabled: number;
  unrated: number;
  possibleDuplicates: number;
  collecting: number;
  issues: number;
  paused: number;
  rejected: number;
  topSharePct: number | null;
  topSourceName: string | null;
  sourcesForHalf: number | null;
}

/** Political composition of news sources. Percents are of rated publications. Unrated is outside that base. */
export interface ManagementSourceComposition {
  scope: 'ALL' | 'APPROVED';
  total: number;
  rated: number;
  unrated: number;
  three: BiasDistribution;
  five: ManagementCoverageSlice[];
}

/**
 * A page of news sources.
 */
export interface ManagementSourcePage {
  items: ManagementNewsSource[];
  page: number;
  size: number;
  total: number;
  counts: ManagementSourceCounts;
  allSources: ManagementSourceComposition;
  approvedSources: ManagementSourceComposition;
}

/**
 * One feed of a news source. endpoint is technical detail.
 */
export interface ManagementFeed {
  code: string;
  kind: string;
  endpoint: string | null;
  approved: boolean;
  enabled: boolean;
  reviewedAt: string | null;
  lastSuccessAt: string | null;
  lastFailureAt: string | null;
  articles: number;
  pollIntervalSeconds: number | null;
  paused: boolean;
}

/**
 * The political classification of one website. lean is null when unrated. proposedLean is the latest
 * non-abstain lean proposal (not a measurement), or null; the UI hides it when null.
 */
export interface ManagementRating {
  domain: string;
  outletName: string | null;
  lean: ManagementLean | null;
  leanSource: ManagementLeanSource | null;
  proposedLean: ManagementLean | null;
}

/**
 * One collection attempt of one feed. durationMs is null while it runs. newArticles counts articles
 * first stored by this run. failureCode is null when not recorded.
 */
export interface ManagementCollectionRun {
  runKey: number;
  feedCode: string;
  status: ManagementRunStatus;
  startedAt: string;
  finishedAt: string | null;
  durationMs: number | null;
  updated: number | null;
  unchanged: number | null;
  rejected: number | null;
  newArticles: number | null;
  failureCode: string | null;
}

/**
 * One stored version of a feed approval. to is null for the current version.
 */
export interface ManagementApprovalChange {
  feedCode: string;
  approved: boolean;
  enabled: boolean;
  from: string;
  to: string | null;
}

export interface ManagementRatingChange {
  lean: ManagementLean | null;
  evidenceUrl: string | null;
  note: string | null;
  reviewedAt: string;
  actor: string;
}

export interface ManagementSourceArticlePreview {
  headline: string;
  url: string | null;
  publishedAt: string | null;
}

export interface ManagementSourcePreview {
  ok: boolean;
  website: string | null;
  feedUrl: string | null;
  errors: string[];
  status: number | null;
  duplicate: boolean;
  articles: ManagementSourceArticlePreview[];
}

export interface ManagementSourceDraft {
  name: string;
  website: string;
  feedUrl: string;
  lean: ManagementLean | null;
  evidenceUrl: string | null;
  note: string | null;
  pollIntervalSeconds: number;
}

export interface ManagementSourceHistory {
  metric: ManagementSourceHistoryMetric;
  range: ManagementSourceHistoryRange;
  bucket: ManagementBucket;
  unit: ManagementMetricUnit;
  code: string | null;
  available: boolean;
  unavailable: string | null;
  changePct: number | null;
  points: ManagementPoint[];
  previous: ManagementPoint[];
}

/**
 * One news source in full.
 */
export interface ManagementNewsSourceDetail {
  source: ManagementNewsSource;
  feeds: ManagementFeed[];
  ratings: ManagementRating[];
  recentArticles: ManagementStoryArticle[];
  recentRuns: ManagementCollectionRun[];
  approvalHistory: ManagementApprovalChange[];
  ratingHistory: ManagementRatingChange[];
}

/**
 * A recent error. subject is a feed code or job name. technical is raw detail for the disclosure.
 */
export interface ManagementProcessError {
  at: string;
  subject: string | null;
  code: string | null;
  technical: string | null;
}

/**
 * One process on System health. completed, failed, and waiting cover the last 24 hours and are null
 * when the process does not record them. technical is raw detail for the disclosure.
 */
export interface ManagementProcess {
  code: ManagementProcessCode;
  status: ManagementProcessStatus;
  lastSuccessAt: string | null;
  completed: number | null;
  failed: number | null;
  waiting: number | null;
  averageMs: number | null;
  recentErrors: ManagementProcessError[];
  technical: string | null;
  reason: string | null;
  oldestPendingMs: number | null;
  lastDurationMs: number | null;
  lastCheckedAt: string | null;
  errorRate: number | null;
  inProgress: number | null;
  window: string | null;
  countUnit: string | null;
  critical: boolean;
}

/**
 * The banner on System health. failedJobs and pendingJobs are null when no step records that count.
 * lastCheckAt is null when the database check did not succeed.
 */
export interface ManagementHealthSummary {
  status: ManagementOverallStatus;
  reason: string;
  healthy: number;
  degraded: number;
  failed: number;
  unknown: number;
  paused: number;
  failedJobs: number | null;
  pendingJobs: number | null;
  lastCheckAt: string | null;
  checksFresh: boolean;
}

/** Human review. oldestMs is null when the queue is empty or the age was not stored. */
export interface ManagementReviewQueue {
  waiting: number;
  oldestMs: number | null;
}

/**
 * One operational incident. id is null when it has not been stored yet.
 * Acknowledging does not resolve it.
 */
export interface ManagementIncident {
  id: number | null;
  service: ManagementProcessCode | string;
  severity: ManagementIncidentSeverity;
  status: ManagementIncidentStatus;
  startedAt: string;
  lastSeenAt: string;
  resolvedAt: string | null;
  affectedJobs: number | null;
  summary: string;
  recorded: boolean;
}

/** One infrastructure reading. status is null when the row is a gauge rather than a verdict. */
export interface ManagementInfra {
  label: string;
  status: string | null;
  text: string;
  detail: string | null;
  at: string | null;
}

/** A failure mark on a health chart. */
export interface ManagementHealthMarker {
  at: string;
  label: string;
}

/**
 * One health chart. points use null for a bucket with no measurements.
 * previous aligns by index with points. Percentiles are null below 20 measurements.
 */
export interface ManagementHealthSeries {
  service: string;
  metric: ManagementHealthMetric | string;
  range: ManagementHealthRange | string;
  unit: ManagementMetricUnit;
  bucket: ManagementBucket;
  points: ManagementPoint[];
  previous: ManagementPoint[];
  current: number | null;
  previousTotal: number | null;
  change: number | null;
  p50: number | null;
  p95: number | null;
  p99: number | null;
  percentileSample: number | null;
  note: string | null;
  incidents: ManagementHealthMarker[];
}

/** One block of recent status. durationSeconds is null when the block was not monitored. */
export interface ManagementAvailabilityInterval {
  start: string;
  end: string;
  status: ManagementAvailabilityStatus;
  reason: string | null;
  durationSeconds: number | null;
}

/** Availability over monitored time. Unmonitored time is gapSeconds and is not uptime. */
export interface ManagementAvailability {
  service: string;
  availability: number | null;
  monitoredSeconds: number | null;
  gapSeconds: number | null;
  note: string | null;
  intervals: ManagementAvailabilityInterval[];
}

/** Status history for monitored services and an explicit gap for the rest. */
export interface ManagementAvailabilityReport {
  asOf: string;
  rangeLabel: string;
  services: ManagementAvailability[];
}

/** One recorded job. attempts and traceId are null when they are not stored. */
export interface ManagementJob {
  id: string;
  status: string;
  startedAt: string | null;
  finishedAt: string | null;
  durationMs: number | null;
  attempts: number | null;
  error: string | null;
  traceId: string | null;
}

/** Technical detail for one service. upstream and downstream are process codes. */
export interface ManagementServiceDetail {
  code: string;
  version: string | null;
  configuration: string | null;
  upstream: string[];
  downstream: string[];
  jobs: ManagementJob[];
  jobsNote: string | null;
}

/** Confirmation for a health check. confirm must be CHECK. */
export interface ManagementHealthConfirmRequest {
  confirm: string;
}

/** Confirmation for a retry. confirm must be RETRY. */
export interface ManagementHealthRetryRequest {
  confirm: string;
  jobId: string | null;
}

/** Confirmation for an incident status change. confirm must be UPDATE. */
export interface ManagementIncidentUpdateRequest {
  confirm: string;
  status: ManagementIncidentStatus;
}

/** Result of a health action. */
export interface ManagementHealthActionResult {
  outcome: string;
  message: string;
  jobId: string | null;
}

/**
 * System health. processes are in ManagementProcessCode order.
 */
export interface ManagementHealth {
  asOf: string;
  processes: ManagementProcess[];
  summary: ManagementHealthSummary;
  review: ManagementReviewQueue;
  incidents: ManagementIncident[];
  infrastructure: ManagementInfra[];
}
