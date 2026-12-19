import { ParamMap } from '@angular/router';
import { ManagementActivityCategory, ManagementActivityItem, ManagementLean, ManagementMetricCode, ManagementSourceApproval } from '../../../models';
import type { ManagementActivityQuery } from '../../../story-api.service';
import { ACTIVITY_CATEGORY_LABELS, ACTIVITY_SENTENCES, LEAN_LABELS, METRIC_COPY, SOURCE_APPROVAL_LABELS } from '../shared/copy';

export const ACTIVITY_PAGE_SIZE = 50;

export const ACTIVITY_CATEGORIES = Object.keys(ACTIVITY_CATEGORY_LABELS) as ManagementActivityCategory[];

export type ActivityWho = 'all' | 'automatic' | 'manual';
export type ActivityFocus = 'all' | 'important' | 'manual' | 'errors' | 'stories' | 'articles';

export interface ActivityQuery {
  focus: ActivityFocus;
  category: ManagementActivityCategory | 'all';
  who: ActivityWho;
  q: string;
  story: string;
  from: string;
  to: string;
  severity: '' | 'ERROR' | 'WARNING';
  service: ManagementActivityCategory | '';
  source: string;
  algorithm: string;
}

export const DEFAULT_ACTIVITY_QUERY: ActivityQuery = {
  focus: 'all',
  category: 'all',
  who: 'all',
  q: '',
  story: '',
  from: '',
  to: '',
  severity: '',
  service: '',
  source: '',
  algorithm: '',
};

const FOCUSES: ActivityFocus[] = ['all', 'important', 'manual', 'errors', 'stories', 'articles'];

const STATE_LABELS: Record<string, string> = {
  PENDING: 'Waiting for review',
  APPROVED: 'Grouped',
  REJECTED: 'Left out',
  HIDDEN: 'Hidden',
  PUBLISHED: 'Published',
  PAUSED: 'Paused',
  RESUMED: 'Resumed',
};

export function readActivityQuery(params: ParamMap): ActivityQuery {
  const category = params.get('category') as ManagementActivityCategory | null;
  const who = params.get('who');
  const focus = params.get('focus') as ActivityFocus | null;
  const severity = params.get('severity');
  const service = params.get('service') as ManagementActivityCategory | null;
  return {
    focus: focus && FOCUSES.includes(focus) ? focus : 'all',
    category: category && ACTIVITY_CATEGORIES.includes(category) ? category : 'all',
    who: who === 'automatic' || who === 'manual' ? who : 'all',
    q: (params.get('q') ?? '').trim(),
    story: (params.get('story') ?? '').trim(),
    from: (params.get('from') ?? '').trim(),
    to: (params.get('to') ?? '').trim(),
    severity: severity === 'ERROR' || severity === 'WARNING' ? severity : '',
    service: service && ACTIVITY_CATEGORIES.includes(service) ? service : '',
    source: (params.get('source') ?? '').trim(),
    algorithm: (params.get('algorithm') ?? '').trim(),
  };
}

export function activityApiQuery(query: ActivityQuery, before?: string | null): ManagementActivityQuery {
  return {
    category: query.category === 'all' ? undefined : query.category,
    q: query.q || undefined,
    storyRef: storyRef(query.story),
    automatic: query.who === 'all' ? undefined : query.who === 'automatic',
    before: before || undefined,
    size: ACTIVITY_PAGE_SIZE,
    focus: query.focus === 'all' ? undefined : query.focus.toUpperCase() as ManagementActivityQuery['focus'],
    from: query.from || undefined,
    to: query.to || undefined,
    severity: query.severity || undefined,
    service: query.service || undefined,
    source: query.source || undefined,
    algorithm: query.algorithm || undefined,
  };
}

export function activityKey(query: ActivityQuery): string {
  return JSON.stringify(activityApiQuery(query));
}

export function hasActivityFilters(query: ActivityQuery): boolean {
  return query.focus !== 'all' || query.category !== 'all' || query.who !== 'all' || !!query.q || !!query.story
    || !!query.from || !!query.to || !!query.severity || !!query.service || !!query.source || !!query.algorithm;
}

export function startOfLocalDay(now = new Date()): string {
  const start = new Date(now);
  start.setHours(0, 0, 0, 0);
  return start.toISOString();
}

/** Newest unseen entries go first. Entries already on screen keep their order. */
export function prependActivity(shown: readonly ManagementActivityItem[], fresh: readonly ManagementActivityItem[]): ManagementActivityItem[] {
  const seen = new Set(shown.map((item) => item.id));
  const newer = fresh.filter((item) => !seen.has(item.id));
  const byId = new Map(fresh.map((item) => [item.id, item]));
  return [...newer, ...shown.map((item) => byId.get(item.id) ?? item)];
}

export function activitySentence(item: ManagementActivityItem): string {
  const build = ACTIVITY_SENTENCES[item.type];
  return build ? build(item) : 'Something changed.';
}

const FAILURE_CODES = new Set([
  'fetch-failed',
  'connect-timeout',
  'timeout',
  'http-401',
  'http-403',
  'http-404',
  'http-429',
  'http-500',
  'http-502',
  'http-503',
  'blank-endpoint',
  'https-only',
  'blocked-host',
  'private-address',
  'broken-url',
  'redirect',
  'hop-cap',
  'body-cap',
  'dtd-refused',
]);

/** True when a stored change is a collection or fetch failure code. */
export function isFailureChange(value: string | null | undefined): boolean {
  const text = value?.trim();
  return !!text && (FAILURE_CODES.has(text) || /^http-\d{3}$/.test(text));
}

/** A previous or updated value in plain words. Raw codes are left out. */
export function displayChange(value: string | null | undefined): string | null {
  const text = value?.trim();
  if (!text) {
    return null;
  }
  if (text in LEAN_LABELS) {
    return LEAN_LABELS[text as ManagementLean];
  }
  if (text in STATE_LABELS) {
    return STATE_LABELS[text];
  }
  if (text in METRIC_COPY) {
    return METRIC_COPY[text as ManagementMetricCode].label;
  }
  if (text in SOURCE_APPROVAL_LABELS) {
    return SOURCE_APPROVAL_LABELS[text as ManagementSourceApproval];
  }
  const coverage = parseCoverage(text);
  if (coverage) {
    return `Left ${coverage.leftPct}%, Center ${coverage.centerPct}%, Right ${coverage.rightPct}%`;
  }
  if (FAILURE_CODES.has(text)) {
    return text;
  }
  if (/^[A-Z][A-Z0-9_]{3,}$/.test(text) || /^[a-z0-9]+(?:_[a-z0-9]+)+$/.test(text) || /^[a-z0-9]+(?:-[a-z0-9]+)+$/.test(text)) {
    return null;
  }
  if (/\bhashing-v\d+\b/.test(text) || /^[a-z0-9.+-]{12,}$/i.test(text) && text.includes('+')) {
    return null;
  }
  return text;
}

export interface CoverageSnapshot {
  leftPct: number;
  centerPct: number;
  rightPct: number;
  counts: [number, number, number, number, number] | null;
  untracked: number | null;
  tracked: number | null;
}

/** Stored coverage text. Null when the value is not a coverage snapshot. */
export function parseCoverage(value: string | null | undefined): CoverageSnapshot | null {
  const text = value?.trim();
  if (!text) {
    return null;
  }
  if (text.startsWith('p:')) {
    const parts = new Map(text.split(';').map((part) => {
      const colon = part.indexOf(':');
      return [part.slice(0, colon), part.slice(colon + 1)] as const;
    }));
    const percents = parts.get('p')?.split(',').map(Number);
    if (!percents || percents.length !== 3 || percents.some((n) => !Number.isInteger(n))) {
      return null;
    }
    const counts = parts.get('n')?.split(',').map(Number);
    const untracked = parts.get('u');
    const tracked = parts.get('t');
    return {
      leftPct: percents[0],
      centerPct: percents[1],
      rightPct: percents[2],
      counts: counts && counts.length === 5 && counts.every((n) => Number.isInteger(n))
        ? [counts[0], counts[1], counts[2], counts[3], counts[4]]
        : null,
      untracked: untracked != null && /^\d+$/.test(untracked) ? Number(untracked) : null,
      tracked: tracked != null && /^\d+$/.test(tracked) ? Number(tracked) : null,
    };
  }
  const legacy = /^(\d{1,3})\/(\d{1,3})\/(\d{1,3})$/.exec(text);
  if (!legacy) {
    return null;
  }
  return {
    leftPct: Number(legacy[1]),
    centerPct: Number(legacy[2]),
    rightPct: Number(legacy[3]),
    counts: null,
    untracked: null,
    tracked: null,
  };
}

/** counts when the stored percents match and the stored counts do not. */
export function coverageShift(item: ManagementActivityItem): 'counts' | 'percents' | null {
  const before = parseCoverage(item.previousValue);
  const after = parseCoverage(item.updatedValue);
  if (!before || !after) {
    return null;
  }
  const samePercents = before.leftPct === after.leftPct && before.centerPct === after.centerPct && before.rightPct === after.rightPct;
  if (!samePercents) {
    return 'percents';
  }
  if (!before.counts || !after.counts) {
    return null;
  }
  const sameCounts = before.counts.every((count, index) => count === after.counts?.[index])
    && before.untracked === after.untracked && before.tracked === after.tracked;
  return sameCounts ? null : 'counts';
}

export function activityTitle(item: ManagementActivityItem): string {
  if (coverageShift(item) === 'counts') {
    return 'Article counts changed. The political coverage percentages stayed the same.';
  }
  return activitySentence(item);
}

const ACTIVITY_HEADLINES: Record<ManagementActivityItem['type'], string> = {
  ARTICLES_COLLECTED: 'Articles collected',
  COLLECTION_FAILED: 'Collection failed',
  SOURCE_STOPPED: 'News source stopped',
  STORY_STARTED: 'Story started',
  ARTICLE_JOINED: 'Story updated',
  DUPLICATE_JOINED: 'Repeated headline added',
  ARTICLE_HELD: 'Waiting for review',
  ARTICLE_APPROVED: 'Article approved',
  ARTICLE_REJECTED: 'Article left out',
  STORIES_COMBINED: 'Stories combined',
  STORY_SEPARATED: 'Story separated',
  ARTICLE_MOVED: 'Article moved',
  HEADLINE_WITHDRAWN: 'Headline withdrawn',
  STORY_UPDATED: 'Story updated',
  STORY_UNPUBLISHED: 'Story unpublished',
  COVERAGE_UPDATED: 'Political coverage updated',
  HEADLINE_EDITED: 'Headline edited',
  STORY_HIDDEN: 'Story hidden',
  STORY_SHOWN: 'Story published',
  LEAN_CHANGED: 'Political leaning changed',
  SOURCE_APPROVAL_CHANGED: 'News source updated',
  SOURCE_REGISTERED: 'News source added',
  SOURCE_EDITED: 'News source edited',
  ALGORITHM_CHANGED: 'Algorithm updated',
  PERFORMANCE_ALERT: 'Performance needs a look',
  PERFORMANCE_ALERT_CLEARED: 'Performance back to normal',
  EVALUATION_RECORDED: 'Clustering correction',
  JOB_FAILED: 'Collection delayed',
  CONFIG_CHANGED: 'Configuration changed',
};

/** Short row title. The sentence stays in the description under it. */
export function activityHeadline(item: ManagementActivityItem): string {
  if (item.type === 'SOURCE_APPROVAL_CHANGED') {
    if (item.updatedValue === 'APPROVED' && item.previousValue !== 'APPROVED') {
      return 'News source approved';
    }
    if (item.updatedValue === 'PAUSED') {
      return 'Collection paused';
    }
    if (item.updatedValue === 'RESUMED') {
      return 'Collection resumed';
    }
    if (item.updatedValue === 'REJECTED') {
      return 'News source rejected';
    }
  }
  if (item.type === 'COLLECTION_FAILED') {
    return 'Collection delayed';
  }
  return ACTIVITY_HEADLINES[item.type] ?? 'Activity';
}

const CLOCK_FORMAT = new Intl.DateTimeFormat('en-US', { hour: 'numeric', minute: '2-digit' });
const WEEKDAY_FORMAT = new Intl.DateTimeFormat('en-US', { weekday: 'short' });
const HOUR_FORMAT = new Intl.DateTimeFormat('en-US', { hour: 'numeric' });
const MINUTE_FORMAT = new Intl.DateTimeFormat('en-US', { hour: 'numeric', minute: '2-digit' });
const DAY_FORMAT = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' });

/** "4:12 PM". Empty when the time cannot be read. */
export function clockTime(iso: string | null | undefined): string {
  const time = iso ? Date.parse(iso) : Number.NaN;
  return Number.isNaN(time) ? '' : CLOCK_FORMAT.format(time);
}

/** A round top for the volume chart so the tallest bar sits under a labeled tick. */
export function niceChartMax(peak: number): number {
  if (!(peak > 0)) {
    return 4;
  }
  const exp = 10 ** Math.floor(Math.log10(peak));
  const fraction = peak / exp;
  const nice = fraction <= 1 ? 1 : fraction <= 2 ? 2 : fraction <= 2.5 ? 2.5 : fraction <= 5 ? 5 : 10;
  return nice * exp;
}

export function volumeTickLabel(iso: string, bucket: string, count = 0): string {
  const time = Date.parse(iso);
  if (Number.isNaN(time)) {
    return iso;
  }
  if (bucket === 'FIVE_MINUTES') {
    return MINUTE_FORMAT.format(time);
  }
  if (bucket === 'HOUR') {
    return HOUR_FORMAT.format(time);
  }
  if (bucket === 'DAY' && count > 0 && count <= 8) {
    return WEEKDAY_FORMAT.format(time);
  }
  return DAY_FORMAT.format(time);
}

export function volumeAxisIndexes(count: number): number[] {
  if (count <= 0) {
    return [];
  }
  if (count <= 8) {
    return Array.from({ length: count }, (_, index) => index);
  }
  const wanted = Math.min(7, count);
  const step = Math.max(1, Math.round((count - 1) / (wanted - 1)));
  const indexes: number[] = [];
  for (let index = 0; index < count; index += step) {
    indexes.push(index);
  }
  if (indexes[indexes.length - 1] !== count - 1) {
    indexes.push(count - 1);
  }
  return indexes;
}

export function dayLabel(at: string, now: Date): string {
  const date = new Date(at);
  if (Number.isNaN(date.getTime())) {
    return 'Earlier';
  }
  const sameDay = date.toDateString() === now.toDateString();
  const formatted = new Intl.DateTimeFormat('en-US', { month: 'long', day: 'numeric' }).format(date);
  return sameDay ? `Today, ${formatted}` : formatted;
}

function storyRef(value: string): string | undefined {
  if (!value) {
    return undefined;
  }
  if (/^[se]\d+$/i.test(value)) {
    return value.toLowerCase();
  }
  if (/^\d+$/.test(value)) {
    return `s${value}`;
  }
  return undefined;
}
