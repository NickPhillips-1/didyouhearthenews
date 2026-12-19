import { ParamMap } from '@angular/router';
import {
  ManagementAccuracy,
  ManagementAlert,
  ManagementBaselineMethod,
  ManagementBucket,
  ManagementDataset,
  ManagementEstimate,
  ManagementEvaluationPair,
  ManagementMetric,
  ManagementMetricCategory,
  ManagementMetricCode,
  ManagementMetricUnit,
  ManagementMonitorStatus,
  ManagementPerformance,
  ManagementPointDetail,
  ManagementRange,
  ManagementRate,
  ManagementReviewSide,
  ManagementStoryRow,
  ManagementVersion,
  ManagementVersionComparison,
} from '../../../models';
import type { ManagementPerformanceQuery } from '../../../story-api.service';
import {
  DIRECTION_LABELS,
  EVALUATION_ANSWER_LABELS,
  FACTOR_SENTENCES,
  METRIC_CATEGORY_EXPLANATIONS,
  METRIC_CATEGORY_LABELS,
  METRIC_COPY,
  METRIC_SAMPLE_NOUN,
  MONITOR_STATUS_LABELS,
  MONITOR_STATUS_TONE,
  RANGE_LABELS,
  STORY_STATUS_LABELS,
  STORY_STATUS_TONE,
  Tone,
  UNAVAILABLE_REASON_LABELS,
} from '../shared/copy';
import {
  exactTime,
  formatChange,
  formatDuration,
  formatEstimate,
  formatInterval,
  formatMetric,
  formatRate,
  longDate,
  ofTotal,
  parseTime,
  relativeTime,
  shortDate,
} from '../shared/format';
import { formatCount, joinList, nounFor, pluralize } from '../shared/plural';

/* Everything the Algorithm performance page shows, worked out from the API shapes. No Angular here. */

const DAY_MS = 86_400_000;
const DATE = /^\d{4}-\d{2}-\d{2}$/;

export const NO_DATA_YET = 'No data yet';
export const NOT_RECORDED = 'Not recorded';

// URL query ------------------------------------------------------------------------------------

export type PerformanceTab = 'overview' | 'drift' | 'reviews' | 'behavior' | 'versions';

export const PERFORMANCE_TABS: readonly { id: PerformanceTab; label: string }[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'drift', label: 'Model drift' },
  { id: 'reviews', label: 'Accuracy reviews' },
  { id: 'behavior', label: 'Grouping behavior' },
  { id: 'versions', label: 'Model versions' },
];

const TAB_ALIASES: Record<string, PerformanceTab> = {
  overview: 'overview',
  drift: 'drift',
  changes: 'drift',
  reviews: 'reviews',
  behavior: 'behavior',
  versions: 'versions',
};

export type ChartMetric = 'precision' | 'recall' | 'f1' | 'incorrect_merges' | 'incorrect_splits' | 'stories_corrected';

export const CHART_METRICS: readonly { id: ChartMetric; label: string }[] = [
  { id: 'precision', label: 'Precision' },
  { id: 'recall', label: 'Recall' },
  { id: 'f1', label: 'F1 score' },
  { id: 'incorrect_merges', label: 'Incorrect grouping rate' },
  { id: 'incorrect_splits', label: 'Missed connection rate' },
  { id: 'stories_corrected', label: 'Manual correction rate' },
];

export const CHART_RANGES = ['24h', '7d', '30d', '90d', 'all'] as const;

export const CHART_RANGE_LABELS: Record<(typeof CHART_RANGES)[number], string> = {
  '24h': '1D',
  '7d': '1W',
  '30d': '1M',
  '90d': '3M',
  all: 'ALL',
};

const BASELINE_METHODS: readonly ManagementBaselineMethod[] = ['ROLLING', 'PREVIOUS', 'VERSION', 'BENCHMARK'];

export const PERFORMANCE_RANGES = Object.keys(RANGE_LABELS) as ManagementRange[];

/** Everything the page reads from the URL. from and to are yyyy-mm-dd and only kept for a custom range. */
export interface PerformanceQuery {
  tab: PerformanceTab;
  range: ManagementRange;
  from: string;
  to: string;
  dataset: ManagementDataset;
  metric: ChartMetric;
  baseline: ManagementBaselineMethod;
}

export const MAX_CUSTOM_DAYS = 90;
export const RANGE_TOO_LONG = 'Choose a range of 90 days or less.';
export const RANGE_NEEDS_DATES = 'Choose a start date and an end date.';
export const RANGE_BACKWARDS = 'Choose a start date on or before the end date.';

export function isDateValue(value: string | null | undefined): value is string {
  return !!value && DATE.test(value) && Number.isFinite(Date.parse(`${value}T00:00:00Z`));
}

export function readPerformanceQuery(params: ParamMap): PerformanceQuery {
  const tab = params.get('tab');
  const range = params.get('range') as ManagementRange | null;
  const custom = range === 'custom';
  const from = params.get('from');
  const to = params.get('to');
  const metric = params.get('metric');
  const baseline = (params.get('baseline') ?? '').toUpperCase();
  return {
    tab: (tab && TAB_ALIASES[tab]) || 'overview',
    range: range && PERFORMANCE_RANGES.includes(range) ? range : '7d',
    from: custom && isDateValue(from) ? from : '',
    to: custom && isDateValue(to) ? to : '',
    dataset: params.get('dataset') === 'BENCHMARK' ? 'BENCHMARK' : 'ROLLING',
    metric: CHART_METRICS.some((entry) => entry.id === metric) ? (metric as ChartMetric) : 'precision',
    baseline: BASELINE_METHODS.includes(baseline as ManagementBaselineMethod) ? (baseline as ManagementBaselineMethod) : 'ROLLING',
  };
}

/** Why a custom range can't be requested, in plain words, or null when it can. Both days count. */
export function customRangeProblem(from: string, to: string): string | null {
  if (!isDateValue(from) || !isDateValue(to)) {
    return RANGE_NEEDS_DATES;
  }
  if (from > to) {
    return RANGE_BACKWARDS;
  }
  const days = Math.round((Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / DAY_MS) + 1;
  return days > MAX_CUSTOM_DAYS ? RANGE_TOO_LONG : null;
}

export function rangeProblem(query: PerformanceQuery): string | null {
  return query.range === 'custom' ? customRangeProblem(query.from, query.to) : null;
}

/**
 * The API request for a query. A custom range covers whole UTC days: from the start of the first day
 * to the start of the day after the last (windows are half-open). The dataset only applies to the
 * Accuracy reviews tab; the other tabs always read recent answers.
 */
export function performanceApiQuery(query: PerformanceQuery): ManagementPerformanceQuery {
  const dataset: ManagementDataset = query.baseline === 'BENCHMARK' || query.dataset === 'BENCHMARK' ? 'BENCHMARK' : 'ROLLING';
  const baseline = query.baseline.toLowerCase();
  if (query.range !== 'custom') {
    return { range: query.range, dataset, baseline };
  }
  return { range: 'custom', from: dayStart(query.from, 0), to: dayStart(query.to, 1), dataset, baseline };
}

export function performanceKey(query: PerformanceQuery): string {
  return JSON.stringify(performanceApiQuery(query));
}

function dayStart(date: string, addDays: number): string {
  return new Date(Date.parse(`${date}T00:00:00.000Z`) + addDays * DAY_MS).toISOString();
}

/** The UTC calendar day of a time, yyyy-mm-dd, for prefilling the date fields. */
export function dateOf(iso: string | null | undefined, offsetMs = 0): string {
  const time = parseTime(iso);
  return time == null ? '' : new Date(time + offsetMs).toISOString().slice(0, 10);
}

// Shared pieces ---------------------------------------------------------------------------------

export interface StatusView {
  label: string;
  tone: Tone;
}

export function statusView(status: ManagementMonitorStatus | null | undefined): StatusView {
  const code = status && status in MONITOR_STATUS_LABELS ? status : 'MORE_DATA_NEEDED';
  return { label: MONITOR_STATUS_LABELS[code], tone: MONITOR_STATUS_TONE[code] };
}

/** One plain sentence under the page status. */
export const STATUS_SENTENCES: Record<ManagementMonitorStatus, string> = {
  NORMAL: 'Nothing has changed more than expected compared with the usual period.',
  WORTH_CHECKING: "Something changed more than expected, but it hasn't lasted long enough to be sure.",
  NEEDS_ATTENTION: 'Something changed more than expected and has stayed that way for several days.',
  MORE_DATA_NEEDED: "There isn't enough history yet to tell whether anything changed.",
  NOT_AVAILABLE: "These measurements aren't available yet.",
};

export interface TimeView {
  iso: string;
  /** "3 days ago" for the last week, else the exact time. */
  text: string;
  /** The exact time beside a relative one, or null when text is already exact. */
  exact: string | null;
}

export function timeView(iso: string | null | undefined, now: number): TimeView | null {
  const time = parseTime(iso);
  if (time == null || !iso) {
    return null;
  }
  const exact = exactTime(iso) ?? iso;
  const ago = Math.abs(now - time) < 7 * DAY_MS ? relativeTime(iso, now) : null;
  return ago ? { iso, text: ago, exact } : { iso, text: exact, exact: null };
}

/** The window line under the tabs. */
export function windowLines(performance: ManagementPerformance): { compared: string | null; history: string } {
  const from = parseTime(performance.baselineFrom);
  const to = parseTime(performance.baselineTo);
  let compared: string | null = null;
  if (from != null && to != null && to > from) {
    const days = Math.max(1, Math.round((to - from) / DAY_MS));
    const start = shortDate(performance.baselineFrom);
    const end = shortDate(new Date(to - 1).toISOString());
    if (start && end) {
      compared = `Compared with the ${pluralize(days, 'day')} before: ${start} to ${end}`;
    }
  }
  const started = longDate(performance.historyStartsAt);
  return { compared, history: started ? `Measurements start on ${started}.` : 'No measurements yet.' };
}

function finite(value: number | null | undefined): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

/** formatMetric with the noun agreeing with the rounded number ("1 article", not "1 articles"). */
export function metricText(value: number | null | undefined, unit: ManagementMetricUnit): string | null {
  const text = formatMetric(value, unit);
  if (text && (unit === 'ARTICLES' || unit === 'WORDS')) {
    return text.replace(/^1 (article|word)s$/, '1 $1');
  }
  return text;
}

/**
 * A value that can be shown, or null. A share needs a nonzero sample, and an average over nothing is
 * not a value: both are "No data yet", never 0%.
 */
export function shownValue(value: number | null | undefined, sample: number | null | undefined, unit: ManagementMetricUnit): string | null {
  if (!finite(value)) {
    return null;
  }
  if (unit === 'RATIO' && !(finite(sample) && sample > 0)) {
    return null;
  }
  if (unit !== 'COUNT' && sample === 0) {
    return null;
  }
  return metricText(value, unit);
}

/** "338 of 340 stories" for a share, "Based on 1,204 decisions" otherwise. */
export function sampleText(
  code: ManagementMetricCode,
  unit: ManagementMetricUnit,
  numerator: number | null | undefined,
  sample: number | null | undefined,
): string | null {
  if (!finite(sample)) {
    return null;
  }
  const noun = METRIC_SAMPLE_NOUN[code] ?? 'item';
  if (unit === 'RATIO' && finite(numerator) && sample > 0) {
    return `${ofTotal(numerator, sample)} ${nounFor(sample, noun)}`;
  }
  return `Based on ${pluralize(sample, noun)}`;
}

// Metrics ---------------------------------------------------------------------------------------

/** What we measure instead of a metric that can't be measured (plan §6). */
const SUBSTITUTES: Partial<Record<ManagementMetricCode, ManagementMetricCode[]>> = {
  article_length: ['headline_words'],
  missing_content: ['missing_photos'],
  topic_mix: ['vocabulary_change'],
  embedding_distribution: ['vocabulary_change'],
  decision_confidence: ['borderline_share', 'held_for_review_share'],
};

export function substituteText(code: ManagementMetricCode): string | null {
  const codes = SUBSTITUTES[code];
  return codes ? `We measure ${joinList(codes.map((item) => METRIC_COPY[item].label))} instead.` : null;
}

/**
 * "Not available." with the reason, then the metric's own explanation when it adds something. The
 * reason is dropped when the explanation already starts with it.
 */
export function unavailableText(metric: Pick<ManagementMetric, 'code' | 'unavailableReason'>): string {
  const explanation = METRIC_COPY[metric.code].explanation;
  const rest = explanation.replace(/^Not available\.\s*/, '');
  const reason = metric.unavailableReason ? UNAVAILABLE_REASON_LABELS[metric.unavailableReason] ?? null : null;
  const parts = ['Not available.'];
  if (rest !== explanation) {
    if (reason && !rest.toLowerCase().startsWith(reason.replace(/\.$/, '').toLowerCase())) {
      parts.push(reason);
    }
    parts.push(rest);
  } else if (reason) {
    parts.push(reason);
  }
  return parts.join(' ');
}

export interface MetricView {
  metric: ManagementMetric;
  code: ManagementMetricCode;
  label: string;
  /** Null when the unavailable sentence already explains the metric. */
  explanation: string | null;
  definition: string;
  available: boolean;
  unavailable: string | null;
  substitute: string | null;
  status: StatusView | null;
  now: string;
  nowSample: string | null;
  usual: string;
  usualSample: string | null;
  change: string | null;
  /** The usual value for the chart, only when it can be shown. */
  baseline: number | null;
  noun: string;
}

export function changeText(metric: Pick<ManagementMetric, 'change' | 'direction' | 'unit'>): string | null {
  const change = formatChange(metric.change, metric.unit);
  if (!change) {
    return null;
  }
  if (metric.direction === 'FLAT' || metric.change === 0) {
    return DIRECTION_LABELS.FLAT;
  }
  const direction = metric.direction ? DIRECTION_LABELS[metric.direction]?.toLowerCase() : null;
  return direction ? `${change} (${direction})` : change;
}

export function metricView(metric: ManagementMetric): MetricView {
  const copy = METRIC_COPY[metric.code];
  const noun = METRIC_SAMPLE_NOUN[metric.code] ?? 'item';
  const base = {
    metric,
    code: metric.code,
    label: copy.label,
    definition: copy.definition,
    noun,
  };
  if (!metric.available) {
    return {
      ...base,
      explanation: copy.explanation.startsWith('Not available.') ? null : copy.explanation,
      available: false,
      unavailable: unavailableText(metric),
      substitute: substituteText(metric.code),
      status: null,
      now: NO_DATA_YET,
      nowSample: null,
      usual: NO_DATA_YET,
      usualSample: null,
      change: null,
      baseline: null,
    };
  }
  const now = shownValue(metric.current, metric.currentSample, metric.unit);
  const usual = shownValue(metric.baseline, metric.baselineSample, metric.unit);
  return {
    ...base,
    explanation: copy.explanation,
    available: true,
    unavailable: null,
    substitute: null,
    status: statusView(metric.status),
    now: now ?? NO_DATA_YET,
    nowSample: now ? sampleText(metric.code, metric.unit, metric.currentNumerator, metric.currentSample) : null,
    usual: usual ?? NO_DATA_YET,
    usualSample: usual ? sampleText(metric.code, metric.unit, metric.baselineNumerator, metric.baselineSample) : null,
    change: now && usual ? changeText(metric) : null,
    baseline: usual ? metric.baseline : null,
  };
}

export const CATEGORY_ORDER: readonly ManagementMetricCategory[] = ['INCOMING', 'GROUPING', 'ACCURACY', 'INFRASTRUCTURE'];

export interface MetricGroup {
  category: ManagementMetricCategory;
  title: string;
  explanation: string;
  metrics: MetricView[];
}

/** The three monitoring groups of Changes over time. Collection and system problems come from either list. */
export function metricGroups(performance: ManagementPerformance): MetricGroup[] {
  const all = [...(performance.incoming ?? []), ...(performance.grouping ?? [])];
  return (['INCOMING', 'GROUPING', 'INFRASTRUCTURE'] as const).map((category) => ({
    category,
    title: METRIC_CATEGORY_LABELS[category],
    explanation: METRIC_CATEGORY_EXPLANATIONS[category],
    metrics: all.filter((metric) => metric.category === category).map(metricView),
  }));
}

/** The behaviour numbers on the Overview tab. */
export const KEY_METRICS: readonly ManagementMetricCode[] = [
  'single_article_share',
  'average_story_size',
  'held_for_review_share',
  'processing_failures',
];

export interface KeyFact {
  label: string;
  explanation: string;
  now: string;
  sample: string | null;
  usual: string | null;
  change: string | null;
}

export function keyFacts(performance: ManagementPerformance): KeyFact[] {
  const all = [...(performance.incoming ?? []), ...(performance.grouping ?? [])];
  return KEY_METRICS.map((code) => {
    const metric = all.find((item) => item.code === code);
    const copy = METRIC_COPY[code];
    if (!metric) {
      return { label: copy.label, explanation: copy.explanation, now: NO_DATA_YET, sample: null, usual: null, change: null };
    }
    const view = metricView(metric);
    return {
      label: view.label,
      explanation: copy.explanation,
      now: view.available ? view.now : 'Not available',
      sample: view.nowSample,
      usual: view.usual === NO_DATA_YET ? null : view.usual,
      change: view.change,
    };
  });
}

// Changes that need a look ----------------------------------------------------------------------

/** Units for codes that are not in the incoming or grouping lists. */
const FALLBACK_UNITS: Partial<Record<ManagementMetricCode, ManagementMetricUnit>> = {
  precision: 'RATIO',
  recall: 'RATIO',
  f1: 'RATIO',
  incorrect_merges: 'RATIO',
  incorrect_splits: 'RATIO',
  stories_corrected: 'RATIO',
  collection_failures: 'COUNT',
  grouping_lag: 'MILLISECONDS',
};

/** The unit an alert's values are in: the matching metric's, else a known one, else a guess from the values. */
export function alertUnit(alert: ManagementAlert, performance: ManagementPerformance): ManagementMetricUnit {
  const metric = [...(performance.incoming ?? []), ...(performance.grouping ?? [])].find((item) => item.code === alert.metricCode);
  if (metric) {
    return metric.unit;
  }
  const known = FALLBACK_UNITS[alert.metricCode];
  if (known) {
    return known;
  }
  if (alert.metricCode.endsWith('_share')) {
    return 'RATIO';
  }
  const values = [alert.previousValue, alert.currentValue].filter(finite);
  return values.length > 0 && values.every((value) => value >= 0 && value <= 1) ? 'RATIO' : 'COUNT';
}

export interface NextStep {
  text: string;
  label: string;
  /** A page outside Algorithm performance. */
  link: string | null;
  /** A tab of this page. */
  tab: PerformanceTab | null;
}

export const NEXT_STEPS: Record<ManagementMetricCategory, NextStep> = {
  INCOMING: {
    text: 'Check whether a news source stopped or changed what it sends.',
    label: 'Go to News sources',
    link: '/management/news-sources',
    tab: null,
  },
  GROUPING: {
    text: 'Open the affected stories and check whether the articles belong together. Review some article pairs to measure accuracy.',
    label: 'Go to Accuracy reviews',
    link: null,
    tab: 'reviews',
  },
  ACCURACY: {
    text: 'Review more article pairs and look at the stories that were corrected.',
    label: 'Go to Accuracy reviews',
    link: null,
    tab: 'reviews',
  },
  INFRASTRUCTURE: {
    text: 'Open System health to see what failed.',
    label: 'Go to System health',
    link: '/management/system-health',
    tab: null,
  },
};

export interface Measurement {
  value: string;
  sample: string | null;
}

export interface StoryLink {
  ref: string;
  label: string;
}

export interface AlertView {
  alert: ManagementAlert;
  label: string;
  status: StatusView;
  open: boolean;
  what: string;
  started: TimeView | null;
  lastSeen: TimeView | null;
  cleared: TimeView | null;
  before: Measurement;
  now: Measurement;
  affected: string | null;
  factors: string[];
  version: string;
  next: NextStep;
  examples: StoryLink[];
  definition: string;
}

/** "Story 12", or a plain name for a group that has no public story yet. */
export function storyRefLabel(ref: string): string {
  const story = /^s(\d+)$/.exec(ref);
  if (story) {
    return `Story ${formatCount(Number(story[1]))}`;
  }
  return /^e\d+$/.test(ref) ? 'Story not on the website yet' : 'Story';
}

function measurement(
  code: ManagementMetricCode,
  unit: ManagementMetricUnit,
  value: number | null,
  sample: number | null,
): Measurement {
  const shown = shownValue(value, sample, unit);
  if (!shown) {
    return { value: NO_DATA_YET, sample: null };
  }
  return { value: shown, sample: finite(sample) ? `Based on ${pluralize(sample, METRIC_SAMPLE_NOUN[code] ?? 'item')}` : null };
}

function whatChanged(label: string, alert: ManagementAlert, unit: ManagementMetricUnit): string {
  const before = shownValue(alert.previousValue, alert.previousSample, unit);
  const now = shownValue(alert.currentValue, alert.currentSample, unit);
  if (before && now && finite(alert.previousValue) && finite(alert.currentValue)) {
    if (before === now) {
      return `${label} stayed at about ${now}.`;
    }
    return alert.currentValue > alert.previousValue
      ? `${label} went up from ${before} to ${now}.`
      : `${label} went down from ${before} to ${now}.`;
  }
  return now ? `${label}: now ${now}.` : `${label} changed.`;
}

function versionSentence(before: string | null, after: string | null): string {
  if (before && after) {
    return `The algorithm changed from ${before} to ${after} during this period.`;
  }
  if (after) {
    return `The algorithm changed to ${after} during this period.`;
  }
  if (before) {
    return `The algorithm changed from ${before} during this period.`;
  }
  return 'No algorithm change was recorded during this period.';
}

const ALERT_RANK: Partial<Record<ManagementMonitorStatus, number>> = { NEEDS_ATTENTION: 0, WORTH_CHECKING: 1 };

export function alertView(alert: ManagementAlert, performance: ManagementPerformance, now: number): AlertView {
  const copy = METRIC_COPY[alert.metricCode];
  const unit = alertUnit(alert, performance);
  const open = alert.clearedAt == null;
  const factors = (alert.factors ?? [])
    .map((factor) => FACTOR_SENTENCES[factor.code]?.(factor) ?? null)
    .filter((sentence): sentence is string => !!sentence);
  return {
    alert,
    label: copy.label,
    status: open ? statusView(alert.status) : { label: 'Back to normal', tone: 'ok' },
    open,
    what: whatChanged(copy.label, alert, unit),
    started: timeView(alert.startedAt, now),
    lastSeen: timeView(alert.lastSeenAt, now),
    cleared: timeView(alert.clearedAt, now),
    before: measurement(alert.metricCode, unit, alert.previousValue, alert.previousSample),
    now: measurement(alert.metricCode, unit, alert.currentValue, alert.currentSample),
    affected: finite(alert.affectedArticles) ? pluralize(alert.affectedArticles, 'article') : null,
    factors,
    version: versionSentence(alert.versionBefore?.trim() || null, alert.versionAfter?.trim() || null),
    next: NEXT_STEPS[alert.category] ?? NEXT_STEPS.GROUPING,
    examples: (alert.exampleStoryRefs ?? []).filter((ref) => !!ref?.trim()).map((ref) => ({ ref, label: storyRefLabel(ref) })),
    definition: copy.definition,
  };
}

export interface AlertGroup {
  category: ManagementMetricCategory;
  title: string;
  explanation: string;
  count: string;
  alerts: AlertView[];
}

/** Alerts kept apart by kind of change: open ones first, the most serious first, then the newest. */
export function alertGroups(performance: ManagementPerformance, now: number): AlertGroup[] {
  const sorted = [...(performance.alerts ?? [])].sort((a, b) => {
    const openA = a.clearedAt == null ? 0 : 1;
    const openB = b.clearedAt == null ? 0 : 1;
    if (openA !== openB) {
      return openA - openB;
    }
    const rank = (ALERT_RANK[a.status] ?? 2) - (ALERT_RANK[b.status] ?? 2);
    if (rank !== 0) {
      return rank;
    }
    return (parseTime(b.startedAt) ?? 0) - (parseTime(a.startedAt) ?? 0);
  });
  return CATEGORY_ORDER.map((category) => {
    const alerts = sorted.filter((alert) => alert.category === category).map((alert) => alertView(alert, performance, now));
    return {
      category,
      title: METRIC_CATEGORY_LABELS[category],
      explanation: METRIC_CATEGORY_EXPLANATIONS[category],
      count: pluralize(alerts.length, 'change'),
      alerts,
    };
  }).filter((group) => group.alerts.length > 0);
}

// What's behind a point -------------------------------------------------------------------------

export interface PointStory {
  ref: string;
  headline: string;
  status: string;
  tone: Tone;
  facts: string;
}

export interface PointView {
  time: string;
  value: string;
  sample: string | null;
  stories: PointStory[];
  count: string;
  more: boolean;
}

export function pointStory(row: ManagementStoryRow): PointStory {
  return {
    ref: row.ref,
    headline: row.headline?.trim() || 'Untitled story',
    status: STORY_STATUS_LABELS[row.status] ?? 'Status not recorded',
    tone: STORY_STATUS_TONE[row.status] ?? 'muted',
    facts: `${pluralize(row.articleCount, 'article')} · ${pluralize(row.sourceCount, 'news source')}`,
  };
}

export function pointView(detail: ManagementPointDetail, stories: ManagementStoryRow[], unit: ManagementMetricUnit, bucket: ManagementBucket): PointView {
  const total = Math.max(detail.totalStories ?? 0, stories.length);
  const value = shownValue(detail.value, detail.sample, unit);
  let count: string;
  if (stories.length === 0) {
    count = 'No stories are linked to this point.';
  } else if (stories.length < total) {
    count = `Showing ${formatCount(stories.length)} of ${pluralize(total, 'story')}`;
  } else {
    count = pluralize(total, 'story');
  }
  return {
    time: (bucket === 'HOUR' ? exactTime(detail.at) : longDate(detail.at)) ?? 'Unknown time',
    value: value ?? 'No data',
    sample: value ? sampleText(detail.metricCode, unit, detail.numerator, detail.sample) : null,
    stories: stories.map(pointStory),
    count,
    more: stories.length < total,
  };
}

// Accuracy --------------------------------------------------------------------------------------

export type EstimateCode = 'precision' | 'recall' | 'f1' | 'incorrect_merges' | 'incorrect_splits';

export interface EstimateView {
  code: EstimateCode;
  label: string;
  explanation: string;
  definition: string;
  value: string;
  measured: boolean;
  interval: string | null;
  sample: string;
  found: string | null;
}

function validRatio(value: number | null | undefined): value is number {
  return finite(value) && value >= 0 && value <= 1;
}

export function estimateView(code: EstimateCode, estimate: ManagementEstimate): EstimateView {
  const copy = METRIC_COPY[code];
  const measured = estimate.enoughData && validRatio(estimate.value);
  let value: string;
  if (measured) {
    value = formatEstimate(estimate) ?? 'Not measured yet';
  } else if (!estimate.enoughData) {
    value = 'Not enough reviews yet';
  } else {
    value = finite(estimate.value) ? "These numbers don't add up" : 'Not measured yet';
  }
  return {
    code,
    label: copy.label,
    explanation: copy.explanation,
    definition: copy.definition,
    value,
    measured,
    interval: measured && validRatio(estimate.low) && validRatio(estimate.high) ? formatInterval(estimate) : null,
    sample: estimate.enoughData
      ? `Based on ${pluralize(estimate.denominator, 'review')}`
      : `${pluralize(estimate.denominator, 'review')} so far · ${formatCount(estimate.minimum)} needed`,
    found: (code === 'incorrect_merges' || code === 'incorrect_splits') && measured ? `${pluralize(estimate.numerator, 'pair')} found` : null,
  };
}

export function accuracyViews(accuracy: ManagementAccuracy, codes: readonly EstimateCode[]): EstimateView[] {
  const estimates: Record<EstimateCode, ManagementEstimate> = {
    precision: accuracy.precision,
    recall: accuracy.recall,
    f1: accuracy.f1,
    incorrect_merges: accuracy.incorrectMerges,
    incorrect_splits: accuracy.incorrectSplits,
  };
  return codes.map((code) => estimateView(code, estimates[code]));
}

/** "0 reviews completed · 30 needed". */
export function reviewsDone(accuracy: ManagementAccuracy): string {
  const done = `${pluralize(accuracy.completedReviews, 'review')} completed`;
  const minimum = accuracy.minimumReviews || accuracy.precision.minimum;
  if (!(minimum > 0)) {
    return done;
  }
  if (accuracy.completedReviews < minimum) {
    return `${done} · ${formatCount(minimum)} needed`;
  }
  return `${done} · ${formatCount(accuracy.precision.denominator)} of ${formatCount(minimum)} needed from articles in the same story`;
}

export interface CorrectedView {
  text: string;
  /** False when the counts can't be right; the raw counts go to technical details. */
  consistent: boolean;
}

/** Stories I corrected: "3 of 40 reviewed stories needed a correction (8%)". Never a percent of nothing. */
export function storiesCorrected(rate: ManagementRate): CorrectedView {
  if (!(rate.denominator > 0)) {
    return { text: 'No reviewed stories yet.', consistent: true };
  }
  if (!(rate.numerator >= 0) || rate.numerator > rate.denominator || (rate.ratio != null && !validRatio(rate.ratio))) {
    return { text: "These counts don't add up, so no percentage is shown.", consistent: false };
  }
  const pct = formatRate(rate);
  return {
    text: `${ofTotal(rate.numerator, rate.denominator)} ${nounFor(rate.denominator, 'reviewed story', 'reviewed stories')} needed a correction${pct ? ` (${pct})` : ''}.`,
    consistent: true,
  };
}

export function correctionActions(count: number): string {
  return count > 0 ? `${pluralize(count, 'correction action')} in this period.` : 'No correction actions in this period.';
}

/** "5 “I'm not sure” answers and 8 targeted checks aren't counted in accuracy." Null when all are zero. */
export function notCounted(accuracy: ManagementAccuracy): string | null {
  const parts: string[] = [];
  if (accuracy.notSureReviews > 0) {
    parts.push(pluralize(accuracy.notSureReviews, "“I'm not sure” answer"));
  }
  if (accuracy.skippedReviews > 0) {
    parts.push(pluralize(accuracy.skippedReviews, 'skipped check'));
  }
  if (accuracy.targetedReviews > 0) {
    parts.push(pluralize(accuracy.targetedReviews, 'targeted check'));
  }
  if (parts.length === 0) {
    return null;
  }
  const aside = accuracy.notSureReviews + accuracy.skippedReviews + accuracy.targetedReviews;
  const single = parts.length === 1 && aside === 1;
  return `${joinList(parts)} ${single ? "isn't" : "aren't"} counted in accuracy.`;
}

// Model versions --------------------------------------------------------------------------------

export interface VersionView {
  version: ManagementVersion;
  id: string;
  started: TimeView | null;
  lastSeen: TimeView | null;
  decisions: string;
  decisionTime: string;
  passTime: string;
  benchmark: string;
  changed: string | null;
  changedNames: string | null;
}

function benchmarkText(precision: ManagementEstimate | null, recall: ManagementEstimate | null): string {
  if (!precision && !recall) {
    return 'Not scored on the fixed test set yet';
  }
  const parts: string[] = [];
  for (const [code, estimate] of [['precision', precision], ['recall', recall]] as const) {
    const value = estimate && estimate.enoughData && validRatio(estimate.value) ? formatEstimate(estimate) : null;
    if (value) {
      parts.push(`${METRIC_COPY[code].label} ${value}`);
    }
  }
  return parts.length > 0 ? parts.join(' · ') : 'Not enough reviewed pairs on the fixed test set yet';
}

export function versionView(version: ManagementVersion, now: number): VersionView {
  const changed = (version.changedFromPrevious ?? []).filter((name) => !!name?.trim());
  return {
    version,
    id: version.versionId,
    started: timeView(version.firstSeenAt, now),
    lastSeen: timeView(version.lastSeenAt, now),
    decisions: finite(version.decisions) ? pluralize(version.decisions, 'decision') : NOT_RECORDED,
    decisionTime: formatDuration(version.averageDecisionMs) ?? NOT_RECORDED,
    passTime: formatDuration(version.averagePassMs) ?? NOT_RECORDED,
    benchmark: benchmarkText(version.benchmarkPrecision, version.benchmarkRecall),
    changed: changed.length > 0 ? `${pluralize(changed.length, 'setting')} changed from the previous version.` : null,
    changedNames: changed.length > 0 ? `Changed settings: ${changed.join(', ')}` : null,
  };
}

/** Newest first by first start, keeping the server's order for ties. */
export function newestFirst(versions: readonly ManagementVersion[]): ManagementVersion[] {
  return versions
    .map((version, index) => ({ version, index, time: parseTime(version.firstSeenAt) ?? 0 }))
    .sort((a, b) => b.time - a.time || a.index - b.index)
    .map((entry) => entry.version);
}

export interface PairSideView {
  headline: string;
  source: string | null;
}

export interface ExampleView {
  id: number;
  left: PairSideView;
  right: PairSideView;
  answer: string | null;
}

export interface ScoreRow {
  label: string;
  first: string;
  second: string;
}

export interface ComparisonView {
  firstId: string;
  secondId: string;
  facts: string[];
  scores: ScoreRow[] | null;
  examples: ExampleView[];
}

function side(value: ManagementReviewSide): PairSideView {
  return { headline: value.headline?.trim() || 'Untitled article', source: value.sourceName?.trim() || null };
}

function score(estimate: ManagementEstimate): string | null {
  return estimate.enoughData && validRatio(estimate.value) ? formatEstimate(estimate) : null;
}

export function comparisonView(comparison: ManagementVersionComparison): ComparisonView {
  const rows = [
    { label: METRIC_COPY.precision.label, first: score(comparison.firstPrecision), second: score(comparison.secondPrecision) },
    { label: METRIC_COPY.recall.label, first: score(comparison.firstRecall), second: score(comparison.secondRecall) },
  ];
  const anyScore = rows.some((row) => row.first || row.second);
  return {
    firstId: comparison.first.versionId,
    secondId: comparison.second.versionId,
    facts: [
      pluralize(comparison.sharedPairs, 'shared pair'),
      pluralize(comparison.agreements, 'agreement'),
      pluralize(comparison.disagreements, 'disagreement'),
    ],
    scores: anyScore
      ? rows.map((row) => ({ label: row.label, first: row.first ?? 'Not enough yet', second: row.second ?? 'Not enough yet' }))
      : null,
    examples: (comparison.examples ?? []).map((pair: ManagementEvaluationPair) => ({
      id: pair.pairId,
      left: side(pair.left),
      right: side(pair.right),
      answer: pair.answer ? EVALUATION_ANSWER_LABELS[pair.answer] ?? null : null,
    })),
  };
}
