import { OfficeHolder } from '../../models';
import { summarizeChambers } from './office-chambers';

describe('summarizeChambers', () => {
  it('does not turn one senator into a majority or vacant seats', () => {
    const senate = summarizeChambers([
      person('SENATE', 'Senator', 'Democratic'),
    ])[0];
    expect(senate.complete).toBeFalse();
    expect(senate.vacant).toBe(0);
    expect(senate.majorityParty).toBeNull();
    expect(senate.seatedVoting).toBe(1);
  });

  it('counts a full senate from the people, with delegates off the House arc', () => {
    const holders: OfficeHolder[] = [];
    for (let i = 0; i < 53; i++) {
      holders.push(person('SENATE', 'Senator', 'Republican', `s${i}`));
    }
    for (let i = 0; i < 45; i++) {
      holders.push(person('SENATE', 'Senator', 'Democratic', `d${i}`));
    }
    holders.push(person('SENATE', 'Senator', 'Independent', 'i1'));
    holders.push(person('SENATE', 'Senator', 'Independent', 'i2'));
    for (let i = 0; i < 220; i++) {
      holders.push(person('HOUSE', 'Representative', 'Republican', `hr${i}`));
    }
    for (let i = 0; i < 215; i++) {
      holders.push(person('HOUSE', 'Representative', 'Democratic', `hd${i}`));
    }
    holders.push(person('HOUSE', 'Delegate', 'Democratic', 'del'));
    const [senate, house] = summarizeChambers(holders);
    expect(senate.complete).toBeTrue();
    expect(senate.vacant).toBe(0);
    expect(senate.majorityParty).toBe('Republican');
    expect(senate.parties.map((party) => party.party)).toEqual(['Democratic', 'Independent', 'Republican']);
    expect(house.seatedVoting).toBe(435);
    expect(house.nonVoting).toBe(1);
    expect(house.majorityParty).toBe('Republican');
    expect(house.parties.map((party) => party.count)).toEqual([215, 220]);
  });
});

function person(body: string, office: string, party: string, id = '1'): OfficeHolder {
  return { id, body, office, name: id, party, state: 'Ohio', district: null, since: null, imageUrl: null };
}
