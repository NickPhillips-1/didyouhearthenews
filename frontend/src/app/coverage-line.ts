import { BiasDistribution, StorySummary } from './models';

export function leadShare(dist: BiasDistribution): string | null {
  if (dist.trackedTotal === 0) {
    return null;
  }
  const sides = [
    { label: 'Left', pct: dist.leftPct },
    { label: 'Center', pct: dist.centerPct },
    { label: 'Right', pct: dist.rightPct },
  ];
  const top = sides.reduce((best, side) => (side.pct > best.pct ? side : best));
  return `${top.pct}% ${top.label}`;
}

/** Bar caption on home Explore more and story related lists. */
export function storySourceCoverageLine(story: StorySummary): string {
  const sources = `${story.articleCount} ${story.articleCount === 1 ? 'source' : 'sources'}`;
  const lead = leadShare(story.distribution);
  return lead ? `${lead} coverage: ${sources}` : sources;
}