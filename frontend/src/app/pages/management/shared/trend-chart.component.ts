import { AfterViewInit, Component, ElementRef, OnDestroy, computed, input, output, signal, viewChild } from '@angular/core';
import { ManagementBucket, ManagementMetricUnit, ManagementPoint, ManagementVersionMarker } from '../../../models';
import { TechnicalDetailsComponent } from './ui';
import { exactTime, formatAxis, formatMetric, hourLabel, parseTime, shortDate } from './format';
import { pluralize } from './plural';

const HEIGHT = 180;
const HERO_HEIGHT = 280;
const PAD = { top: 12, right: 14, bottom: 26, left: 52 };
const HERO_PAD = { top: 16, right: 8, bottom: 8, left: 8 };
const AXES_PAD = { top: 10, right: 8, bottom: 4, left: 46 };
const AXES_HEIGHT = 168;
const WEEKDAY_FORMAT = new Intl.DateTimeFormat('en-US', { weekday: 'short' });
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
  /** Green when the value rose or held after a rise. Red when it fell or held after a fall. */
  tone: 'up' | 'down';
}

interface Tick {
  position: number;
  label: string;
  anchor?: 'start' | 'middle' | 'end';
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
  /** A configured performance target, drawn in green. Null means no target is set. */
  readonly target = input<number | null>(null);
  /** A taller plot for the algorithm performance chart. */
  readonly tall = input(false);
  readonly sampleNoun = input('item');
  /** Off when the page has nothing to show behind a point. */
  readonly inspectable = input(true);
  /** Robinhood-style: large line, faint grid, fill, crosshair. */
  readonly hero = input(false);
  readonly fill = input(false);
  /** Y-axis labels and a dot on each point, for the clustering card. */
  readonly axes = input(false);
  /** Up paints the line and fill green. Down paints them red. Flat stays ink. */
  readonly tone = input<'up' | 'down' | 'flat' | 'none'>('none');
  /** The previous period, aligned by index with points. Missing values leave a gap. */
  readonly comparison = input<ManagementPoint[]>([]);
  readonly pointSelected = output<ManagementPoint>();

  private readonly host = viewChild<ElementRef<HTMLElement>>('frame');
  private observer: ResizeObserver | null = null;
  readonly width = signal(640);
  readonly height = computed(() => (this.tall() ? 280 : this.axes() ? AXES_HEIGHT : this.hero() ? HERO_HEIGHT : HEIGHT));
  readonly fillId = `ov-fill-${Math.random().toString(36).slice(2, 9)}`;
  readonly fillUpId = `${this.fillId}-up`;
  readonly fillDownId = `${this.fillId}-down`;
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
    const values = [...this.points(), ...this.comparison()].map((point) => point.value).filter(isNumber);
    const baseline = this.baseline();
    const target = this.target();
    const top = Math.max(0, ...values, isNumber(baseline) ? baseline : 0, isNumber(target) ? target : 0);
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
    let tone: 'up' | 'down' = 'up';
    for (let index = 1; index < this.points().length; index += 1) {
      const from = plotted.get(index - 1);
      const to = plotted.get(index);
      if (from && to) {
        if (to.value > from.value) {
          tone = 'up';
        } else if (to.value < from.value) {
          tone = 'down';
        }
        segments.push({
          x1: from.x,
          y1: from.y,
          x2: to.x,
          y2: to.y,
          dashed: from.point.backfilled || to.point.backfilled,
          tone,
        });
      }
    }
    return segments;
  });

  readonly comparisonSegments = computed<Segment[]>(() => {
    const current = this.plot();
    const earlier = this.comparison();
    const segments: Segment[] = [];
    let previous: { x: number; y: number } | null = null;
    current.forEach((entry) => {
      const value = earlier[entry.index]?.value;
      if (!isNumber(value)) {
        previous = null;
        return;
      }
      const point = { x: entry.x, y: this.y(value) };
      if (previous) {
        segments.push({ x1: previous.x, y1: previous.y, x2: point.x, y2: point.y, dashed: true, tone: 'up' });
      }
      previous = point;
    });
    return segments;
  });

  readonly yTicks = computed<Tick[]>(() => {
    const { min, max } = this.ySpan();
    const shares = this.axes() ? [0, 1 / 3, 2 / 3, 1] : this.hero() ? [0.5] : [0, 0.5, 1];
    const tight = this.axes() && this.unit() === 'RATIO' && max - min < 0.1;
    return shares.map((share) => {
      const value = min + (max - min) * share;
      const label = tight ? `${(value * 100).toFixed(1)}%` : formatAxis(value, this.unit());
      return { position: this.y(value), label };
    });
  });

  readonly xTicks = computed<Tick[]>(() => {
    const plot = this.plot();
    if (plot.length === 0) {
      return [];
    }
    if (this.hero()) {
      return this.clockTicks();
    }
    const pad = this.pad();
    const wanted = Math.max(2, Math.min(5, Math.floor((this.width() - pad.left - pad.right) / 140)));
    const step = Math.max(1, Math.ceil((plot.length - 1) / (wanted - 1)));
    const ticks: Tick[] = [];
    for (let index = 0; index < plot.length; index += step) {
      ticks.push({ position: plot[index].x, label: this.timeLabel(plot[index].point.at) });
    }
    const last = plot[plot.length - 1];
    if (ticks[ticks.length - 1]?.position !== last.x) {
      ticks.push({ position: last.x, label: this.timeLabel(last.point.at) });
    }
    if (ticks.length === 1) {
      ticks[0] = { ...ticks[0], anchor: 'middle' };
      return ticks;
    }
    ticks[0] = { ...ticks[0], anchor: 'start' };
    ticks[ticks.length - 1] = { ...ticks[ticks.length - 1], anchor: 'end' };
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

  readonly targetY = computed(() => {
    const target = this.target();
    return isNumber(target) ? this.y(target) : null;
  });

  private readonly pad = computed(() => (this.axes() ? AXES_PAD : this.hero() ? HERO_PAD : PAD));
  /** Zero at the bottom, except the clustering chart, which frames the values it actually has. */
  private readonly ySpan = computed(() => {
    if (!this.axes()) {
      return { min: 0, max: this.yMax() || 1 };
    }
    const values = this.points().map((point) => point.value).filter(isNumber);
    const guides = [this.baseline(), this.target()].filter(isNumber);
    if (values.length === 0 && guides.length === 0) {
      return { min: 0, max: 1 };
    }
    let min = Math.min(...values, ...guides);
    let max = Math.max(...values, ...guides);
    const pad = min === max ? (this.unit() === 'RATIO' ? 0.02 : Math.max(max * 0.08, 1)) : (max - min) * 0.25;
    min = Math.max(0, min - pad);
    max = this.unit() === 'RATIO' ? Math.min(1, max + pad) : max + pad;
    if (max <= min) {
      max = min + (this.unit() === 'RATIO' ? 0.05 : 1);
    }
    return { min, max };
  });
  readonly plotLeft = computed(() => this.pad().left);
  readonly plotTop = computed(() => this.pad().top);
  readonly plotBottom = computed(() => this.height() - this.pad().bottom);
  readonly plotRight = computed(() => this.width() - this.pad().right);
  readonly areaPath = computed(() => {
    const plot = this.plot();
    if (plot.length === 0) {
      return '';
    }
    const bottom = this.plotBottom();
    const line = plot.map((entry, index) => `${index === 0 ? 'M' : 'L'}${entry.x.toFixed(2)} ${entry.y.toFixed(2)}`).join(' ');
    return `${line} L${plot[plot.length - 1].x.toFixed(2)} ${bottom} L${plot[0].x.toFixed(2)} ${bottom} Z`;
  });

  readonly activePoint = computed(() => {
    const index = this.active();
    return index == null ? null : this.plot().find((entry) => entry.index === index) ?? null;
  });

  readonly tooltip = computed(() => {
    const entry = this.activePoint();
    if (!entry) {
      return null;
    }
    const base = this.describe(entry.point);
    const earlier = this.comparison()[entry.index];
    if (!earlier || !isNumber(earlier.value)) {
      return base;
    }
    const formatted = formatMetric(earlier.value, this.unit());
    return formatted ? `${base} Previous period ${formatted}.` : base;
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

  segmentFill(segment: Segment): string {
    const bottom = this.plotBottom();
    return `M${segment.x1.toFixed(2)} ${segment.y1.toFixed(2)} L${segment.x2.toFixed(2)} ${segment.y2.toFixed(2)} L${segment.x2.toFixed(2)} ${bottom} L${segment.x1.toFixed(2)} ${bottom} Z`;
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
    const pad = this.pad();
    if (entry.x <= pad.left + inset) {
      return 'start';
    }
    if (entry.x >= this.width() - pad.right - inset) {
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
    const target = this.target();
    if (isNumber(target)) {
      parts.push(`Target ${formatMetric(target, this.unit()) ?? ''}`.trim());
    }
    return parts.join(' · ');
  }

  /** Even clock marks under a hero chart, instead of a label on whatever bucket the index step lands on. */
  private clockTicks(): Tick[] {
    const [min, max] = this.xDomain();
    const pad = this.pad();
    const inner = Math.max(1, this.width() - pad.left - pad.right);
    const wanted = Math.max(2, Math.min(5, Math.floor(inner / 128)));
    const marks = this.bucket() === 'HOUR' ? hourMarks(min, max, wanted) : dayMarks(min, max, wanted);
    const times = boundMarks(marks, min, max);
    const ticks = times.map((time) => ({
      position: this.x(time),
      label: this.axisLabel(time),
    }));
    const gap = 72;
    const kept: Tick[] = [];
    ticks.forEach((tick, index) => {
      const previous = kept[kept.length - 1];
      const isLast = index === ticks.length - 1;
      if (!previous || tick.position - previous.position >= gap) {
        kept.push(tick);
      } else if (isLast && kept.length > 1) {
        kept[kept.length - 1] = tick;
      }
    });
    const edge = 40;
    return kept.map((tick) => ({
      ...tick,
      anchor: tick.position < pad.left + edge ? 'start' : tick.position > this.width() - pad.right - edge ? 'end' : 'middle',
    }));
  }

  private axisLabel(time: number): string {
    if (this.bucket() === 'HOUR') {
      return hourLabel(time);
    }
    const [min, max] = this.xDomain();
    if (this.axes() && max - min <= 8 * 24 * 60 * 60 * 1000) {
      return WEEKDAY_FORMAT.format(time);
    }
    return shortDate(new Date(time).toISOString()) ?? 'Unknown time';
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
    const pad = this.pad();
    return pad.left + ((time - min) / span) * (this.width() - pad.left - pad.right);
  }

  private y(value: number): number {
    const { min, max } = this.ySpan();
    const span = max - min || 1;
    const pad = this.pad();
    return this.height() - pad.bottom - ((value - min) / span) * (this.height() - pad.top - pad.bottom);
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

/** Local hours on a fixed step, so a day reads 6 PM, 12 AM, 6 AM, 12 PM rather than the last bucket. */
function hourMarks(min: number, max: number, wanted: number): number[] {
  const spanHours = Math.max(1, (max - min) / 3600000);
  const steps = [1, 2, 3, 4, 6, 12];
  const step = steps.find((candidate) => spanHours / candidate <= Math.max(1, wanted - 1)) ?? 12;
  const cursor = new Date(min);
  cursor.setMinutes(0, 0, 0);
  const remainder = cursor.getHours() % step;
  if (remainder !== 0) {
    cursor.setHours(cursor.getHours() + (step - remainder));
  } else if (cursor.getTime() < min) {
    cursor.setHours(cursor.getHours() + step);
  }
  const marks: number[] = [];
  while (cursor.getTime() <= max) {
    marks.push(cursor.getTime());
    cursor.setHours(cursor.getHours() + step);
  }
  return marks.length >= 2 ? marks : [min, max];
}

/** Local midnights on a fixed step, so a week reads every day or every other day. */
function dayMarks(min: number, max: number, wanted: number): number[] {
  const spanDays = Math.max(1, (max - min) / 86400000);
  const steps = [1, 2, 3, 7, 14, 30];
  const step = steps.find((candidate) => spanDays / candidate <= Math.max(1, wanted - 1)) ?? 30;
  const cursor = new Date(min);
  cursor.setHours(0, 0, 0, 0);
  if (cursor.getTime() < min) {
    cursor.setDate(cursor.getDate() + 1);
  }
  const marks: number[] = [];
  while (cursor.getTime() <= max + 1000) {
    marks.push(cursor.getTime());
    cursor.setDate(cursor.getDate() + step);
  }
  return marks.length >= 2 ? marks : [min, max];
}

/** Keep the first and last moment when a round mark does not already sit on them. */
function boundMarks(marks: number[], min: number, max: number): number[] {
  const result = [...marks];
  if (result.length === 0 || result[0] - min > 60 * 1000) {
    result.unshift(min);
  }
  if (max - result[result.length - 1] > 60 * 1000) {
    result.push(max);
  }
  return result;
}

function shortVersion(versionId: string): string {
  return versionId;
}
