// Checks that every Temurin-based image in the repository carries the fix for CVE-2026-114938
// ("Java4Shell", AVX-512 Base64 intrinsic in HotSpot) and is pinned by digest.
//
// Usage: node check-java-runtime.mjs
//
// Fixed releases per feature line (anything older is vulnerable). Raise these when a newer
// advisory needs it. Checked: Dockerfiles, CI files and dev scripts that name an
// `eclipse-temurin` image, either directly or through `maven:<version>-eclipse-temurin-<n>`.

import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'

const FIXED = { 17: [17, 0, 21, 1], 21: [21, 0, 13, 1], 25: [25, 0, 5, 1], 27: [27, 0, 1, 1] }

const FILES = execFileSync('git', ['ls-files'], { encoding: 'utf8' })
  .split('\n')
  .filter(f => /(^|\/)Dockerfile[^/]*$/.test(f) || /^\.gitlab\/ci\/[^/]+\.yml$/.test(f) || /^dev-environment\/.*\.sh$/.test(f))

// eclipse-temurin:<tag>[@sha256:...] or maven:<tag containing eclipse-temurin-N...>[@sha256:...]
const IMAGE = /\b(eclipse-temurin|maven):([A-Za-z0-9._-]+)(@sha256:[0-9a-f]{64})?/g

function atLeast(actual, wanted) {
  for (let i = 0; i < wanted.length; i++) {
    const a = actual[i] ?? 0
    if (a !== wanted[i]) return a > wanted[i]
  }
  return true
}

const problems = []
for (const file of FILES) {
  const lines = readFileSync(file, 'utf8').split('\n')
  lines.forEach((line, index) => {
    if (!line.includes('temurin') || line.trimStart().startsWith('#')) return
    for (const [, repo, tag, digest] of line.matchAll(IMAGE)) {
      if (repo === 'maven' && !tag.includes('eclipse-temurin')) continue
      const where = `${file}:${index + 1}: ${repo}:${tag}`
      if (!digest) problems.push(`${where} is not pinned by digest`)
      if (repo === 'eclipse-temurin') {
        // 25.0.5.1_2-jre-alpine-3.24 -> [25, 0, 5, 1]
        const version = tag.match(/^(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:\.(\d+))?/)
        const parts = version.slice(1).map(Number).filter(n => !Number.isNaN(n))
        const fixed = FIXED[parts[0]]
        if (!fixed) problems.push(`${where}: Java ${parts[0]} has no known fixed release, check the advisory`)
        else if (parts.length < 4 || !atLeast(parts, fixed)) {
          problems.push(`${where} is older than ${fixed.join('.')} (CVE-2026-114938)`)
        }
      } else if (!/^\d+\.\d+(\.\d+)?-eclipse-temurin-\d+/.test(tag)) {
        problems.push(`${where} is not a versioned maven image`)
      }
    }
  })
}

if (problems.length) {
  console.error('Java runtime check failed:\n' + problems.map(p => `  - ${p}`).join('\n'))
  process.exit(1)
}
console.log(`Java runtime check passed (${FILES.length} files)`)
