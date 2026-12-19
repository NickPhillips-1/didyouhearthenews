import { health } from '../testing/management-fixtures';
import { dashboardChart } from '../testing/management-fixtures';
import { chartChange, healthFailed, performanceRange, pipelineRows, rangeClipped } from './overview-view';

describe('overview-view', () => {
  it('maps long ranges onto the 90-day performance window', () => {
    expect(performanceRange('24h')).toBe('24h');
    expect(performanceRange('7d')).toBe('7d');
    expect(performanceRange('365d')).toBe('90d');
    expect(performanceRange('all')).toBe('90d');
    expect(rangeClipped('all')).toBeTrue();
    expect(rangeClipped('7d')).toBeFalse();
  });

  it('omits a percent change when the previous value is zero', () => {
    expect(chartChange(dashboardChart({ change: 4, changePct: null, unit: 'COUNT' }))).toBe('+4');
    expect(chartChange(dashboardChart({ change: null, changePct: 0.1, unit: 'COUNT' }))).toBeNull();
  });

  it('treats health as failed only when a process actually failed', () => {
    expect(healthFailed(health())).toBeFalse();
    expect(healthFailed(health({ processes: [{ ...health().processes[0], status: 'FAILED' }] }))).toBeTrue();
  });

  it('keeps waiting for review as its own pipeline row', () => {
    const rows = pipelineRows(health().processes, 3);
    expect(rows.map((row) => row.code)).toEqual(['COLLECTION', 'GROUPING', 'COVERAGE', 'REVIEW', 'PUBLISHING']);
    expect(rows.find((row) => row.code === 'REVIEW')?.count).toBe('3');
  });
});
