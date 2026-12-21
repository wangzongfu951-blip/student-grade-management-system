export const parts = [
  { key: 'regular', label: '平时', weight: 30 },
  { key: 'attendance', label: '考勤', weight: 10 },
  { key: 'final', label: '期末', weight: 50 },
  { key: 'other', label: '其他', weight: 10 },
]

export function parseScore(raw) {
  const value = String(raw ?? '').trim()
  if (!value) return null
  if (!/^\d+$/.test(value) || Number(value) > 100) return undefined
  return Number(value)
}

export function componentNumbers(entry) {
  return Object.fromEntries(parts.map(part => [part.key, parseScore(entry[part.key])]))
}

export function hasComponents(entry) {
  return parts.some(part => parseScore(entry[part.key]) !== null)
}

export function totalOf(entry) {
  let weights = 0
  let sum = 0
  for (const { key, weight } of parts) {
    const score = parseScore(entry[key])
    if (score === undefined) return undefined
    if (score !== null) {
      weights += weight
      sum += score * weight
    }
  }
  return weights ? Math.round(sum / weights) : parseScore(entry.manual)
}

export function toEntry(row) {
  const entry = Object.fromEntries(parts.map(({ key }) => [key, String(row[key + 'Score'] ?? '')]))
  // 折算结果不能回填到手动总分，否则清空全部分项后旧成绩会复活。
  entry.manual = hasComponents(entry) ? '' : String(row.score ?? '')
  entry.zeroReason = row.zeroReason ?? ''
  return entry
}

export function patchFor(studentId, entry) {
  const score = totalOf(entry)
  return {
    studentId, score, zeroReason: score === 0 ? entry.zeroReason || null : null,
    ...Object.fromEntries(parts.map(({ key }) => [key + 'Score', parseScore(entry[key])])),
  }
}

export function sameEntry(a, b) {
  return a.manual === b.manual && a.zeroReason === b.zeroReason && parts.every(({ key }) => a[key] === b[key])
}

export function reconcile(rows, edits = new Map()) {
  const baseline = {}
  const values = {}
  for (const row of rows) {
    baseline[row.studentId] = toEntry(row)
    values[row.studentId] = { ...(edits.get(row.studentId) ?? baseline[row.studentId]) }
  }
  return { baseline, values }
}

export function inspectSheet(rows, values) {
  const result = { issues: [], partial: [], failed: 0, zero: 0, invalid: 0, empty: 0 }
  for (const { studentId, studentNo, name } of rows) {
    const entry = values[studentId]
    const score = totalOf(entry)
    const issue = reason => result.issues.push({ studentId, studentNo, name, reason })
    if (score === undefined) { result.invalid++; issue('INVALID'); continue }
    if (score === null) { result.empty++; issue('NOT_ENTERED'); continue }
    if (score < 60) result.failed++
    if (score === 0) {
      result.zero++
      if (!entry.zeroReason) issue('ZERO_REASON_MISSING')
    }
    const missing = parts.filter(({ key }) => parseScore(entry[key]) === null)
    if (missing.length && missing.length < parts.length) {
      result.partial.push({ studentId, studentNo, name, score, missing: missing.map(p => p.label).join('、') })
    }
  }
  return result
}

// 只接受本班学号和一列分数，空行忽略，空分数明确拒绝，整批验证通过才能应用。
export function previewColumn(input, rows, values, field) {
  const byNumber = new Map(rows.map(row => [row.studentNo, row]))
  const seen = new Set()
  const changes = []
  const errors = []
  const lines = input.split(/\r?\n/)
  for (const [index, line] of lines.entries()) {
    if (!line.trim()) continue
    const columns = line.trim().split(/[\s,，]+/)
    const [number, raw] = columns
    const row = byNumber.get(number)
    const problem = message => errors.push('第 ' + (index + 1) + ' 行 · ' + message)
    if (columns.length !== 2 || !Number.isInteger(parseScore(raw))) { problem('请填写学号和 0–100 整数分数'); continue }
    if (!row) { problem('学号不在本班名单'); continue }
    if (seen.has(number)) { problem('学号重复'); continue }
    seen.add(number)
    const before = values[row.studentId]
    if (field === 'manual' && hasComponents(before)) { problem('已有分项，不能用总分覆盖'); continue }
    if (field !== 'manual' && before.manual !== '') { problem('已有手动总分，请逐人核对后再改用分项'); continue }
    const next = { ...before, [field]: String(Number(raw)) }
    if (totalOf(next) !== 0) next.zeroReason = ''
    if (!sameEntry(next, before)) changes.push({ ...row, old: before[field], next, total: totalOf(next) })
  }
  return { changes, errors }
}

// 以十分之一绩点为单位累加，最后一次舍入。未公布课程必须由本人主动输入假设分数。
export function projectTerm(courses, guesses) {
  let credits = 0, earned = 0, points = 0, sum = 0, simulated = 0
  for (const course of courses) {
    const score = course.published ? course.score : parseScore(guesses[course.courseId])
    if (score === undefined && !course.published) return null
    const units = Math.round(Number(course.credits) * 10)
    if (!Number.isInteger(score) || !Number.isFinite(units) || units <= 0) continue
    if (!course.published) simulated++
    credits += units
    sum += score * units
    if (score >= 60) {
      earned += units
      points += (score - 50) * units
    }
  }
  return { simulated, earned: earned / 10, average: credits ? Math.round(sum * 10 / credits) / 10 : null,
    gpa: credits ? Math.round(points * 10 / credits) / 100 : null }
}
