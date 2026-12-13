export function partyName(party: string, count: number): string {
  const names: Record<string, [string, string]> = {
    Republican: ['Republican', 'Republicans'],
    Democratic: ['Democrat', 'Democrats'],
    Independent: ['Independent', 'Independents'],
  };
  const pair = names[party];
  if (!pair) {
    return party === 'Not listed' ? 'not listed' : party;
  }
  return count === 1 ? pair[0] : pair[1];
}

export function partyTone(party: string): 'democratic' | 'republican' | 'independent' | 'other' {
  if (party === 'Democratic') {
    return 'democratic';
  }
  if (party === 'Republican') {
    return 'republican';
  }
  if (party === 'Independent') {
    return 'independent';
  }
  return 'other';
}
