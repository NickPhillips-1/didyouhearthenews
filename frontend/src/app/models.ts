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

export interface Story {
  id: number;
  title: string;
  summary: string | null;
  origin: string;
  createdAt: string;
  distribution: BiasDistribution;
  articles: Article[];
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
   */
  storyId: number | null;
  /** True when the headline is still on the review queue and must not open a briefing. */
  awaitingReview: boolean;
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
