import { Component, Input } from '@angular/core';
import { OfficeChamber, OfficeHolder } from '../../models';
import { partyName, partyTone } from './office-party';

interface SeatDot {
  x: number;
  y: number;
  tone: string;
  person: OfficeHolder | null;
}

@Component({
  selector: 'app-seat-chart',
  templateUrl: './seat-chart.component.html',
  styleUrl: './seat-chart.component.css',
})
export class SeatChartComponent {
  @Input({ required: true }) chamber!: OfficeChamber;
  @Input() people: OfficeHolder[] = [];

  tip: { name: string; meta: string; imageUrl: string | null; initials: string; x: number; y: number } | null = null;

  readonly width = 720;
  readonly height = 430;

  get drawable(): boolean {
    if (!this.chamber?.complete) {
      return false;
    }
    return this.marks().length === this.chamber.votingSeats && this.chamber.votingSeats > 0;
  }

  get dotRadius(): number {
    return this.chamber.votingSeats > 200 ? 3.2 : 8;
  }

  get hitRadius(): number {
    return this.dotRadius + (this.chamber.votingSeats > 200 ? 2.6 : 4);
  }

  dots(): SeatDot[] {
    if (!this.drawable) {
      return [];
    }
    const marks = this.marks();
    return seatSpots(marks.length).map((spot, index) => ({ ...spot, ...marks[index] }));
  }

  show(event: MouseEvent, dot: SeatDot): void {
    const copy = this.tipCopy(dot);
    const arc = (event.currentTarget as Element | null)?.closest('.chart-arc');
    if (!copy || !arc) {
      this.tip = null;
      return;
    }
    const arcBox = arc.getBoundingClientRect();
    const box = (event.currentTarget as Element).getBoundingClientRect();
    const center = box.left - arcBox.left + box.width / 2;
    const pad = Math.min(168, arcBox.width / 2);
    this.tip = {
      ...copy,
      x: Math.min(Math.max(center, pad), Math.max(pad, arcBox.width - pad)),
      y: box.top - arcBox.top,
    };
  }

  hide(): void {
    this.tip = null;
  }

  partialLine(): string {
    const count = this.chamber.seatedVoting;
    const senate = this.chamber.body === 'SENATE';
    if (count === 0) {
      return senate ? 'No senators are on this roster.' : 'No representatives are on this roster.';
    }
    const noun = senate
      ? (count === 1 ? 'senator' : 'senators')
      : (count === 1 ? 'representative' : 'representatives');
    return `${count} ${noun} ${count === 1 ? 'is' : 'are'} on this roster.`;
  }

  majorityLine(): string {
    const threshold = `${this.chamber.majorityThreshold} of ${this.chamber.votingSeats} seats`;
    const party = this.chamber.majorityParty;
    if (!party || party === 'Not listed') {
      return `No party has a majority. ${threshold}.`;
    }
    return `${partyName(party, 2)} have a majority: ${threshold}.`;
  }

  vacantLine(): string {
    const count = this.chamber.vacant;
    if (count <= 0) {
      return '';
    }
    return count === 1
      ? '1 seat is not on the current roster.'
      : `${count} seats are not on the current roster.`;
  }

  caption(): string {
    return this.chamber.body === 'SENATE' ? 'Senate seats' : 'House seats';
  }

  label(party: string, count: number): string {
    return `${count} ${partyName(party, count)}`;
  }

  tone(party: string): string {
    return partyTone(party);
  }

  private tipCopy(dot: SeatDot): { name: string; meta: string; imageUrl: string | null; initials: string } | null {
    if (dot.person) {
      return {
        name: dot.person.name,
        meta: this.meta(dot.person),
        imageUrl: dot.person.imageUrl,
        initials: this.initials(dot.person.name),
      };
    }
    if (dot.tone === 'vacant') {
      return { name: 'Not on this roster', meta: '', imageUrl: null, initials: '' };
    }
    return null;
  }

  hideImage(): void {
    if (this.tip) {
      this.tip = { ...this.tip, imageUrl: null };
    }
  }

  private initials(name: string): string {
    const parts = name
      .replace(/,/g, '')
      .split(/\s+/)
      .filter((part) => part.length > 0 && !/^(jr\.?|sr\.?|ii|iii|iv|v)$/i.test(part));
    const first = parts[0]?.charAt(0) ?? '';
    const last = parts.length > 1 ? parts[parts.length - 1].charAt(0) : '';
    return (first + last).toUpperCase();
  }

  private meta(person: OfficeHolder): string {
    const parts = [person.office, person.party, person.state, person.district].filter((part) => !!part);
    if (person.since) {
      parts.push(`since ${person.since}`);
    }
    return parts.join(' · ');
  }

  private marks(): { tone: string; person: OfficeHolder | null }[] {
    const grouped = new Map<string, OfficeHolder[]>();
    for (const person of this.people) {
      const party = person.party?.trim() || 'Not listed';
      const list = grouped.get(party) ?? [];
      list.push(person);
      grouped.set(party, list);
    }
    for (const list of grouped.values()) {
      list.sort((a, b) => (a.state ?? '').localeCompare(b.state ?? '') || a.name.localeCompare(b.name));
    }
    const left: { tone: string; person: OfficeHolder | null }[] = [];
    const right: { tone: string; person: OfficeHolder | null }[] = [];
    for (const party of this.chamber.parties) {
      const tone = partyTone(party.party);
      const bucket = party.party === 'Republican' ? right : left;
      const members = grouped.get(party.party) ?? [];
      for (let i = 0; i < party.count; i++) {
        bucket.push({ tone, person: members[i] ?? null });
      }
    }
    const vacant = Array.from({ length: Math.max(0, this.chamber.vacant) }, () => ({
      tone: 'vacant',
      person: null as OfficeHolder | null,
    }));
    return [...left, ...vacant, ...right];
  }
}

function seatSpots(total: number): { x: number; y: number }[] {
  const rows = total > 200 ? 7 : 4;
  const counts = rowCounts(total, rows);
  const cx = 360;
  const cy = 400;
  const gap = total > 200 ? 26 : 36;
  const outer = 340;
  const spots: { x: number; y: number; angle: number }[] = [];
  counts.forEach((count, row) => {
    const radius = outer - (rows - 1 - row) * gap;
    for (let i = 0; i < count; i++) {
      const t = count === 1 ? 0.5 : i / (count - 1);
      const angle = Math.PI * (1 - t);
      spots.push({
        x: cx + radius * Math.cos(angle),
        y: cy - radius * Math.sin(angle),
        angle,
      });
    }
  });
  spots.sort((a, b) => b.angle - a.angle || a.y - b.y);
  return spots;
}

function rowCounts(total: number, rows: number): number[] {
  const weights = Array.from({ length: rows }, (_, index) => index + 1);
  const weightSum = weights.reduce((sum, weight) => sum + weight, 0);
  const raw = weights.map((weight) => (total * weight) / weightSum);
  const counts = raw.map((value) => Math.floor(value));
  let left = total - counts.reduce((sum, count) => sum + count, 0);
  const order = raw
    .map((value, index) => ({ index, frac: value - Math.floor(value) }))
    .sort((a, b) => b.frac - a.frac || b.index - a.index);
  for (let i = 0; i < left; i++) {
    counts[order[i].index] += 1;
  }
  return counts;
}
