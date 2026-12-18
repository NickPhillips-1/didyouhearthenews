/* Test-only checks for rendered Management pages. Never imported by product code. */
import { ENUM_LABELS } from '../shared/copy';

/** Every raw code the API can send: CONSTANT_CASE values of four letters or more, and snake_case values. */
const RAW_CODES: string[] = (() => {
  const codes = new Set<string>();
  for (const map of Object.values(ENUM_LABELS)) {
    for (const key of Object.keys(map)) {
      if (/^[A-Z][A-Z0-9_]{3,}$/.test(key) || /^[a-z0-9]+(?:_[a-z0-9]+)+$/.test(key)) {
        codes.add(key);
      }
    }
  }
  return [...codes];
})();

const BANNED: { pattern: RegExp; what: string }[] = [
  { pattern: /\bundefined\b/i, what: 'undefined' },
  { pattern: /\bnull\b/i, what: 'null' },
  { pattern: /\bNaN\b/, what: 'NaN' },
  { pattern: /Infinity/, what: 'Infinity' },
  { pattern: /\[object Object\]/, what: '[object Object]' },
  { pattern: /Http failure|Exception|Internal Server Error|java\./, what: 'an internal error message' },
];

/** Visible text plus the names a screen reader announces. */
export function readableText(root: HTMLElement): string {
  const parts = [root.textContent ?? ''];
  for (const element of Array.from(root.querySelectorAll('*'))) {
    for (const name of ['aria-label', 'title', 'placeholder', 'alt']) {
      const value = element.getAttribute(name);
      if (value) {
        parts.push(value);
      }
    }
  }
  return parts.join('\n');
}

export interface CleanTextOptions {
  /** On a fresh database every denominator is zero, so no percent may print at all. */
  noPercent?: boolean;
}

/** Fails when the page shows undefined, null, NaN, a raw code, or an internal error message. */
export function expectCleanText(root: HTMLElement, options: CleanTextOptions = {}): void {
  const text = readableText(root);
  for (const { pattern, what } of BANNED) {
    const match = pattern.exec(text);
    expect(match).withContext(`page shows ${what}: …${context(text, match?.index)}…`).toBeNull();
  }
  for (const code of RAW_CODES) {
    const match = new RegExp(`(^|[^A-Za-z0-9_-])${code}($|[^A-Za-z0-9_-])`).exec(text);
    expect(match).withContext(`page shows the raw code ${code}: …${context(text, match?.index)}…`).toBeNull();
  }
  if (options.noPercent) {
    const match = /\d\s?%/.exec(text);
    expect(match).withContext(`page shows a percent with no denominator: …${context(text, match?.index)}…`).toBeNull();
  }
}

function context(text: string, index: number | undefined): string {
  if (index == null) {
    return '';
  }
  return text.slice(Math.max(0, index - 40), index + 40).replace(/\s+/g, ' ');
}

/** The first button whose trimmed text or accessible name matches. */
export function buttonNamed(root: HTMLElement, name: string): HTMLButtonElement | null {
  for (const button of Array.from(root.querySelectorAll('button'))) {
    const text = (button.getAttribute('aria-label') ?? button.textContent ?? '').replace(/\s+/g, ' ').trim();
    if (text === name) {
      return button;
    }
  }
  return null;
}

/** The first link whose trimmed text matches. */
export function linkNamed(root: HTMLElement, name: string): HTMLAnchorElement | null {
  for (const link of Array.from(root.querySelectorAll('a'))) {
    const text = (link.getAttribute('aria-label') ?? link.textContent ?? '').replace(/\s+/g, ' ').trim();
    if (text === name) {
      return link;
    }
  }
  return null;
}

/** Whitespace-collapsed text of an element. */
export function textOf(element: Element | null | undefined): string {
  return (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
}
