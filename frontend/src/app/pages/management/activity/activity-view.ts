import { ParamMap } from '@angular/router';
import { ManagementActivityCategory, ManagementActivityItem, ManagementLean, ManagementMetricCode, ManagementSourceApproval } from '../../../models';
import type { ManagementActivityQuery } from '../../../story-api.service';
import { ACTIVITY_CATEGORY_LABELS, ACTIVITY_SENTENCES, LEAN_LABELS, METRIC_COPY, SOURCE_APPROVAL_LABELS } from '../shared/copy';

export const ACTIVITY_PAGE_SIZE = 50;

export const ACTIVITY_CATEGORIES = Object.keys(ACTIVITY_CATEGORY_LABELS) as ManagementActivityCategory[];

export type ActivityWho = 'all' | 'automatic' | 'manual';

export interface ActivityQuery {
  category: ManagementActivityCategory | 'all';
  who: ActivityWho;
  q: string;
  story: string;
}

export const DEFAULT_ACTIVITY_QUERY: ActivityQuery = {
  category: 'all',
  who: 'all',
  q: '',
  story: '',
};

const STATE_LABELS: Record<string, string> = {
  PENDING: 'Waiting for review',
  APPROVED: 'Grouped',
  REJECTED: 'Left out',
  HIDDEN: 'Hidden',
  PUBLISHED: 'Published',
};

export function readActivityQuery(params: ParamMap): ActivityQuery {
  const category = params.get('category') as ManagementActivityCategory | null;
  const who = params.get('who');
  return {
    category: category && ACTIVITY_CATEGORIES.includes(category) ? category : 'all',
    who: who === 'automatic' || who === 'manual' ? who : 'all',
    q: (params.get('q') ?? '').trim(),
    story: (params.get('story') ?? '').trim(),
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
  };
}

export function activityKey(query: ActivityQuery): string {
  return JSON.stringify(activityApiQuery(query));
}

export function hasActivityFilters(query: ActivityQuery): boolean {
  return query.category !== 'all' || query.who !== 'all' || !!query.q || !!query.story;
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
  const coverage = /^(\d{1,3})\/(\d{1,3})\/(\d{1,3})$/.exec(text);
  if (coverage) {
    return `Left ${coverage[1]}%, Center ${coverage[2]}%, Right ${coverage[3]}%`;
  }
  if (/^[A-Z][A-Z0-9_]{3,}$/.test(text) || /^[a-z0-9]+(?:_[a-z0-9]+)+$/.test(text)) {
    return null;
  }
  return text;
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
