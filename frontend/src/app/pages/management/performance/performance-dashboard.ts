import {
  ManagementAccuracy,
  ManagementBaseline,
  ManagementEstimate,
  ManagementMetric,
  ManagementMetricCode,
  ManagementPerformance,
  ManagementPoint,
  ManagementSizeBin,
  ManagementTargets,
} from '../../../models';
import {
  BASELINE_METHOD_LABELS,
  BASELINE_METHODOLOGY_LABELS,
  BASELINE_VERSION_LABELS,
  DATASET_LABELS,
  METRIC_COPY,
  NOT_ENOUGH_REVIEWED,
  SIZE_BIN_LABELS,
  type Tone,
} from '../shared/copy';
import { formatChange, formatEstimate, formatInterval, formatMetric, shortDate } from '../shared/format';
import { formatCount, pluralize } from '../shared/plural';
import { ChartMetric, NO_DATA_YET, NOT_RECORDED, changeText, metricView, type MetricView, type StatusView } from './performance-view';

/* The Algorithm performance dashboard, worked out from the API. No Angular here. */

const HIGHER_IS_WORSE = new Set<ChartMetric>(['incorrect_merges', 'incorrect_splits', 'stories_corrected']);

export interface HeroView {
  label: string;
  definition: string;
  value: string;
  measured: boolean;
  change: string | null;
  changeShort: string | null;
  changeTone: 'ok' | 'bad' | 'muted';
  currentValue: number | null;
  sample: string | null;
  interval: string | null;
  target: string | null;
  targetValue: number | null;
  timeframe: string;
  version: string | null;
  scope: string;
  points: ManagementPoint[];
  unit: 'RATIO';
  standing: StatusView;
}

export interface DriftRow {
  code: ManagementMetricCode | 'f1';
  label: string;
  explanation: string;
  baseline: string;
  current: string;
  standing: StatusView;
  why: string;
  metric: ManagementMetric | null;
}

export interface DriftSection {
  id: 'input' | 'behavior' | 'performance';
  title: string;
  explanation: string;
  rows: DriftRow[];
}

export interface SizeBar {
  code: string;
  label: string;
  count: number;
  height: number;
  storiesLink: boolean;
}

export interface BarChart {
  bars: SizeBar[];
  ticks: string[];
  max: number;
}

export interface KpiTile {
  id: string;
  label: string;
  value: string;
  hint: string | null;
  hintTone: 'up' | 'down' | null;
  baseline: string | null;
  tone: Tone | null;
  metric: ChartMetric | null;
}

export interface ScoreCard {
  metric: ChartMetric;
  label: string;
  value: string;
}

export interface DonutSlice {
  label: string;
  count: number;
  tone: 'ok' | 'bad' | 'info';
  /** Portion of the ring, 0 to 1. */
  share: number;
  /** Where this slice starts, 0 to 1. */
  offset: number;
}

export interface DonutView {
  total: number;
  slices: DonutSlice[];
  aside: string | null;
  scope: string;
}

export interface ErrorRow {
  label: string;
  count: string;
  rate: string;
  confirmed: boolean;
  version: string | null;
  corrected: string;
}

export interface VersionScore {
  id: string;
  active: boolean;
  started: string;
  precision: string;
  recall: string;
  f1: string;
  sample: string;
  incorrect: string;
  missed: string;
}

export function pageStanding(page: ManagementPerformance): StatusView {
  const relevant = [...(page.grouping ?? []), ...(page.accuracyMetrics ?? []), ...(page.incoming ?? [])].filter(
    (metric) => metric.available && metric.category !== 'INFRASTRUCTURE',
  );
  const accuracyDown = relevant.some((metric) => metric.category === 'ACCURACY' && metric.status === 'NEEDS_ATTENTION');
  if (accuracyDown && page.baseline?.complete) {
    return { label: 'Performance degradation', tone: 'bad' };
  }
  if (relevant.some((metric) => metric.category === 'GROUPING' && metric.status === 'NEEDS_ATTENTION') && page.baseline?.complete) {
    return { label: 'Significant drift', tone: 'bad' };
  }
  if (relevant.some((metric) => metric.status === 'WORTH_CHECKING') && page.baseline?.complete) {
    return { label: 'Changes detected', tone: 'warn' };
  }
  if (page.baseline?.complete && relevant.some((metric) => metric.status === 'NORMAL')) {
    return { label: 'Stable', tone: 'ok' };
  }
  return { label: 'Insufficient data', tone: 'muted' };
}

export function baselineNote(page: ManagementPerformance): string {
  const baseline = page.baseline;
  if (!baseline) {
    return 'No baseline is recorded for this period.';
  }
  const method = BASELINE_METHOD_LABELS[baseline.method] ?? 'Baseline';
  const how = BASELINE_METHODOLOGY_LABELS[baseline.methodology] ?? '';
  if (baseline.method === 'BENCHMARK') {
    const pairs = baseline.observations > 0 ? pluralize(baseline.observations, 'answered pair') : 'no answered pairs yet';
    return `${method}. ${how}. It holds ${pairs}. It compares algorithm versions and is not a baseline for live grouping, so nothing here is marked stable.`;
  }
  const requested = span(baseline.requestedFrom, baseline.requestedTo, baseline.requestedDays);
  const measured = baseline.measuredDays > 0
    ? span(baseline.measuredFrom, baseline.measuredTo, baseline.measuredDays)
    : 'no measured days';
  const observations = baseline.observations > 0 ? pluralize(baseline.observations, 'observation') : 'no observations';
  const version = versionSentence(baseline);
  const completeness = baseline.complete
    ? 'The baseline covers the requested period.'
    : 'The baseline is incomplete, so nothing is marked stable.';
  return `${method}. Requested ${requested}. Measured ${measured}, ${observations}. ${version} ${how}. ${completeness}`;
}

export function heroView(page: ManagementPerformance, metric: ChartMetric): HeroView {
  const copy = METRIC_COPY[metric];
  const estimate = estimateFor(page, metric);
  const measured = isMeasured(page, metric, estimate);
  const change = measured && page.baseline?.complete ? signedChange(page, metric) : null;
  const points = measured ? seriesFor(page, metric) : [];
  const targetValue = targetFor(page.targets, metric);
  return {
    label: chartLabel(metric, copy.label),
    definition: copy.definition,
    value: measured ? measuredValue(page, metric, estimate) : NOT_ENOUGH_REVIEWED,
    measured,
    change: change?.text ?? null,
    changeShort: change?.short ?? null,
    changeTone: change?.tone ?? 'muted',
    currentValue: measured ? currentNumber(page, metric, estimate) : null,
    sample: measured ? sampleFor(page, metric, estimate) : null,
    interval: estimate && measured ? formatInterval(estimate) : null,
    target: targetValue == null ? null : formatMetric(targetValue, 'RATIO'),
    targetValue,
    timeframe: timeframe(page),
    version: page.algorithmVersion?.trim() || null,
    scope: page.accuracy?.dataset === 'BENCHMARK'
      ? 'On the fixed test set. This is not live accuracy.'
      : 'On the evaluated sample. This is not a count of every article.',
    points,
    unit: 'RATIO',
    standing: pageStanding(page),
  };
}

export function driftRows(page: ManagementPerformance): DriftRow[] {
  return [
    rowFrom(page, 'average_story_size'),
    rowFrom(page, 'single_article_share'),
    rowFrom(page, 'similarity_within'),
    rowFrom(page, 'stories_corrected'),
    rowFrom(page, 'held_for_review_share'),
  ];
}

export function driftSections(page: ManagementPerformance): DriftSection[] {
  const inputCodes: ManagementMetricCode[] = ['source_mix_change', 'vocabulary_change', 'articles_collected', 'embedding_distribution'];
  const behaviorCodes: ManagementMetricCode[] = [
    'average_story_size', 'median_story_size', 'single_article_share', 'similarity_within', 'similarity_between', 'held_for_review_share',
  ];
  const unavailable = (page.incoming ?? []).filter((metric) => !metric.available && !inputCodes.includes(metric.code));
  return [
    {
      id: 'input',
      title: 'Input',
      explanation: 'Changes in the news the algorithm sees. A change in the news is not proof the algorithm got worse. Word overlap is a hashing-v1 cosine, not a learned embedding and not a probability.',
      rows: [...inputCodes.map((code) => rowFrom(page, code)), ...unavailable.map((metric) => rowFromMetric(page, metric))],
    },
    {
      id: 'behavior',
      title: 'Grouping behavior',
      explanation: 'How stories are being formed. These numbers are not verified accuracy.',
      rows: behaviorCodes.map((code) => rowFrom(page, code)),
    },
    {
      id: 'performance',
      title: 'Verified performance',
      explanation: 'From human reviews only. Unresolved and unsure answers are left out.',
      rows: [
        rowFrom(page, 'precision'),
        rowFrom(page, 'recall'),
        f1Row(page),
        rowFrom(page, 'stories_corrected'),
      ],
    },
  ];
}

export function sizeBars(bins: readonly ManagementSizeBin[] | null | undefined): SizeBar[] {
  return barChart(bins)?.bars ?? [];
}

export function barChart(bins: readonly ManagementSizeBin[] | null | undefined): BarChart | null {
  const rows = bins ?? [];
  const top = rows.reduce((highest, bin) => Math.max(highest, bin.stories), 0);
  if (top <= 0) {
    return null;
  }
  const max = niceCount(top);
  return {
    max,
    ticks: [max, max * 0.75, max * 0.5, max * 0.25, 0].map((tick) => String(Math.round(tick))),
    bars: rows.map((bin) => ({
      code: bin.code,
      label: bin.code === 'ONE' ? '1 article' : SIZE_BIN_LABELS[bin.code] ?? bin.code,
      count: bin.stories,
      height: Math.max(bin.stories > 0 ? 2 : 0, Math.round((bin.stories / max) * 100)),
      storiesLink: bin.code === 'ONE' || bin.code === 'TWENTY_ONE_PLUS',
    })),
  };
}

export function kpiTiles(page: ManagementPerformance): KpiTile[] {
  return [
    scoreTile(page, 'precision', 'Precision'),
    scoreTile(page, 'recall', 'Recall'),
    scoreTile(page, 'f1', 'F1 score'),
    {
      id: 'drift',
      label: 'Model drift',
      value: pageStanding(page).label,
      hint: null,
      hintTone: null,
      baseline: null,
      tone: pageStanding(page).tone,
      metric: null,
    },
  ];
}

export function scoreCards(page: ManagementPerformance): ScoreCard[] {
  return (['precision', 'recall', 'f1'] as const).map((metric) => ({
    metric,
    label: metric === 'f1' ? 'F1 score' : metric === 'precision' ? 'Precision' : 'Recall',
    value: heroView(page, metric).measured ? heroView(page, metric).value : '—',
  }));
}

export function clusterStanding(page: ManagementPerformance, metric: ChartMetric): StatusView {
  const hero = heroView(page, metric);
  if (hero.measured && hero.currentValue != null && hero.targetValue != null) {
    const worse = HIGHER_IS_WORSE.has(metric);
    const above = worse ? hero.currentValue <= hero.targetValue : hero.currentValue >= hero.targetValue;
    return above ? { label: 'Above target', tone: 'ok' } : { label: 'Below target', tone: 'warn' };
  }
  return hero.standing;
}

export function reviewDonut(accuracy: ManagementAccuracy): DonutView | null {
  if (!accuracy || accuracy.completedReviews <= 0) {
    return null;
  }
  const correctTogether = accuracy.precision?.numerator ?? 0;
  const incorrect = accuracy.incorrectMerges?.numerator ?? 0;
  const missed = accuracy.incorrectSplits?.numerator ?? 0;
  const keptApart = (accuracy.incorrectSplits?.denominator ?? 0) - missed;
  if (keptApart < 0) {
    return null;
  }
  const correct = correctTogether + keptApart;
  const total = correct + incorrect + missed;
  if (total <= 0) {
    return null;
  }
  const raw = [
    { label: 'Correct decisions', count: correct, tone: 'ok' as const },
    { label: 'Incorrectly grouped articles', count: incorrect, tone: 'bad' as const },
    { label: 'Missed article connections', count: missed, tone: 'info' as const },
  ].filter((slice) => slice.count > 0);
  let cursor = 0;
  const slices = raw.map((slice) => {
    const share = slice.count / total;
    const drawn = { ...slice, share, offset: cursor };
    cursor += share;
    return drawn;
  });
  return {
    total,
    slices,
    aside: notInAccuracy(accuracy),
    scope: accuracy.dataset === 'BENCHMARK' ? 'On the fixed test set.' : 'On the evaluated sample.',
  };
}

export function errorRows(page: ManagementPerformance): ErrorRow[] {
  const version = page.algorithmVersion?.trim() || null;
  const accuracy = page.accuracy;
  return [
    errorRow('Incorrectly grouped articles', accuracy.incorrectMerges, true, version),
    errorRow('Missed article connections', accuracy.incorrectSplits, true, version),
  ];
}

export function suspectedRows(page: ManagementPerformance): DriftRow[] {
  return ['possible_incorrect_merges', 'possible_missed_matches'].map((code) => rowFrom(page, code as ManagementMetricCode));
}

export function versionScores(versions: readonly { versionId: string; current: boolean; firstSeenAt: string; benchmarkPrecision: ManagementEstimate | null; benchmarkRecall: ManagementEstimate | null }[]): VersionScore[] {
  return versions.map((version) => {
    const precision = version.benchmarkPrecision;
    const recall = version.benchmarkRecall;
    const f1 = precision != null && recall != null && precision.enoughData && recall.enoughData && precision.value != null && recall.value != null && precision.value + recall.value > 0
      ? formatMetric((2 * precision.value * recall.value) / (precision.value + recall.value), 'RATIO')
      : null;
    return {
      id: version.versionId,
      active: version.current,
      started: shortDate(version.firstSeenAt) ?? NOT_RECORDED,
      precision: scored(precision),
      recall: scored(recall),
      f1: f1 ?? 'Not scored yet',
      sample: precision && precision.denominator > 0 ? pluralize(precision.denominator, 'pair') : 'Not scored yet',
      incorrect: 'Not recorded',
      missed: 'Not recorded',
    };
  });
}

export function behaviorFacts(page: ManagementPerformance): { label: string; value: string; definition: string }[] {
  const codes: ManagementMetricCode[] = [
    'started_new', 'joined_existing', 'average_story_size', 'median_story_size', 'largest_story',
    'single_article_share', 'held_for_review_share', 'moved_between',
  ];
  return codes.map((code) => {
    const view = metricView(findMetric(page, code) ?? missing(code));
    return { label: view.label, value: view.available ? view.now : view.unavailable ?? NO_DATA_YET, definition: view.definition };
  });
}

function errorRow(label: string, estimate: ManagementEstimate, confirmed: boolean, version: string | null): ErrorRow {
  const measured = estimate?.enoughData && finiteNumber(estimate.value);
  return {
    label,
    count: estimate ? pluralize(estimate.numerator, 'pair') : NO_DATA_YET,
    rate: measured ? formatEstimate(estimate) ?? NOT_ENOUGH_REVIEWED : NOT_ENOUGH_REVIEWED,
    confirmed,
    version,
    corrected: 'A confirmed error stays in the review record. Correcting a story does not retrain the algorithm.',
  };
}

function rowFrom(page: ManagementPerformance, code: ManagementMetricCode): DriftRow {
  return rowFromMetric(page, findMetric(page, code) ?? missing(code));
}

function rowFromMetric(page: ManagementPerformance, metric: ManagementMetric): DriftRow {
  const view = metricView(metric);
  return {
    code: metric.code,
    label: view.label,
    explanation: view.explanation ?? view.definition,
    baseline: view.usual,
    current: view.available ? view.now : view.unavailable ?? 'Not available',
    standing: standingFor(metric, page.baseline),
    why: whyFlagged(view, page.baseline),
    metric: view.available ? metric : null,
  };
}

function f1Row(page: ManagementPerformance): DriftRow {
  const estimate = page.accuracy?.f1;
  const measured = !!estimate?.enoughData && finiteNumber(estimate.value);
  const baseline = f1Baseline(page);
  const current = measured ? formatEstimate(estimate) ?? NOT_ENOUGH_REVIEWED : NOT_ENOUGH_REVIEWED;
  const precision = findMetric(page, 'precision');
  const recall = findMetric(page, 'recall');
  const status = worse(precision?.status, recall?.status);
  return {
    code: 'f1',
    label: 'F1 score',
    explanation: METRIC_COPY.f1.explanation,
    baseline: baseline == null ? NO_DATA_YET : formatMetric(baseline, 'RATIO') ?? NO_DATA_YET,
    current,
    standing: standingFor({ ...missing('f1'), status, category: 'ACCURACY', available: true }, page.baseline),
    why: page.baseline?.complete
      ? 'F1 is the harmonic mean of precision and recall on the evaluated sample.'
      : 'The baseline is incomplete, so this is not evidence of a change.',
    metric: null,
  };
}

function standingFor(metric: Pick<ManagementMetric, 'status' | 'category' | 'available'>, baseline: ManagementBaseline | null | undefined): StatusView {
  if (!metric.available || !baseline?.complete || metric.status === 'MORE_DATA_NEEDED' || metric.status === 'NOT_AVAILABLE') {
    return { label: 'Insufficient data', tone: 'muted' };
  }
  if (metric.status === 'NORMAL') {
    return { label: 'Stable', tone: 'ok' };
  }
  if (metric.status === 'WORTH_CHECKING') {
    return { label: 'Changes detected', tone: 'warn' };
  }
  if (metric.category === 'ACCURACY') {
    return { label: 'Performance degradation', tone: 'bad' };
  }
  return { label: 'Significant drift', tone: 'bad' };
}

function whyFlagged(view: MetricView, baseline: ManagementBaseline | null | undefined): string {
  if (!baseline?.complete) {
    return 'The baseline does not cover the requested period, so this is not evidence of drift.';
  }
  if (!view.available) {
    return view.unavailable ?? 'Not available.';
  }
  if (view.metric.status === 'MORE_DATA_NEEDED') {
    return 'There is not enough data to compare this with the baseline.';
  }
  if (view.metric.status === 'NORMAL') {
    return 'Inside the configured threshold for this metric.';
  }
  if (view.change) {
    return `${view.label}: ${view.change}.`;
  }
  return 'This moved past the configured threshold.';
}

function findMetric(page: ManagementPerformance, code: ManagementMetricCode): ManagementMetric | null {
  return [...(page.incoming ?? []), ...(page.grouping ?? []), ...(page.accuracyMetrics ?? [])].find((metric) => metric.code === code) ?? null;
}

function missing(code: ManagementMetricCode): ManagementMetric {
  return {
    code,
    category: METRIC_COPY[code] ? 'GROUPING' : 'GROUPING',
    unit: 'RATIO',
    available: false,
    unavailableReason: 'NOT_ENOUGH_DATA',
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
  };
}

function estimateFor(page: ManagementPerformance, metric: ChartMetric): ManagementEstimate | null {
  const accuracy = page.accuracy;
  if (!accuracy) {
    return null;
  }
  switch (metric) {
    case 'precision':
      return accuracy.precision;
    case 'recall':
      return accuracy.recall;
    case 'f1':
      return accuracy.f1;
    case 'incorrect_merges':
      return accuracy.incorrectMerges;
    case 'incorrect_splits':
      return accuracy.incorrectSplits;
    default:
      return null;
  }
}

function isMeasured(page: ManagementPerformance, metric: ChartMetric, estimate: ManagementEstimate | null): boolean {
  if (metric === 'stories_corrected') {
    const rate = page.accuracy?.storiesCorrected;
    return !!rate && rate.denominator > 0 && finiteNumber(rate.ratio);
  }
  return !!estimate && estimate.enoughData && finiteNumber(estimate.value);
}

function measuredValue(page: ManagementPerformance, metric: ChartMetric, estimate: ManagementEstimate | null): string {
  if (metric === 'stories_corrected') {
    return formatMetric(page.accuracy.storiesCorrected.ratio, 'RATIO') ?? NOT_ENOUGH_REVIEWED;
  }
  return formatEstimate(estimate) ?? NOT_ENOUGH_REVIEWED;
}

function sampleFor(page: ManagementPerformance, metric: ChartMetric, estimate: ManagementEstimate | null): string | null {
  if (metric === 'stories_corrected') {
    const rate = page.accuracy.storiesCorrected;
    return `${formatCount(rate.numerator)} of ${pluralize(rate.denominator, 'reviewed story')}`;
  }
  if (!estimate || estimate.denominator <= 0) {
    return null;
  }
  const noun = metric === 'precision' || metric === 'incorrect_merges' ? 'reviewed grouped pair' : 'review';
  return `${formatCount(estimate.numerator)} of ${pluralize(estimate.denominator, noun)}`;
}

function seriesFor(page: ManagementPerformance, metric: ChartMetric): ManagementPoint[] {
  if (metric === 'precision') {
    return page.accuracy?.precisionSeries ?? [];
  }
  if (metric === 'recall') {
    return page.accuracy?.recallSeries ?? [];
  }
  if (metric === 'f1') {
    return f1Series(page.accuracy?.precisionSeries ?? [], page.accuracy?.recallSeries ?? []);
  }
  const stored = findMetric(page, metric as ManagementMetricCode);
  return stored?.series ?? [];
}

function f1Series(precision: readonly ManagementPoint[], recall: readonly ManagementPoint[]): ManagementPoint[] {
  const byTime = new Map(recall.map((point) => [point.at, point]));
  return precision.map((point) => {
    const other = byTime.get(point.at);
    if (!finiteNumber(point.value) || !other || !finiteNumber(other.value) || point.value + other.value <= 0) {
      return { ...point, value: null, numerator: null };
    }
    const sample = point.sample != null && other.sample != null ? Math.min(point.sample, other.sample) : point.sample ?? other.sample;
    return { ...point, value: (2 * point.value * other.value) / (point.value + other.value), numerator: null, sample };
  });
}

function signedChange(page: ManagementPerformance, metric: ChartMetric): { text: string; short: string; tone: 'ok' | 'bad' | 'muted' } | null {
  if (metric === 'f1') {
    const current = page.accuracy?.f1;
    const baseline = f1Baseline(page);
    if (!current?.enoughData || !finiteNumber(current.value) || baseline == null) {
      return null;
    }
    const delta = current.value - baseline;
    const text = changeText({ change: delta, direction: delta > 0 ? 'UP' : delta < 0 ? 'DOWN' : 'FLAT', unit: 'RATIO' });
    const short = formatChange(delta, 'RATIO');
    return text && short ? { text, short, tone: toneFor(metric, delta) } : null;
  }
  const code = metric as ManagementMetricCode;
  const found = findMetric(page, code);
  if (!found) {
    return null;
  }
  const text = changeText(found);
  const short = formatChange(found.change, found.unit);
  if (!text || !short || !finiteNumber(found.change)) {
    return null;
  }
  return { text, short, tone: toneFor(metric, found.change) };
}

function currentNumber(page: ManagementPerformance, metric: ChartMetric, estimate: ManagementEstimate | null): number | null {
  if (metric === 'stories_corrected') {
    const rate = page.accuracy?.storiesCorrected;
    return rate && finiteNumber(rate.ratio) ? rate.ratio : null;
  }
  return estimate && finiteNumber(estimate.value) ? estimate.value : null;
}

function scoreTile(page: ManagementPerformance, metric: ChartMetric, label: string): KpiTile {
  const hero = heroView(page, metric);
  return {
    id: metric,
    label,
    value: hero.measured ? hero.value : '—',
    hint: hero.measured ? hero.changeShort : NOT_ENOUGH_REVIEWED,
    hintTone: hero.measured && hero.changeTone === 'ok' ? 'up' : hero.measured && hero.changeTone === 'bad' ? 'down' : null,
    baseline: hero.measured ? baselineLabel(page, metric) : null,
    tone: hero.measured ? null : 'muted',
    metric,
  };
}

function niceCount(value: number): number {
  if (value <= 4) {
    return 4;
  }
  const magnitude = 10 ** Math.floor(Math.log10(value));
  for (const factor of [1, 2, 2.5, 4, 5, 8, 10]) {
    if (factor * magnitude >= value) {
      return factor * magnitude;
    }
  }
  return 10 * magnitude;
}

function toneFor(metric: ChartMetric, change: number): 'ok' | 'bad' | 'muted' {
  if (change === 0) {
    return 'muted';
  }
  const worse = HIGHER_IS_WORSE.has(metric) ? change > 0 : change < 0;
  return worse ? 'bad' : 'ok';
}

function baselineLabel(page: ManagementPerformance, metric: ChartMetric): string | null {
  if (!page.baseline?.complete) {
    return null;
  }
  if (metric === 'f1') {
    const baseline = f1Baseline(page);
    return baseline == null ? null : formatMetric(baseline, 'RATIO');
  }
  const found = findMetric(page, metric as ManagementMetricCode);
  return found && finiteNumber(found.baseline) ? formatMetric(found.baseline, found.unit) : null;
}

function f1Baseline(page: ManagementPerformance): number | null {
  if (!page.baseline?.complete) {
    return null;
  }
  const precisionBaseline = findMetric(page, 'precision')?.baseline;
  const recallBaseline = findMetric(page, 'recall')?.baseline;
  if (!finiteNumber(precisionBaseline) || !finiteNumber(recallBaseline) || precisionBaseline + recallBaseline <= 0) {
    return null;
  }
  return (2 * precisionBaseline * recallBaseline) / (precisionBaseline + recallBaseline);
}

function targetFor(targets: ManagementTargets | null | undefined, metric: ChartMetric): number | null {
  if (!targets) {
    return null;
  }
  const value = metric === 'precision' ? targets.precision
    : metric === 'recall' ? targets.recall
      : metric === 'f1' ? targets.f1
        : metric === 'incorrect_merges' ? targets.maxIncorrectGrouping
          : metric === 'incorrect_splits' ? targets.maxMissedConnection
            : targets.maxCorrectionRate;
  return finiteNumber(value) ? value : null;
}

function chartLabel(metric: ChartMetric, fallback: string): string {
  if (metric === 'precision') {
    return 'Precision on reviewed article pairs';
  }
  if (metric === 'recall') {
    return 'Recall on reviewed article pairs';
  }
  if (metric === 'f1') {
    return 'F1 score';
  }
  if (metric === 'stories_corrected') {
    return 'Manual correction rate';
  }
  if (metric === 'incorrect_merges') {
    return 'Incorrect grouping rate';
  }
  if (metric === 'incorrect_splits') {
    return 'Missed connection rate';
  }
  return fallback;
}

function timeframe(page: ManagementPerformance): string {
  const from = shortDate(page.from);
  const to = shortDate(page.to);
  if (from && to) {
    return `${from} to ${to}`;
  }
  return 'This period';
}

function span(from: string | null, to: string | null, days: number): string {
  const start = shortDate(from);
  const end = shortDate(to);
  const length = days > 0 ? pluralize(days, 'day') : 'no days';
  if (start && end) {
    return `${length} (${start} to ${end})`;
  }
  return length;
}

function versionSentence(baseline: ManagementBaseline): string {
  if (baseline.versionScope === 'ONE' && baseline.versionId) {
    return `Algorithm version ${baseline.versionId}.`;
  }
  return `${BASELINE_VERSION_LABELS[baseline.versionScope] ?? 'No algorithm version recorded'}.`;
}

function notInAccuracy(accuracy: ManagementAccuracy): string | null {
  const parts: string[] = [];
  if (accuracy.notSureReviews > 0) {
    parts.push(pluralize(accuracy.notSureReviews, 'unsure review'));
  }
  if (accuracy.skippedReviews > 0) {
    parts.push(pluralize(accuracy.skippedReviews, 'skipped review'));
  }
  if (accuracy.targetedReviews > 0) {
    parts.push(pluralize(accuracy.targetedReviews, 'targeted check'));
  }
  if (parts.length === 0) {
    return null;
  }
  return `${parts.join(', ')} ${parts.length === 1 && accuracy.notSureReviews + accuracy.skippedReviews + accuracy.targetedReviews === 1 ? 'is' : 'are'} counted separately and left out of the rates.`;
}

function scored(estimate: ManagementEstimate | null): string {
  return estimate && estimate.enoughData ? formatEstimate(estimate) ?? 'Not scored yet' : 'Not scored yet';
}

function worse(left: ManagementMetric['status'] | undefined, right: ManagementMetric['status'] | undefined): ManagementMetric['status'] {
  const rank: Record<string, number> = { NEEDS_ATTENTION: 0, WORTH_CHECKING: 1, MORE_DATA_NEEDED: 2, NOT_AVAILABLE: 3, NORMAL: 4 };
  const a = left ?? 'MORE_DATA_NEEDED';
  const b = right ?? 'MORE_DATA_NEEDED';
  return (rank[a] ?? 2) <= (rank[b] ?? 2) ? a : b;
}

function finiteNumber(value: number | null | undefined): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

export function datasetLabel(page: ManagementPerformance): string {
  return DATASET_LABELS[page.accuracy?.dataset] ?? 'Recent reviews';
}
