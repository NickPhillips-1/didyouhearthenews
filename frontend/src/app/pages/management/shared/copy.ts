import {
  ManagementActivityCategory,
  ManagementActivityItem,
  ManagementActivityType,
  ManagementArticleState,
  ManagementAttentionCode,
  ManagementBaselineMethod,
  ManagementBaselineMethodology,
  ManagementBaselineVersion,
  ManagementBatchStatus,
  ManagementBlockedReason,
  ManagementBucket,
  ManagementChangeKind,
  ManagementChangeOrigin,
  ManagementCoverageBasis,
  ManagementCoverageFilter,
  ManagementCoverageGap,
  ManagementCoverageMetric,
  ManagementCoverageRange,
  ManagementCoverageBase,
  ManagementCoverageSourceSort,
  ManagementCoverageState,
  ManagementCoverageView,
  ManagementDataset,
  ManagementDecisionKind,
  ManagementDirection,
  ManagementEvaluationAnswer,
  ManagementEvidence,
  ManagementEvidenceReason,
  ManagementEvidenceSource,
  ManagementFactor,
  ManagementFactorCode,
  ManagementGroupingReason,
  ManagementImpactStatus,
  ManagementLean,
  ManagementLeanSource,
  ManagementMetricCategory,
  ManagementMetricCode,
  ManagementMetricUnit,
  ManagementMonitorStatus,
  ManagementOverviewMetric,
  ManagementOverviewRange,
  ManagementProcessCode,
  ManagementAvailabilityStatus,
  ManagementHealthMetric,
  ManagementHealthRange,
  ManagementIncidentSeverity,
  ManagementIncidentStatus,
  ManagementOverallStatus,
  ManagementProcessStatus,
  ManagementRange,
  ManagementReviewAnswer,
  ManagementReviewCategory,
  ManagementReviewPriority,
  ManagementReviewOutcome,
  ManagementReviewReason,
  ManagementReviewSideKind,
  ManagementRunStatus,
  ManagementSamplingMethod,
  ManagementSeverity,
  ManagementSizeBinCode,
  ManagementSourceApproval,
  ManagementSourceHealth,
  ManagementSourceHistoryMetric,
  ManagementSourceHistoryRange,
  ManagementSourceTab,
  ManagementStoryDevelopmentGap,
  ManagementStoryDevelopmentMetric,
  ManagementStoryDevelopmentRange,
  ManagementStoryFilter,
  ManagementStoryOrigin,
  ManagementStorySort,
  ManagementStoryStatus,
  ManagementSuggestionKind,
  ManagementTarget,
  ManagementUnavailableReason,
} from '../../../models';
import type { ManagementCoverageQuery, ManagementSourceQuery } from '../../../story-api.service';
import { formatSpan, longDate } from './format';
import { isAre, joinList, nounFor, pluralize, wasWere } from './plural';

/**
 * Every word Management shows for a code the API sends. Each map is typed over the union in
 * models.ts, so a missing value fails the build; copy.spec.ts also reads models.ts and fails when a
 * union or a value has no entry in ENUM_LABELS.
 */

/** Restrained status colors. The label still names the state. */
export type Tone = 'ok' | 'info' | 'warn' | 'bad' | 'muted' | 'busy';

export type ManagementLiveState = 'connecting' | 'live' | 'reconnecting' | 'offline' | 'paused';

export const LIVE_STATE_LABELS: Record<ManagementLiveState, string> = {
  connecting: 'Connecting',
  live: 'Live',
  reconnecting: 'Trying to reconnect',
  offline: 'Offline',
  paused: 'Paused',
};

export const LIVE_STATE_TONE: Record<ManagementLiveState, Tone> = {
  connecting: 'busy',
  live: 'ok',
  reconnecting: 'warn',
  offline: 'bad',
  paused: 'muted',
};

export const PAUSE_NOTE = 'Pausing only stops this page from updating. Article collection and publishing keep running.';
export const PAUSED_NOTE = 'Updates are paused on this page. Article collection and publishing keep running.';
export const READ_ONLY_TITLE = 'Read-only mode';
export const READ_ONLY_NOTE = 'You can look around, but changes to the website are turned off.';
export const MORE_REVIEWS_NEEDED = 'More reviews are needed before we can measure accuracy.';
export const REVIEW_ARTICLES = 'Review articles';
export const COVERAGE_UPDATES = 'Political coverage updates whenever a story changes.';
export const NOTHING_NEEDS_ATTENTION = 'Everything is working normally.';

// Political coverage ---------------------------------------------------------------------------

export const LEAN_LABELS: Record<ManagementLean, string> = {
  LEFT: 'Left',
  LEAN_LEFT: 'Lean left',
  CENTER: 'Center',
  LEAN_RIGHT: 'Lean right',
  RIGHT: 'Right',
};

export const UNRATED = 'Unrated';

export function leanLabel(lean: ManagementLean | null | undefined): string {
  return lean ? LEAN_LABELS[lean] : UNRATED;
}

export const LEAN_SOURCE_LABELS: Record<ManagementLeanSource, string> = {
  CATALOG: 'Demo catalog',
  PROPOSAL: 'Suggested label (not a measurement)',
};

export const NO_RATINGS_MESSAGE = 'No political ratings are available for these news sources yet.';
export const ONE_RATED_SOURCE_MESSAGE =
  'Only one rated news source is covering this story. More sources are needed to compare perspectives.';
export const ONE_RATED_SOURCE_SITE_MESSAGE =
  'Only one rated news source has articles on the website. More sources are needed to compare perspectives.';

export const COVERAGE_STATE_LABELS: Record<ManagementCoverageState, string> = {
  NO_RATINGS: NO_RATINGS_MESSAGE,
  ONE_RATED_SOURCE: ONE_RATED_SOURCE_MESSAGE,
  COMPARABLE: 'Two or more rated news sources, so perspectives can be compared.',
};

export const COVERAGE_VIEW_LABELS: Record<ManagementCoverageView, string> = {
  by_article: 'By article',
  by_source: 'By unique news source',
  by_story: 'By story',
};

export const COVERAGE_VIEW_EXPLANATIONS: Record<ManagementCoverageView, string> = {
  by_article: 'Each article counts once, using its news source’s rating.',
  by_source: 'Each news source counts once, however many articles it published.',
  by_story: 'Each story counts equally, after its own article mix is calculated.',
};

export const COVERAGE_BASE_LABELS: Record<ManagementCoverageBase, string> = {
  rated: 'Rated sources',
  all: 'All articles',
};

export const COVERAGE_FILTER_LABELS: Record<ManagementCoverageFilter, string> = {
  all: 'All stories',
  no_ratings: 'No rated sources',
  one_rated_source: 'One rated news source',
  comparable: 'Two or more rated news sources',
  has_unrated: 'Has unrated sources',
  one_category: 'One political category',
  two_categories: 'Two political categories',
  three_categories: 'Three political categories',
  multiple_categories: 'Multiple political categories',
  high_concentration: 'High source concentration',
  front_page: 'Front page',
};

export const COVERAGE_GAP_LABELS: Record<ManagementCoverageGap, string> = {
  no_ratings: 'No rated sources',
  one_category: 'One political category',
  two_categories: 'Two political categories',
  three_categories: 'Three political categories',
  has_unrated: 'Has unrated sources',
  high_concentration: 'High source concentration',
};

export const COVERAGE_METRIC_LABELS: Record<ManagementCoverageMetric, string> = {
  distribution: 'Political coverage',
  volume: 'Article volume',
  sources: 'Unique news sources',
  completeness: 'Rating completeness',
};

export const COVERAGE_RANGE_LABELS: Record<ManagementCoverageRange, string> = {
  '1d': '1D',
  '1w': '1W',
  '1m': '1M',
  '3m': '3M',
  '1y': '1Y',
  all: 'All',
};

export const COVERAGE_BASIS_LABELS: Record<ManagementCoverageBasis, string> = {
  recorded: 'As recorded',
  current_ratings: "Today's ratings",
};

export const COVERAGE_SOURCE_SORT_LABELS: Record<ManagementCoverageSourceSort, string> = {
  articles: 'Articles',
  name: 'News source',
  lean: 'Political category',
  stories: 'Stories',
};

export const COVERAGE_SORT_LABELS: Record<NonNullable<ManagementCoverageQuery['sort']>, string> = {
  updated: 'Last updated',
  articles: 'Articles',
  sources: 'News sources',
  unrated: 'Unrated articles',
  headline: 'Headline',
  rated: 'Rated articles',
  categories: 'Political categories',
};

// Monitoring -----------------------------------------------------------------------------------

export const MONITOR_STATUS_LABELS: Record<ManagementMonitorStatus, string> = {
  NORMAL: 'Working normally',
  WORTH_CHECKING: 'Worth checking',
  NEEDS_ATTENTION: 'Needs attention',
  MORE_DATA_NEEDED: 'More data needed',
  NOT_AVAILABLE: 'Not available yet',
};

export const MONITOR_STATUS_TONE: Record<ManagementMonitorStatus, Tone> = {
  NORMAL: 'ok',
  WORTH_CHECKING: 'warn',
  NEEDS_ATTENTION: 'bad',
  MORE_DATA_NEEDED: 'muted',
  NOT_AVAILABLE: 'muted',
};

export const METRIC_CATEGORY_LABELS: Record<ManagementMetricCategory, string> = {
  INCOMING: 'Changes in incoming news',
  GROUPING: 'Changes in how articles are grouped',
  ACCURACY: 'Confirmed changes in accuracy',
  INFRASTRUCTURE: 'Collection and system problems',
};

export const METRIC_CATEGORY_EXPLANATIONS: Record<ManagementMetricCategory, string> = {
  INCOMING: 'What the news sources are sending. A change here is about the news, not the algorithm.',
  GROUPING: 'How the algorithm is grouping articles. A change here is not proof that accuracy changed.',
  ACCURACY: 'Measured only from your reviews.',
  INFRASTRUCTURE: 'Failures in collecting or processing articles.',
};

export const METRIC_UNIT_LABELS: Record<ManagementMetricUnit, string> = {
  COUNT: 'Count',
  RATIO: 'Share',
  ARTICLES: 'Articles',
  MILLISECONDS: 'Time',
  WORDS: 'Words',
  SCORE: 'Score',
};

export interface MetricCopy {
  /** Plain name. */
  label: string;
  /** One plain sentence: what it shows. */
  explanation: string;
  /** The precise definition from docs/management.md, for technical details. */
  definition: string;
}

export const METRIC_COPY: Record<ManagementMetricCode, MetricCopy> = {
  articles_collected: {
    label: 'Articles collected',
    explanation: 'How many articles arrived from news sources.',
    definition: 'Rows in ingest.dim_article, counted by inserted_at.',
  },
  headline_words: {
    label: 'Headline length',
    explanation: 'Average number of words in a headline. We use it in place of article length.',
    definition: 'Mean words per collected headline. Stand-in for article length.',
  },
  article_length: {
    label: 'Article length',
    explanation: "Not available. We don't store article text.",
    definition: 'Not available: the text is not collected.',
  },
  source_mix_change: {
    label: 'Change in news source mix',
    explanation: 'How different the mix of news sources is from usual. 0 is the same mix, 1 is completely different.',
    definition:
      'Total variation distance between the news source shares in the window and in the baseline: 0 is the same mix, 1 is no overlap.',
  },
  top_source_share: {
    label: 'Largest news source',
    explanation: 'Share of articles that came from the busiest news source.',
    definition: 'Largest single news source share of collected articles.',
  },
  active_sources: {
    label: 'News sources sending articles',
    explanation: 'How many news sources sent at least one article.',
    definition: 'News sources with at least one article in the bucket.',
  },
  topic_mix: {
    label: 'Topics',
    explanation: "Not available. Topics aren't assigned on the server.",
    definition: 'Not available: the server assigns no topics (home page desks are matched in the browser).',
  },
  vocabulary_change: {
    label: 'New words in headlines',
    explanation: 'Share of headline words that did not appear in the comparison period. We use it in place of topic changes.',
    definition:
      "Share of content tokens in the window's headlines that never appear in the baseline. Stand-in for topic and embedding change.",
  },
  embedding_distribution: {
    label: 'Text fingerprints',
    explanation: "Not available. The grouping method doesn't use a learned model.",
    definition:
      'Not available: hashing-v1 is a fixed word hash, not a learned model, so it has no distribution of its own.',
  },
  missing_headlines: {
    label: 'Articles without a usable headline',
    explanation: 'Share of collected items that arrived without a headline.',
    definition: '(REJECT observations + collected rows whose headline is now empty) / items seen by collection.',
  },
  missing_content: {
    label: 'Article text',
    explanation: "Not available. We don't collect article text.",
    definition: 'Not available: the text is not collected.',
  },
  missing_photos: {
    label: 'Articles without a photo',
    explanation: 'Share of collected articles that arrived without a photo.',
    definition: 'Collected rows with no image_url / collected.',
  },
  duplicate_articles: {
    label: 'Repeated headlines',
    explanation: 'Share of grouping decisions that found the same headline already in the story.',
    definition: 'DEDUPE / decisions.',
  },
  articles_per_source: {
    label: 'Articles per news source',
    explanation: 'Average number of articles from each news source that sent any.',
    definition: 'Collected / active news sources in the bucket.',
  },
  average_story_size: {
    label: 'Average articles per story',
    explanation: 'How many articles a new story gathers in its first two days, on average.',
    definition:
      'Over groups opened by CREATE in the bucket: 1 + ASSIGN and DEDUPE joins into that event within 48 hours, averaged.',
  },
  median_story_size: {
    label: 'Typical articles per story',
    explanation: 'The middle story size: half of new stories are smaller, half are larger.',
    definition: 'Median over groups opened by CREATE in the bucket of 1 + joins within 48 hours.',
  },
  single_article_share: {
    label: 'Stories with only one article',
    explanation: 'Share of new stories that no other article joined.',
    definition:
      'Of groups opened by CREATE in the bucket, the share with no ASSIGN or DEDUPE into that event within 48 hours. A bucket is final 48 hours after it ends.',
  },
  multi_source_share: {
    label: 'Stories with more than one news source',
    explanation: 'Share of new stories covered by at least two different news sources.',
    definition: 'Over groups opened by CREATE in the bucket: more than one publisher_code among the core and its 48-hour joins.',
  },
  largest_story: {
    label: 'Largest story',
    explanation: 'The most articles any new story gathered.',
    definition: 'Maximum over groups opened by CREATE in the bucket of 1 + joins within 48 hours.',
  },
  similarity_within: {
    label: 'Word overlap inside stories',
    explanation: 'How much the words of an added article overlap with its story. This is not accuracy.',
    definition: 'Mean hashing-v1 cosine of ASSIGN decisions (fact_trace rank 0). From V11 onward.',
  },
  similarity_between: {
    label: 'Word overlap with the nearest other story',
    explanation: 'How much a new story overlaps with the closest story it was kept apart from. This is not accuracy.',
    definition: 'Mean cosine of the best candidate not chosen on CREATE decisions (fact_trace rank 1, chosen = FALSE). From V11 onward.',
  },
  joined_existing: {
    label: 'Articles added to existing stories',
    explanation: 'How many new articles joined a story that already existed.',
    definition: 'ASSIGN + DEDUPE decisions.',
  },
  started_new: {
    label: 'Articles that started a new story',
    explanation: 'How many new articles became the first article of a story.',
    definition: 'CREATE decisions.',
  },
  held_for_review_share: {
    label: 'Articles held for review',
    explanation: 'Share of new articles the algorithm would not place on its own.',
    definition: 'REVIEW / all decisions.',
  },
  moved_between: {
    label: 'Articles you moved',
    explanation: 'How many articles an administrator moved to another story.',
    definition: 'Administrator moves (REASSIGN, Management MOVE_ARTICLE).',
  },
  decision_confidence: {
    label: 'Decision confidence',
    explanation: 'Not available. The grouping method makes yes-or-no decisions, so it has no confidence score.',
    definition:
      'Not available. The engine makes yes or no decisions; dim_event.confidence is the constant 1. borderline_share and held_for_review_share are the real substitutes.',
  },
  borderline_share: {
    label: 'Close calls',
    explanation: 'Share of automatic additions that only just passed the rule.',
    definition: 'ASSIGN decisions with object score in [0.8, 0.9) and not identical / all ASSIGN.',
  },
  possible_incorrect_merges: {
    label: 'Possible wrong groupings',
    explanation: 'Close-call additions nobody has confirmed yet.',
    definition: 'Borderline automatic members not yet confirmed by a review.',
  },
  possible_missed_matches: {
    label: 'Possible missed matches',
    explanation: 'Pairs of stories that look alike and may cover the same event.',
    definition:
      "Pairs of groups opened within 48 hours whose cores pass the engine's own hold rule (a shared object token and at least two shared content tokens), not yet answered different.",
  },
  processing_failures: {
    label: "Articles that couldn't be processed",
    explanation: 'Share of new articles the grouping step could not read.',
    definition:
      '(UNPUBLISHABLE + all-zero vectors) / articles seen. This is the embedding generation failure threshold: hashing-v1 runs locally and cannot otherwise fail.',
  },
  decision_time: {
    label: 'Time to decide',
    explanation: 'How long the algorithm takes to place one article.',
    definition: 'Mean elapsed_ms of fact_trace rank 0. From V11 onward.',
  },
  precision: {
    label: 'Correctly grouped articles',
    explanation: 'How often articles grouped together actually belong together.',
    definition:
      'Pairwise precision = T_grouped / Σ_d N_grouped, from representative pairs answered same or different. T_s = Σ_d N·y/n for stratum s and day d.',
  },
  recall: {
    label: 'Articles found together',
    explanation: 'How often articles covering the same event were placed together.',
    definition:
      'Pairwise recall = T_grouped / (T_grouped + T_separated). Pairs the engine never scored are assumed to be different events.',
  },
  f1: {
    label: 'Overall accuracy',
    explanation: 'One number that balances the two measures above.',
    definition: 'F1 = 2PR / (P + R).',
  },
  incorrect_merges: {
    label: 'Wrongly grouped',
    explanation: 'How often articles placed together actually cover different events.',
    definition: 'Grouped pairs answered different: an observed count and an estimated rate.',
  },
  incorrect_splits: {
    label: 'Missed matches',
    explanation: 'How often articles covering the same event were separated.',
    definition: 'Separated pairs answered same: an observed count and an estimated rate. Missed matches = 1 − recall.',
  },
  stories_corrected: {
    label: 'Stories I corrected',
    explanation: 'How many reviewed stories needed a correction.',
    definition:
      'Distinct stories that received at least one grouping correction in the window, divided by distinct stories that received any administrator review verdict in the window. There is no rate when no story was reviewed. Total correction actions are counted separately.',
  },
  collection_failures: {
    label: 'Failed collection tasks',
    explanation: 'How many times collecting from a news source failed.',
    definition: 'Collection runs in ingest.fact_ingestion_run that finished as failed.',
  },
  grouping_lag: {
    label: 'Wait before grouping',
    explanation: 'How long the oldest new article has waited to be placed in a story.',
    definition: 'Age of the oldest collected article without a grouping decision (ClusterWatchService lag).',
  },
};

/** What a metric's sample counts, singular: "based on 42 decisions". */
export const METRIC_SAMPLE_NOUN: Record<ManagementMetricCode, string> = {
  articles_collected: 'article',
  headline_words: 'headline',
  article_length: 'article',
  source_mix_change: 'article',
  top_source_share: 'article',
  active_sources: 'news source',
  topic_mix: 'article',
  vocabulary_change: 'word',
  embedding_distribution: 'article',
  missing_headlines: 'item',
  missing_content: 'article',
  missing_photos: 'article',
  duplicate_articles: 'decision',
  articles_per_source: 'news source',
  average_story_size: 'story',
  median_story_size: 'story',
  single_article_share: 'story',
  multi_source_share: 'story',
  largest_story: 'story',
  similarity_within: 'decision',
  similarity_between: 'decision',
  joined_existing: 'decision',
  started_new: 'decision',
  held_for_review_share: 'decision',
  moved_between: 'move',
  decision_confidence: 'decision',
  borderline_share: 'decision',
  possible_incorrect_merges: 'article',
  possible_missed_matches: 'pair',
  processing_failures: 'article',
  decision_time: 'decision',
  precision: 'review',
  recall: 'review',
  f1: 'review',
  incorrect_merges: 'review',
  incorrect_splits: 'review',
  stories_corrected: 'reviewed story',
  collection_failures: 'collection task',
  grouping_lag: 'article',
};

export const UNAVAILABLE_REASON_LABELS: Record<ManagementUnavailableReason, string> = {
  NOT_COLLECTED: "We don't collect this.",
  NO_TOPICS: "Topics aren't assigned on the server.",
  HASHING_EMBEDDER: "The grouping method doesn't use a learned model.",
  NO_CONFIDENCE: 'The grouping method makes yes-or-no decisions.',
  NO_HISTORY: 'There is no history for this yet.',
  NOT_ENOUGH_DATA: 'More data needed.',
};

export const DIRECTION_LABELS: Record<ManagementDirection, string> = {
  UP: 'Up',
  DOWN: 'Down',
  FLAT: 'No change',
};

export const RANGE_LABELS: Record<ManagementRange, string> = {
  '24h': 'Last 24 hours',
  '7d': 'Last 7 days',
  '30d': 'Last 30 days',
  '90d': 'Last 90 days',
  all: 'All',
  custom: 'Custom range',
};

export const BASELINE_METHOD_LABELS: Record<ManagementBaselineMethod, string> = {
  ROLLING: 'Rolling baseline',
  PREVIOUS: 'Previous period',
  VERSION: 'Previous algorithm version',
  BENCHMARK: 'Fixed test set',
};

export const BASELINE_METHODOLOGY_LABELS: Record<ManagementBaselineMethodology, string> = {
  ROLLING_WINDOW: 'Pooled stored measurements',
  PREVIOUS_PERIOD: 'The previous period of the same length',
  VERSION_WINDOW: 'The previous algorithm version',
  FROZEN_BENCHMARK: 'The fixed test set',
};

export const BASELINE_VERSION_LABELS: Record<ManagementBaselineVersion, string> = {
  ONE: 'One algorithm version',
  MIXED: 'More than one algorithm version',
  NONE: 'No algorithm version recorded',
};

export const SIZE_BIN_LABELS: Record<ManagementSizeBinCode, string> = {
  ONE: '1',
  TWO_TO_THREE: '2–3',
  FOUR_TO_FIVE: '4–5',
  SIX_TO_TEN: '6–10',
  ELEVEN_TO_TWENTY: '11–20',
  TWENTY_ONE_PLUS: '21+',
};

export const NOT_ENOUGH_REVIEWED = 'Not enough reviewed data.';

export const OVERVIEW_RANGE_LABELS: Record<ManagementOverviewRange, string> = {
  '24h': '1D',
  '7d': '1W',
  '30d': '1M',
  '90d': '3M',
  '365d': '1Y',
  all: 'ALL',
};

export const OVERVIEW_METRIC_LABELS: Record<ManagementOverviewMetric, string> = {
  published_stories: 'Published stories',
  published_articles: 'Published articles',
  active_news_sources: 'Active news sources',
  articles_collected: 'Articles collected',
  political_coverage: 'Political coverage',
};

export const OVERVIEW_DRIFT_LABELS: Record<ManagementMonitorStatus, string> = {
  NORMAL: 'Stable',
  WORTH_CHECKING: 'Needs attention',
  NEEDS_ATTENTION: 'Significant drift',
  MORE_DATA_NEEDED: 'Not enough data',
  NOT_AVAILABLE: 'Not enough data',
};

export const PIPELINE_STAGE_LABELS: Record<ManagementProcessCode | 'REVIEW', string> = {
  COLLECTION: 'Collecting articles',
  PROCESSING: 'Reading headlines',
  EMBEDDING: 'Fingerprinting headlines',
  GROUPING: 'Grouping related articles',
  COVERAGE: 'Checking political coverage',
  PUBLISHING: 'Publishing stories',
  LIVE_UPDATES: 'Live updates',
  DATABASE: 'Database',
  REVIEW: 'Waiting for review',
};

export const CHECKING_HEALTH = 'Checking whether the news engine is working.';

export const BUCKET_LABELS: Record<ManagementBucket, string> = {
  HOUR: 'Hourly',
  DAY: 'Daily',
};

export const DATASET_LABELS: Record<ManagementDataset, string> = {
  ROLLING: 'Recent articles',
  BENCHMARK: 'Fixed test set',
};

export const DATASET_EXPLANATIONS: Record<ManagementDataset, string> = {
  ROLLING: 'Your answers from the selected period. This is how the algorithm is doing now.',
  BENCHMARK: 'The same set of answered pairs every time, so versions can be compared fairly.',
};

export const FACTOR_SENTENCES: Record<ManagementFactorCode, (factor: ManagementFactor) => string> = {
  VOLUME_CHANGED: (factor) => {
    const count = factor.count;
    if (typeof count !== 'number' || !Number.isFinite(count) || count === 0) {
      return 'Article volume changed.';
    }
    return `Article volume ${count > 0 ? 'rose' : 'fell'} by ${Math.abs(Math.round(count))}%.`;
  },
  SOURCE_MIX_CHANGED: () => 'The mix of news sources changed.',
  SOURCE_STOPPED: (factor) => `${factor.subject ?? 'A news source'} stopped sending articles.`,
  SOURCE_STARTED: (factor) => `${factor.subject ?? 'A news source'} started sending articles.`,
  COLLECTION_FAILURES: (factor) =>
    typeof factor.count === 'number' && Number.isFinite(factor.count)
      ? `${pluralize(factor.count, 'collection task')} failed.`
      : 'Some collection tasks failed.',
  VERSION_CHANGED: (factor) => {
    const date = longDate(factor.at);
    return date ? `The grouping algorithm changed on ${date}.` : 'The grouping algorithm changed.';
  },
  VOCABULARY_CHANGED: () => 'Headlines use many new words.',
  FEWER_REVIEWS: () => 'There were fewer reviews than usual.',
};

// Overview: needs your attention ---------------------------------------------------------------

export interface AttentionCopy {
  /** The kind of issue, as listed on Overview. */
  title: string;
  /** What happened, with the count. */
  what: (count: number) => string;
  /** Why it matters. */
  why: string;
  /** The button that opens the page to act on it. */
  action: string;
}

export const ATTENTION_COPY: Record<ManagementAttentionCode, AttentionCopy> = {
  POSSIBLE_WRONG_GROUPING: {
    title: 'Articles that may have been grouped incorrectly',
    what: (n) => `${pluralize(n, 'article')} may have been grouped incorrectly.`,
    why: 'Readers may see an article in a story it does not belong to.',
    action: 'Check these articles',
  },
  SIMILAR_STORIES: {
    title: 'Similar stories that may need to be combined',
    what: (n) => `${pluralize(n, 'pair of similar stories', 'pairs of similar stories')} may need to be combined.`,
    why: 'Readers may see the same event split across two stories.',
    action: 'Compare the stories',
  },
  ARTICLES_WAITING: {
    title: 'Articles waiting for review',
    what: (n) => `${pluralize(n, 'article')} ${isAre(n)} waiting for review.`,
    why: "They aren't added to a story on the website until you decide.",
    action: 'Review articles',
  },
  SOURCES_WAITING_FOR_APPROVAL: {
    title: 'News sources waiting for approval',
    what: (n) => `${pluralize(n, 'news source')} ${isAre(n)} waiting for approval.`,
    why: "Their articles are collected but can't appear on the website.",
    action: 'See these news sources',
  },
  UNRATED_SOURCES: {
    title: 'News sources without political ratings',
    what: (n) => `${pluralize(n, 'news source')} ${n === 1 ? "doesn't" : "don't"} have a political rating.`,
    why: 'Their articles are left out of political coverage.',
    action: 'See unrated news sources',
  },
  DUPLICATE_SOURCES: {
    title: 'Duplicate news sources',
    what: (n) => `${pluralize(n, 'news source')} may be listed more than once.`,
    why: 'Counts for one publication may be split across two entries.',
    action: 'Compare them',
  },
  COLLECTION_FAILING: {
    title: 'Failed article collection',
    what: (n) => `Article collection is failing for ${pluralize(n, 'news source')}.`,
    why: "New articles from them aren't arriving.",
    action: 'Check system health',
  },
  GROUPING_FAILING: {
    title: 'Failed grouping tasks',
    what: (n) => (n > 0 ? `Article grouping failed ${pluralize(n, 'time')}.` : 'Article grouping failed.'),
    why: "New articles aren't being added to stories.",
    action: 'Check system health',
  },
  GROUPING_DELAYED: {
    title: 'Article grouping is behind',
    what: (n) =>
      n > 0
        ? `Article grouping is behind. ${pluralize(n, 'article')} ${isAre(n)} waiting to be grouped.`
        : 'Article grouping is behind.',
    why: 'New articles take longer to appear in stories.',
    action: 'Check system health',
  },
  PERFORMANCE_CHANGE: {
    title: 'Unexpected changes in algorithm performance',
    what: (n) => `${pluralize(n, 'unexpected change')} in algorithm performance ${n === 1 ? 'needs' : 'need'} a look.`,
    why: 'The way articles are grouped may be changing.',
    action: 'See what changed',
  },
  PUBLISHING_FAILING: {
    title: 'Publishing failed',
    what: () => 'Publishing stories to the website failed.',
    why: 'New stories may not appear on the website.',
    action: 'Check system health',
  },
};

export const SEVERITY_LABELS: Record<ManagementSeverity, string> = {
  INFO: 'For your information',
  WARNING: 'Worth a look',
  CRITICAL: 'Needs attention now',
};

export const SEVERITY_TONE: Record<ManagementSeverity, Tone> = {
  INFO: 'info',
  WARNING: 'warn',
  CRITICAL: 'bad',
};

export const TARGET_LABELS: Record<ManagementTarget, string> = {
  STORIES: 'Stories',
  NEEDS_REVIEW: 'Needs review',
  POLITICAL_COVERAGE: 'Political coverage',
  NEWS_SOURCES: 'News sources',
  ALGORITHM_PERFORMANCE: 'Algorithm performance',
  SYSTEM_HEALTH: 'System health',
  RECENT_ACTIVITY: 'Recent activity',
};

export const TARGET_ROUTES: Record<ManagementTarget, string> = {
  STORIES: '/management/stories',
  NEEDS_REVIEW: '/management/needs-review',
  POLITICAL_COVERAGE: '/management/political-coverage',
  NEWS_SOURCES: '/management/news-sources',
  ALGORITHM_PERFORMANCE: '/management/algorithm-performance',
  SYSTEM_HEALTH: '/management/system-health',
  RECENT_ACTIVITY: '/management/recent-activity',
};

/** The query parameter a target page reads its filter from. */
export const TARGET_FILTER_PARAM: Record<ManagementTarget, string | null> = {
  STORIES: 'filter',
  NEEDS_REVIEW: 'category',
  POLITICAL_COVERAGE: 'filter',
  NEWS_SOURCES: 'tab',
  ALGORITHM_PERFORMANCE: 'tab',
  SYSTEM_HEALTH: null,
  RECENT_ACTIVITY: 'category',
};

/** Query parameters for a target filter. Accepts a bare value or "key=value&key=value". */
export function targetQuery(target: ManagementTarget, filter: string | null | undefined): Record<string, string> {
  if (!filter) {
    return {};
  }
  if (filter.includes('=')) {
    const params: Record<string, string> = {};
    for (const [key, value] of new URLSearchParams(filter)) {
      params[key] = value;
    }
    return params;
  }
  const param = TARGET_FILTER_PARAM[target];
  return param ? { [param]: filter } : {};
}

// Stories --------------------------------------------------------------------------------------

export const STORY_STATUS_LABELS: Record<ManagementStoryStatus, string> = {
  PUBLISHED: 'Published',
  HIDDEN: 'Hidden',
  NOT_PUBLISHED: 'Not on the website',
};

export const STORY_STATUS_TONE: Record<ManagementStoryStatus, Tone> = {
  PUBLISHED: 'ok',
  HIDDEN: 'muted',
  NOT_PUBLISHED: 'muted',
};

export const IMPACT_STATUS_LABELS: Record<ManagementImpactStatus, string> = {
  PUBLISHED: 'Published',
  HIDDEN: 'Hidden',
  NOT_PUBLISHED: 'Not on the website',
  REMOVED: 'Removed from the website',
};

export const STORY_ORIGIN_LABELS: Record<ManagementStoryOrigin, string> = {
  CLUSTERED: 'Grouped automatically',
  MANUAL: 'Added by link',
};

export const STORY_FILTER_LABELS: Record<ManagementStoryFilter, string> = {
  all: 'All stories',
  published: 'Published',
  front_page: 'On the front page',
  hidden: 'Hidden',
  not_published: 'Not on the website',
  waiting_for_review: 'Waiting for review',
  single_article: 'Single-article stories',
  multi_article: 'Multiple-article stories',
  multi_source: 'Multiple news sources',
  possible_mistakes: 'Potential grouping mistakes',
  recently_updated: 'Recently updated',
};

export const STORY_SORT_LABELS: Record<ManagementStorySort, string> = {
  updated: 'Last updated',
  created: 'Newest',
  articles: 'Most articles',
  sources: 'Most news sources',
  waiting: 'Most waiting',
};

export const ARTICLE_STATE_LABELS: Record<ManagementArticleState, string> = {
  GROUPED: 'In this story',
  WAITING: 'Waiting for review',
  REJECTED: 'Left out',
  NOT_PROCESSED: 'Not processed',
  PASTED: 'Added by link',
};

export const ARTICLE_STATE_TONE: Record<ManagementArticleState, Tone> = {
  GROUPED: 'ok',
  WAITING: 'warn',
  REJECTED: 'muted',
  NOT_PROCESSED: 'muted',
  PASTED: 'info',
};

export const DECISION_LABELS: Record<ManagementDecisionKind, string> = {
  CREATE: 'Started this story',
  ASSIGN: 'Added automatically',
  REVIEW: 'Held for review',
  DEDUPE: 'Repeated headline',
};

export const GROUPING_REASON_LABELS: Record<ManagementGroupingReason, string> = {
  STARTED_STORY: 'First article of this story',
  IDENTICAL_HEADLINE: 'Same headline as the story',
  SAME_SUBJECT_AND_ACTION: 'Same subject and the same action',
  SAME_SUBJECT: 'Same subject',
  DUPLICATE_COPY: 'Repeated headline, kept off the public page',
  HELD_DIFFERENT_SUBJECT: 'Held: the subject looked different',
  HELD_PLACE_CONFLICT: 'Held: it names a different place',
  HELD_PERSON_ONLY: "Held: only a person's name matched",
  HELD_DIFFERENT_ACTION: 'Held: a different action',
  APPROVED_BY_ADMIN: 'An administrator approved it',
  ADDED_BY_ADMIN: 'An administrator added it',
  MOVED_BY_ADMIN: 'An administrator moved it here',
  SEPARATED_BY_ADMIN: 'An administrator separated it',
  REJECTED_BY_ADMIN: 'An administrator left it out',
  PASTED: 'Added by link',
  NOT_PROCESSED: 'Not processed',
};

function namesOf(evidence: ManagementEvidence): string[] {
  return [...(evidence.sharedPeople ?? []), ...(evidence.sharedOrganizations ?? [])];
}

export const EVIDENCE_SENTENCES: Record<ManagementEvidenceReason, (evidence: ManagementEvidence) => string> = {
  SAME_EVENT: () => 'These articles describe the same event.',
  IDENTICAL_HEADLINES: () => 'They have the same headline.',
  SAME_PEOPLE_AND_ORGANIZATIONS: (evidence) => {
    const names = joinList(namesOf(evidence));
    return names
      ? `They mention the same people and organizations: ${names}.`
      : 'They mention the same people and organizations.';
  },
  SAME_PLACE: (evidence) => {
    const places = joinList(evidence.sharedPlaces ?? []);
    return places ? `They name the same place: ${places}.` : 'They name the same place.';
  },
  SAME_ACTION: (evidence) =>
    evidence.action
      ? `They describe the same decision or announcement (${evidence.action}).`
      : 'They describe the same decision or announcement.',
  PUBLISHED_CLOSE_TOGETHER: (evidence) => {
    const span = formatSpan(evidence.spanMinutes);
    return span ? `They were published within ${span} of each other.` : 'They were published around the same time.';
  },
  PASTED_TOGETHER: () => 'Someone added these links together.',
  SINGLE_ARTICLE: () => 'This story has one article.',
};

export const EVIDENCE_SOURCE_LABELS: Record<ManagementEvidenceSource, string> = {
  TRACE: 'Recorded when the decision was made',
  MEMBERSHIP: 'Recorded with the article',
  FEATURES: 'Worked out from the stored headline words',
  NONE: 'No grouping evidence recorded',
};

export const SUGGESTION_LABELS: Record<ManagementSuggestionKind, string> = {
  MAY_BELONG: 'May belong here',
  MAY_NOT_BELONG: 'May not belong here',
};

/** What a change did, for history and activity. */
export const CHANGE_HISTORY_LABELS: Record<ManagementChangeKind, string> = {
  ADD_ARTICLE: 'Added an article',
  REMOVE_ARTICLE: 'Removed an article',
  MOVE_ARTICLE: 'Moved an article',
  COMBINE_STORIES: 'Combined stories',
  SEPARATE_ARTICLES: 'Separated articles',
  EDIT_HEADLINE: 'Edited the headline',
  PUBLISH_STORY: 'Published the story',
  HIDE_STORY: 'Hid the story',
  APPROVE_ARTICLE: 'Approved an article',
  REJECT_ARTICLE: 'Left an article out',
  CONFIRM_ARTICLE: 'Confirmed an article belongs',
  MARK_DIFFERENT: 'Marked stories as different',
  NOT_SURE: 'Marked as not sure',
  SET_LEAN: 'Changed a political leaning',
  UNDO: 'Undid a change',
  RECALCULATE: 'Recalculated political coverage',
  RETRY: 'Retried grouping',
};

/** The action itself, for buttons and preview titles. */
export const CHANGE_ACTION_LABELS: Record<ManagementChangeKind, string> = {
  ADD_ARTICLE: 'Add an article',
  REMOVE_ARTICLE: 'Remove an article',
  MOVE_ARTICLE: 'Move an article',
  COMBINE_STORIES: 'Combine stories',
  SEPARATE_ARTICLES: 'Separate articles',
  EDIT_HEADLINE: 'Edit the headline',
  PUBLISH_STORY: 'Publish',
  HIDE_STORY: 'Hide',
  APPROVE_ARTICLE: 'Approve an article',
  REJECT_ARTICLE: 'Leave an article out',
  CONFIRM_ARTICLE: 'Confirm an article belongs',
  MARK_DIFFERENT: 'Mark stories as different',
  NOT_SURE: 'Mark as not sure',
  SET_LEAN: 'Change a political leaning',
  UNDO: 'Undo a change',
  RECALCULATE: 'Recalculate political coverage',
  RETRY: 'Retry grouping',
};

export const CHANGE_ORIGIN_LABELS: Record<ManagementChangeOrigin, string> = {
  STORY_PAGE: 'Stories',
  NEEDS_REVIEW: 'Needs review',
  NEWS_SOURCES: 'News sources',
};

export const BLOCKED_REASON_LABELS: Record<ManagementBlockedReason, string> = {
  READ_ONLY: 'Read-only mode is on.',
  MANUAL_STORY: "This story was added by link, so it isn't grouped automatically.",
  SOURCE_NOT_APPROVED: "This news source isn't approved yet.",
  NOT_PUBLISHED: "This story isn't on the website.",
  ALREADY_HIDDEN: 'This story is already hidden.',
  NOT_HIDDEN: 'This story is already published.',
  NOT_PROCESSED: "This article hasn't been processed for grouping.",
  SAME_STORY: "It's already in this story.",
  STORY_CHANGED: 'The story changed since you opened it. Review the new version.',
  NOT_IN_STORY: "That article isn't in this story.",
  ALREADY_IN_STORY: 'That article is already in this story.',
  EMPTY_HEADLINE: 'Enter a headline.',
  NO_ARTICLES_SELECTED: 'Choose at least one article.',
  NOT_REVERSIBLE: "This change can't be undone.",
};

// Needs review ---------------------------------------------------------------------------------

export const REVIEW_CATEGORY_LABELS: Record<ManagementReviewCategory, string> = {
  MAY_BELONG_TOGETHER: 'Articles that may belong together',
  MAY_BE_WRONG: 'Articles that may have been grouped incorrectly',
  POSSIBLE_DUPLICATES: 'Stories that may be duplicates',
  WAITING_FOR_APPROVAL: 'Articles waiting for approval',
  NEEDS_RATING: 'News sources that need a rating',
};

export const REVIEW_CATEGORY_EXPLANATIONS: Record<ManagementReviewCategory, string> = {
  MAY_BELONG_TOGETHER: "The algorithm found a possible story for this article but didn't decide on its own.",
  MAY_BE_WRONG: 'This article was added automatically, but it was a close call.',
  POSSIBLE_DUPLICATES: 'These stories look alike and were published close together.',
  WAITING_FOR_APPROVAL: "This article is grouped, but its news source isn't approved, so readers can't see it.",
  NEEDS_RATING: 'This news source has no political rating, so its articles are left out of political coverage.',
};

export const REVIEW_REASON_LABELS: Record<ManagementReviewReason, string> = {
  DIFFERENT_SUBJECT: 'The subjects look different',
  PLACE_CONFLICT: 'They name different places',
  PERSON_ONLY: "Only a person's name matches",
  DIFFERENT_ACTION: 'They describe different actions',
  BORDERLINE_MATCH: 'This was a close call',
  SAME_SUBJECT_DIFFERENT_ACTION: 'Same subject, different action',
  SIMILAR_HEADLINES: 'The headlines are very similar',
  NO_APPROVAL: "This news source isn't approved yet",
  NO_RATING: 'This news source has no political rating',
};

export const REVIEW_ANSWER_LABELS: Record<ManagementReviewAnswer, string> = {
  BELONG_TOGETHER: 'These belong together',
  DIFFERENT: 'These are different stories',
  APPROVE: 'Approve',
  REJECT: 'Reject',
  NOT_SURE: "I'm not sure",
};

export const REVIEW_LATER = 'Review later';

export const REVIEW_OUTCOME_LABELS: Record<ManagementReviewOutcome, string> = {
  APPLIED: 'Done. The website is updated.',
  RECORDED: 'Saved.',
  BLOCKED_READ_ONLY: "Read-only mode is on, so the website wasn't changed.",
  ALREADY_RESOLVED: 'Someone already answered this.',
};

export const REVIEW_SIDE_KIND_LABELS: Record<ManagementReviewSideKind, string> = {
  ARTICLE: 'Article',
  STORY: 'Story',
  SOURCE: 'News source',
};

export const SAMPLING_METHOD_LABELS: Record<ManagementSamplingMethod, string> = {
  RANDOM_GROUPED: 'Random pair from the same story',
  RANDOM_SEPARATED: 'Random pair from different stories',
  BORDERLINE: 'Close call',
  LOW_CONFIDENCE: 'Held for review',
  POSSIBLE_MISSED_MATCH: 'Possible missed match',
};

export const EVALUATION_QUESTION = 'Do these articles cover the same event?';

export const EVALUATION_ANSWER_LABELS: Record<ManagementEvaluationAnswer, string> = {
  SAME: 'Same event',
  DIFFERENT: 'Different events',
  NOT_SURE: 'Unsure',
  SKIP: 'Skip',
};

export const REVIEW_PRIORITY_LABELS: Record<ManagementReviewPriority, string> = {
  HIGH: 'High',
  MEDIUM: 'Medium',
  LOW: 'Low',
};

export const BATCH_STATUS_LABELS: Record<ManagementBatchStatus, string> = {
  READY: "Today's pairs are ready.",
  NOT_READY: "Today's pairs are being prepared.",
  NO_DATA: "There aren't enough grouped articles to review yet.",
};

// News sources ---------------------------------------------------------------------------------

export const SOURCE_APPROVAL_LABELS: Record<ManagementSourceApproval, string> = {
  APPROVED: 'Approved',
  WAITING: 'Waiting for approval',
  REJECTED: 'Rejected',
};

export const SOURCE_HEALTH_LABELS: Record<ManagementSourceHealth, string> = {
  HEALTHY: 'Healthy',
  DELAYED: 'Delayed',
  FAILING: 'Failing',
  PAUSED: 'Paused',
  NOT_CONFIGURED: 'Not configured',
  NOT_ENOUGH_DATA: 'Not enough data',
};

export const SOURCE_HEALTH_TONE: Record<ManagementSourceHealth, Tone> = {
  HEALTHY: 'ok',
  DELAYED: 'warn',
  FAILING: 'bad',
  PAUSED: 'muted',
  NOT_CONFIGURED: 'muted',
  NOT_ENOUGH_DATA: 'muted',
};

export const SOURCE_TAB_LABELS: Record<ManagementSourceTab, string> = {
  all: 'All sources',
  approved: 'Approved',
  collecting: 'Actively collecting',
  issues: 'Collection issues',
  waiting: 'Awaiting approval',
  unrated: 'Unrated',
  paused: 'Paused',
  disabled: 'Not collecting',
  rejected: 'Rejected',
};

export const SOURCE_SORT_LABELS: Record<NonNullable<ManagementSourceQuery['sort']>, string> = {
  name: 'Name',
  articles: 'Articles collected',
  published: 'Articles published',
  last_article: 'Last article received',
  last_success: 'Last successful collection',
  health: 'Collection health',
};

export const RUN_STATUS_LABELS: Record<ManagementRunStatus, string> = {
  SUCCEEDED: 'Completed',
  FAILED: 'Failed',
  RUNNING: 'Running',
};

export const RUN_STATUS_TONE: Record<ManagementRunStatus, Tone> = {
  SUCCEEDED: 'ok',
  FAILED: 'bad',
  RUNNING: 'busy',
};

// System health --------------------------------------------------------------------------------

export const PROCESS_LABELS: Record<ManagementProcessCode, string> = {
  COLLECTION: 'Article collection',
  PROCESSING: 'Article processing',
  EMBEDDING: 'Embedding generation',
  GROUPING: 'Article grouping',
  COVERAGE: 'Political coverage calculations',
  PUBLISHING: 'Publishing',
  LIVE_UPDATES: 'Real-time updates',
  DATABASE: 'Database connectivity',
};

export const PROCESS_EXPLANATIONS: Record<ManagementProcessCode, string> = {
  COLLECTION: 'Fetching new articles from each news source.',
  PROCESSING: 'Reading each new headline during the grouping pass.',
  EMBEDDING: 'Turning each headline into a fingerprint during the grouping pass.',
  GROUPING: 'Placing new articles into stories.',
  COVERAGE: 'Working out which perspectives cover each story.',
  PUBLISHING: 'Putting grouped stories on the website.',
  LIVE_UPDATES: 'Sending changes to Management as they happen.',
  DATABASE: 'Reading and saving data.',
};

export const PROCESS_STATUS_LABELS: Record<ManagementProcessStatus, string> = {
  WORKING: 'Working normally',
  RUNNING: 'Running',
  DELAYED: 'Delayed',
  PAUSED: 'Paused',
  FAILED: 'Failed',
  WAITING_FOR_DATA: 'Waiting for data',
};

export const PROCESS_STATUS_TONE: Record<ManagementProcessStatus, Tone> = {
  WORKING: 'ok',
  RUNNING: 'busy',
  DELAYED: 'warn',
  PAUSED: 'muted',
  FAILED: 'bad',
  WAITING_FOR_DATA: 'muted',
};

// Recent activity ------------------------------------------------------------------------------

export const ACTIVITY_CATEGORY_LABELS: Record<ManagementActivityCategory, string> = {
  COLLECTION: 'Article collection',
  GROUPING: 'Story grouping',
  PUBLISHING: 'Publishing',
  COVERAGE: 'Political coverage',
  CORRECTIONS: 'Manual corrections',
  SOURCES: 'News source changes',
  ALGORITHM: 'Algorithm changes',
  ERRORS: 'Errors',
  CONFIG: 'Configuration changes',
};

function actorOf(item: ManagementActivityItem): string {
  return item.actor?.trim() || 'An administrator';
}

function sourceOf(item: ManagementActivityItem, fallback = 'a news source'): string {
  return item.sourceName?.trim() || fallback;
}

function metricOf(item: ManagementActivityItem): string | null {
  for (const value of [item.updatedValue, item.previousValue]) {
    if (value && value in METRIC_COPY) {
      return METRIC_COPY[value as ManagementMetricCode].label;
    }
  }
  return null;
}

export const ACTIVITY_SENTENCES: Record<ManagementActivityType, (item: ManagementActivityItem) => string> = {
  ARTICLES_COLLECTED: (item) => {
    const count = item.count;
    if (typeof count === 'number' && Number.isFinite(count) && item.sources != null && item.sources > 1) {
      return `${pluralize(count, 'article')} collected from ${pluralize(item.sources, 'news source')}.`;
    }
    if (typeof count !== 'number' || !Number.isFinite(count)) {
      return `New articles from ${sourceOf(item)} were collected.`;
    }
    return `${formatNew(count)} from ${sourceOf(item)} ${wasWere(count)} collected.`;
  },
  COLLECTION_FAILED: (item) => `Collecting from ${sourceOf(item)} failed.`,
  SOURCE_STOPPED: (item) => `${sourceOf(item, 'A news source')} stopped responding.`,
  STORY_STARTED: (item) =>
    item.storyHeadline
      ? `A new story started from ${sourceOf(item)}: ${item.storyHeadline}`
      : `A new story started from ${sourceOf(item)}.`,
  ARTICLE_JOINED: (item) => {
    if (typeof item.count === 'number' && item.count > 1) {
      if (item.sources != null && item.sources > 1) {
        return `${pluralize(item.count, 'article')} from ${pluralize(item.sources, 'news source')} were added to an existing story.`;
      }
      return item.sourceName
        ? `${pluralize(item.count, 'article')} from ${item.sourceName} were added to an existing story.`
        : `${pluralize(item.count, 'article')} were added to an existing story.`;
    }
    return `A new article from ${sourceOf(item)} was added to an existing story.`;
  },
  DUPLICATE_JOINED: (item) => `A repeated headline from ${sourceOf(item)} was added to a story.`,
  ARTICLE_HELD: (item) =>
    typeof item.count === 'number' && item.count > 1
      ? `${pluralize(item.count, 'article')} are waiting for review.`
      : 'A new article is waiting for review.',
  ARTICLE_APPROVED: (item) => `${actorOf(item)} approved an article for a story.`,
  ARTICLE_REJECTED: (item) => `${actorOf(item)} left an article out of a story.`,
  STORIES_COMBINED: () => 'Two stories were combined.',
  STORY_SEPARATED: () => 'Articles were separated into a new story.',
  ARTICLE_MOVED: () => 'An article was moved to another story.',
  HEADLINE_WITHDRAWN: () => 'A headline was withdrawn by its news source.',
  STORY_UPDATED: () => 'A story was updated.',
  STORY_UNPUBLISHED: () => 'A story was taken off the website because no article was left.',
  COVERAGE_UPDATED: () => 'Political coverage was updated for a story.',
  HEADLINE_EDITED: (item) => `${actorOf(item)} edited a headline.`,
  STORY_HIDDEN: (item) => `${actorOf(item)} hid a story.`,
  STORY_SHOWN: (item) => `${actorOf(item)} published a story again.`,
  LEAN_CHANGED: (item) => `${actorOf(item)} changed the political leaning of ${sourceOf(item)}.`,
  SOURCE_APPROVAL_CHANGED: (item) => {
    const name = sourceOf(item);
    if (item.updatedValue === 'PAUSED') {
      return `Collection paused for ${name}. Existing articles stay on the website.`;
    }
    if (item.updatedValue === 'RESUMED') {
      return `Collection resumed for ${name}.`;
    }
    if (item.updatedValue === 'REJECTED') {
      return `${name} was rejected. Existing articles stay on the website.`;
    }
    if (item.updatedValue === 'APPROVED' && item.previousValue !== 'APPROVED') {
      return `${name} was approved.`;
    }
    return `Approval changed for ${name}.`;
  },
  SOURCE_REGISTERED: (item) => `${sourceOf(item)} was added and is waiting for approval.`,
  SOURCE_EDITED: (item) => `${sourceOf(item)} was edited.`,
  ALGORITHM_CHANGED: () => 'A new version of the grouping algorithm started.',
  PERFORMANCE_ALERT: (item) => {
    const metric = metricOf(item);
    return metric ? `A change in performance needs a look: ${metric}.` : 'A change in algorithm performance needs a look.';
  },
  PERFORMANCE_ALERT_CLEARED: (item) => {
    const metric = metricOf(item);
    return metric ? `${metric} is back to normal.` : 'A change in algorithm performance is back to normal.';
  },
  EVALUATION_RECORDED: () => 'A review answer was recorded.',
  JOB_FAILED: (item) => `${sourceOf(item, 'A task')} failed.`,
  CONFIG_CHANGED: () => 'A configuration setting changed.',
};

function formatNew(count: number): string {
  return pluralize(count, 'new article');
}

/** Plain words for a previous or updated value; codes become labels, other text stays as written. */
export function valueLabel(value: string | null | undefined): string | null {
  if (value == null) {
    return null;
  }
  const text = value.trim();
  if (!text) {
    return null;
  }
  if (text in LEAN_LABELS) {
    return LEAN_LABELS[text as ManagementLean];
  }
  if (text in IMPACT_STATUS_LABELS) {
    return IMPACT_STATUS_LABELS[text as ManagementImpactStatus];
  }
  if (text in ARTICLE_STATE_LABELS) {
    return ARTICLE_STATE_LABELS[text as ManagementArticleState];
  }
  if (text in SOURCE_APPROVAL_LABELS) {
    return SOURCE_APPROVAL_LABELS[text as ManagementSourceApproval];
  }
  if (text in METRIC_COPY) {
    return METRIC_COPY[text as ManagementMetricCode].label;
  }
  if (text === 'UNRATED' || text === 'UNTRACKED') {
    return UNRATED;
  }
  if (text === 'true') {
    return 'Yes';
  }
  if (text === 'false') {
    return 'No';
  }
  return text;
}

/** "1 article from 1 news source" style summary used in several places. */
export function articlesFromSources(articles: number, sources: number): string {
  return `${pluralize(articles, 'article')} from ${pluralize(sources, 'news source')}`;
}

/** "no articles" reads better than "0 articles" in a sentence. */
export function countPhrase(count: number, one: string, many?: string): string {
  return count === 0 ? `no ${nounFor(0, one, many)}` : pluralize(count, one, many);
}

/**
 * Every union in the Management contract, by its name in models.ts. copy.spec.ts reads models.ts and
 * checks that each union is listed here with an entry for every value.
 */
export const ACTIVITY_FOCUS_LABELS = {
  ALL: 'All activity',
  IMPORTANT: 'Important',
  MANUAL: 'Manual',
  ERRORS: 'Errors',
  STORIES: 'Stories updated',
  ARTICLES: 'Articles added',
} as const;

export const ACTIVITY_SEVERITY_LABELS = {
  ERROR: 'Error',
  WARNING: 'Warning',
} as const;

export const ACTIVITY_METRIC_LABELS = {
  AUTOMATIC: 'Automatic events',
  MANUAL: 'Manual events',
  ARTICLES: 'Articles collected',
  STORIES: 'Stories updated',
  CORRECTIONS: 'Corrections',
  ERRORS: 'Errors',
} as const;

export const ACTIVITY_RANGE_LABELS = {
  '1h': '1H',
  '24h': '24H',
  '7d': '7D',
  '30d': '30D',
  all: 'All',
} as const;

export const ACTIVITY_BUCKET_LABELS = {
  FIVE_MINUTES: '5 minutes',
  HOUR: 'Hour',
  DAY: 'Day',
  WEEK: 'Week',
} as const;

export const ACTIVITY_TRACE_LABELS = {
  DISCOVERED: 'Article discovered',
  COLLECTED: 'Article collected',
  PROCESSED: 'Article processed',
  EMBEDDING: 'Embedding generated',
  GROUPED: 'Grouping decision made',
  COVERAGE: 'Political coverage recalculated',
  REVIEWED: 'Human review recorded',
  PUBLISHED: 'Story published',
} as const;

export const SOURCE_HISTORY_METRIC_LABELS: Record<ManagementSourceHistoryMetric, string> = {
  articles_collected: 'Articles collected',
  articles_published: 'Articles published',
  success_rate: 'Successful collections',
  failed_attempts: 'Failed attempts',
  active_sources: 'Active news sources',
};

export const SOURCE_HISTORY_RANGE_LABELS: Record<ManagementSourceHistoryRange, string> = {
  '1D': '1 day',
  '1W': '1 week',
  '1M': '1 month',
  '3M': '3 months',
  '1Y': '1 year',
  ALL: 'All history',
};

export const STORY_DEVELOPMENT_METRIC_LABELS: Record<ManagementStoryDevelopmentMetric, string> = {
  articles: 'Articles added',
  sources: 'Unique news sources',
  coverage: 'Political coverage',
  confidence: 'Grouping confidence',
};

export const STORY_DEVELOPMENT_RANGE_LABELS: Record<ManagementStoryDevelopmentRange, string> = {
  '1h': '1H',
  '24h': '24H',
  '7d': '7D',
  all: 'ALL',
};

export const OVERALL_STATUS_LABELS: Record<ManagementOverallStatus, string> = {
  OPERATIONAL: 'All systems operational',
  DEGRADED: 'Service degradation',
  PARTIAL_OUTAGE: 'Partial outage',
  MAJOR_OUTAGE: 'Major outage',
  UNKNOWN: 'Status unknown',
};

export const INCIDENT_STATUS_LABELS: Record<ManagementIncidentStatus, string> = {
  INVESTIGATING: 'Investigating',
  IDENTIFIED: 'Identified',
  MONITORING: 'Monitoring recovery',
  RESOLVED: 'Resolved',
};

export const INCIDENT_SEVERITY_LABELS: Record<ManagementIncidentSeverity, string> = {
  CRITICAL: 'Critical',
  WARNING: 'Warning',
};

export const HEALTH_METRIC_LABELS: Record<ManagementHealthMetric, string> = {
  succeeded: 'Successful tasks',
  failed: 'Failed tasks',
  throughput: 'Processing throughput',
  pending: 'Pending tasks',
  error_rate: 'Error rate',
  latency: 'Processing latency',
  e2e: 'End-to-end time',
  availability: 'Service availability',
};

export const HEALTH_RANGE_LABELS: Record<ManagementHealthRange, string> = {
  '1h': '1H',
  '24h': '24H',
  '7d': '7D',
  '30d': '30D',
  '90d': '90D',
  all: 'ALL',
};

export const AVAILABILITY_STATUS_LABELS: Record<ManagementAvailabilityStatus, string> = {
  HEALTHY: 'Healthy',
  DEGRADED: 'Degraded',
  FAILED: 'Failed',
  UNKNOWN: 'Not monitored',
};

export const STORY_DEVELOPMENT_GAP_LABELS: Record<ManagementStoryDevelopmentGap, string> = {
  NO_HISTORY: 'No recorded history for this yet.',
  NO_CONFIDENCE: 'The grouping step does not store a confidence score.',
  NONE_IN_RANGE: 'Nothing was recorded in this range.',
};

export const ENUM_LABELS = {
  ManagementLean: LEAN_LABELS,
  ManagementLeanSource: LEAN_SOURCE_LABELS,
  ManagementCoverageState: COVERAGE_STATE_LABELS,
  ManagementCoverageView: COVERAGE_VIEW_LABELS,
  ManagementCoverageBase: COVERAGE_BASE_LABELS,
  ManagementCoverageFilter: COVERAGE_FILTER_LABELS,
  ManagementCoverageGap: COVERAGE_GAP_LABELS,
  ManagementCoverageMetric: COVERAGE_METRIC_LABELS,
  ManagementCoverageRange: COVERAGE_RANGE_LABELS,
  ManagementCoverageBasis: COVERAGE_BASIS_LABELS,
  ManagementCoverageSourceSort: COVERAGE_SOURCE_SORT_LABELS,
  ManagementMonitorStatus: MONITOR_STATUS_LABELS,
  ManagementMetricCategory: METRIC_CATEGORY_LABELS,
  ManagementMetricUnit: METRIC_UNIT_LABELS,
  ManagementMetricCode: METRIC_COPY,
  ManagementUnavailableReason: UNAVAILABLE_REASON_LABELS,
  ManagementDirection: DIRECTION_LABELS,
  ManagementAttentionCode: ATTENTION_COPY,
  ManagementSeverity: SEVERITY_LABELS,
  ManagementTarget: TARGET_LABELS,
  ManagementStoryStatus: STORY_STATUS_LABELS,
  ManagementImpactStatus: IMPACT_STATUS_LABELS,
  ManagementStoryOrigin: STORY_ORIGIN_LABELS,
  ManagementStoryFilter: STORY_FILTER_LABELS,
  ManagementStorySort: STORY_SORT_LABELS,
  ManagementArticleState: ARTICLE_STATE_LABELS,
  ManagementDecisionKind: DECISION_LABELS,
  ManagementGroupingReason: GROUPING_REASON_LABELS,
  ManagementEvidenceReason: EVIDENCE_SENTENCES,
  ManagementEvidenceSource: EVIDENCE_SOURCE_LABELS,
  ManagementSuggestionKind: SUGGESTION_LABELS,
  ManagementChangeKind: CHANGE_HISTORY_LABELS,
  ManagementChangeOrigin: CHANGE_ORIGIN_LABELS,
  ManagementBlockedReason: BLOCKED_REASON_LABELS,
  ManagementReviewCategory: REVIEW_CATEGORY_LABELS,
  ManagementReviewPriority: REVIEW_PRIORITY_LABELS,
  ManagementReviewReason: REVIEW_REASON_LABELS,
  ManagementReviewAnswer: REVIEW_ANSWER_LABELS,
  ManagementReviewOutcome: REVIEW_OUTCOME_LABELS,
  ManagementReviewSideKind: REVIEW_SIDE_KIND_LABELS,
  ManagementSamplingMethod: SAMPLING_METHOD_LABELS,
  ManagementEvaluationAnswer: EVALUATION_ANSWER_LABELS,
  ManagementBatchStatus: BATCH_STATUS_LABELS,
  ManagementDataset: DATASET_LABELS,
  ManagementBaselineMethod: BASELINE_METHOD_LABELS,
  ManagementBaselineMethodology: BASELINE_METHODOLOGY_LABELS,
  ManagementBaselineVersion: BASELINE_VERSION_LABELS,
  ManagementSizeBinCode: SIZE_BIN_LABELS,
  ManagementRange: RANGE_LABELS,
  ManagementOverviewRange: OVERVIEW_RANGE_LABELS,
  ManagementOverviewMetric: OVERVIEW_METRIC_LABELS,
  ManagementBucket: BUCKET_LABELS,
  ManagementFactorCode: FACTOR_SENTENCES,
  ManagementSourceApproval: SOURCE_APPROVAL_LABELS,
  ManagementSourceHealth: SOURCE_HEALTH_LABELS,
  ManagementSourceTab: SOURCE_TAB_LABELS,
  ManagementSourceHistoryMetric: SOURCE_HISTORY_METRIC_LABELS,
  ManagementSourceHistoryRange: SOURCE_HISTORY_RANGE_LABELS,
  ManagementStoryDevelopmentMetric: STORY_DEVELOPMENT_METRIC_LABELS,
  ManagementStoryDevelopmentRange: STORY_DEVELOPMENT_RANGE_LABELS,
  ManagementStoryDevelopmentGap: STORY_DEVELOPMENT_GAP_LABELS,
  ManagementRunStatus: RUN_STATUS_LABELS,
  ManagementProcessCode: PROCESS_LABELS,
  ManagementProcessStatus: PROCESS_STATUS_LABELS,
  ManagementOverallStatus: OVERALL_STATUS_LABELS,
  ManagementIncidentStatus: INCIDENT_STATUS_LABELS,
  ManagementIncidentSeverity: INCIDENT_SEVERITY_LABELS,
  ManagementHealthMetric: HEALTH_METRIC_LABELS,
  ManagementHealthRange: HEALTH_RANGE_LABELS,
  ManagementAvailabilityStatus: AVAILABILITY_STATUS_LABELS,
  ManagementActivityType: ACTIVITY_SENTENCES,
  ManagementActivityCategory: ACTIVITY_CATEGORY_LABELS,
  ManagementActivityFocus: ACTIVITY_FOCUS_LABELS,
  ManagementActivitySeverity: ACTIVITY_SEVERITY_LABELS,
  ManagementActivityMetric: ACTIVITY_METRIC_LABELS,
  ManagementActivityRange: ACTIVITY_RANGE_LABELS,
  ManagementActivityBucket: ACTIVITY_BUCKET_LABELS,
  ManagementActivityTraceCode: ACTIVITY_TRACE_LABELS,
} as const;
