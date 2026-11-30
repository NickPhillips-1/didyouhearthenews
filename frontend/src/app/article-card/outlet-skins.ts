/** Domains with a real outlet mark in public/logos. */
const LOGO_DOMAINS = new Set<string>([
  'abcnews.com',
  'abcnews.go.com',
  'apnews.com',
  'c-span.org',
  'cbsnews.com',
  'cnn.com',
  'dailywire.com',
  'dallasnews.com',
  'elpasotimes.com',
  'foxnews.com',
  'ksat.com',
  'msnbc.com',
  'nasa.gov',
  'nbcnews.com',
  'nbcdfw.com',
  'npr.org',
  'nypost.com',
  'nytimes.com',
  'pbs.org',
  'politico.com',
  'propublica.org',
  'publicsource.org',
  'realclearpolitics.com',
  'redstate.com',
  'reuters.com',
  'spotlightpa.org',
  'theconversation.com',
  'theguardian.com',
  'thehill.com',
  'usatoday.com',
  'vox.com',
  'washingtonexaminer.com',
  'washingtonpost.com',
  'wesanews.org',
  'wsj.com'
]);

/** Public path to the outlet's logo, or null when this domain has no mark on file. */
export function logoForDomain(domain: string): string | null {
  if (!LOGO_DOMAINS.has(domain)) {
    return null;
  }
  return `logos/${domain}.png`;
}
