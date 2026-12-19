import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of, throwError } from 'rxjs';
import { OfficeHolder, OfficeRoster } from '../../models';
import { StoryApiService } from '../../story-api.service';
import { OfficeComponent } from './office.component';

const routes = [
  { path: 'office', component: OfficeComponent },
  { path: 'office/:branch', component: OfficeComponent },
];

describe('OfficeComponent empty', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [OfficeComponent],
      providers: [
        provideRouter(routes),
        {
          provide: StoryApiService,
          useValue: { office: () => of({ syncedAt: null, holders: [], chambers: [] }) },
        },
      ],
    });
  });

  it('says the roster has not been loaded', async () => {
    const root = await open('/office');
    const status = root.querySelector('[role="status"]');
    expect(status?.textContent?.trim()).toBe('The roster has not been loaded yet.');
    expect(root.textContent).not.toContain('Cabinet');
  });
});

describe('OfficeComponent roster', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [OfficeComponent],
      providers: [
        provideRouter(routes),
        { provide: StoryApiService, useValue: { office: () => of(roster()) } },
      ],
    });
  });

  it('shows three equal branches and no chain of command', async () => {
    const root = await open('/office');
    const page = root.textContent ?? '';
    expect(page).toContain('Who serves');
    expect(page).toContain('Last updated');
    expect(page).toContain('Neither chamber reports to the President.');
    expect(page).toContain('Other federal courts are not on this roster.');
    expect(root.querySelector('.stem')).toBeNull();
    expect(root.querySelector('.org')).toBeNull();
    expect(root.querySelector('.share-bar')).toBeNull();
    expect(page).not.toContain('Democrats control');
    expect(page).not.toContain('Republicans control');
    expect(page).not.toContain('Charles E. Schumer');
    expect(hrefs(root)).toEqual(jasmine.arrayContaining([
      '/office/executive',
      '/office/legislative',
      '/office/judicial',
    ]));
  });

  it('lists the executive in compact rows', async () => {
    const root = await open('/office/executive');
    const page = root.textContent ?? '';
    const html = root.innerHTML;
    expect(page).toContain('Donald J. Trump');
    expect(page).toContain('Vice President');
    expect(page).toContain('JD Vance');
    expect(page).toContain('Cabinet');
    expect(page).toContain('Marco Rubio');
    expect(html.indexOf('https://example.com/trump.jpg')).toBeLessThan(html.indexOf('Donald J. Trump'));
    expect(root.querySelector('.seat-president')).toBeNull();
  });

  it('lists the court without a party', async () => {
    const root = await open('/office/judicial');
    const page = root.textContent ?? '';
    expect(page).toContain('Supreme Court');
    expect(page).toContain('John G. Roberts, Jr.');
    expect(page).toContain('1 chief justice');
    expect(page).toContain('Other federal courts are not on this roster.');
    expect(root.querySelector('#supreme-court')?.closest('section')?.textContent).not.toContain('Democratic');
    expect(root.querySelector('.share-bar')).toBeNull();
  });

  it('keeps a partial congress closed and does not claim a majority', async () => {
    const root = await open('/office/legislative');
    const page = root.textContent ?? '';
    expect(page).toContain('1 senator is on this roster.');
    expect(page).toContain('1 representative is on this roster.');
    expect(page).not.toContain('Caucus is not on this roster.');
    expect(page).toContain('New York');
    expect(page).toContain('Louisiana');
    expect(page).toContain('1 Democrat');
    expect(page).toContain('1 Republican');
    expect(page).not.toContain('Charles E. Schumer');
    expect(page).not.toContain('Mike Johnson');
    expect(page).not.toContain('Democrats control');
    expect(page).not.toContain('Republicans control');
    expect(page).not.toContain('seats are not on the current roster');
    expect(page).not.toContain('No one matches.');
    expect(root.querySelector('app-seat-chart svg')).toBeNull();
    expect(root.querySelector('input')).toBeNull();

    const newYork = button(root, 'New York');
    newYork.click();
    detect();
    expect(root.textContent).toContain('Charles E. Schumer');
    expect(root.textContent).not.toContain('Mike Johnson');
  });

  it('filters by party, state, and chamber', async () => {
    const root = await open('/office/legislative');
    chooseFilter(root, 'Party', 'Republican');
    expect(stateNames(root)).toEqual(['Louisiana']);
    expect(root.textContent).not.toContain('Mike Johnson');

    chooseFilter(root, 'Party', 'All');
    chooseFilter(root, 'State', 'New York');
    expect(stateNames(root)).toEqual(['New York']);
    expect(root.textContent).toContain('Charles E. Schumer');

    chooseFilter(root, 'State', 'All');
    chooseFilter(root, 'Chamber', 'House');
    expect(root.querySelector('#senate')).toBeNull();
    expect(root.querySelector('#house')).not.toBeNull();
    expect(stateNames(root)).toEqual(['Louisiana']);
  });

  it('filters the seat chart with the party and state dropdowns', async () => {
    TestBed.resetTestingModule();
    const data = roster();
    data.holders = [
      holder('s1', 'SENATE', 'Senator', 'Ada Blue', 'Democratic', 'New York', null),
      holder('s2', 'SENATE', 'Senator', 'Bea Blue', 'Democratic', 'New York', null),
      holder('s3', 'SENATE', 'Senator', 'Cal Red', 'Republican', 'Alabama', null),
      holder('s4', 'SENATE', 'Senator', 'Dee Red', 'Republican', 'Alabama', null),
      holder('h1', 'HOUSE', 'Representative', 'Eve Red', 'Republican', 'Alabama', '1'),
    ];
    data.chambers = [
      {
        body: 'SENATE',
        votingSeats: 4,
        seatedVoting: 4,
        vacant: 0,
        nonVoting: 0,
        complete: true,
        majorityParty: null,
        majorityThreshold: 3,
        parties: [
          { party: 'Democratic', count: 2 },
          { party: 'Republican', count: 2 },
        ],
        nonVotingParties: [],
      },
      {
        body: 'HOUSE',
        votingSeats: 3,
        seatedVoting: 1,
        vacant: 0,
        nonVoting: 0,
        complete: false,
        majorityParty: null,
        majorityThreshold: 2,
        parties: [{ party: 'Republican', count: 1 }],
        nonVotingParties: [],
      },
    ];
    TestBed.configureTestingModule({
      imports: [OfficeComponent],
      providers: [
        provideRouter(routes),
        { provide: StoryApiService, useValue: { office: () => of(data) } },
      ],
    });
    const root = await open('/office/legislative');
    const senate = () => root.querySelector('#senate')?.closest('section') as HTMLElement;
    expect(senate().querySelectorAll('.seat').length).toBe(4);
    expect(senate().querySelector('.chart-total')?.textContent?.trim()).toBe('4');
    expect(senate().textContent).toContain('No party has a majority. 3 of 4 seats.');

    chooseFilter(root, 'Party', 'Republican');
    expect(senate().querySelector('.chart-total')?.textContent?.trim()).toBe('2');
    expect(senate().querySelector('.chart-caption')?.textContent).toContain('of 4 Senate seats');
    expect(senate().querySelectorAll('.seat').length).toBe(2);
    expect(senate().querySelectorAll('.seat.republican').length).toBe(2);
    expect(senate().querySelector('.majority')).toBeNull();
    expect(senate().textContent).toContain('2 Republicans');
    expect(senate().textContent).not.toContain('Democrat');
    expect(root.querySelector('#house')).not.toBeNull();

    chooseFilter(root, 'Party', 'All');
    chooseFilter(root, 'State', 'Alabama');
    expect(senate().querySelector('.chart-total')?.textContent?.trim()).toBe('2');
    expect(senate().querySelectorAll('.seat').length).toBe(2);
    expect(senate().querySelectorAll('.seat.republican').length).toBe(2);
    expect(root.textContent).toContain('Eve Red');

    chooseFilter(root, 'State', 'New York');
    expect(senate().querySelectorAll('.seat.democratic').length).toBe(2);
    expect(senate().querySelector('.chart-total')?.textContent?.trim()).toBe('2');
    expect(root.querySelector('#house')).toBeNull();

    chooseFilter(root, 'State', 'All');
    expect(senate().querySelector('.chart-total')?.textContent?.trim()).toBe('4');
    expect(senate().querySelectorAll('.seat').length).toBe(4);
    expect(senate().querySelector('.majority')).not.toBeNull();
  });

  it('lists congress when the roster has no chamber summary', async () => {
    TestBed.resetTestingModule();
    const data = roster();
    delete (data as { chambers?: unknown }).chambers;
    TestBed.configureTestingModule({
      imports: [OfficeComponent],
      providers: [
        provideRouter(routes),
        { provide: StoryApiService, useValue: { office: () => of(data) } },
      ],
    });
    const root = await open('/office/legislative');
    expect(root.textContent).toContain('Senate');
    expect(root.textContent).toContain('House');
    expect(root.textContent).toContain('New York');
    expect(root.textContent).toContain('Louisiana');
    expect(root.textContent).not.toContain('No one matches.');
  });

  it('names delegates apart from voting seats', async () => {
    TestBed.resetTestingModule();
    const withDelegate = roster();
    withDelegate.holders.push(holder(
      'D000001',
      'HOUSE',
      'Delegate',
      'Eleanor Holmes Norton',
      'Democratic',
      'District of Columbia',
      null
    ));
    TestBed.configureTestingModule({
      imports: [OfficeComponent],
      providers: [
        provideRouter(routes),
        { provide: StoryApiService, useValue: { office: () => of(withDelegate) } },
      ],
    });
    const root = await open('/office/legislative');
    expect(root.textContent).toContain('1 delegate also serves and does not vote on the floor.');
    expect(root.textContent).not.toContain('Eleanor Holmes Norton');
  });
});

describe('OfficeComponent error', () => {
  it('says the roster could not be loaded', async () => {
    TestBed.configureTestingModule({
      imports: [OfficeComponent],
      providers: [
        provideRouter(routes),
        {
          provide: StoryApiService,
          useValue: { office: () => throwError(() => new Error('down')) },
        },
      ],
    });
    const root = await open('/office');
    expect(root.textContent).toContain('Could not load the roster.');
  });
});

let detect = (): void => undefined;

function chooseFilter(root: HTMLElement, caption: string, label: string): void {
  const field = [...root.querySelectorAll('.filter')].find(
    (item) => item.querySelector('.filter-label')?.textContent?.trim() === caption,
  ) as HTMLElement;
  field.querySelector('button')?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
  detect();
  const option = [...field.querySelectorAll('[role="option"]')].find(
    (item) => item.querySelector('span')?.textContent?.trim() === label,
  ) as HTMLElement;
  option.click();
  detect();
}

async function open(path: string): Promise<HTMLElement> {
  const harness = await RouterTestingHarness.create(path);
  detect = () => harness.detectChanges();
  return harness.routeNativeElement as HTMLElement;
}

function stateNames(root: HTMLElement): string[] {
  return [...root.querySelectorAll('.state-name')].map((el) => el.textContent?.trim() ?? '');
}

function button(root: HTMLElement, name: string): HTMLButtonElement {
  const found = [...root.querySelectorAll('.state-toggle')].find((el) => el.textContent?.includes(name));
  if (!found) {
    throw new Error(name);
  }
  return found as HTMLButtonElement;
}

function hrefs(root: HTMLElement): string[] {
  return [...root.querySelectorAll('a')].map((link) => link.getAttribute('href') ?? '');
}

function roster(): OfficeRoster {
  return {
    syncedAt: '2026-12-12T15:00:00Z',
    holders: [
      holder('president', 'PRESIDENT', 'President', 'Donald J. Trump', null, null, null, 'https://example.com/trump.jpg'),
      holder('vice-president', 'VICE_PRESIDENT', 'Vice President', 'JD Vance', null, null, null),
      holder('cabinet/secretary-of-state', 'CABINET', 'Secretary of State', 'Marco Rubio', null, null, null),
      holder('court/john-g-roberts-jr', 'SUPREME_COURT', 'Chief Justice', 'John G. Roberts, Jr.', null, null, null),
      holder('S000148', 'SENATE', 'Senator', 'Charles E. Schumer', 'Democratic', 'New York', null),
      holder('J000299', 'HOUSE', 'Representative', 'Mike Johnson', 'Republican', 'Louisiana', '4'),
    ],
    chambers: [
      {
        body: 'SENATE',
        votingSeats: 100,
        seatedVoting: 1,
        vacant: 0,
        nonVoting: 0,
        complete: false,
        majorityParty: null,
        majorityThreshold: 51,
        parties: [{ party: 'Democratic', count: 1 }],
        nonVotingParties: [],
      },
      {
        body: 'HOUSE',
        votingSeats: 435,
        seatedVoting: 1,
        vacant: 0,
        nonVoting: 0,
        complete: false,
        majorityParty: null,
        majorityThreshold: 218,
        parties: [{ party: 'Republican', count: 1 }],
        nonVotingParties: [],
      },
    ],
  };
}

function holder(
  id: string,
  body: string,
  office: string,
  name: string,
  party: string | null,
  state: string | null,
  district: string | null,
  imageUrl: string | null = null
): OfficeHolder {
  return { id, body, office, name, party, state, district, since: null, imageUrl };
}
