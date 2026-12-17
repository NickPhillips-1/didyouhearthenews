import { OfficeChamber, OfficeHolder, OfficePartyCount } from '../../models';

const SENATE_SEATS = 100;
const HOUSE_SEATS = 435;
const SENATE_COMPLETE = 90;
const HOUSE_COMPLETE = 400;

/** Same rules as OfficeChambers. Used when the API roster has no chamber summary. */
export function summarizeChambers(holders: OfficeHolder[]): OfficeChamber[] {
  return [
    chamber('SENATE', SENATE_SEATS, SENATE_COMPLETE, voting(holders, 'SENATE'), []),
    chamber('HOUSE', HOUSE_SEATS, HOUSE_COMPLETE, voting(holders, 'HOUSE'), nonVoting(holders)),
  ];
}

function chamber(
  body: string,
  votingSeats: number,
  completeAt: number,
  seated: OfficeHolder[],
  others: OfficeHolder[]
): OfficeChamber {
  const seatedVoting = seated.length;
  const complete = seatedVoting >= completeAt && seatedVoting <= votingSeats;
  const threshold = Math.floor(votingSeats / 2) + 1;
  const parties = counts(seated);
  return {
    body,
    votingSeats,
    seatedVoting,
    vacant: complete ? votingSeats - seatedVoting : 0,
    nonVoting: others.length,
    complete,
    majorityParty: complete ? majority(parties, threshold) : null,
    majorityThreshold: threshold,
    parties,
    nonVotingParties: counts(others),
  };
}

function voting(holders: OfficeHolder[], body: string): OfficeHolder[] {
  return holders.filter((person) => {
    if (person.body !== body) {
      return false;
    }
    return body !== 'HOUSE' || person.office === 'Representative';
  });
}

function nonVoting(holders: OfficeHolder[]): OfficeHolder[] {
  return holders.filter((person) => person.body === 'HOUSE' && person.office !== 'Representative');
}

function majority(parties: OfficePartyCount[], threshold: number): string | null {
  let lead: string | null = null;
  for (const party of parties) {
    if (party.count < threshold) {
      continue;
    }
    if (lead) {
      return null;
    }
    lead = party.party;
  }
  return lead;
}

function counts(people: OfficeHolder[]): OfficePartyCount[] {
  const totals = new Map<string, number>();
  for (const person of people) {
    const party = person.party?.trim() || 'Not listed';
    totals.set(party, (totals.get(party) ?? 0) + 1);
  }
  return [...totals.entries()]
    .map(([party, count]) => ({ party, count }))
    .sort((a, b) => chartOrder(a.party) - chartOrder(b.party) || a.party.localeCompare(b.party));
}

function chartOrder(party: string): number {
  if (party === 'Democratic') {
    return 0;
  }
  if (party === 'Republican') {
    return 2;
  }
  return 1;
}
