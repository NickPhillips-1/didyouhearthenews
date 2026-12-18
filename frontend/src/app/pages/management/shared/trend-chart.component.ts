import { AfterViewInit, Component, ElementRef, OnDestroy, computed, input, output, signal, viewChild } from '@angular/core';
import { ManagementBucket, ManagementMetricUnit, ManagementPoint, ManagementVersionMarker } from '../../../models';
import { TechnicalDetailsComponent } from './ui';
import { exactTime, formatAxis, formatMetric, hourLabel, parseTime, shortDate } from './format';
import { pluralize } from './plural';

const HEIGHT = 180;
const PAD = { top: 12, right: 14, bottom: 26, left: 52 };
const MIN_WIDTH = 280;

interface PlotPoint {
  index: number;
  point: ManagementPoint;
  x: number;
  y: number;
  value: number;
}

interface Segment {
  x1: number;
  y1: number;
  x2: number;
  y2: number;
  dashed: boolean;
}

interface Tick {
  position: number;
  label: string;
}

interface MarkerLine {
  x: number;
  label: string;
  title: string;
}

/**
 * A hand-built SVG line chart for one measurement over time. Missing buckets are gaps, never zeros.
 * Points measured later from stored records are dashed. Version markers are vertical lines. Hover or
 * arrow keys show a tooltip; a click or Enter opens what is behind a point. A data table is the
 * text alternative.
 */
@Component({
  selector: 'app-mgmt-trend-chart',
  imports: [TechnicalDetailsComponent],
  templateUrl: './trend-chart.component.html',
  styleUrl: './trend-chart.component.css',
})
export class TrendChartComponent implements AfterViewInit, OnDestroy {
  readonly points = input.required<ManagementPoint[]>();
  readonly unit = input.required<ManagementMetricUnit>();
  readonly label = input.required<string>();
  readonly bucket = input<ManagementBucket>('DAY');
  readonly markers = input<ManagementVersionMarker[]>([]);
  /** The usual value, drawn as a dashed line. */
  readonly baseline = input<number | null>(null);
  readonly sampleNoun = input('item');
  /** Off when the page has nothing to show behind a point. */
  readonly inspectable = input(true);
  readonly pointSelected = output<ManagementPoint>();

  private readonly host = viewChild<ElementRef<HTMLElement>>('frame');
  private observer: ResizeObserver | null = null;
  readonly width = signal(640);
  readonly height = HEIGHT;
  readonly active = signal<number | null>(null);

  private readonly times = computed(() => this.points().map((point) => parseTime(point.at)));
  readonly hasData = computed(() =>
    this.points().some((point, index) => this.times()[index] != null && isNumber(point.value)),
  );

  private readonly xDomain = computed(() => {
    const times = this.times().filter((time): time is number => time != null);
    if (times.length === 0) {
      return [0, 1] as const;
    }
    const min = Math.min(...times);
    const max = Math.max(...times);
    const pad = this.bucket() === 'HOUR' ? 30 * 60000 : 12 * 3600000;
    return min === max ? ([min - pad, max + pad] as const) : ([min, max] as const);
  });

  private readonly yMax = computed(() => {
    const values = this.points().map((point) => point.value).filter(isNumber);
    const baseline = this.baseline();
    const top = Math.max(0, ...values, isNumber(baseline) ? baseline : 0);
    return niceCeiling(top, this.unit());
  });

  readonly plot = computed<PlotPoint[]>(() => {
    const result: PlotPoint[] = [];
    this.points().forEach((point, index) => {
      const time = this.times()[index];
      if (time == null || !isNumber(point.value)) {
        return;
      }
      result.push({ index, point, x: this.x(time), y: this.y(point.value), value: point.value });
    });
    return result;
  });

  /** Lines only join neighbours that both have a value, so a missing bucket leaves a gap. */
  readonly segments = computed<Segment[]>(() => {
    const segments: Segment[] = [];
    const plotted = new Map(this.plot().map((entry) => [entry.index, entry]));
    for (let index = 1; index < this.points().length; index += 1) {
      const from = plotted.get(index - 1);
      const to = plotted.get(index);
      if (from && to) {
        segments.push({
          x1: from.x,
          y1: from.y,
          x2: to.x,
          y2: to.y,
          dashed: from.point.backfilled || to.point.backfilled,
        });
      }
    }
    return segments;
  });

  readonly yTicks = computed<Tick[]>(() => {
    const max = this.yMax();
    return [0, 0.5, 1].map((share) => ({ position: this.y(max * share), label: formatAxis(max * share, this.unit()) }));
  });

  readonly xTicks = computed<Tick[]>(() => {
    const plot = this.plot();
    if (plot.length === 0) {
      return [];
    }
    const wanted = Math.max(2, Math.min(6, Math.floor((this.width() - PAD.left - PAD.right) / 110)));
    const step = Math.max(1, Math.ceil(plot.length / wanted));
    const ticks: Tick[] = [];
    for (let index = 0; index < plot.length; index += step) {
      ticks.push({ position: plot[index].x, label: this.timeLabel(plot[index].point.at) });
    }
    return ticks;
  });

  readonly markerLines = computed<MarkerLine[]>(() => {
    const [min, max] = this.xDomain();
    return this.markers()
      .map((marker) => ({ marker, time: parseTime(marker.at) }))
      .filter((entry): entry is { marker: ManagementVersionMarker; time: number } =>
        entry.time != null && entry.time >= min && entry.time <= max,
      )
      .map(({ marker, time }) => ({
        x: this.x(time),
        label: shortVersion(marker.versionId),
        title: `Algorithm version ${marker.versionId} started ${exactTime(marker.at) ?? ''}`.trim(),
      }));
  });

  readonly baselineY = computed(() => {
    const baseline = this.baseline();
    return isNumber(baseline) ? this.y(baseline) : null;
  });

  readonly plotLeft = PAD.left;
  readonly plotTop = PAD.top;
  readonly plotBottom = HEIGHT - PAD.bottom;
  readonly plotRight = computed(() => this.width() - PAD.right);

  readonly activePoint = computed(() => {
    const index = this.active();
    return index == null ? null : this.plot().find((entry) => entry.index === index) ?? null;
  });

  readonly tooltip = computed(() => {
    const entry = this.activePoint();
    return entry ? this.describe(entry.point) : null;
  });

  readonly summary = computed(() => {
    const plot = this.plot();
    if (plot.length === 0) {
      return `${this.label()}: no measurements in this period.`;
    }
    const first = this.timeLabel(plot[0].point.at);
    const last = plot[plot.length - 1];
    const highest = plot.reduce((top, entry) => (entry.value > top.value ? entry : top), plot[0]);
    return `${this.label()}: ${pluralize(plot.length, 'measurement')} from ${first} to ${this.timeLabel(last.point.at)}. ` +
      `Latest ${formatMetric(last.value, this.unit()) ?? 'not measured'}. Highest ${formatMetric(highest.value, this.unit()) ?? 'not measured'}.`;
  });

  readonly rows = computed(() =>
    this.points().map((point) => ({
      at: point.at,
      time: exactTime(point.at) ?? 'Unknown time',
      value: formatMetric(point.value, this.unit()) ?? 'No data',
      sample: typeof point.sample === 'number' && Number.isFinite(point.sample) ? pluralize(point.sample, this.sampleNoun()) : 'Not recorded',
      backfilled: point.backfilled,
    })),
  );

  ngAfterViewInit(): void {
    const element = this.host()?.nativeElement;
    if (!element) {
      return;
    }
    this.measure(element);
    if (typeof ResizeObserver !== 'undefined') {
      this.observer = new ResizeObserver(() => this.measure(element));
      this.observer.observe(element);
    }
  }

  ngOnDestroy(): void {
    this.observer?.disconnect();
  }

  onPointer(event: MouseEvent): void {
    const svg = event.currentTarget as SVGSVGElement;
    const box = svg.getBoundingClientRect();
    const x = box.width > 0 ? ((event.clientX - box.left) / box.width) * this.width() : event.offsetX;
    this.active.set(this.nearest(x));
  }

  onLeave(): void {
    this.active.set(null);
  }

  onClick(event: MouseEvent): void {
    this.onPointer(event);
    this.selectActive();
  }

  onKey(event: KeyboardEvent): void {
    const plot = this.plot();
    if (plot.length === 0) {
      return;
    }
    const position = plot.findIndex((entry) => entry.index === this.active());
    if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
      event.preventDefault();
      const next = position < 0
        ? (event.key === 'ArrowRight' ? 0 : plot.length - 1)
        : Math.max(0, Math.min(plot.length - 1, position + (event.key === 'ArrowRight' ? 1 : -1)));
      this.active.set(plot[next].index);
    } else if (event.key === 'Home' || event.key === 'End') {
      event.preventDefault();
      this.active.set(plot[event.key === 'Home' ? 0 : plot.length - 1].index);
    } else if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.selectActive();
    } else if (event.key === 'Escape') {
      this.active.set(null);
    }
  }

  onFocus(): void {
    if (this.active() == null) {
      const plot = this.plot();
      this.active.set(plot.length > 0 ? plot[plot.length - 1].index : null);
    }
  }

  select(point: ManagementPoint): void {
    if (this.inspectable()) {
      this.pointSelected.emit(point);
    }
  }

  tooltipLeft(): number {
    const entry = this.activePoint();
    if (!entry) {
      return 0;
    }
    return Math.max(0, Math.min(100, (entry.x / this.width()) * 100));
  }

  /** Centered on the point, or flush to a side so a far point does not squeeze the tip. */
  tooltipAlign(): 'start' | 'center' | 'end' {
    const entry = this.activePoint();
    if (!entry) {
      return 'center';
    }
    const inset = Math.min(160, this.width() * 0.22);
    if (entry.x <= PAD.left + inset) {
      return 'start';
    }
    if (entry.x >= this.width() - PAD.right - inset) {
      return 'end';
    }
    return 'center';
  }

  private selectActive(): void {
    const entry = this.activePoint();
    if (entry) {
      this.select(entry.point);
    }
  }

  private nearest(x: number): number | null {
    let best: PlotPoint | null = null;
    for (const entry of this.plot()) {
      if (!best || Math.abs(entry.x - x) < Math.abs(best.x - x)) {
        best = entry;
      }
    }
    return best?.index ?? null;
  }

  private describe(point: ManagementPoint): string {
    const parts = [
      this.timeLabel(point.at, true),
      formatMetric(point.value, this.unit()) ?? 'No data',
    ];
    if (typeof point.sample === 'number' && Number.isFinite(point.sample)) {
      parts.push(`based on ${pluralize(point.sample, this.sampleNoun())}`);
    }
    if (point.backfilled) {
      parts.push('worked out later from stored records');
    }
    return parts.join(' · ');
  }

  private timeLabel(iso: string, long = false): string {
    if (long) {
      return exactTime(iso) ?? 'Unknown time';
    }
    const time = parseTime(iso);
    if (time == null) {
      return 'Unknown time';
    }
    return this.bucket() === 'HOUR' ? hourLabel(time) : shortDate(iso) ?? 'Unknown time';
  }

  private measure(element: HTMLElement): void {
    const width = Math.round(element.clientWidth);
    if (width > 0) {
      this.width.set(Math.max(MIN_WIDTH, width));
    }
  }

  private x(time: number): number {
    const [min, max] = this.xDomain();
    const span = max - min || 1;
    return PAD.left + ((time - min) / span) * (this.width() - PAD.left - PAD.right);
  }

  private y(value: number): number {
    const max = this.yMax() || 1;
    return HEIGHT - PAD.bottom - (value / max) * (HEIGHT - PAD.top - PAD.bottom);
  }
}

function isNumber(value: number | null | undefined): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

/** A round top for the y axis so ticks read cleanly. */
function niceCeiling(value: number, unit: ManagementMetricUnit): number {
  if (unit === 'RATIO' || unit === 'SCORE') {
    if (value <= 0) {
      return 1;
    }
    const steps = [0.05, 0.1, 0.2, 0.25, 0.5, 1];
    return steps.find((step) => step >= value) ?? Math.ceil(value);
  }
  if (value <= 0) {
    return unit === 'COUNT' ? 4 : 1;
  }
  const magnitude = 10 ** Math.floor(Math.log10(value));
  for (const factor of [1, 2, 2.5, 5, 10]) {
    if (factor * magnitude >= value) {
      return factor * magnitude;
    }
  }
  return 10 * magnitude;
}

function shortVersion(versionId: string): string {
  return versionId.length > 14 ? `${versionId.slice(0, 13)}…` : versionId;
}
