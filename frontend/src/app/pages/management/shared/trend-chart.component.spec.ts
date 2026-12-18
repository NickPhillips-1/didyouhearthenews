import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ManagementPoint, ManagementVersionMarker } from '../../../models';
import { expectCleanText, textOf } from '../testing/dom-checks';
import { point } from '../testing/management-fixtures';
import { TrendChartComponent } from './trend-chart.component';

describe('TrendChartComponent', () => {
  let fixture: ComponentFixture<TrendChartComponent>;
  let selected: ManagementPoint[];

  function render(points: ManagementPoint[], markers: ManagementVersionMarker[] = [], baseline: number | null = null): HTMLElement {
    fixture = TestBed.createComponent(TrendChartComponent);
    fixture.componentRef.setInput('points', points);
    fixture.componentRef.setInput('unit', 'RATIO');
    fixture.componentRef.setInput('label', 'Stories with only one article');
    fixture.componentRef.setInput('markers', markers);
    fixture.componentRef.setInput('baseline', baseline);
    fixture.componentRef.setInput('sampleNoun', 'story');
    selected = [];
    fixture.componentInstance.pointSelected.subscribe((value) => selected.push(value));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const days = ['2026-12-10T00:00:00Z', '2026-12-11T00:00:00Z', '2026-12-12T00:00:00Z', '2026-12-13T00:00:00Z'];

  it('leaves a gap for a bucket with no data instead of drawing a zero', () => {
    const root = render([point(days[0], 0.2), point(days[1], null), point(days[2], 0.3), point(days[3], 0.25)]);
    expect(root.querySelectorAll('circle.dot').length).toBe(3);
    expect(root.querySelectorAll('line.line').length).toBe(1);
  });

  it('dashes segments that were worked out later from stored records', () => {
    const root = render([point(days[0], 0.2, { backfilled: true }), point(days[1], 0.3), point(days[2], 0.3)]);
    const lines = Array.from(root.querySelectorAll('line.line'));
    expect(lines.length).toBe(2);
    expect(lines[0].classList).toContain('dashed');
    expect(lines[1].classList).not.toContain('dashed');
  });

  it('marks when an algorithm version started, only inside the range', () => {
    const root = render([point(days[0], 0.2), point(days[3], 0.3)], [
      { versionId: 'object-rule-2', at: days[1] },
      { versionId: 'object-rule-0', at: '2026-01-01T00:00:00Z' },
    ]);
    expect(root.querySelectorAll('g.marker').length).toBe(1);
    expect(textOf(root.querySelector('g.marker'))).toContain('object-rule-2');
  });

  it('draws the usual value as a labeled line', () => {
    const root = render([point(days[0], 0.2), point(days[1], 0.3)], [], 0.24);
    expect(root.querySelector('line.baseline')).not.toBeNull();
    expect(textOf(root)).toContain('Usual');
  });

  it('moves between points with the arrow keys and opens one with Enter', () => {
    const root = render([point(days[0], 0.2, { sample: 40 }), point(days[1], 0.3, { sample: 42 })]);
    const svg = root.querySelector('svg') as SVGSVGElement;
    svg.dispatchEvent(new FocusEvent('focus'));
    fixture.detectChanges();
    const lastTip = root.querySelector('.chart-tip') as HTMLElement;
    expect(textOf(lastTip)).toContain('30%');
    expect(textOf(lastTip)).toContain('based on 42 stories');
    expect(lastTip.classList).toContain('is-end');
    expect(lastTip.classList).not.toContain('is-start');
    svg.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft' }));
    fixture.detectChanges();
    const firstTip = root.querySelector('.chart-tip') as HTMLElement;
    expect(firstTip.classList).toContain('is-start');
    expect(firstTip.classList).not.toContain('is-end');
    svg.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(selected.map((value) => value.at)).toEqual([days[0]]);
  });

  it('offers the numbers as a table for screen readers and keyboard users', () => {
    const root = render([point(days[0], 0.2, { sample: 40 }), point(days[1], null)]);
    const rows = Array.from(root.querySelectorAll('tbody tr')).map((row) => textOf(row));
    expect(rows.length).toBe(2);
    expect(rows[0]).toContain('20%');
    expect(rows[0]).toContain('40 stories');
    expect(rows[1]).toContain('No data');
    expect(rows[1]).toContain('Not recorded');
    (root.querySelectorAll('tbody button')[1] as HTMLButtonElement).click();
    expect(selected.map((value) => value.at)).toEqual([days[1]]);
    expectCleanText(root);
  });

  it('says so when nothing was measured', () => {
    const root = render([point(days[0], null), point(days[1], null)]);
    expect(textOf(root)).toBe('No measurements in this period.');
    expect(root.querySelector('svg')).toBeNull();
  });
});
