import {
  ManagementDashboardChart,
  ManagementHealth,
  ManagementMetric,
  ManagementMetricCode,
  ManagementOverviewMetric,
  ManagementOverviewRange,
  ManagementPerformance,
  ManagementPoint,
  ManagementProcess,
  ManagementProcessCode,
  ManagementRange,
} from '../../../models';
import { METRIC_COPY, OVERVIEW_METRIC_LABELS, PIPELINE_STAGE_LABELS } from '../shared/copy';
import { formatChange, formatMetric, formatRatio } from '../shared/format';

export const SITE_METRICS: ManagementOverviewMetric[] = [
  'published_stories',
  'published_articles',
  'active_news_sources',
  'articles_collected',
];

export const OVERVIEW_RANGES: ManagementOverviewRange[] = ['24h', '7d', '30d', '90d', '365d', 'all'];

export const CLUSTER_METRICS: { id: ManagementMetricCode; label: string }[] = [
  { id: 'f1', label: METRIC_COPY.f1.label },
  { id: 'precision', label: METRIC_COPY.precision.label },
  { id: 'recall', label: METRIC_COPY.recall.label },
  { id: 'incorrect_merges', label: METRIC_COPY.incorrect_merges.label },
  { id: 'incorrect_splits', label: METRIC_COPY.incorrect_splits.label },
  { id: 'stories_corrected', label: METRIC_COPY.stories_corrected.label },
  { id: 'average_story_size', label: METRIC_COPY.average_story_size.label },
  { id: 'single_article_share', label: METRIC_COPY.single_article_share.label },
  { id: 'embedding_distribution', label: METRIC_COPY.embedding_distribution.label },
];

const PIPELINE_CODES: Array<ManagementProcessCode | 'REVIEW'> = [
  'COLLECTION',
  'GROUPING',
  'COVERAGE',
  'REVIEW',
  'PUBLISHING',
];

export function performanceRange(range: ManagementOverviewRange): ManagementRange {
  switch (range) {
    case '24h':
      return '24h';
    case '7d':
      return '7d';
    case '30d':
      return '30d';
    default:
      return '90d';
  }
}

export function rangeClipped(range: ManagementOverviewRange): boolean {
  return range === '365d' || range === 'all';
}

export function chartValue(chart: ManagementDashboardChart | null, unit = chart?.unit ?? 'COUNT'): string {
  if (!chart || chart.current == null) {
    return 'No data yet';
  }
  return formatMetric(chart.current, unit) ?? 'No data yet';
}

export function chartChange(chart: ManagementDashboardChart | null): string | null {
  if (!chart || chart.change == null) {
    return null;
  }
  const amount = formatChange(chart.change, chart.unit);
  if (!amount) {
    return null;
  }
  if (chart.changePct == null) {
    return amount;
  }
  const pct = formatRatio(Math.abs(chart.changePct));
  return pct ? `${amount} (${chart.change >= 0 ? '' : '−'}${pct.replace('−', '')})` : amount;
}

export function changeTone(chart: ManagementDashboardChart | null): 'up' | 'down' | 'flat' | 'none' {
  if (!chart || chart.direction == null) {
    return 'none';
  }
  if (chart.direction === 'UP') {
    return 'up';
  }
  if (chart.direction === 'DOWN') {
    return 'down';
  }
  return 'flat';
}

export interface PipelineRow {
  code: ManagementProcessCode | 'REVIEW';
  label: string;
  status: string;
  tone: 'ok' | 'info' | 'warn' | 'bad' | 'muted' | 'busy';
  count: string;
  updated: string | null;
  errors: number;
  link: string;
}

export function pipelineRows(
  processes: readonly ManagementProcess[],
  waiting: number | null,
): PipelineRow[] {
  const byCode = new Map(processes.map((process) => [process.code, process]));
  return PIPELINE_CODES.map((code) => {
    if (code === 'REVIEW') {
      const count = waiting ?? 0;
      return {
        code,
        label: PIPELINE_STAGE_LABELS.REVIEW,
        status: count > 0 ? 'Waiting' : 'Clear',
        tone: count > 0 ? 'warn' : 'ok',
        count: waiting == null ? 'Not recorded' : String(count),
        updated: null,
        errors: 0,
        link: '/management/needs-review',
      };
    }
    const process = byCode.get(code);
    if (!process) {
      return {
        code,
        label: PIPELINE_STAGE_LABELS[code],
        status: 'Not available yet',
        tone: 'muted',
        count: 'Not recorded',
        updated: null,
        errors: 0,
        link: '/management/system-health',
      };
    }
    return {
      code,
      label: PIPELINE_STAGE_LABELS[code],
      status: process.status === 'WAITING_FOR_DATA' ? 'Waiting for data' : process.status === 'WORKING' ? 'Working' : process.status === 'FAILED' ? 'Failed' : process.status === 'DELAYED' ? 'Delayed' : process.status === 'RUNNING' ? 'Running' : process.status === 'PAUSED' ? 'Paused' : process.status,
      tone:
        process.status === 'WORKING'
          ? 'ok'
          : process.status === 'FAILED'
            ? 'bad'
            : process.status === 'DELAYED'
              ? 'warn'
              : process.status === 'RUNNING'
                ? 'busy'
                : 'muted',
      count: process.waiting != null ? String(process.waiting) : process.completed != null ? String(process.completed) : 'Not recorded',
      updated: process.lastSuccessAt,
      errors: process.failed ?? process.recentErrors.length,
      link: '/management/system-health',
    };
  });
}

export function healthFailed(health: ManagementHealth | null): boolean {
  return !!health?.processes.some((process) => process.status === 'FAILED');
}

export function clusterSeries(page: ManagementPerformance | null, code: ManagementMetricCode): {
  unit: ManagementMetric['unit'];
  points: ManagementPoint[];
  current: number | null;
  available: boolean;
  reason: string | null;
  sample: string | null;
} {
  if (!page) {
    return { unit: 'RATIO', points: [], current: null, available: true, reason: null, sample: null };
  }
  if (code === 'precision' || code === 'recall' || code === 'f1' || code === 'incorrect_merges' || code === 'incorrect_splits') {
    const estimate =
      code === 'precision'
        ? page.accuracy.precision
        : code === 'recall'
          ? page.accuracy.recall
          : code === 'f1'
            ? page.accuracy.f1
            : code === 'incorrect_merges'
              ? page.accuracy.incorrectMerges
              : page.accuracy.incorrectSplits;
    const points = code === 'precision' ? page.accuracy.precisionSeries : code === 'recall' ? page.accuracy.recallSeries : [];
    return {
      unit: 'RATIO',
      points,
      current: estimate.enoughData ? estimate.value : null,
      available: true,
      reason: estimate.enoughData ? null : 'More reviews are needed before we can measure accuracy.',
      sample: estimate.denominator > 0 ? `Based on ${estimate.denominator} reviews` : null,
    };
  }
  const metric = [...page.incoming, ...page.grouping].find((item) => item.code === code);
  if (!metric) {
    return { unit: 'RATIO', points: [], current: null, available: false, reason: 'Not available yet', sample: null };
  }
  return {
    unit: metric.unit,
    points: metric.series,
    current: metric.available ? metric.current : null,
    available: metric.available,
    reason: metric.available ? null : METRIC_COPY[code].explanation,
    sample: metric.currentSample != null ? `Based on ${metric.currentSample}` : null,
  };
}

export function siteMetricLabel(metric: ManagementOverviewMetric): string {
  return OVERVIEW_METRIC_LABELS[metric];
}
