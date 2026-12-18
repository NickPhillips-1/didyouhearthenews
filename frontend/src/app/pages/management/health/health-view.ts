import { ManagementProcess, ManagementProcessCode, ManagementProcessError } from '../../../models';
import { PROCESS_EXPLANATIONS, PROCESS_LABELS, PROCESS_STATUS_LABELS, PROCESS_STATUS_TONE, Tone } from '../shared/copy';
import { formatDuration } from '../shared/format';
import { pluralize } from '../shared/plural';

export const PROCESS_ORDER = Object.keys(PROCESS_LABELS) as ManagementProcessCode[];

export interface ErrorView {
  at: string;
  summary: string;
  technical: string | null;
}

export interface ProcessView {
  code: ManagementProcessCode;
  label: string;
  explanation: string;
  status: string;
  tone: Tone;
  updated: string | null;
  completed: string;
  failed: string;
  waiting: string;
  average: string;
  errorSummary: string;
  errors: ErrorView[];
  technical: string | null;
}

/** One row per process, in a fixed order. A missing process is "Not available yet", never invented. */
export function processViews(processes: readonly ManagementProcess[]): ProcessView[] {
  const byCode = new Map(processes.map((process) => [process.code, process]));
  return PROCESS_ORDER.map((code) => {
    const process = byCode.get(code);
    if (!process) {
      return {
        code,
        label: PROCESS_LABELS[code],
        explanation: PROCESS_EXPLANATIONS[code],
        status: 'Not available yet',
        tone: 'muted',
        updated: null,
        completed: 'Not recorded',
        failed: 'Not recorded',
        waiting: 'Not tracked',
        average: 'Not recorded',
        errorSummary: 'No recent errors',
        errors: [],
        technical: null,
      };
    }
    const errors = (process.recentErrors ?? []).map(errorView);
    return {
      code,
      label: PROCESS_LABELS[code],
      explanation: PROCESS_EXPLANATIONS[code],
      status: PROCESS_STATUS_LABELS[process.status] ?? 'Status not recorded',
      tone: PROCESS_STATUS_TONE[process.status] ?? 'muted',
      updated: process.lastSuccessAt,
      completed: process.completed == null ? 'Not recorded' : pluralize(process.completed, 'completed task'),
      failed: process.failed == null ? 'Not recorded' : pluralize(process.failed, 'failed task'),
      waiting: process.waiting == null ? 'Not tracked' : pluralize(process.waiting, 'item waiting', 'items waiting'),
      average: formatDuration(process.averageMs) ?? 'Not recorded',
      errorSummary: errors.length === 0 ? 'No recent errors' : pluralize(errors.length, 'recent error'),
      errors,
      technical: process.technical?.trim() || null,
    };
  });
}

function errorView(error: ManagementProcessError): ErrorView {
  const subject = plain(error.subject);
  return {
    at: error.at,
    summary: subject ? `A problem was reported for ${subject}.` : 'A problem was reported.',
    technical: [error.technical?.trim(), error.code?.trim() ? `Recorded code: ${error.code.trim()}` : null].filter((line): line is string => !!line).join('\n') || null,
  };
}

function plain(value: string | null | undefined): string | null {
  const text = value?.trim();
  if (!text || /^[A-Z][A-Z0-9_]{3,}$/.test(text) || /^[a-z0-9]+(?:_[a-z0-9]+)+$/.test(text)) {
    return null;
  }
  return text;
}
