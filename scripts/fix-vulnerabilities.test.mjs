import assert from 'node:assert/strict'
import fs from 'node:fs'
import test from 'node:test'

import {
  chooseTarget,
  majorCandidates,
  ngSteps,
  parseAlerts,
  planActions,
  readMavenVersion,
  readNpmLockVersion,
  readNpmLockVersions,
  replaceMavenVersion,
  rewriteNpmSpec
} from './fix-vulnerabilities.mjs'

const fixture = fs.readFileSync(new URL('./fixtures/vulnerability-paste.txt', import.meta.url), 'utf8')

test('parse a cross-spawn Dependabot paste', () => {
  const alerts = parseAlerts([
    'cross-spawn: Command injection on Windows when spawning batch files #95',
    'Critical',
    'Development',
    'Transitive',
    'Opened 1 minute ago',
    '· Detected in cross-spawn (npm)',
    '· frontend/package-lock.json'
  ].join('\n'))
  assert.equal(alerts.length, 1)
  assert.equal(alerts[0].number, 95)
  assert.equal(alerts[0].name, 'cross-spawn')
  assert.equal(alerts[0].relationship, 'transitive')
  assert.equal(alerts[0].manifest, 'frontend/package-lock.json')
})

test('parse a hyphen bullet the same way as the GitHub middle dot', () => {
  const alerts = parseAlerts([
    'tar path traversal #12',
    'High',
    'Transitive',
    '- Detected in tar (npm)',
    '- frontend/package-lock.json'
  ].join('\n'))
  assert.equal(alerts.length, 1)
  assert.equal(alerts[0].name, 'tar')
  assert.equal(alerts[0].manifest, 'frontend/package-lock.json')
})

test('parse a GitHub dependency-alert paste', () => {
  const alerts = parseAlerts(fixture)
  assert.equal(alerts.length, 7)
  assert.deepEqual(alerts[0], {
    title: 'piscina: Prototype-pollution gadget in ThreadPool.options allows RCE via execArgv / loadBalancer / env',
    number: 70,
    severity: 'Critical',
    relationship: 'transitive',
    name: 'piscina',
    ecosystem: 'npm',
    manifest: 'frontend/package-lock.json'
  })
  assert.equal(alerts[1].number, 46)
  assert.equal(alerts[1].name, 'piscina')
  assert.equal(alerts[2].name, '@angular/common')
  assert.equal(alerts[2].relationship, 'direct')
  assert.equal(alerts[3].name, '@angular/core')
  assert.equal(alerts[4].manifest, 'scripts/control/package-lock.json')
  assert.equal(alerts[5].ecosystem, 'Maven')
  assert.equal(alerts[5].name, 'org.jsoup:jsoup')
  assert.equal(alerts[5].relationship, null)
  assert.equal(alerts[6].name, 'com.google.guava:guava')
  assert.equal(alerts[6].manifest, 'backend/pom.xml')
})

test('choose the highest clean release on the installed major', async () => {
  const target = await chooseTarget({
    installed: '4.6.1',
    releases: ['4.6.1', '4.9.0', '4.9.4', '4.10.0-rc.1', '5.3.2'],
    isClean: (version) => version !== '4.6.1'
  })
  assert.equal(target, '4.9.4')
})

test('step to the next major when the highest release on this major is still vulnerable', async () => {
  const target = await chooseTarget({
    installed: '6.2.1',
    releases: ['6.2.1', '6.5.0', '6.9.0', '7.5.21', '7.5.24', '8.0.2'],
    isClean: (version) => version === '6.5.0' || version.startsWith('7.') || version.startsWith('8.')
  })
  assert.equal(target, '7.5.24')
})

test('Angular floor skips majors below 21 and does not pull 22 back', async () => {
  const from18 = await chooseTarget({
    installed: '18.2.14',
    releases: ['18.2.14', '20.3.35', '21.2.26', '21.3.0-rc.0', '22.3.0'],
    floorMajor: 21,
    isClean: (version) => version !== '18.2.14'
  })
  assert.equal(from18, '21.2.26')

  const from22 = await chooseTarget({
    installed: '22.1.0',
    releases: ['21.2.26', '22.1.0', '22.3.0'],
    floorMajor: 21,
    isClean: () => true
  })
  assert.equal(from22, '22.3.0')
})

test('keep the Guava -jre suffix and ignore prereleases', () => {
  const candidates = majorCandidates('33.3.1-jre', [
    '33.4.8-android',
    '33.4.8-jre',
    '33.7.2',
    '33.7.2-jre',
    '33.8.0-jre-rc.1',
    '34.0.0-jre'
  ])
  assert.deepEqual(candidates.map((candidate) => candidate.version), ['33.7.2-jre', '34.0.0-jre'])
})

test('no clean release stays open', async () => {
  const target = await chooseTarget({
    installed: '1.0.0',
    releases: ['1.0.0', '1.1.0-rc.1'],
    isClean: () => false
  })
  assert.equal(target, null)
})

test('plan a paste without reading or writing manifests', async () => {
  const installed = {
    piscina: '4.6.1',
    '@angular/common': '18.2.14',
    '@angular/core': '18.2.14',
    playwright: '1.49.1',
    'org.jsoup:jsoup': '1.18.1',
    'com.google.guava:guava': '33.3.1-jre'
  }
  const releases = {
    piscina: ['4.6.1', '4.9.4', '5.3.2'],
    '@angular/common': ['18.2.14', '20.3.35', '21.2.26', '22.3.0'],
    '@angular/core': ['18.2.14', '20.3.35', '21.2.26', '22.3.0'],
    playwright: ['1.49.1', '1.55.1', '1.65.1', '2.0.0'],
    'org.jsoup:jsoup': ['1.18.1', '1.21.1', '1.24.1'],
    'com.google.guava:guava': ['33.3.1-jre', '33.4.8-android', '33.7.2-jre']
  }
  const dirty = new Set(['4.6.1', '18.2.14', '20.3.35', '1.49.1', '1.18.1', '1.21.1', '33.3.1-jre'])
  const direct = new Map([
    ['frontend/package-lock.json', new Set(['@angular/common', '@angular/core'])],
    ['scripts/control/package-lock.json', new Set(['playwright'])],
    ['backend/pom.xml', new Set(['org.jsoup:jsoup', 'com.google.guava:guava'])]
  ])
  const actions = await planActions(parseAlerts(fixture), {
    angularFloor: 21,
    installed: (alert) => installed[alert.name],
    releases: (alert) => releases[alert.name],
    isClean: (_alert, version) => !dirty.has(version),
    directNames: (manifest) => direct.get(manifest) ?? new Set()
  })

  const byName = Object.fromEntries(actions.map((action) => [action.name, action]))
  assert.equal(actions.length, 6)
  assert.deepEqual(byName.piscina.numbers, [70, 46])
  assert.equal(byName.piscina.action, 'override')
  assert.equal(byName.piscina.target, '4.9.4')
  assert.equal(byName['@angular/common'].action, 'ng-update')
  assert.equal(byName['@angular/common'].target, '21.2.26')
  assert.deepEqual(byName['@angular/common'].steps, ['19', '20', '21.2.26'])
  assert.deepEqual(byName['@angular/core'].steps, ['19', '20', '21.2.26'])
  assert.equal(byName.playwright.action, 'direct')
  assert.equal(byName.playwright.target, '1.65.1')
  assert.equal(byName['org.jsoup:jsoup'].relationship, 'direct')
  assert.equal(byName['org.jsoup:jsoup'].action, 'pom')
  assert.equal(byName['org.jsoup:jsoup'].target, '1.24.1')
  assert.equal(byName['com.google.guava:guava'].target, '33.7.2-jre')
})

test('a clean install stays put, and Angular below the floor still moves', async () => {
  const alerts = parseAlerts([
    'Already clean #1',
    'Transitive',
    'Detected in piscina (npm)',
    'frontend/package-lock.json',
    'Old Angular #2',
    'Direct',
    'Detected in @angular/core (npm)',
    'frontend/package-lock.json'
  ].join('\n'))
  const actions = await planActions(alerts, {
    angularFloor: 21,
    installed: (alert) => (alert.name === 'piscina' ? '4.9.4' : '18.2.14'),
    releases: (alert) => (alert.name === 'piscina' ? ['4.9.4', '4.9.9', '5.3.2'] : ['18.2.14', '21.2.26']),
    isClean: () => true,
    directNames: () => new Set(['@angular/core'])
  })
  const byName = Object.fromEntries(actions.map((action) => [action.name, action]))
  assert.equal(byName.piscina.action, 'none')
  assert.equal(byName.piscina.target, '4.9.4')
  assert.equal(byName['@angular/core'].action, 'ng-update')
  assert.equal(byName['@angular/core'].target, '21.2.26')
})

test('a clean hoisted copy does not hide a vulnerable nested copy', async () => {
  const alerts = parseAlerts([
    'minimatch amplification #80',
    'Transitive',
    'Detected in minimatch (npm)',
    'frontend/package-lock.json'
  ].join('\n'))
  const actions = await planActions(alerts, {
    angularFloor: 21,
    installed: () => ['3.1.5', '9.0.9', '10.2.6', '11.0.9'],
    releases: () => ['3.1.5', '9.0.9', '10.2.6', '11.0.9'],
    isClean: (_alert, version) => version === '3.1.5' || version === '11.0.9',
    directNames: () => new Set()
  })
  assert.equal(actions[0].action, 'override')
  assert.equal(actions[0].target, '11.0.9')
})

test('ng update steps one major at a time and a same-major bump is one step', () => {
  assert.deepEqual(ngSteps('18.2.14', '21.2.26'), ['19', '20', '21.2.26'])
  assert.deepEqual(ngSteps('21.2.1', '21.2.26'), ['21.2.26'])
})

test('read lock and pom versions from text', () => {
  const lock = JSON.stringify({
    packages: {
      'node_modules/tar': { version: '6.2.1' },
      'node_modules/@angular/core': { version: '18.2.14' }
    }
  })
  assert.equal(readNpmLockVersion(lock, 'tar'), '6.2.1')
  assert.equal(readNpmLockVersion(lock, '@angular/core'), '18.2.14')
  const nested = JSON.stringify({
    packages: {
      'node_modules/minimatch': { version: '3.1.5' },
      'node_modules/karma/node_modules/tmp': { version: '0.2.7' },
      'node_modules/cacache/node_modules/minimatch': { version: '10.2.6' }
    }
  })
  assert.deepEqual(readNpmLockVersions(nested, 'minimatch').sort(), ['10.2.6', '3.1.5'])
  assert.deepEqual(readNpmLockVersions(nested, 'tmp'), ['0.2.7'])

  const pom = `
    <parent><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-parent</artifactId><version>3.3.5</version></parent>
    <dependencies>
      <dependency><groupId>org.jsoup</groupId><artifactId>jsoup</artifactId><version>1.18.1</version></dependency>
    </dependencies>`
  assert.equal(readMavenVersion(pom, 'org.jsoup:jsoup'), '1.18.1')
  const next = replaceMavenVersion(pom, 'org.jsoup:jsoup', '1.24.1')
  assert.match(next, /<version>1.24.1<\/version>/)
  assert.match(next, /<version>3.3.5<\/version>/)
  assert.equal(readMavenVersion(next, 'org.jsoup:jsoup'), '1.24.1')
})

test('preserve npm pin style', () => {
  assert.equal(rewriteNpmSpec('^18.2.0', '21.2.26'), '^21.2.26')
  assert.equal(rewriteNpmSpec('~7.8.0', '7.8.2'), '~7.8.2')
  assert.equal(rewriteNpmSpec('1.49.1', '1.65.1'), '1.65.1')
})

test('major candidates ignore versions below the floor', () => {
  assert.deepEqual(
    majorCandidates('18.2.14', ['18.2.14', '20.3.35', '21.2.26'], 21).map((candidate) => candidate.version),
    ['21.2.26']
  )
})
