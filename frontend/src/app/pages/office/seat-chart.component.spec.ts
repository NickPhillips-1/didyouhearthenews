import { ComponentFixture, TestBed } from '@angular/core/testing';
import { OfficeChamber, OfficeHolder } from '../../models';
import { SeatChartComponent } from './seat-chart.component';

describe('SeatChartComponent', () => {
  function setup(chamber: OfficeChamber, people: OfficeHolder[] = []): ComponentFixture<SeatChartComponent> {
    TestBed.configureTestingModule({ imports: [SeatChartComponent] });
    const fixture = TestBed.createComponent(SeatChartComponent);
    fixture.componentInstance.chamber = chamber;
    fixture.componentInstance.people = people;
    fixture.detectChanges();
    return fixture;
  }

  function person(partial: Partial<OfficeHolder> & Pick<OfficeHolder, 'id' | 'name' | 'party'>): OfficeHolder {
    return {
      body: 'SENATE',
      office: 'Senator',
      state: 'New York',
      district: null,
      since: '2015',
      imageUrl: null,
      ...partial,
    };
  }

  it('draws a complete senate with vacancies between the parties', () => {
    const root = setup({
      body: 'SENATE',
      votingSeats: 100,
      seatedVoting: 98,
      vacant: 2,
      nonVoting: 0,
      complete: true,
      majorityParty: 'Republican',
      majorityThreshold: 51,
      parties: [
        { party: 'Democratic', count: 45 },
        { party: 'Independent', count: 2 },
        { party: 'Republican', count: 51 },
      ],
      nonVotingParties: [],
    }).nativeElement as HTMLElement;
    const classes = [...root.querySelectorAll('.seat')].map((circle) => circle.getAttribute('class') ?? '');
    expect(classes.length).toBe(100);
    expect(classes[0]).toContain('democratic');
    expect(classes[classes.length - 1]).toContain('republican');
    expect(classes.filter((name) => name.includes('vacant')).length).toBe(2);
    expect(classes.findIndex((name) => name.includes('vacant'))).toBe(47);
    expect(root.textContent).toContain('Republicans have a majority: 51 of 100 seats.');
    expect(root.textContent).toContain('2 seats are not on the current roster.');
    expect(root.textContent).toContain('45 Democrats');
    expect(root.textContent).toContain('2 Independents');
    expect(root.textContent).not.toContain('control');
    expect(root.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
    expect(root.querySelector('.seat.democratic')?.getAttribute('style')).toBeNull();
  });

  it('does not draw empty seats for a partial roster', () => {
    const root = setup({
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
    }).nativeElement as HTMLElement;
    expect(root.querySelector('svg')).toBeNull();
    expect(root.textContent).toContain('1 senator is on this roster.');
    expect(root.textContent).not.toContain('not on the current roster');
    expect(root.textContent).not.toContain('majority');
    expect(root.textContent).not.toContain('control');
  });

  it('says when no party reaches the threshold', () => {
    const root = setup({
      body: 'SENATE',
      votingSeats: 100,
      seatedVoting: 100,
      vacant: 0,
      nonVoting: 0,
      complete: true,
      majorityParty: null,
      majorityThreshold: 51,
      parties: [
        { party: 'Democratic', count: 50 },
        { party: 'Republican', count: 50 },
      ],
      nonVotingParties: [],
    }).nativeElement as HTMLElement;
    expect(root.querySelectorAll('.seat').length).toBe(100);
    expect(root.textContent).toContain('No party has a majority. 51 of 100 seats.');
    expect(root.textContent).not.toContain('control');
  });

  it('draws every House voting seat', () => {
    const root = setup({
      body: 'HOUSE',
      votingSeats: 435,
      seatedVoting: 435,
      vacant: 0,
      nonVoting: 6,
      complete: true,
      majorityParty: 'Republican',
      majorityThreshold: 218,
      parties: [
        { party: 'Democratic', count: 217 },
        { party: 'Republican', count: 218 },
      ],
      nonVotingParties: [],
    }).nativeElement as HTMLElement;
    const circles = [...root.querySelectorAll('.seat')];
    expect(circles.length).toBe(435);
    expect(circles[0].getAttribute('class')).toContain('democratic');
    expect(circles[circles.length - 1].getAttribute('class')).toContain('republican');
    expect(root.textContent).toContain('Republicans have a majority: 218 of 435 seats.');
    expect(root.textContent).toContain('House seats');
  });

  it('draws only the seats the party filter keeps', () => {
    const people = [
      person({ id: 'ny', name: 'Ada Blue', party: 'Democratic', state: 'New York' }),
      person({ id: 'al', name: 'Cal Red', party: 'Republican', state: 'Alabama' }),
      person({ id: 'tx', name: 'Dee Red', party: 'Republican', state: 'Texas' }),
      person({ id: 'fl', name: 'Eve Red', party: 'Republican', state: 'Florida' }),
    ];
    const fixture = setup(
      {
        body: 'SENATE',
        votingSeats: 4,
        seatedVoting: 4,
        vacant: 0,
        nonVoting: 0,
        complete: true,
        majorityParty: 'Republican',
        majorityThreshold: 3,
        parties: [
          { party: 'Democratic', count: 1 },
          { party: 'Republican', count: 3 },
        ],
        nonVotingParties: [],
      },
      people,
    );
    fixture.componentInstance.matched = people.filter((member) => member.party === 'Democratic');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const classes = [...root.querySelectorAll('.seat')].map((circle) => circle.getAttribute('class') ?? '');
    expect(classes).toEqual(['seat democratic']);
    expect(root.querySelector('.chart-total')?.textContent?.trim()).toBe('1');
    expect(root.querySelector('.chart-caption')?.textContent).toContain('of 4 Senate seats');
    expect(root.querySelector('.majority')).toBeNull();
    expect(root.textContent).toContain('1 Democrat');
    expect(root.textContent).not.toContain('Republicans');
  });

  it('does not call an empty filter a missing roster', () => {
    const fixture = setup({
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
    });
    fixture.componentInstance.matched = [];
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.partial')).toBeNull();
    expect(root.textContent ?? '').not.toContain('on this roster');
  });

  it('names the person on hover and keeps vacancies unlabeled', () => {
    const fixture = setup(
      {
        body: 'SENATE',
        votingSeats: 4,
        seatedVoting: 3,
        vacant: 1,
        nonVoting: 0,
        complete: true,
        majorityParty: null,
        majorityThreshold: 3,
        parties: [
          { party: 'Democratic', count: 2 },
          { party: 'Republican', count: 1 },
        ],
        nonVotingParties: [],
      },
      [
        person({ id: 'ny', name: 'Amy Later', party: 'Democratic', state: 'New York' }),
        person({ id: 'ca', name: 'Bea Earlier', party: 'Democratic', state: 'California', imageUrl: 'https://example.test/bea.jpg' }),
        person({ id: 'al', name: 'Zoe Right', party: 'Republican', state: 'Alabama' }),
      ],
    );
    const root = fixture.nativeElement as HTMLElement;
    const spots = [...root.querySelectorAll('.seat-spot')];
    expect(spots.length).toBe(4);
    spots[0].dispatchEvent(new MouseEvent('mouseenter', { bubbles: true }));
    fixture.detectChanges();
    expect(root.querySelector('.tip-name')?.textContent).toContain('Bea Earlier');
    expect(root.querySelector('.tip-photo')?.getAttribute('src')).toBe('https://example.test/bea.jpg');
    expect(root.querySelector('.tip-meta')?.textContent).toContain('Democratic');
    expect(root.querySelector('.tip-meta')?.textContent).toContain('California');
    spots[2].dispatchEvent(new MouseEvent('mouseenter', { bubbles: true }));
    fixture.detectChanges();
    expect(root.querySelector('.tip-name')?.textContent).toContain('Not on this roster');
    expect(root.querySelector('.tip-photo')).toBeNull();
    spots[3].dispatchEvent(new MouseEvent('mouseenter', { bubbles: true }));
    fixture.detectChanges();
    expect(root.querySelector('.tip-name')?.textContent).toContain('Zoe Right');
    expect(root.querySelector('.tip-photo')?.textContent).toContain('ZR');
    spots[3].dispatchEvent(new MouseEvent('mouseleave', { bubbles: true }));
    fixture.detectChanges();
    expect(root.querySelector('.tip')).toBeNull();
  });
});
