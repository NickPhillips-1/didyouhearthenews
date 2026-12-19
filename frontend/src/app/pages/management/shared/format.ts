import { ManagementEstimate, ManagementMetricUnit, ManagementRate } from '../../../models';
import { formatCount, pluralize } from './plural';

const DECIMAL_FORMAT = new Intl.NumberFormat('en-US', { maximumFractionDigits: 1 });
const SCORE_FORMAT = new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const EXACT_FORMAT = new Intl.DateTimeFormat('en-US', {
  month: 'short',
  day: 'numeric',
  year: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
});
const SHORT_DATE_FORMAT = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' });
const LONG_DATE_FORMAT = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
const HOUR_FORMAT = new Intl.DateTimeFormat('en-US', { hour: 'numeric' });

function finite(value: number | null | undefined): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

/** "12.5". Null when the value is missing or not a number. */
export function formatDecimal(value: number | null | undefined): string | null {
  return finite(value) ? DECIMAL_FORMAT.format(value) : null;
}

/**
 * A ratio in [0, 1] as a percent: 0.423 → "42%". Small shares keep one decimal so a
 * nonzero share never prints as 0%. Null when there is no ratio.
 */
export function formatRatio(ratio: number | null | undefined): string | null {
  if (!finite(ratio)) {
    return null;
  }
  const pct = ratio * 100;
  if (pct > 0 && pct < 1) {
    return `${DECIMAL_FORMAT.format(pct)}%`;
  }
  return `${Math.round(pct)}%`;
}

/** A precise percent from the API: 33.333… → "33.3%". Whole numbers stay whole. Null when missing. */
export function formatShare(share: number | null | undefined): string | null {
  if (!finite(share)) {
    return null;
  }
  const rounded = Math.round(share * 10) / 10;
  if (Object.is(rounded, -0) || Math.abs(rounded - Math.round(rounded)) < 1e-9) {
    return `${Math.round(rounded)}%`;
  }
  return `${rounded.toFixed(1)}%`;
}

/** Percentage-point change. Positive values get a plus. Color is not applied here. */
export function formatPoints(points: number | null | undefined): string | null {
  if (!finite(points)) {
    return null;
  }
  const rounded = Math.round(points * 10) / 10;
  const body = Math.abs(rounded - Math.round(rounded)) < 1e-9 ? `${Math.abs(Math.round(rounded))}` : Math.abs(rounded).toFixed(1);
  if (rounded > 0) {
    return `+${body} pt`;
  }
  if (rounded < 0) {
    return `−${body} pt`;
  }
  return `${body} pt`;
}

/** An integer percent from the API: 42 → "42%". Null when missing. */
export function formatPct(pct: number | null | undefined): string | null {
  return finite(pct) ? `${Math.round(pct)}%` : null;
}

/** A rate as a percent, or null when nothing was counted (a zero denominator never prints). */
export function formatRate(rate: ManagementRate | null | undefined): string | null {
  if (!rate || !(rate.denominator > 0)) {
    return null;
  }
  return formatRatio(rate.ratio);
}

/** "3 of 40". */
export function ofTotal(numerator: number, denominator: number): string {
  return `${formatCount(numerator)} of ${formatCount(denominator)}`;
}

/** An estimate's value, or null until there are enough reviews. */
export function formatEstimate(estimate: ManagementEstimate | null | undefined): string | null {
  if (!estimate || !estimate.enoughData) {
    return null;
  }
  return formatRatio(estimate.value);
}

/** "95% range: 88%–97%", or null when there is no interval. */
export function formatInterval(estimate: ManagementEstimate | null | undefined): string | null {
  if (!estimate || !estimate.enoughData) {
    return null;
  }
  const low = formatRatio(estimate.low);
  const high = formatRatio(estimate.high);
  return low && high ? `95% range ${low} to ${high}` : null;
}

/** "120 ms", "1.4 seconds", "3 minutes". */
export function formatDuration(ms: number | null | undefined): string | null {
  if (!finite(ms) || ms < 0) {
    return null;
  }
  if (ms < 1000) {
    return `${formatCount(Math.round(ms))} ms`;
  }
  const seconds = ms / 1000;
  if (seconds < 60) {
    return `${DECIMAL_FORMAT.format(seconds)} seconds`;
  }
  const minutes = seconds / 60;
  if (minutes < 60) {
    return pluralize(Math.round(minutes), 'minute');
  }
  return pluralize(Math.round(minutes / 60), 'hour');
}

/** "45 minutes", "3 hours", "2 days". */
export function formatSpan(minutes: number | null | undefined): string | null {
  if (!finite(minutes) || minutes < 0) {
    return null;
  }
  if (minutes < 1) {
    return 'a minute';
  }
  if (minutes < 60) {
    return pluralize(Math.round(minutes), 'minute');
  }
  const hours = minutes / 60;
  if (hours < 48) {
    return pluralize(Math.round(hours), 'hour');
  }
  return pluralize(Math.round(hours / 24), 'day');
}

/** A metric value in its unit. Null when there is no value. */
export function formatMetric(value: number | null | undefined, unit: ManagementMetricUnit): string | null {
  if (!finite(value)) {
    return null;
  }
  switch (unit) {
    case 'COUNT':
      return formatCount(Math.round(value));
    case 'RATIO':
      return formatRatio(value);
    case 'ARTICLES':
      return `${DECIMAL_FORMAT.format(value)} ${value === 1 ? 'article' : 'articles'}`;
    case 'WORDS':
      return `${DECIMAL_FORMAT.format(value)} ${value === 1 ? 'word' : 'words'}`;
    case 'MILLISECONDS':
      return formatDuration(value);
    case 'SCORE':
      return SCORE_FORMAT.format(value);
  }
}

/** A short axis label in the metric's unit. */
export function formatAxis(value: number, unit: ManagementMetricUnit): string {
  switch (unit) {
    case 'RATIO':
      return `${Math.round(value * 100)}%`;
    case 'SCORE':
      return SCORE_FORMAT.format(value);
    case 'MILLISECONDS':
      return value >= 1000 ? `${DECIMAL_FORMAT.format(value / 1000)} s` : `${Math.round(value)} ms`;
    default:
      return DECIMAL_FORMAT.format(value);
  }
}

/** Current minus baseline, signed, in the metric's unit: "+4 points", "−12", "+0.3 articles". */
export function formatChange(change: number | null | undefined, unit: ManagementMetricUnit): string | null {
  if (!finite(change)) {
    return null;
  }
  const sign = change > 0 ? '+' : change < 0 ? '−' : '';
  const size = Math.abs(change);
  switch (unit) {
    case 'RATIO': {
      const points = size * 100;
      const text = points > 0 && points < 1 ? DECIMAL_FORMAT.format(points) : String(Math.round(points));
      return `${sign}${text} ${text === '1' ? 'point' : 'points'}`;
    }
    case 'COUNT':
      return `${sign}${formatCount(Math.round(size))}`;
    case 'MILLISECONDS':
      return `${sign}${formatDuration(size) ?? '0 ms'}`;
    case 'SCORE':
      return `${sign}${SCORE_FORMAT.format(size)}`;
    case 'ARTICLES':
    case 'WORDS':
      return `${sign}${DECIMAL_FORMAT.format(size)}`;
  }
}

/** Milliseconds since the epoch, or null for a missing or unreadable time. */
export function parseTime(iso: string | null | undefined): number | null {
  if (!iso) {
    return null;
  }
  const time = Date.parse(iso);
  return Number.isFinite(time) ? time : null;
}

/** "Dec 17, 2026, 9:41 PM". Null for a missing time. */
export function exactTime(iso: string | null | undefined): string | null {
  const time = parseTime(iso);
  return time == null ? null : EXACT_FORMAT.format(time);
}

/** "Dec 17". */
export function shortDate(iso: string | null | undefined): string | null {
  const time = parseTime(iso);
  return time == null ? null : SHORT_DATE_FORMAT.format(time);
}

/** "Dec 17, 2026". */
export function longDate(iso: string | null | undefined): string | null {
  const time = parseTime(iso);
  return time == null ? null : LONG_DATE_FORMAT.format(time);
}

/** "9 PM", for hourly chart ticks. */
export function hourLabel(time: number): string {
  return HOUR_FORMAT.format(time);
}

/** "Just now", "5 minutes ago", "3 hours ago", "2 days ago", then "Dec 3". */
export function relativeTime(iso: string | null | undefined, now: number = Date.now()): string | null {
  const then = parseTime(iso);
  if (then == null) {
    return null;
  }
  const minutes = Math.round((now - then) / 60000);
  if (minutes < 1) {
    return 'Just now';
  }
  if (minutes < 60) {
    return `${pluralize(minutes, 'minute')} ago`;
  }
  const hours = Math.round(minutes / 60);
  if (hours < 24) {
    return `${pluralize(hours, 'hour')} ago`;
  }
  const days = Math.round(hours / 24);
  if (days < 7) {
    return `${pluralize(days, 'day')} ago`;
  }
  return SHORT_DATE_FORMAT.format(then);
}

/** HTTP status of a failed request, or null when it never reached the server. */
export function errorStatus(error: unknown): number | null {
  if (error && typeof error === 'object' && 'status' in error) {
    const status = (error as { status: unknown }).status;
    return typeof status === 'number' && status > 0 ? status : null;
  }
  return null;
}

/** Server error code sent in the JSON body (for example STORY_CHANGED), or null. */
export function errorCode(error: unknown): string | null {
  if (error && typeof error === 'object' && 'error' in error) {
    const body = (error as { error: unknown }).error;
    if (body && typeof body === 'object') {
      for (const key of ['code', 'message']) {
        const value = (body as Record<string, unknown>)[key];
        if (typeof value === 'string' && /^[A-Z_]+$/.test(value)) {
          return value;
        }
      }
    }
  }
  return null;
}

/** A plain sentence for a failed request. Raw server messages are never shown. */
export function errorSentence(error: unknown): string {
  const status = errorStatus(error);
  if (status == null) {
    return "We couldn't reach the server. Check the connection, then try again.";
  }
  if (status === 401) {
    return 'Your session has ended. Log in again to continue.';
  }
  if (status === 403) {
    return "This account can't open this part of Management.";
  }
  if (status === 404) {
    return "We couldn't find that. It may have been removed.";
  }
  if (status === 409) {
    return 'This changed while you were looking. Refresh to see the latest version.';
  }
  if (status === 400 || status === 422) {
    return "That request wasn't accepted. Check the values and try again.";
  }
  return 'Something went wrong on the server. Try again in a moment.';
}
