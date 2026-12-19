import {
  ManagementAvailability,
  ManagementAvailabilityInterval,
  ManagementHealthSummary,
  ManagementProcess,
  ManagementProcessCode,
  ManagementProcessError,
  ManagementProcessStatus,
} from '../../../models';
import {
  AVAILABILITY_STATUS_LABELS,
  OVERALL_STATUS_LABELS,
  PROCESS_EXPLANATIONS,
  PROCESS_LABELS,
  PROCESS_STATUS_TONE,
  Tone,
} from '../shared/copy';
import { exactTime, formatDuration, formatRatio, relativeTime } from '../shared/format';
import { formatCount } from '../shared/plural';

export const PROCESS_ORDER = Object.keys(PROCESS_LABELS) as ManagementProcessCode[];

export const PIPELINE: ManagementProcessCode[] = ['COLLECTION', 'PROCESSING', 'EMBEDDING', 'GROUPING', 'COVERAGE', 'PUBLISHING'];

const PASS: ReadonlySet<string> = new Set(['PROCESSING', 'EMBEDDING', 'GROUPING']);

export type HealthFilter = 'all' | 'healthy' | 'degraded' | 'failed' | 'unknown' | 'paused' | 'jobs' | 'pending';

export type SortKey = 'service' | 'status' | 'updated' | 'completed' | 'failed' | 'pending' | 'errors' | 'duration' | 'checked';

export const HEALTH_STATUS_LABEL: Record<ManagementProcessStatus, string> = {
  WORKING: 'Healthy',
  RUNNING: 'Running',
  DELAYED: 'Delayed',
  PAUSED: 'Paused',
  FAILED: 'Failed',
  WAITING_FOR_DATA: 'Waiting for data',
};

export interface ErrorView {
  at: string;
  summary: string;
  technical: string | null;
}

export interface ServiceRow {
  code: ManagementProcessCode;
  label: string;
  explanation: string;
  status: string;
  tone: Tone;
  raw: ManagementProcessStatus | 'MISSING';
  updated: string | null;
  checked: string | null;
  completed: string;
  failed: string;
  waiting: string;
  errorRate: string;
  duration: string;
  windowNote: string | null;
  oldest: string | null;
  inProgress: string | null;
  errorSummary: string;
  errors: ErrorView[];
  technical: string | null;
  blocked: boolean;
  samePass: boolean;
  rank: number;
}

export interface StageView {
  code: ManagementProcessCode | 'REVIEW';
  label: string;
  status: string;
  tone: Tone;
  detail: string;
  blocked: boolean;
  samePass: boolean;
}

export function serviceLabel(code: string): string {
  return PROCESS_LABELS[code as ManagementProcessCode] ?? 'A service';
}

export function serviceRows(processes: readonly ManagementProcess[]): ServiceRow[] {
  const byCode = new Map(processes.map((process) => [process.code, process]));
  return PROCESS_ORDER.map((code, index) => row(code, byCode.get(code), index));
}

export function visibleRows(rows: readonly ServiceRow[], filter: HealthFilter): ServiceRow[] {
  return rows.filter((row) => matches(row, filter));
}

export function sortRows(rows: readonly ServiceRow[], key: SortKey, dir: 'asc' | 'desc'): ServiceRow[] {
  const copy = [...rows];
  const sign = dir === 'asc' ? 1 : -1;
  copy.sort((left, right) => {
    const compared = compare(left, right, key);
    return compared === 0 ? left.rank - right.rank : compared * sign;
  });
  return copy;
}

export function matches(row: ServiceRow, filter: HealthFilter): boolean {
  switch (filter) {
    case 'healthy':
      return row.raw === 'WORKING' || row.raw === 'RUNNING' || row.raw === 'WAITING_FOR_DATA';
    case 'degraded':
      return row.raw === 'DELAYED';
    case 'failed':
      return row.raw === 'FAILED';
    case 'unknown':
      return row.raw === 'MISSING';
    case 'paused':
      return row.raw === 'PAUSED';
    case 'jobs':
      return row.failed !== 'Not recorded' && row.failed !== '0';
    case 'pending':
      return row.waiting !== 'Not tracked' && row.waiting !== '0';
    default:
      return true;
  }
}

export function stages(processes: readonly ManagementProcess[], now: number = Date.now()): StageView[] {
  const byCode = new Map(processes.map((process) => [process.code, process]));
  return PIPELINE.map((code) => {
    const process = byCode.get(code);
    const status = process?.status;
    return {
      code,
      label: PROCESS_LABELS[code],
      status: status ? HEALTH_STATUS_LABEL[status] : 'Not available yet',
      tone: status ? healthTone(status) : 'muted',
      detail: stageDetail(process, now),
      blocked: status === 'FAILED' || status === 'DELAYED',
      samePass: PASS.has(code),
    } satisfies StageView;
  });
}

export function availabilityOrder(services: readonly ManagementAvailability[]): ManagementAvailability[] {
  const rank = new Map(PIPELINE.map((code, index) => [code, index]));
  return [...services]
    .filter((service) => rank.has(service.service as ManagementProcessCode))
    .sort((left, right) => (rank.get(left.service as ManagementProcessCode) ?? 99) - (rank.get(right.service as ManagementProcessCode) ?? 99));
}

function stageDetail(process: ManagementProcess | undefined, now: number): string {
  if (!process) {
    return 'Status to be verified';
  }
  if (process.status === 'DELAYED' || process.status === 'FAILED') {
    const ago = relativeTime(process.lastSuccessAt, now);
    if (ago) {
      return `Last successful run ${ago}`;
    }
    return process.reason?.trim() || 'Status to be verified';
  }
  if (process.status === 'PAUSED') {
    return process.reason?.trim() || 'Paused';
  }
  if (process.completed != null) {
    return `${formatCount(process.completed)} completed ${process.completed === 1 ? 'task' : 'tasks'}`;
  }
  if (process.status === 'WAITING_FOR_DATA') {
    return 'Waiting for data';
  }
  return process.reason?.trim() || PROCESS_EXPLANATIONS[process.code];
}

export function banner(summary: ManagementHealthSummary | null): { label: string; tone: Tone; reason: string } {
  if (!summary) {
    return { label: 'Status unknown', tone: 'muted', reason: 'A required health check did not complete.' };
  }
  return {
    label: OVERALL_STATUS_LABELS[summary.status] ?? 'Status unknown',
    tone: summary.status === 'OPERATIONAL' ? 'ok' : summary.status === 'DEGRADED' ? 'info' : summary.status === 'UNKNOWN' ? 'muted' : 'bad',
    reason: summary.reason,
  };
}

function healthTone(status: ManagementProcessStatus): Tone {
  if (status === 'DELAYED') {
    return 'info';
  }
  return PROCESS_STATUS_TONE[status] ?? 'muted';
}

export function intervalTitle(service: string, interval: ManagementAvailabilityInterval): string {
  const start = exactTime(interval.start) ?? 'Unknown time';
  const end = exactTime(interval.end) ?? 'Unknown time';
  const status = AVAILABILITY_STATUS_LABELS[interval.status] ?? 'Not monitored';
  const reason = interval.reason ? ` ${interval.reason}.` : '';
  const duration = interval.durationSeconds == null ? '' : ` Monitored ${formatDuration(interval.durationSeconds * 1000) ?? 'time'}.`;
  return `${start} to ${end}. ${serviceLabel(service)}. ${status}.${reason}${duration}`;
}

export function availabilityText(service: ManagementAvailability): string {
  if (service.availability == null) {
    return 'Not monitored';
  }
  return formatRatio(service.availability) ?? 'Not monitored';
}

function row(code: ManagementProcessCode, process: ManagementProcess | undefined, rank: number): ServiceRow {
  if (!process) {
    return {
      code,
      label: PROCESS_LABELS[code],
      explanation: PROCESS_EXPLANATIONS[code],
      status: 'Not available yet',
      tone: 'muted',
      raw: 'MISSING',
      updated: null,
      checked: null,
      completed: 'Not recorded',
      failed: 'Not recorded',
      waiting: 'Not tracked',
      errorRate: 'Not recorded',
      duration: 'Not recorded',
      windowNote: null,
      oldest: null,
      inProgress: null,
      errorSummary: 'No recent errors',
      errors: [],
      technical: null,
      blocked: false,
      samePass: PASS.has(code),
      rank,
    };
  }
  const errors = (process.recentErrors ?? []).map(errorView);
  return {
    code,
    label: PROCESS_LABELS[code],
    explanation: process.reason?.trim() || PROCESS_EXPLANATIONS[code],
    status: HEALTH_STATUS_LABEL[process.status] ?? 'Status not recorded',
    tone: healthTone(process.status),
    raw: process.status,
    updated: process.lastSuccessAt,
    checked: process.lastCheckedAt,
    completed: process.completed == null ? 'Not recorded' : formatCount(process.completed),
    failed: process.failed == null ? 'Not recorded' : formatCount(process.failed),
    waiting: process.waiting == null ? 'Not tracked' : formatCount(process.waiting),
    errorRate: formatRatio(process.errorRate) ?? 'Not recorded',
    duration: duration(process),
    windowNote: process.window === 'SINCE_START' ? 'Since this process started' : process.window === 'POINT' ? 'This check only' : null,
    oldest: formatDuration(process.oldestPendingMs),
    inProgress: process.inProgress == null ? null : formatCount(process.inProgress),
    errorSummary: errors.length === 0 ? 'No recent errors' : `${formatCount(errors.length)} recent ${errors.length === 1 ? 'error' : 'errors'}`,
    errors,
    technical: process.technical?.trim() || null,
    blocked: process.status === 'FAILED' || process.status === 'DELAYED',
    samePass: PASS.has(code),
    rank,
  };
}

function duration(process: ManagementProcess): string {
  if (process.lastDurationMs != null) {
    return formatDuration(process.lastDurationMs) ?? 'Not recorded';
  }
  if (process.averageMs != null) {
    const average = formatDuration(process.averageMs);
    return average ? `${average} average` : 'Not recorded';
  }
  return 'Not recorded';
}

function errorView(error: ManagementProcessError): ErrorView {
  const subject = plain(error.subject);
  return {
    at: error.at,
    summary: subject ? `A problem was reported for ${subject}.` : 'A problem was reported.',
    technical: [error.technical?.trim(), error.code?.trim() ? `Recorded code: ${error.code.trim()}` : null]
      .filter((line): line is string => !!line)
      .join('\n') || null,
  };
}

function plain(value: string | null | undefined): string | null {
  const text = value?.trim();
  if (!text || /^[A-Z][A-Z0-9_]{3,}$/.test(text) || /^[a-z0-9]+(?:[_-][a-z0-9]+)+$/.test(text)) {
    return null;
  }
  return text;
}

function compare(left: ServiceRow, right: ServiceRow, key: SortKey): number {
  switch (key) {
    case 'service':
      return left.label.localeCompare(right.label);
    case 'status':
      return left.rank - right.rank || left.status.localeCompare(right.status);
    case 'updated':
      return time(left.updated) - time(right.updated);
    case 'checked':
      return time(left.checked) - time(right.checked);
    case 'completed':
      return number(left.completed) - number(right.completed);
    case 'failed':
      return number(left.failed) - number(right.failed);
    case 'pending':
      return number(left.waiting) - number(right.waiting);
    case 'errors':
      return number(left.errorRate) - number(right.errorRate);
    case 'duration':
      return number(left.duration) - number(right.duration);
    default:
      return 0;
  }
}

function time(value: string | null): number {
  if (!value) {
    return 0;
  }
  const parsed = Date.parse(value);
  return Number.isFinite(parsed) ? parsed : 0;
}

function number(value: string): number {
  const parsed = Number(value.replace(/,/g, '').split(' ')[0]);
  return Number.isFinite(parsed) ? parsed : -1;
}
