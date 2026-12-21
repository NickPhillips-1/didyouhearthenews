import { biasSide, leadSentence } from '../../bias-axis';
import { Article, EditorialNote, Story } from '../../models';

const labels: Record<EditorialNote['kind'], string> = {
  SUMMARY: 'Summary',
  IMPACT: 'Public impact',
  CONTEXT: 'Background',
  FACT: 'Reported finding',
  ALLEGATION: 'Allegation',
  DISPUTE: 'Conflicting accounts',
  QUESTION: 'Open question',
  ANALYSIS: 'Coverage note',
  UPDATE: 'Update',
  CORRECTION: 'Correction',
  PHOTO: 'Photo',
};

export function dateValue(iso: string | null | undefined): number {
  const value = iso ? Date.parse(iso) : NaN;
  return Number.isFinite(value) && value <= Date.now() ? value : 0;
}

export function reportedText(article: Article): string {
  return article.fetchStatus === 'OK'
    ? leadSentence(article.excerpt?.trim() || article.title?.trim() || '')
    : '';
}

export function briefingView(story: Story) {
  const notes = story.notes ?? [];
  const ofKind = (...kinds: EditorialNote['kind'][]) => notes.filter((note) => kinds.includes(note.kind));
  const changes = ofKind('UPDATE', 'CORRECTION').sort((left, right) => dateValue(right.at) - dateValue(left.at));
  const available = story.articles.filter((article) => article.fetchStatus === 'OK');
  const reports = available
    .filter((article) => article.title?.trim() || article.excerpt?.trim())
    .sort((left, right) => dateValue(right.publishedAt) - dateValue(left.publishedAt));
  const distinct = reports.filter((article) => reportedText(article).toLowerCase() !== story.title.trim().toLowerCase());
  const lead = distinct.find((article) => article.excerpt && article.excerpt !== article.title) ?? distinct[0] ?? reports[0];
  const coverage = reports.map((article) => ({
    article,
    text: reportedText(article),
    side: biasSide(article.displayBias ?? article.bias) ?? 'UNTRACKED',
  }));
  return {
    label: (note: EditorialNote) => labels[note.kind],
    latest: available.reduce((max, article) => Math.max(max, dateValue(article.publishedAt)), 0),
    summary: ofKind('SUMMARY')[0],
    context: ofKind('IMPACT', 'CONTEXT'),
    facts: ofKind('FACT', 'ALLEGATION'),
    changes,
    lead,
    coverage,
    issue: 'https://github.com/NickPhillips-1/didyouhearthenews/issues/new?title='
      + encodeURIComponent('Correction request for story ' + story.id)
      + '&body=' + encodeURIComponent('Story ' + story.id + '\nWhat needs correcting?\n\nSupporting public source (URL)\n'),
  };
}
