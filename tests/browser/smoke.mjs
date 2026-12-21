import { chromium } from 'playwright'
import assert from 'node:assert/strict'

// 此用例会确认演示班成绩。只允许 CI 的独立空库和固定本地预览端口。
assert.equal(process.env.GITHUB_ACTIONS, 'true')
assert.match(process.env.DB_URL || '', /^jdbc:mysql:\/\/127\.0\.0\.1:\d+\/grades_smoke_test\?/)
const origin = 'http://127.0.0.1:14173/'
const browser = await chromium.launch()
const errors = []
function monitor(page) {
  page.setDefaultTimeout(12000)
  page.on('pageerror', e => errors.push(e.message))
  page.on('response', r => { if (r.status() >= 500) errors.push('HTTP ' + r.status() + ' ' + new URL(r.url()).pathname) })
}
function button(page, name) {
  return page.locator('button').filter({ hasText: new RegExp('^\\s*' + name + '\\s*$') })
}
async function login(account, password, width) {
  const context = await browser.newContext({ viewport: { width, height: 900 }, acceptDownloads: true })
  const page = await context.newPage()
  monitor(page)
  await page.goto(origin + '#/login')
  await page.locator('[name="username"]').fill(account)
  assert.equal(await page.locator('.quick-login').count(), 0)
  await page.locator('[name="password"]').fill(password)
  await button(page, '登录').click()
  await page.waitForURL(/dashboard$/)
  return page
}
async function fits(page) {
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), '横向溢出 ' + page.url())
}
try {
  const teacher = await login('T1001', '123456', 1366)
  const student = await login('24068240101', '240101', 390)
  await student.locator('.projection summary').click()
  await student.getByLabel('数据结构假设成绩').fill('80')
  await student.getByText(/已模拟 1 门/).waitFor()
  await fits(student)
  const [response, file] = await Promise.all([
    student.waitForResponse(r => new URL(r.url()).pathname === '/api/student/grades/export'),
    student.waitForEvent('download', { timeout: 25000 }),
    button(student, '导出个人成绩单').click(),
  ])
  assert.equal(response.status(), 200)
  const csv = await file.createReadStream()
  const chunks = []
  for await (const chunk of csv) chunks.push(chunk)
  const transcript = Buffer.concat(chunks).toString('utf8')
  assert.ok(transcript.includes('编译原理') && !transcript.includes('数据结构'))
  console.log('PASS 390px student projection and draft-free CSV')
  await teacher.locator('.nav-item').filter({ hasText: '成绩录入' }).click()
  await teacher.locator('.entry-course').filter({ hasText: 'CS201' }).click()
  await teacher.locator('.entry-class').filter({ hasText: '2401' }).click()
  const field = page => page.getByLabel('张四的总成绩')
  await field(teacher).waitFor()
  await fits(teacher)
  const second = await teacher.context().newPage()
  monitor(second)
  await second.goto(teacher.url())
  await field(second).fill('82')
  await field(teacher).fill('79')
  await button(teacher, '阶段性保存').click()
  await teacher.getByText(/已暂存 1 人/).waitFor()
  await button(second, '阶段性保存').click()
  await button(second, '查看最新').click()
  await button(second, '合并到最新版本').click()
  assert.equal(await field(second).inputValue(), '82')
  await button(second, '阶段性保存').click()
  await second.getByText(/已暂存 1 人/).waitFor()
  await second.reload()
  await field(second).waitFor()
  assert.equal(await field(second).inputValue(), '82')
  console.log('PASS concurrent edits, reconcile and persist after reload')
  await button(second, '最终确认').click()
  await second.getByText(/请先处理以下/).waitFor()
  await button(second, '返回录入').click()
  await button(second, '粘贴成绩').click()
  await button(second, '总分').click()
  await second.locator('#grade-paste').fill('24068240105 56\n24068240105 83')
  await second.getByText(/1 处错误/).waitFor()
  assert.ok(await button(second, '填入 1 人').isDisabled())
  await second.locator('#grade-paste').fill('24068240105 56')
  await button(second, '填入 1 人').click()
  await button(second, '阶段性保存').click()
  await second.getByText(/全班尚有 0 人/).waitFor()
  await button(second, '最终确认').click()
  await button(second, '确认并公布').click()
  await second.getByText('本班成绩已确认并公布。').waitFor()
  assert.equal(await second.locator('.score-input').count(), 0)
  console.log('PASS invalid paste, missing row, publication and read-only sheet')
  await student.goto(origin + '#/student/courses')
  await student.locator('.student-records').getByRole('button', { name: '查看数据结构的成绩构成' }).click()
  await student.locator('.score-explain summary').click()
  await button(student, '成绩有异议').click()
  await student.getByLabel('异议说明').fill('请核对平时成绩的计算依据')
  await button(student, '提交异议').click()
  await student.getByText('待处理', { exact: true }).first().waitFor()
  await fits(student)
  await teacher.locator('.nav-item').filter({ hasText: '通知中心' }).click()
  await teacher.getByText('待核查的成绩异议').waitFor()
  await teacher.getByRole('link', { name: '查看异议' }).first().click()
  await button(teacher, '处理并反馈').click()
  await teacher.getByLabel('教师回复').fill('平时成绩核查完成，已确认原记录无误。')
  await button(teacher, '保存处理结果').click()
  await teacher.getByText('处理结果已保存，并已通知学生。').waitFor()
  await student.goto(origin + '#/notifications')
  await student.getByRole('heading', { name: '成绩异议已核查', exact: true }).first().waitFor()
  await button(student, '成绩异议').click()
  await student.locator('.notification-heading button').click()
  await student.getByText('全部通知已标为已读。').waitFor()
  await student.locator('.nav-count').waitFor({ state: 'detached' })
  assert.equal(await student.locator('.nav-count').count(), 0)
  await fits(student)
  console.log('PASS appeal, teacher feedback and notification sync')
  assert.deepEqual(errors, [])
} finally {
  await browser.close()
}
