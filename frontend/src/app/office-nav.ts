/** Government branch links used in the reader shell and on `/office`. */
export const OFFICE_BRANCH_LINKS = [
  { id: 'judicial', label: 'Judicial', path: '/office/judicial' },
  { id: 'executive', label: 'Executive', path: '/office/executive' },
  { id: 'legislative', label: 'Legislative', path: '/office/legislative' }
] as const;

export const OFFICE_RESOURCE_LINKS = [
  { label: 'Who serves', path: '/office' },
  ...OFFICE_BRANCH_LINKS.map(({ label, path }) => ({ label, path }))
] as const;