import { AfterViewInit, Component, ElementRef, OnDestroy, computed, input, signal, viewChild } from '@angular/core';
import { ManagementCoverageHistoryPoint, ManagementCoverageMetric } from '../../../models';
import { formatCount } from '../shared/plural';
import { formatShare } from '../shared/format';
import type { CoverageMode } from '../shared/coverage-bar.component';

interface Series {
  key: keyof ManagementCoverageHistoryPoint;
  id: string;
  label: string;
}

interface Plot {
  index: number;
  x: number;
  y: number;
  value: number;
}

const THREE: Series[] = [
  { key: 'leftGroup', id: 'left', label: 'Left' },
  { key: 'center', id: 'center', label: 'Center' },
  { key: 'rightGroup', id: 'right', label: 'Right' },
];

const FIVE: Series[] = [
  { key: 'left', id: 'left', label: 'Left' },
  { key: 'leanLeft', id: 'lean_left', label: 'Lean left' },
  { key: 'center', id: 'center', label: 'Center' },
  { key: 'leanRight', id: 'lean_right', label: 'Lean right' },
  { key: 'right', id: 'right', label: 'Right' },
];

const PAD = { top: 16, right: 16, bottom: 28, left: 42 };
const WEEKDAY = new Intl.DateTimeFormat('en-US', { weekday: 'short' });
const MONTH_DAY = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' });
const HOUR = new Intl.DateTimeFormat('en-US', { hour: 'numeric' });

/**
 * Coverage lines over time. Values are the ones the API sent. Missing samples are gaps.
 * Category colors do not mean that a rise or a fall is good or bad.
 */
@Component({
  selector: 'app-mgmt-coverage-chart',
  templateUrl: './coverage-chart.component.html',
  styleUrl: './coverage-chart.component.css',
})
export class CoverageChartComponent implements AfterViewInit, OnDestroy {
  readonly points = input.required<ManagementCoverageHistoryPoint[]>();
  readonly metric = input<ManagementCoverageMetric>('distribution');
  readonly mode = input<CoverageMode>('three');
  readonly count = input(false);

  private readonly frame = viewChild<ElementRef<HTMLElement>>('frame');
  private observer: ResizeObserver | null = null;
  readonly width = signal(720);
  readonly height = 260;
  readonly active = signal<number | null>(null);

  readonly series = computed(() => {
    const chosen = this.mode() === 'five' ? FIVE : THREE;
    return chosen.filter((series) => this.drawn().some((point) => this.number(point, series.key) != null));
  });

  readonly drawn = computed(() => this.points().filter((point) => point.sample > 0));

  readonly domain = computed(() => {
    const values: number[] = [];
    for (const point of this.drawn()) {
      for (const series of this.series()) {
        const value = this.number(point, series.key);
        if (value != null) {
          values.push(value);
        }
      }
    }
    if (values.length === 0) {
      return { min: 0, max: 100 };
    }
    const low = Math.min(...values);
    const high = Math.max(...values);
    if (this.count() || this.metric() === 'volume') {
      return { min: 0, max: nice(high) };
    }
    const pad = Math.max(4, (high - low) * 0.35);
    return { min: Math.max(0, low - pad), max: Math.min(100, high + pad) };
  });

  readonly yTicks = computed(() => {
    const { min, max } = this.domain();
    return [0, 1 / 3, 2 / 3, 1].map((share) => {
      const value = min + (max - min) * share;
      return { y: this.y(value), label: this.display(value) ?? '' };
    });
  });

  readonly xLabels = computed(() => {
    const points = this.drawn();
    if (points.length === 0) {
      return [];
    }
    const span = spanDays(points);
    const wanted = Math.max(2, Math.min(7, points.length));
    const step = Math.max(1, Math.ceil((points.length - 1) / (wanted - 1)));
    const labels: { x: number; label: string }[] = [];
    for (let index = 0; index < points.length; index += step) {
      labels.push({ x: this.x(index, points.length), label: axisLabel(points[index].at, span) });
    }
    const last = points.length - 1;
    if (labels[labels.length - 1]?.x !== this.x(last, points.length)) {
      labels.push({ x: this.x(last, points.length), label: axisLabel(points[last].at, span) });
    }
    return labels;
  });

  readonly plotted = computed(() => {
    const points = this.drawn();
    const series = this.series();
    const raw = series.map((item) => {
      const plot: Plot[] = [];
      points.forEach((point, index) => {
        const value = this.number(point, item.key);
        if (value == null) {
          return;
        }
        plot.push({ index, x: this.x(index, points.length), y: this.y(value), value });
      });
      return { series: item, plot };
    });
    return raw.map((entry, seriesIndex) => {
      const plot = entry.plot.map((point) => {
        const peers = raw
          .map((other, index) => ({ index, value: other.plot.find((dot) => dot.index === point.index)?.value }))
          .filter((other): other is { index: number; value: number } =>
            other.value != null && Math.abs(other.value - point.value) < 0.2,
          );
        if (peers.length < 2) {
          return point;
        }
        const rank = Math.max(0, peers.findIndex((peer) => peer.index === seriesIndex));
        const y = point.y + (rank - (peers.length - 1) / 2) * 16;
        return { ...point, y };
      });
      return { series: entry.series, plot, path: line(plot) };
    });
  });

  readonly hover = computed(() => {
    const index = this.active();
    const points = this.drawn();
    const point = index == null ? null : points[index];
    if (!point) {
      return null;
    }
    return {
      x: this.x(index as number, points.length),
      time: axisLabel(point.at, spanDays(points)),
      rows: this.series().map((series) => ({
        id: series.id,
        label: series.label,
        text: this.display(this.number(point, series.key)) ?? '—',
      })),
    };
  });

  ngAfterViewInit(): void {
    const element = this.frame()?.nativeElement;
    if (!element || typeof ResizeObserver === 'undefined') {
      return;
    }
    this.observer = new ResizeObserver(() => this.width.set(Math.max(320, element.clientWidth)));
    this.observer.observe(element);
    this.width.set(Math.max(320, element.clientWidth));
  }

  ngOnDestroy(): void {
    this.observer?.disconnect();
  }

  move(event: MouseEvent): void {
    const svg = event.currentTarget as SVGSVGElement;
    const rect = svg.getBoundingClientRect();
    const x = ((event.clientX - rect.left) / rect.width) * this.width();
    const count = this.drawn().length;
    if (count === 0) {
      return;
    }
    const span = this.width() - PAD.left - PAD.right;
    const ratio = span <= 0 ? 0 : (x - PAD.left) / span;
    const index = Math.round(ratio * (count - 1));
    this.active.set(Math.max(0, Math.min(count - 1, index)));
  }

  leave(): void {
    this.active.set(null);
  }

  private number(point: ManagementCoverageHistoryPoint, key: keyof ManagementCoverageHistoryPoint): number | null {
    const value = point[key];
    return typeof value === 'number' && Number.isFinite(value) ? value : null;
  }

  private display(value: number | null): string | null {
    if (value == null) {
      return null;
    }
    return this.count() || this.metric() === 'volume' ? formatCount(value) : formatShare(value);
  }

  private x(index: number, count: number): number {
    if (count <= 1) {
      return PAD.left + (this.width() - PAD.left - PAD.right) / 2;
    }
    return PAD.left + ((this.width() - PAD.left - PAD.right) * index) / (count - 1);
  }

  private y(value: number): number {
    const { min, max } = this.domain();
    const span = Math.max(max - min, 0.001);
    const top = PAD.top;
    const bottom = this.height - PAD.bottom;
    return bottom - ((bottom - top) * (value - min)) / span;
  }
}

function line(plot: Plot[]): string {
  return plot.map((point, index) => `${index === 0 ? 'M' : 'L'}${point.x.toFixed(1)} ${point.y.toFixed(1)}`).join(' ');
}

function spanDays(points: ManagementCoverageHistoryPoint[]): number {
  const first = Date.parse(points[0]?.at ?? '');
  const last = Date.parse(points[points.length - 1]?.at ?? '');
  if (!Number.isFinite(first) || !Number.isFinite(last)) {
    return 7;
  }
  return Math.max(0, (last - first) / 86_400_000);
}

function axisLabel(at: string, span: number): string {
  const date = new Date(at);
  if (Number.isNaN(date.getTime())) {
    return '';
  }
  if (span <= 1.5) {
    return HOUR.format(date);
  }
  if (span <= 14) {
    return WEEKDAY.format(date);
  }
  return MONTH_DAY.format(date);
}

function nice(value: number): number {
  if (value <= 1) {
    return 1;
  }
  const power = 10 ** Math.floor(Math.log10(value));
  return Math.ceil(value / power) * power;
}
