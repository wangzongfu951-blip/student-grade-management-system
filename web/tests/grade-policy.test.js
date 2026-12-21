import { test } from 'node:test'
import assert from 'node:assert/strict'
import { inspectSheet, parseScore, patchFor, previewColumn, projectTerm, reconcile, sameEntry, toEntry, totalOf } from '../src/grade-policy.js'

const rows = [
  { studentId: 1, studentNo: '001', name: '甲', score: 79 },
  { studentId: 2, studentNo: '002', name: '乙', score: null },
]
test('空白、0 分、无效分数明确区分', () => {
  assert.equal(parseScore(' '), null)
  assert.equal(parseScore('0'), 0)
  for (const invalid of ['-1', '101', '12.5', '1e2']) assert.equal(parseScore(invalid), undefined)
})
test('部分分项重新归一，清空后不复活旧总分', () => {
  const e = toEntry({ regularScore: 80, finalScore: 60, score: 68 })
  assert.equal(totalOf(e), 68)
  e.final = ''
  assert.equal(totalOf(e), 80)
  e.regular = ''
  assert.equal(totalOf(e), null)
})
test('零分改为非零时不携带原因', () => {
  const e = toEntry({ score: 0, zeroReason: 'ABSENT' })
  assert.equal(patchFor(1, e).zeroReason, 'ABSENT')
  e.manual = '60'
  assert.equal(patchFor(1, e).zeroReason, null)
})
test('新版本 79 与保留的 82 仍为待保存差异，其他人的新值不丢失', () => {
  const { baseline, values } = reconcile(rows, new Map([[1, toEntry({ score: 82 })]]))
  assert.equal(totalOf(baseline[1]), 79)
  assert.equal(totalOf(values[1]), 82)
  assert.equal(sameEntry(baseline[1], values[1]), false)
  assert.equal(sameEntry(baseline[2], values[2]), true)
  values[2].manual = '0'
  assert.equal(totalOf(baseline[2]), null)
})
test('总分相同的分项变化仍需复核', () => {
  assert.equal(sameEntry(toEntry({ regularScore: 80 }), toEntry({ finalScore: 80 })), false)
})
test('全班预检同时发现缺项、无效值和零分缺原因，部分分项只提示复核', () => {
  const roster = [1, 2, 3, 4].map(studentId => ({ studentId }))
  const report = inspectSheet(roster, { 1: {}, 2: { regular: '0' }, 3: { manual: '101' }, 4: { final: '59' } })
  assert.equal(report.issues.map(i => i.reason).join(','), 'NOT_ENTERED,ZERO_REASON_MISSING,INVALID')
  assert.equal(report.failed, 2)
  assert.equal(report.partial.length, 2)
})
test('按学号匹配，行序无关，预览不修改当前数据', () => {
  const { values } = reconcile(rows)
  const result = previewColumn('002\t0\n001,90', rows, values, 'manual')
  assert.equal(result.errors.length, 0)
  assert.equal(result.changes[0].studentId, 2)
  assert.equal(result.changes[0].total, 0)
  assert.equal(values[1].manual, '79')
})
test('重复、未知、空分、越界、覆盖分项都会阻止整批应用', () => {
  const { values } = reconcile(rows)
  const input = '002 89\n002 90\n009 85\n001\n002 110\n001 70'
  assert.equal(previewColumn(input, rows, values, 'regular').errors.length, 5)
  values[1] = toEntry({ regularScore: 80 })
  assert.equal(previewColumn('001 70', rows, values, 'manual').errors.length, 1)
})
test('试算忽略草稿且不及格计入分母，模拟值不改变原数据', () => {
  const courses = [{ courseId: 1, published: true, score: 80, credits: 3 },
    { courseId: 2, published: false, score: 99, credits: 1 }]
  assert.equal(projectTerm(courses, {}).gpa, 3)
  const result = projectTerm(courses, { 2: '0' })
  assert.equal(result.earned, 3)
  assert.equal(result.gpa, 2.25)
  assert.equal(result.average, 60)
  assert.equal(courses[1].score, 99)
  assert.equal(projectTerm(courses, { 2: '101' }), null)
  assert.equal(projectTerm([], {}).gpa, null)
})
