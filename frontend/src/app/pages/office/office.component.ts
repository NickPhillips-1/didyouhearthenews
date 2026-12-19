import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { Component, OnDestroy, OnInit } from '@angular/core';
import { ActivatedRoute, ParamMap, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { Subscription } from 'rxjs';
import { OfficeChamber, OfficeHolder, OfficeRoster } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { summarizeChambers } from './office-chambers';
import { partyName } from './office-party';
import { OfficeSelectComponent, OfficeSelectOption } from './office-select.component';
import { SeatChartComponent } from './seat-chart.component';

type OfficeView = 'overview' | 'executive' | 'legislative' | 'judicial';

@Component({
  selector: 'app-office',
  imports: [DatePipe, NgTemplateOutlet, RouterLink, RouterLinkActive, SeatChartComponent, OfficeSelectComponent],
  templateUrl: './office.component.html',
  styleUrl: './office.component.css',
})
export class OfficeComponent implements OnInit, OnDestroy {
  readonly chamberChoices: OfficeSelectOption[] = [
    { value: 'all', label: 'All' },
    { value: 'SENATE', label: 'Senate' },
    { value: 'HOUSE', label: 'House' },
  ];

  readonly congress = [
    { id: 'senate', title: 'Senate', body: 'SENATE' },
    { id: 'house', title: 'House', body: 'HOUSE' },
  ];

  readonly branches: { id: OfficeView; title: string; path: string; copy: string }[] = [
    {
      id: 'executive',
      title: 'Executive',
      path: '/office/executive',
      copy: 'The President carries out the laws and directs the executive departments. The Vice President presides over the Senate and takes the President\'s duties when the Constitution requires it.',
    },
    {
      id: 'legislative',
      title: 'Legislative',
      path: '/office/legislative',
      copy: 'The Senate and the House write and pass legislation. Neither chamber reports to the President.',
    },
    {
      id: 'judicial',
      title: 'Judicial',
      path: '/office/judicial',
      copy: 'The Supreme Court decides cases under the Constitution and federal law. Other federal courts are not on this roster.',
    },
  ];

  roster: OfficeRoster | null = null;
  loading = true;
  error: string | null = null;
  view: OfficeView | 'invalid' = 'overview';
  chamberFilter = 'all';
  partyFilter = 'all';
  stateFilter = 'all';

  private readonly hiddenPhotos = new Set<string>();
  private readonly openStates = new Set<string>();
  private readonly shownStates = new Set<string>();
  private readonly closeTimers = new Map<string, number>();
  private routeSub?: Subscription;

  constructor(
    private api: StoryApiService,
    private route: ActivatedRoute,
    private router: Router,
  ) {}

  ngOnInit(): void {
    this.applyRoute(this.route.snapshot.paramMap);
    this.routeSub = this.route.paramMap.subscribe((params) => this.applyRoute(params));
    this.api.office().subscribe({
      next: (roster) => {
        this.roster = roster;
        this.loading = false;
      },
      error: () => {
        this.loading = false;
        this.error = 'Could not load the roster.';
      },
    });
  }

  ngOnDestroy(): void {
    this.routeSub?.unsubscribe();
    for (const timer of this.closeTimers.values()) {
      window.clearTimeout(timer);
    }
  }

  get holders(): OfficeHolder[] {
    return this.roster?.holders ?? [];
  }

  get chambers(): OfficeChamber[] | null {
    const chambers = this.roster?.chambers;
    return chambers == null ? null : chambers;
  }

  branchCopy(): string {
    return this.branches.find((branch) => branch.id === this.view)?.copy ?? '';
  }

  visibleSections(): { id: string; title: string; body: string }[] {
    return this.congress.filter((section) => {
      if (this.chamberFilter !== 'all' && section.body !== this.chamberFilter) {
        return false;
      }
      if (this.filtering() && this.statesFor(section.body).length === 0) {
        return false;
      }
      return true;
    });
  }

  summaryFor(body: string): OfficeChamber {
    const fromApi = this.chambers?.find((chamber) => chamber.body === body);
    if (fromApi) {
      return fromApi;
    }
    const local = summarizeChambers(this.holders);
    return local.find((chamber) => chamber.body === body) ?? local[0];
  }

  president(): OfficeHolder[] {
    return this.people(['PRESIDENT']);
  }

  vicePresident(): OfficeHolder[] {
    return this.people(['VICE_PRESIDENT']);
  }

  seatPeople(body: string): OfficeHolder[] {
    return this.holders.filter((person) => {
      if (person.body !== body) {
        return false;
      }
      return body !== 'HOUSE' || person.office === 'Representative';
    });
  }

  matchedSeats(body: string): OfficeHolder[] {
    return this.seatPeople(body).filter((person) => this.matches(person));
  }

  showChart(body: string): boolean {
    return !this.filtering() || this.matchedSeats(body).length > 0;
  }

  people(bodies: string[]): OfficeHolder[] {
    return this.holders
      .filter((person) => bodies.includes(person.body))
      .sort((a, b) => this.compare(a, b, bodies));
  }

  statesFor(body: string): { name: string; people: OfficeHolder[] }[] {
    const groups = new Map<string, OfficeHolder[]>();
    for (const person of this.people([body])) {
      if (!this.matches(person)) {
        continue;
      }
      const name = person.state?.trim() || 'State not listed';
      const list = groups.get(name) ?? [];
      list.push(person);
      groups.set(name, list);
    }
    return [...groups.entries()]
      .sort((a, b) => a[0].localeCompare(b[0]))
      .map(([name, people]) => ({ name, people }));
  }

  noMatch(): boolean {
    return this.filtering() && this.visibleSections().length === 0;
  }

  filtering(): boolean {
    return this.partyFilter !== 'all' || this.stateFilter !== 'all';
  }

  partyOptions(): string[] {
    const parties = new Set<string>();
    for (const person of this.holders) {
      if (person.body === 'SENATE' || person.body === 'HOUSE') {
        parties.add(this.partyOf(person));
      }
    }
    return [...parties].sort((a, b) => this.partyOrder(a) - this.partyOrder(b) || a.localeCompare(b));
  }

  stateOptions(): string[] {
    const states = new Set<string>();
    for (const person of this.holders) {
      if (person.body === 'SENATE' || person.body === 'HOUSE') {
        states.add(person.state?.trim() || 'State not listed');
      }
    }
    return [...states].sort((a, b) => a.localeCompare(b));
  }

  partyChoices(): OfficeSelectOption[] {
    return this.choices(this.partyOptions());
  }

  stateChoices(): OfficeSelectOption[] {
    return this.choices(this.stateOptions());
  }

  setChamber(value: string): void {
    this.chamberFilter = value;
  }

  setParty(value: string): void {
    this.partyFilter = value;
  }

  setState(value: string): void {
    this.stateFilter = value;
  }

  stateColumns(
    states: { name: string; people: OfficeHolder[] }[]
  ): { name: string; people: OfficeHolder[] }[][] {
    return [states];
  }

  directoryOpen(chamberId: string, state: string): boolean {
    if (this.forced(state)) {
      return true;
    }
    return this.openStates.has(this.stateKey(chamberId, state));
  }

  directoryShown(chamberId: string, state: string): boolean {
    if (this.forced(state)) {
      return true;
    }
    return this.shownStates.has(this.stateKey(chamberId, state));
  }

  toggleState(chamberId: string, state: string): void {
    if (this.forced(state)) {
      return;
    }
    const key = this.stateKey(chamberId, state);
    if (this.openStates.has(key)) {
      this.openStates.delete(key);
      this.armClose(key);
      return;
    }
    this.clearClose(key);
    this.shownStates.add(key);
    requestAnimationFrame(() => {
      requestAnimationFrame(() => {
        if (this.shownStates.has(key)) {
          this.openStates.add(key);
        }
      });
    });
  }

  finishClose(event: TransitionEvent, chamberId: string, state: string): void {
    if (event.target !== event.currentTarget || event.propertyName !== 'grid-template-rows') {
      return;
    }
    const key = this.stateKey(chamberId, state);
    if (!this.openStates.has(key)) {
      this.clearClose(key);
      this.shownStates.delete(key);
    }
  }

  stateLine(people: OfficeHolder[]): string {
    return this.partyCounts(people)
      .map((count) => `${count.count} ${partyName(count.party, count.count)}`)
      .join(' · ');
  }

  floorNote(body: string): string {
    if (body !== 'HOUSE') {
      return '';
    }
    const house = this.people(['HOUSE']).filter((person) => this.matches(person));
    const delegates = house.filter((person) => person.office === 'Delegate').length;
    const commissioners = house.filter((person) => person.office === 'Resident Commissioner').length;
    const parts: string[] = [];
    if (delegates === 1) {
      parts.push('1 delegate');
    } else if (delegates > 1) {
      parts.push(`${delegates} delegates`);
    }
    if (commissioners === 1) {
      parts.push('1 resident commissioner');
    } else if (commissioners > 1) {
      parts.push(`${commissioners} resident commissioners`);
    }
    if (parts.length === 0) {
      return '';
    }
    const count = delegates + commissioners;
    const verb = count === 1 ? 'serves' : 'serve';
    const does = count === 1 ? 'does' : 'do';
    return `${parts.join(' and ')} also ${verb} and ${does} not vote on the floor.`;
  }

  courtLine(): string {
    const people = this.people(['SUPREME_COURT']);
    const chiefs = people.filter((person) => person.office === 'Chief Justice').length;
    const associates = people.length - chiefs;
    if (chiefs > 0 && associates > 0) {
      const chief = chiefs === 1 ? '1 chief justice' : `${chiefs} chief justices`;
      const associate = associates === 1 ? '1 associate justice' : `${associates} associate justices`;
      return `${chief} and ${associate}`;
    }
    if (chiefs > 0) {
      return chiefs === 1 ? '1 chief justice' : `${chiefs} chief justices`;
    }
    return associates === 1 ? '1 justice' : `${associates} justices`;
  }

  photo(person: OfficeHolder): string | null {
    if (!person.imageUrl || this.hiddenPhotos.has(person.id)) {
      return null;
    }
    return person.imageUrl;
  }

  hidePhoto(id: string): void {
    this.hiddenPhotos.add(id);
  }

  initials(name: string): string {
    const parts = name
      .replace(/,/g, '')
      .split(/\s+/)
      .filter((part) => part.length > 0 && !/^(jr\.?|sr\.?|ii|iii|iv|v)$/i.test(part));
    const first = parts[0]?.charAt(0) ?? '';
    const last = parts.length > 1 ? parts[parts.length - 1].charAt(0) : '';
    return (first + last).toUpperCase();
  }

  meta(person: OfficeHolder): string {
    const party = person.body === 'SUPREME_COURT' ? null : person.party;
    const parts = [person.office, party, person.state, person.district].filter((part) => !!part);
    if (person.since) {
      parts.push(`since ${person.since}`);
    }
    return parts.join(' · ');
  }

  private applyRoute(params: ParamMap): void {
    const branch = params.get('branch');
    if (!branch) {
      this.view = 'overview';
      return;
    }
    if (branch === 'executive' || branch === 'legislative' || branch === 'judicial') {
      this.view = branch;
      return;
    }
    this.view = 'invalid';
    void this.router.navigateByUrl('/office', { replaceUrl: true });
  }

  private matches(person: OfficeHolder): boolean {
    if (this.partyFilter !== 'all' && this.partyOf(person) !== this.partyFilter) {
      return false;
    }
    if (this.stateFilter !== 'all' && (person.state?.trim() || 'State not listed') !== this.stateFilter) {
      return false;
    }
    return true;
  }

  private partyOf(person: OfficeHolder): string {
    return person.party?.trim() || 'Not listed';
  }

  private choices(values: string[]): OfficeSelectOption[] {
    return [{ value: 'all', label: 'All' }, ...values.map((value) => ({ value, label: value }))];
  }

  private forced(state: string): boolean {
    return this.stateFilter !== 'all' && this.stateFilter === state;
  }

  private stateKey(chamberId: string, state: string): string {
    return `${chamberId}:${state}`;
  }

  private armClose(key: string): void {
    this.clearClose(key);
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      this.shownStates.delete(key);
      return;
    }
    this.closeTimers.set(key, window.setTimeout(() => {
      if (!this.openStates.has(key)) {
        this.shownStates.delete(key);
      }
      this.closeTimers.delete(key);
    }, 420));
  }

  private clearClose(key: string): void {
    const timer = this.closeTimers.get(key);
    if (timer !== undefined) {
      window.clearTimeout(timer);
      this.closeTimers.delete(key);
    }
  }

  private partyCounts(people: OfficeHolder[]): { party: string; count: number }[] {
    const totals = new Map<string, number>();
    for (const person of people) {
      const party = this.partyOf(person);
      totals.set(party, (totals.get(party) ?? 0) + 1);
    }
    return [...totals.entries()]
      .map(([party, count]) => ({ party, count }))
      .sort((a, b) => b.count - a.count || a.party.localeCompare(b.party));
  }

  private partyOrder(party: string): number {
    if (party === 'Democratic') {
      return 0;
    }
    if (party === 'Independent') {
      return 1;
    }
    if (party === 'Republican') {
      return 2;
    }
    return party === 'Not listed' ? 4 : 3;
  }

  private compare(a: OfficeHolder, b: OfficeHolder, bodies: string[]): number {
    const body = bodies.indexOf(a.body) - bodies.indexOf(b.body);
    if (body !== 0) {
      return body;
    }
    if (a.body === 'CABINET' && b.body === 'CABINET') {
      const office = a.office.localeCompare(b.office);
      if (office !== 0) {
        return office;
      }
    }
    const chief = Number(b.office === 'Chief Justice') - Number(a.office === 'Chief Justice');
    if (chief !== 0) {
      return chief;
    }
    const state = (a.state ?? '').localeCompare(b.state ?? '');
    if (state !== 0) {
      return state;
    }
    const district = this.districtRank(a.district) - this.districtRank(b.district);
    if (district !== 0) {
      return district;
    }
    return a.name.localeCompare(b.name);
  }

  private districtRank(district: string | null): number {
    if (!district || district === 'At large') {
      return 0;
    }
    const value = Number(district);
    return Number.isFinite(value) ? value : 0;
  }
}
