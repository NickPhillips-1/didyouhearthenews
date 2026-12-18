import { Component, computed, input } from '@angular/core';
import { ManagementDecision, ManagementEvidence, ManagementEvidenceReason, ManagementStoryRow } from '../../../models';
import { DECISION_LABELS, EVIDENCE_SENTENCES, EVIDENCE_SOURCE_LABELS } from '../shared/copy';
import { exactTime, formatDuration, formatMetric } from '../shared/format';
import { formatCount } from '../shared/plural';
import { TechnicalDetailsComponent } from '../shared/ui';

const NOT_RECORDED = 'Not recorded';

interface Reason {
  code: ManagementEvidenceReason;
  sentence: string;
  detail: string | null;
}

interface DecisionRow {
  key: string;
  cells: string[];
}

export const DECISION_COLUMNS = [
  'Headline',
  'Decision',
  'Time',
  'Automatic',
  'Subject score',
  'Word overlap score',
  'People and organizations score',
  'Time score',
  'Action score',
  'Place score',
  'Content overlap',
  'Identical headline',
  'Decision time',
  'Candidates compared',
  'Version',
  'Where the evidence came from',
];

function score(value: number | null | undefined): string {
  return formatMetric(value, 'SCORE') ?? NOT_RECORDED;
}

function yesNo(value: boolean): string {
  return value ? 'Yes' : 'No';
}

function decisionCells(decision: ManagementDecision): string[] {
  return [
    decision.headline?.trim() || 'Untitled article',
    decision.decision ? DECISION_LABELS[decision.decision] ?? NOT_RECORDED : NOT_RECORDED,
    exactTime(decision.decidedAt) ?? NOT_RECORDED,
    yesNo(decision.automatic),
    score(decision.objectScore),
    score(decision.similarity),
    score(decision.entityScore),
    score(decision.timeScore),
    score(decision.actionScore),
    score(decision.placeScore),
    score(decision.contentOverlap),
    yesNo(decision.identical),
    formatDuration(decision.elapsedMs) ?? NOT_RECORDED,
    formatCount(decision.candidates),
    decision.algorithmVersion?.trim() || NOT_RECORDED,
    EVIDENCE_SOURCE_LABELS[decision.evidenceSource] ?? NOT_RECORDED,
  ];
}

/** "Why are these articles together?": only the reasons the stored evidence supports, then the raw numbers. */
@Component({
  selector: 'app-mgmt-story-evidence',
  imports: [TechnicalDetailsComponent],
  templateUrl: './story-evidence.component.html',
  styleUrl: './story-evidence.component.css',
})
export class StoryEvidenceComponent {
  readonly evidence = input<ManagementEvidence | null>(null);
  readonly story = input.required<ManagementStoryRow>();

  readonly columns = DECISION_COLUMNS;

  readonly reasons = computed<Reason[]>(() => {
    const evidence = this.evidence();
    if (!evidence) {
      return [];
    }
    const seen = new Set<ManagementEvidenceReason>();
    const reasons: Reason[] = [];
    for (const code of evidence.reasons ?? []) {
      const sentence = EVIDENCE_SENTENCES[code];
      if (!sentence || seen.has(code)) {
        continue;
      }
      seen.add(code);
      const terms = (evidence.sharedSubjectTerms ?? []).map((term) => term.trim()).filter((term) => term.length > 0);
      reasons.push({
        code,
        sentence: sentence(evidence),
        detail: code === 'SAME_EVENT' && terms.length > 0 ? `Shared subject words: ${terms.join(', ')}` : null,
      });
    }
    return reasons;
  });

  readonly source = computed(() => {
    const evidence = this.evidence();
    return evidence ? EVIDENCE_SOURCE_LABELS[evidence.evidenceSource] ?? null : null;
  });

  readonly facts = computed(() => {
    const evidence = this.evidence();
    const story = this.story();
    const technical = evidence?.technical;
    return [
      { label: 'Story ID', value: story.storyId != null ? String(story.storyId) : 'Not published yet' },
      { label: 'Internal group ID', value: technical?.eventId != null ? String(technical.eventId) : NOT_RECORDED },
      { label: 'First headline of the group', value: evidence?.coreHeadline?.trim() || NOT_RECORDED },
      { label: 'Algorithm version', value: technical?.algorithmVersion?.trim() || NOT_RECORDED },
      { label: 'Embedder version', value: technical?.embedderVersion?.trim() || NOT_RECORDED },
    ];
  });

  readonly thresholds = computed(() =>
    (this.evidence()?.technical?.thresholds ?? []).map((threshold, index) => ({
      key: `${index}-${threshold.name}`,
      name: threshold.name?.trim() || NOT_RECORDED,
      value: threshold.value?.trim() || NOT_RECORDED,
    })),
  );

  readonly decisions = computed<DecisionRow[]>(() =>
    (this.evidence()?.technical?.decisions ?? []).map((decision, index) => ({
      key: `${index}-${decision.articleId ?? 'none'}`,
      cells: decisionCells(decision),
    })),
  );
}
