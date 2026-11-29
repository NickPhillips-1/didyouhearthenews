import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const SUFFIX = /-(jre|android)$/i

export function parseAlerts(text) {
  const alerts = []
  let current = null
  const flush = () => {
    if (current?.name && current.manifest) alerts.push(current)
    current = null
  }
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim()
    const title = line.match(/^(.+?)\s+#(\d+)$/)
    if (title) {
      flush()
      current = {
        title: title[1].trim(),
        number: Number(title[2]),
        severity: null,
        relationship: null,
        name: null,
        ecosystem: null,
        manifest: null
      }
      continue
    }
    if (!current) continue
    const cleaned = line.replace(/^[·•∙*\-–—]\s*/, '')
    if (/^(Critical|High|Moderate|Medium|Low)$/i.test(cleaned)) {
      current.severity = cleaned[0].toUpperCase() + cleaned.slice(1).toLowerCase()
      continue
    }
    if (/^(Direct|Transitive)$/i.test(cleaned)) {
      current.relationship = cleaned.toLowerCase()
      continue
    }
    const detected = cleaned.match(/^Detected in (.+?) \((npm|Maven)\)$/i)
    if (detected) {
      current.name = detected[1].trim()
      current.ecosystem = /^maven$/i.test(detected[2]) ? 'Maven' : 'npm'
      continue
    }
    const manifest = cleaned.match(/((?:[\w.-]+\/)*package-lock\.json|(?:[\w.-]+\/)*pom\.xml)$/)
    if (manifest) current.manifest = manifest[1]
  }
  flush()
  return alerts
}

export function parseVersion(version) {
  const text = String(version)
  const suffixMatch = text.match(SUFFIX)
  const suffix = suffixMatch ? suffixMatch[0].toLowerCase() : ''
  const core = suffix ? text.slice(0, -suffix.length) : text
  const match = core.match(/^(\d+(?:\.\d+)*)(?:-([0-9A-Za-z.-]+))?$/)
  if (!match) return null
  const nums = match[1].split('.').map(Number)
  return {
    raw: text,
    nums,
    pre: match[2] || '',
    suffix,
    major: nums[0],
    stable: !match[2]
  }
}

export function compareVersions(a, b) {
  const left = parseVersion(a)
  const right = parseVersion(b)
  if (!left || !right) throw new Error(`Bad version ${!left ? a : b}`)
  const length = Math.max(left.nums.length, right.nums.length)
  for (let i = 0; i < length; i += 1) {
    const diff = (left.nums[i] || 0) - (right.nums[i] || 0)
    if (diff !== 0) return diff
  }
  if (left.pre !== right.pre) {
    if (!left.pre) return 1
    if (!right.pre) return -1
    return left.pre < right.pre ? -1 : 1
  }
  if (left.suffix === right.suffix) return 0
  return left.suffix < right.suffix ? -1 : 1
}

export function majorOf(version) {
  const parsed = parseVersion(version)
  if (!parsed) throw new Error(`Bad version ${version}`)
  return parsed.major
}

export function majorCandidates(installed, releases, floorMajor = null) {
  const parsed = parseVersion(installed)
  if (!parsed) throw new Error(`Bad version ${installed}`)
  const floor = Math.max(parsed.major, floorMajor ?? parsed.major)
  const byMajor = new Map()
  for (const release of releases) {
    const version = parseVersion(release)
    if (!version || !version.stable || version.suffix !== parsed.suffix || version.major < floor) continue
    const current = byMajor.get(version.major)
    if (!current || compareVersions(version.raw, current) > 0) byMajor.set(version.major, version.raw)
  }
  return [...byMajor.entries()]
    .sort((a, b) => a[0] - b[0])
    .map(([major, version]) => ({ major, version }))
}

export async function chooseTarget({ installed, releases, isClean, floorMajor = null }) {
  for (const candidate of majorCandidates(installed, releases, floorMajor)) {
    if (await isClean(candidate.version)) return candidate.version
  }
  return null
}

export function ngSteps(installed, target) {
  const from = majorOf(installed)
  const to = majorOf(target)
  const steps = []
  for (let major = from + 1; major <= to; major += 1) {
    steps.push(major === to ? target : String(major))
  }
  if (steps.length === 0) steps.push(target)
  return steps
}

export function rewriteNpmSpec(spec, target) {
  if (spec.startsWith('^')) return `^${target}`
  if (spec.startsWith('~')) return `~${target}`
  return target
}

export function readNpmLockVersions(lockText, name) {
  const lock = JSON.parse(lockText)
  const needle = `node_modules/${name}`
  const versions = []
  for (const [key, value] of Object.entries(lock.packages ?? {})) {
    if ((key === needle || key.endsWith(`/${needle}`)) && value?.version) versions.push(value.version)
  }
  return [...new Set(versions)]
}

export function readNpmLockVersion(lockText, name) {
  const versions = readNpmLockVersions(lockText, name)
  if (versions.length === 0) return null
  return versions.sort(compareVersions)[0]
}

export async function selectInstalled(versions, isClean) {
  if (versions.length === 0) return { installed: null, needsFix: true }
  const dirty = []
  for (const version of versions) {
    if (!await isClean(version)) dirty.push(version)
  }
  const sorted = [...versions].sort(compareVersions)
  if (dirty.length === 0) return { installed: sorted.at(-1), needsFix: false }
  return { installed: dirty.sort(compareVersions)[0], needsFix: true }
}

export function readMavenVersion(pom, coordinate) {
  const [groupId, artifactId] = coordinate.split(':')
  for (const match of pom.matchAll(/<dependency>([\s\S]*?)<\/dependency>/g)) {
    const group = match[1].match(/<groupId>\s*([^<\s]+)\s*<\/groupId>/)
    const artifact = match[1].match(/<artifactId>\s*([^<\s]+)\s*<\/artifactId>/)
    const version = match[1].match(/<version>\s*([^<\s]+)\s*<\/version>/)
    if (group?.[1] === groupId && artifact?.[1] === artifactId) return version?.[1] ?? null
  }
  return null
}

export function replaceMavenVersion(pom, coordinate, version) {
  const [groupId, artifactId] = coordinate.split(':')
  let found = false
  const next = pom.replace(/<dependency>([\s\S]*?)<\/dependency>/g, (full, block) => {
    const group = block.match(/<groupId>\s*([^<\s]+)\s*<\/groupId>/)
    const artifact = block.match(/<artifactId>\s*([^<\s]+)\s*<\/artifactId>/)
    if (group?.[1] !== groupId || artifact?.[1] !== artifactId) return full
    found = true
    if (!/<version>/.test(block)) {
      return full.replace('</dependency>', `  <version>${version}</version>\n  </dependency>`)
    }
    return full.replace(/<version>\s*[^<\s]+\s*<\/version>/, `<version>${version}</version>`)
  })
  if (!found) throw new Error(`No Maven dependency ${coordinate}`)
  return next
}

function actionKind(name, ecosystem, relationship) {
  if (ecosystem === 'Maven') return 'pom'
  if (name.startsWith('@angular/')) return 'ng-update'
  if (relationship === 'transitive') return 'override'
  return 'direct'
}

function dedupe(alerts) {
  const groups = new Map()
  for (const alert of alerts) {
    const key = `${alert.manifest}\0${alert.name}`
    const existing = groups.get(key)
    if (existing) {
      existing.numbers.push(alert.number)
      continue
    }
    groups.set(key, { ...alert, numbers: [alert.number] })
  }
  return [...groups.values()]
}

function alignAngular(actions) {
  const groups = new Map()
  for (const action of actions) {
    if (!action.name?.startsWith('@angular/') || action.ecosystem !== 'npm') continue
    const list = groups.get(action.manifest) ?? []
    list.push(action)
    groups.set(action.manifest, list)
  }
  for (const list of groups.values()) {
    const targets = list.filter((action) => action.target && action.action !== 'open').map((action) => action.target)
    if (targets.length === 0) continue
    const target = targets.sort(compareVersions).at(-1)
    const installed = list.map((action) => action.installed).filter(Boolean).sort(compareVersions)[0]
    if (!installed) continue
    const steps = ngSteps(installed, target)
    for (const action of list) {
      if (!action.installed || action.action === 'open') continue
      if (compareVersions(action.installed, target) >= 0) {
        action.action = 'none'
        action.target = action.installed
        action.steps = undefined
        continue
      }
      action.action = 'ng-update'
      action.target = target
      action.steps = steps
    }
  }
}

export async function planActions(alerts, sources) {
  const directCache = new Map()
  const actions = []
  for (const alert of dedupe(alerts)) {
    if (!directCache.has(alert.manifest)) {
      directCache.set(alert.manifest, await sources.directNames(alert.manifest))
    }
    const names = directCache.get(alert.manifest)
    const relationship = alert.relationship ?? (names.has(alert.name) ? 'direct' : 'transitive')
    const rawInstalled = await sources.installed(alert)
    const versions = rawInstalled == null ? [] : Array.isArray(rawInstalled) ? rawInstalled : [rawInstalled]
    const selected = await selectInstalled(versions, (version) => sources.isClean(alert, version))
    const installed = selected.installed
    const base = { ...alert, relationship, installed }
    if (!installed) {
      actions.push({ ...base, target: null, action: 'open', reason: 'not installed' })
      continue
    }
    const floorMajor = alert.name.startsWith('@angular/') ? sources.angularFloor ?? null : null
    const belowFloor = floorMajor != null && majorOf(installed) < floorMajor
    if (!belowFloor && !selected.needsFix) {
      actions.push({ ...base, target: installed, action: 'none' })
      continue
    }
    const target = await chooseTarget({
      installed,
      releases: await sources.releases(alert),
      floorMajor,
      isClean: (version) => sources.isClean(alert, version)
    })
    if (!target) {
      actions.push({ ...base, target: null, action: 'open', reason: 'no clean release' })
      continue
    }
    const action = actionKind(alert.name, alert.ecosystem, relationship)
    actions.push({
      ...base,
      target,
      action,
      steps: action === 'ng-update' ? ngSteps(installed, target) : undefined
    })
  }
  alignAngular(actions)
  return actions
}

export function formatAction(action) {
  const ids = action.numbers.map((number) => `#${number}`).join(',')
  const to = action.target ?? `(${action.reason})`
  return `${ids} ${action.action} ${action.manifest} ${action.name} ${action.installed ?? '?'} -> ${to}`
}

function directNpmNames(pkg) {
  return new Set([
    ...Object.keys(pkg.dependencies ?? {}),
    ...Object.keys(pkg.devDependencies ?? {}),
    ...Object.keys(pkg.optionalDependencies ?? {})
  ])
}

function directMavenNames(pom) {
  const names = new Set()
  for (const match of pom.matchAll(/<dependency>([\s\S]*?)<\/dependency>/g)) {
    const group = match[1].match(/<groupId>\s*([^<\s]+)\s*<\/groupId>/)
    const artifact = match[1].match(/<artifactId>\s*([^<\s]+)\s*<\/artifactId>/)
    if (group && artifact) names.add(`${group[1]}:${artifact[1]}`)
  }
  return names
}

function readDirectNames(manifest) {
  const file = path.join(root, manifest)
  if (manifest.endsWith('pom.xml')) return directMavenNames(fs.readFileSync(file, 'utf8'))
  const pkg = JSON.parse(fs.readFileSync(path.join(path.dirname(file), 'package.json'), 'utf8'))
  return directNpmNames(pkg)
}

function readInstalled(alert) {
  const text = fs.readFileSync(path.join(root, alert.manifest), 'utf8')
  if (alert.ecosystem === 'npm') return readNpmLockVersions(text, alert.name)
  const version = readMavenVersion(text, alert.name)
  return version ? [version] : []
}

function npmVersions(name) {
  const result = spawnSync('npm', ['view', name, 'versions', '--json'], {
    encoding: 'utf8',
    maxBuffer: 10 * 1024 * 1024
  })
  if (result.status !== 0) throw new Error(result.stderr?.trim() || `npm view ${name} failed`)
  const data = JSON.parse(result.stdout)
  return Array.isArray(data) ? data : [data]
}

async function mavenVersions(coordinate) {
  const [group, artifact] = coordinate.split(':')
  const url = `https://repo1.maven.org/maven2/${group.replaceAll('.', '/')}/${artifact}/maven-metadata.xml`
  const response = await fetch(url)
  if (!response.ok) throw new Error(`Maven metadata ${response.status} for ${coordinate}`)
  const xml = await response.text()
  return [...xml.matchAll(/<version>([^<]+)<\/version>/g)].map((match) => match[1])
}

async function osvClean(alert, version) {
  const response = await fetch('https://api.osv.dev/v1/query', {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({
      package: { ecosystem: alert.ecosystem, name: alert.name },
      version
    })
  })
  if (!response.ok) throw new Error(`OSV ${response.status} for ${alert.name}@${version}`)
  const body = await response.json()
  return (body.vulns ?? []).length === 0
}

function makeSources(angularFloor) {
  const releases = new Map()
  const clean = new Map()
  return {
    angularFloor,
    installed(alert) {
      return readInstalled(alert)
    },
    async releases(alert) {
      const key = `${alert.ecosystem}\0${alert.name}`
      if (!releases.has(key)) {
        releases.set(key, alert.ecosystem === 'npm' ? npmVersions(alert.name) : await mavenVersions(alert.name))
      }
      return releases.get(key)
    },
    async isClean(alert, version) {
      const key = `${alert.ecosystem}\0${alert.name}\0${version}`
      if (!clean.has(key)) clean.set(key, await osvClean(alert, version))
      return clean.get(key)
    },
    directNames(manifest) {
      return readDirectNames(manifest)
    }
  }
}

function run(command, args, cwd) {
  const result = spawnSync(command, args, { cwd, stdio: 'inherit' })
  if (result.error) throw result.error
  if (result.status !== 0) throw new Error(`${command} ${args.join(' ')} exited ${result.status}`)
}

function setDep(pkg, name, target) {
  for (const section of ['dependencies', 'devDependencies', 'optionalDependencies']) {
    if (pkg[section]?.[name]) {
      pkg[section][name] = rewriteNpmSpec(pkg[section][name], target)
      return true
    }
  }
  return false
}

function installEslint(dir, major) {
  const pkg = JSON.parse(fs.readFileSync(path.join(dir, 'package.json'), 'utf8'))
  const names = [
    ...Object.keys(pkg.dependencies ?? {}),
    ...Object.keys(pkg.devDependencies ?? {})
  ].filter((name) => name.startsWith('@angular-eslint/'))
  if (names.length === 0) return
  run('npm', ['install', '-D', ...names.map((name) => `${name}@${major}`)], dir)
}

function applyActions(actions) {
  const manifests = new Map()
  for (const action of actions) {
    if (action.action === 'none' || action.action === 'open') continue
    const list = manifests.get(action.manifest) ?? []
    list.push(action)
    manifests.set(action.manifest, list)
  }
  for (const [manifest, list] of manifests) {
    const dir = path.dirname(path.join(root, manifest))
    const angular = list.find((action) => action.action === 'ng-update')
    if (angular) {
      const ng = path.join(dir, 'node_modules', '.bin', 'ng')
      for (const step of angular.steps) {
        run(ng, ['update', `@angular/core@${step}`, `@angular/cli@${step}`, '--allow-dirty'], dir)
      }
      installEslint(dir, majorOf(angular.target))
    }
    const pkgPath = path.join(dir, 'package.json')
    if (list.some((action) => action.action === 'direct' || action.action === 'override')) {
      const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'))
      let changed = false
      for (const action of list) {
        if (action.action !== 'direct') continue
        if (!setDep(pkg, action.name, action.target)) {
          throw new Error(`${action.name} is not a direct dependency in ${pkgPath}`)
        }
        changed = true
      }
      if (manifest.endsWith('package-lock.json')) {
        const lockText = fs.readFileSync(path.join(root, manifest), 'utf8')
        for (const action of list) {
          if (action.action !== 'override') continue
          const current = readNpmLockVersion(lockText, action.name)
          const versions = readNpmLockVersions(lockText, action.name)
          const behind = versions.length === 0 || versions.some((version) => compareVersions(version, action.target) < 0)
          if (!behind && current) continue
          pkg.overrides = pkg.overrides ?? {}
          pkg.overrides[action.name] = action.target
          changed = true
        }
      }
      if (changed) {
        fs.writeFileSync(pkgPath, `${JSON.stringify(pkg, null, 2)}\n`)
        run('npm', ['install'], dir)
      }
    }
    for (const action of list) {
      if (action.action !== 'pom') continue
      const pomPath = path.join(root, manifest)
      const next = replaceMavenVersion(fs.readFileSync(pomPath, 'utf8'), action.name, action.target)
      fs.writeFileSync(pomPath, next)
    }
  }
}

async function verifyActions(actions, angularFloor) {
  const open = []
  for (const action of actions) {
    const versions = readInstalled(action)
    const clean = versions.length > 0 && (await Promise.all(versions.map((version) => osvClean(action, version)))).every(Boolean)
    const belowFloor = action.name.startsWith('@angular/')
      && angularFloor != null
      && versions.some((version) => majorOf(version) < angularFloor)
    if (versions.length === 0 || !clean || belowFloor) {
      open.push(`open ${action.name}@${versions.join(',') || 'missing'} ${action.manifest}`)
    } else {
      console.log(`closed ${action.name}@${versions.join(',')} ${action.manifest}`)
    }
  }
  return open
}

function parseArgs(argv) {
  const args = { dryRun: false, angularFloor: null, file: null }
  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i]
    if (arg === '--dry-run') args.dryRun = true
    else if (arg === '--angular-floor') {
      args.angularFloor = Number(argv[i + 1])
      i += 1
      if (!Number.isInteger(args.angularFloor)) throw new Error('--angular-floor needs an integer')
    } else if (arg.startsWith('--')) throw new Error(`Unknown flag ${arg}`)
    else if (args.file) throw new Error('Pass one paste file')
    else args.file = arg
  }
  return args
}

function readPaste(file) {
  if (file) return fs.readFileSync(file, 'utf8')
  if (process.stdin.isTTY) throw new Error('Pass a paste file or pipe the GitHub alert list on stdin.')
  return fs.readFileSync(0, 'utf8')
}

async function main() {
  const args = parseArgs(process.argv.slice(2))
  const alerts = parseAlerts(readPaste(args.file))
  if (alerts.length === 0) throw new Error('No GitHub dependency alerts in that paste.')
  const actions = await planActions(alerts, makeSources(args.angularFloor))
  for (const action of actions) console.log(formatAction(action))
  const plannedOpen = actions.some((action) => action.action === 'open')
  if (!args.dryRun) applyActions(actions)
  if (!args.dryRun) {
    const open = await verifyActions(actions, args.angularFloor)
    if (open.length > 0) {
      for (const line of open) console.error(line)
      process.exitCode = 1
    }
    return
  }
  if (plannedOpen) process.exitCode = 1
}

const invoked = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)
if (invoked) {
  main().catch((error) => {
    console.error(error.message)
    process.exit(1)
  })
}
