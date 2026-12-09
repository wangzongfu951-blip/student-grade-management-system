"use strict";

(() => {
  const demo = window.GradeDemo;
  const views = window.GradeViews;
  const { url, h, button, icon, link, selectClass } = views;
  const root = document.querySelector("#app");
  const dialog = document.querySelector("#prototype-dialog");
  const toast = document.querySelector("#toast");
  const sessionKey = "grade-management-prototype-session";
  const drafts = new Map();
  let data = demo.readData();
  let route;
  let modal;
  let scenario;
  let menuOpen = false;
  let gradeFilter = "all";
  let toastTimer;
  let chartSignature = "";
  let accountId = readSession();
  demo.writeData(data);

  // 首次打开显示教师工作台。明确退出后，同一窗口的历史页面也要求重新登录。
  function readSession() {
    let saved;
    try { saved = sessionStorage.getItem(sessionKey); } catch { /* 浏览器可禁止存储。 */ }
    return saved === "signed-out" ? null : saved || (location.hash.startsWith("#/login") ? null : "t1");
  }

  function setSession(id) {
    accountId = id;
    try { sessionStorage.setItem(sessionKey, id ?? "signed-out"); } catch { /* 当前窗口继续使用内存。 */ }
  }

  function readRoute() {
    const [path, search = ""] = location.hash.replace(/^#\/?/, "").split("?");
    const [page, ...parts] = path.split("/").filter(Boolean).map(value => {
      try { return decodeURIComponent(value); } catch { return value; }
    });
    const fallback = accountId ? (demo.getAccount(data, accountId)?.role === "STUDENT" ? "student" : "overview") : "login";
    const current = Object.hasOwn(views.pages, page) ? page : fallback;
    const params = new URLSearchParams(search);
    const state = params.get("state") ?? "";
    return { page: current, parts, params, state: views.statesFor(current).some(([key]) => key === state) ? state : "" };
  }

  function navigate(page, parts = [], params = {}) {
    const target = url(page, parts, params);
    if (location.hash !== target) location.hash = target;
    else activateRoute();
  }

  function currentData() {
    if (scenario) return scenario.data;
    data = demo.readData(data);
    return data;
  }

  function persist(next) {
    if (scenario) scenario.data = next;
    else {
      data = next;
      demo.writeData(data);
    }
  }

  function draftStore() {
    return scenario?.drafts ?? drafts;
  }

  function makeDraft(sheet, rows) {
    const values = Object.fromEntries(rows.map(row => [row.student.id, row.score === null ? "" : String(row.score)]));
    return { version: sheet.version, values, original: { ...values }, changed: new Set(), conflict: false };
  }

  function getView() {
    const store = currentData();
    const account = demo.getAccount(store, accountId);
    const ctx = { data: store, account, route, menuOpen, filter: gradeFilter };
    if (route.page === "login" || !account) return ctx;

    const teacherPage = route.page !== "student";
    if (teacherPage !== (account.role === "TEACHER")) ctx.problem = "forbidden";
    if (!ctx.problem && ["course", "grades"].includes(route.page)) {
      ctx.course = store.courses.find(course => course.id === route.parts[0]);
      if (!ctx.course) ctx.problem = "not-found";
      else if (ctx.course.teacherId !== account.id) ctx.problem = "forbidden";
      else if (route.page === "grades") {
        ctx.group = demo.sheetClasses(store, ctx.course.id).find(group => group.id === route.parts[1]);
        if (!ctx.group) ctx.problem = "not-found";
      }
    }
    if (!ctx.problem && route.page === "student" &&
        (route.state === "not-enrolled" || (route.parts[0] && !demo.members(store, route.parts[0]).some(member => member.studentId === account.id)))) {
      ctx.problem = "not-found";
    }
    if (!ctx.problem && ["loading", "empty", "error", "forbidden"].includes(route.state)) ctx.problem = route.state;

    if (route.page === "grades" && !ctx.problem) {
      ctx.sheet = demo.getSheet(store, ctx.course.id, ctx.group.id);
      ctx.key = demo.sheetKey(ctx.course.id, ctx.group.id);
      const rows = demo.memberRows(store, ctx.course.id, ctx.group.id);
      const savedDraft = draftStore().get(ctx.key);
      ctx.draft = savedDraft ?? makeDraft(ctx.sheet, rows);
      if (!savedDraft) draftStore().set(ctx.key, ctx.draft);
      ctx.conflict = ctx.draft.conflict;
      ctx.unsaved = ctx.draft.changed.size > 0;
    }
    return ctx;
  }

  function render() {
    root.innerHTML = views.render(getView());
    const chart = root.querySelector("[data-student-chart]");
    const signature = chart?.dataset.studentChart ?? "";
    if (chart && signature !== chartSignature) chart.classList.add("score-chart--animate");
    chartSignature = signature;
  }

  function activateRoute() {
    const previous = route;
    const focusedSearch = document.activeElement?.closest(".student-search");
    closeDialog();
    clearTimeout(toastTimer);
    toast.innerHTML = "";
    scenario = null;
    menuOpen = false;
    gradeFilter = "all";
    data = demo.readData(data);
    if (accountId && !demo.getAccount(data, accountId)) setSession(null);
    route = readRoute();
    if (!accountId && route.page !== "login") {
      history.replaceState(null, "", url("login", [], { state: "expired" }));
      route = readRoute();
    }
    if (route.page === "grades") {
      const key = demo.sheetKey(...route.parts);
      if (drafts.get(key)?.changed.size === 0) drafts.delete(key);
    }
    const ctx = getView();

    // 评审状态有独立成绩与版本，常规流程中已保存的演示数据不受影响。
    if (route.page === "grades" && !ctx.problem && views.gradeStates.some(([state]) => state === route.state)) {
      const sample = demo.gradeScenario(ctx.data, ctx.course.id, ctx.group.id, route.state);
      scenario = { data: sample.data, drafts: new Map() };
      const prepared = getView();
      prepared.draft.version = sample.baseVersion;
      for (const [id, score] of Object.entries(sample.localEdits)) {
        prepared.draft.values[id] = score;
        prepared.draft.changed.add(id);
      }
      prepared.draft.conflict = route.state === "conflict";
    }
    if (route.page === "student" && !ctx.problem && route.state === "published-zero") {
      const preview = structuredClone(ctx.data);
      const sample = preview.sheets["cs203/2401"];
      sample.scores[ctx.account.id] = 0;
      preview.enrollments = preview.enrollments.filter(member => member.courseId !== "cs203" || member.studentId !== ctx.account.id);
      preview.enrollments.push(demo.makeEnrollment("cs203", ctx.account.id, "2401"));
      scenario = { data: preview, drafts: new Map() };
    }

    render();
    const sameStudentView = previous?.page === "student" && route.page === "student" && previous.state === route.state;
    const selectedCourseChanged = sameStudentView && previous.parts[0] !== route.parts[0] && route.parts[0];
    if (!sameStudentView || selectedCourseChanged) window.scrollTo(0, 0);
    if (selectedCourseChanged) root.querySelector("#selected-grade")?.focus({ preventScroll: true });
    if (sameStudentView && focusedSearch) root.querySelector(".student-search input")?.focus({ preventScroll: true });
    if (route.page === "grades" && scenario && route.state === "incomplete") showIncomplete(getView());
    if (route.page === "grades" && scenario && route.state === "saved") {
      notify("已保存 3 条，2 人未录入", "green", 11000);
    }
  }

  function resetState() {
    const params = Object.fromEntries(route.params);
    delete params.state;
    navigate(route.page, route.parts, params);
  }

  function notify(message, tone = "green", duration = 4400) {
    clearTimeout(toastTimer);
    const glyph = tone === "green" ? "check-circle" : "warning-circle";
    toast.innerHTML = `<div class="toast toast--${tone}">${icon(glyph)} <span>${h(message)}</span></div>`;
    toastTimer = setTimeout(() => { toast.innerHTML = ""; }, duration);
  }

  function openDialog({ kind, title, description = "", body = "", submit = "", controls = "", context = {}, tone = "dark" }) {
    modal = { kind, context };
    const primary = submit ? button(submit, "", { type: "submit", look: tone }) : "";
    dialog.innerHTML = `<header class="dialog-header"><div><h2 id="dialog-title">${h(title)}</h2>
        ${description ? `<p>${h(description)}</p>` : ""}</div>
      <button type="button" class="icon-button" aria-label="关闭弹窗" data-action="close-dialog">${icon("x")}</button></header>
      <form data-form="modal" novalidate><div class="dialog-body">
        <div class="form-alert" role="alert" data-form-error hidden></div>${body}</div>
      <footer class="dialog-footer">${controls || button(submit ? "取消" : "完成", "close-dialog")}${primary}</footer></form>`;
    if (!dialog.open) dialog.showModal();
    dialog.querySelector("input, select, .dialog-body button, [type='submit'], .dialog-footer button")?.focus();
  }

  function closeDialog() {
    modal = null;
    if (dialog.open) dialog.close();
    dialog.replaceChildren();
  }

  function setError(form, message) {
    const area = form.querySelector("[data-form-error]");
    area.textContent = message;
    area.hidden = false;
  }

  function field(name, label, value = "", placeholder = "", maximum = 64) {
    return `<label class="field"><span>${h(label)}</span><input name="${name}" value="${h(value)}"
      placeholder="${h(placeholder)}" maxlength="${maximum}" required></label>`;
  }

  function login(account) {
    setSession(account.id);
    drafts.clear();
    navigate(account.role === "TEACHER" ? "overview" : "student");
  }

  function editCourse(id) {
    const ctx = getView();
    const course = id && demo.ownedCourses(ctx.data, ctx.account.id).find(item => item.id === id);
    openDialog({ kind: "course", title: course ? "编辑课程" : "新建课程", submit: "保存", context: { id },
      body: field("name", "课程名称", course?.name, "如 数据结构", 128) + field("code", "课程代码", course?.code, "如 CS201", 20) });
  }

  function saveCourse(form, values, id) {
    const ctx = getView();
    const { name, code } = values;
    if (!name) return setError(form, "请输入课程名称。");
    if (!/^[A-Z0-9-]{2,20}$/.test(code)) return setError(form, "课程代码须为 2–20 位大写字母、数字或连字符。");
    if (demo.ownedCourses(ctx.data, ctx.account.id).some(course => course.id !== id && course.code === code)) {
      return setError(form, "课程代码已存在。");
    }
    const existing = ctx.data.courses.find(course => course.id === id && course.teacherId === ctx.account.id);
    const course = existing ?? { id: newId("course"), teacherId: ctx.account.id };
    Object.assign(course, { name, code });
    if (!existing) ctx.data.courses.push(course);
    persist(ctx.data);
    closeDialog();
    if (route.state) resetState();
    else render();
    notify(existing ? "课程资料已更新" : "已新建课程");
  }

  function newId(prefix) {
    return `${prefix}-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 7)}`;
  }

  function editClass(id) {
    const group = demo.getClass(currentData(), id);
    openDialog({ kind: "class", title: group ? "重命名班级" : "新建班级", submit: "保存", context: { id },
      body: field("name", "班级名称", group?.name, "如 软件工程 2404 班") });
  }

  function saveClass(form, values, id) {
    const store = currentData();
    if (!values.name) return setError(form, "班级名称不能为空。");
    if (demo.activeClasses(store).some(group => group.id !== id && group.name === values.name)) {
      return setError(form, "班级名称已存在。");
    }
    const existing = demo.getClass(store, id);
    if (existing) existing.name = values.name;
    else store.classes.push({ id: newId("class"), name: values.name });
    persist(store);
    closeDialog();
    if (route.state) resetState();
    else render();
    notify(existing ? "班级名称已更新" : "已新建班级");
  }

  function classDeletionError(store, classId) {
    if (Object.values(store.sheets).some(sheet => sheet.classId === classId && sheet.status === "CONFIRMED")) {
      return "该班存在已确认成绩，不能删除。";
    }
    const count = store.students.filter(student => student.currentClassId === classId).length;
    return count ? `该班仍有 ${count} 名学生，请先转出或调整归属。` : "";
  }

  function deleteClass(id) {
    const store = currentData();
    const group = demo.getClass(store, id);
    if (!group) return;
    const error = classDeletionError(store, id);
    if (error) return openDialog({ kind: "notice", title: "无法删除班级", description: error });
    openDialog({ kind: "delete-class", title: `删除「${group.name}」？`,
      description: "该班级会从班级目录移除。", submit: "删除班级", tone: "danger", context: { id } });
  }

  function editStudent(id, preferredClass) {
    const store = currentData();
    const student = store.students.find(item => item.id === id);
    const groups = demo.activeClasses(store);
    const selected = student ? student.currentClassId ?? "" : preferredClass || groups[0]?.id || "";
    openDialog({ kind: "student", title: student ? "修改学生资料" : "添加学生", submit: "保存", context: { id },
      body: field("name", "姓名", student?.name, "输入学生姓名")
        + field("studentNo", "学号", student?.studentNo, "4–32 位字母或数字", 32)
        + `<label class="field"><span>当前班级</span>${selectClass(groups, selected, 'name="classId"', student ? ["", "待分班"] : null)}</label>
          ${student ? '<p class="field-hint">课程成绩会继续按加入时的班级查看。</p>' : ""}` });
  }

  function saveStudent(form, values, id) {
    const store = currentData();
    const student = store.students.find(item => item.id === id);
    const { name, studentNo, classId } = values;
    if (!name) return setError(form, "学生姓名不能为空。");
    if (!/^[A-Za-z0-9]{4,32}$/.test(studentNo)) return setError(form, "学号须为 4–32 位字母或数字。");
    if ((!student || classId) && !demo.activeClasses(store).some(group => group.id === classId)) return setError(form, "请选择一个有效班级。");
    const duplicate = store.students.find(item => item.id !== id && item.studentNo.toLowerCase() === studentNo.toLowerCase());
    if (duplicate) {
      const group = demo.getClass(store, duplicate.currentClassId);
      return setError(form, `该学号已存在（当前班级：${group?.name ?? "待分班"}）。`);
    }
    if (student) {
      Object.assign(student, { name, studentNo, currentClassId: classId || null });
      persist(store);
      closeDialog();
      render();
      return notify("学生资料已更新");
    }
    if ([...store.teachers, ...store.students].some(item => item.username.toLowerCase() === studentNo.toLowerCase())) {
      return setError(form, "该学号已用作登录账号。");
    }
    const password = demo.initialPassword(studentNo);
    store.students.push({ id: newId("student"), name, studentNo, username: studentNo, password, role: "STUDENT", currentClassId: classId });
    persist(store);
    render();
    openDialog({ kind: "notice", title: "学生账号已创建", description: "请将这次显示的初始登录凭据交给学生。",
      body: `<dl class="credential-box"><div><dt>账号</dt><dd>${h(studentNo)}</dd></div><div><dt>初始密码</dt><dd>${h(password)}</dd></div></dl>` });
  }

  function addMemberModal(batch, preferredClass) {
    const groups = demo.activeClasses(currentData());
    openDialog({
      kind: batch ? "batch-member" : "member",
      title: batch ? "按班加入" : "单独加入",
      description: batch ? "从当前班级目录选择整个班级。" : "",
      submit: "加入课程",
      body: batch ? `<label class="field"><span>选择班级</span>${selectClass(groups, preferredClass || groups[0]?.id, 'name="classId"')}</label>`
        : field("studentNo", "学生学号", "", "输入要加入的学生学号", 32),
    });
  }

  function addMember(store, course, student) {
    const previous = store.enrollments.find(member => member.courseId === course.id && member.studentId === student.id);
    if (previous?.status === "ACTIVE") return "该学生已在本课程中";
    if (!student.currentClassId) return "学生尚未分班";
    const classId = previous?.groupClassId ?? student.currentClassId;
    const key = demo.sheetKey(course.id, classId);
    const sheet = store.sheets[key];
    if (sheet?.status === "CONFIRMED") return "所在分组成绩已确认";
    if (previous) previous.status = "ACTIVE";
    else store.enrollments.push(demo.makeEnrollment(course.id, student.id, classId));
    if (sheet) sheet.version += 1;
    return "";
  }

  function saveMembers(form, values, batch) {
    const { data: store, course } = getView();
    if (!course) return setError(form, "课程不存在。");
    if (!batch) {
      const student = store.students.find(item => item.studentNo.toLowerCase() === values.studentNo.toLowerCase());
      if (!student) return setError(form, "未找到该学生。");
      const issue = addMember(store, course, student);
      if (issue) return setError(form, `${issue}。`);
      persist(store);
      closeDialog();
      if (route.state) resetState();
      else render();
      return notify(`已加入 ${student.name}`);
    }
    if (!demo.activeClasses(store).some(group => group.id === values.classId)) return setError(form, "请选择一个有效班级。");
    const addedCandidates = store.students.filter(student => student.currentClassId === values.classId);
    const skipped = addedCandidates.map(student => ({ student, issue: addMember(store, course, student) })).filter(item => item.issue);
    const added = addedCandidates.length - skipped.length;
    persist(store);
    render();
    const body = skipped.length ? `<ul class="dialog-list">${skipped.map(({ student, issue }) =>
      `<li><strong>${h(student.name)} <span class="mono">${h(student.studentNo)}</span></strong><span>${h(issue)}</span></li>`,
    ).join("")}</ul>` : "";
    openDialog({ kind: "notice", title: `新增 ${added} 人，跳过 ${skipped.length} 人`,
      description: addedCandidates.length ? "按班加入结果" : "该班暂无学生。", body });
  }

  function openRemoveMember(id) {
    const ctx = getView();
    const row = demo.memberRows(ctx.data, ctx.course.id).find(item => item.student.id === id);
    if (!row) return;
    const sheet = demo.getSheet(ctx.data, ctx.course.id, row.member.groupClassId);
    if (sheet.status === "CONFIRMED") {
      return openDialog({ kind: "notice", title: "无法移出成员", description: "该班成绩已确认，不能移出成员。" });
    }
    if (row.score !== null) {
      return openDialog({ kind: "notice", title: "请先清空草稿成绩", description: `${row.student.name} 已有草稿成绩。清空并暂存后可移出。`,
        controls: button("取消", "close-dialog") + link("去成绩册", url("grades", [ctx.course.id, row.member.groupClassId]), "dark", "arrow-right") });
    }
    openDialog({ kind: "remove-member", title: `移出「${row.student.name}」？`,
      description: "学生将从本课程、成绩册和统计中移出。", context: { id }, submit: "移出成员", tone: "danger" });
  }

  function removeMember(form, id) {
    const ctx = getView();
    const row = demo.memberRows(ctx.data, ctx.course.id).find(item => item.student.id === id);
    if (!row) return setError(form, "该学生已经不在本课程中。");
    const key = demo.sheetKey(ctx.course.id, row.member.groupClassId);
    const sheet = ctx.data.sheets[key];
    if (sheet?.status === "CONFIRMED") return setError(form, "该班成绩已确认，不能移出成员。");
    if (row.score !== null) return setError(form, "请先清空该生草稿成绩并暂存。");
    row.member.status = "REMOVED";
    if (sheet) {
      delete sheet.scores[id];
      sheet.version += 1;
    }
    persist(ctx.data);
    closeDialog();
    render();
    notify("已移出课程成员");
  }

  function updateGrade(input) {
    const { draft } = getView();
    const id = input.dataset.score;
    const value = input.value;
    draft.values[id] = value;
    if (value === (draft.original[id] ?? "")) draft.changed.delete(id);
    else draft.changed.add(id);
    const parsed = demo.parseScore(value);
    const row = input.closest("tr");
    row.classList.toggle("invalid-row", !parsed.valid);
    input.setAttribute("aria-invalid", String(!parsed.valid));
    row.querySelector("[data-grade-error]").hidden = parsed.valid;
    row.querySelector("[data-grade-status]").innerHTML = views.gradeStatus(parsed.valid, parsed.score !== null);
    updateGradeSummary(draft);
  }

  function updateGradeSummary(draft) {
    const values = Object.values(draft.values).map(value => {
      const parsed = demo.parseScore(value);
      return parsed.valid ? parsed.score : null;
    });
    const counts = demo.countScores(values);
    root.querySelector("[data-unsaved]").hidden = !draft.changed.size;
    root.querySelector("[data-grade-tally]").textContent = `已录入 ${counts.entered} 人 / 共 ${counts.total} 人`;
    root.querySelector("[data-grade-hero]").innerHTML = `${counts.entered}<span> / ${counts.total}</span>`;
    root.querySelector(".sheet-progress progress").value = counts.entered;
    root.querySelector("[data-grade-next]").textContent = counts.unentered ? `还剩 ${counts.unentered} 人待录入` : "全部学生均已录入";
    root.querySelector('[data-filter-count="all"]').textContent = counts.total;
    root.querySelector('[data-filter-count="empty"]').textContent = counts.unentered;
    root.querySelector('[data-filter-count="entered"]').textContent = counts.entered;
  }

  function focusGrade(id) {
    closeDialog();
    gradeFilter = "all";
    render();
    const input = document.getElementById(`grade-${id}`);
    input?.focus();
    input?.scrollIntoView({ block: "nearest" });
  }

  function markConflict(ctx) {
    ctx.draft.conflict = true;
    closeDialog();
    render();
  }

  function saveSheet() {
    const ctx = getView();
    if (!ctx.sheet) return;
    if (ctx.sheet.status === "CONFIRMED") {
      draftStore().delete(ctx.key);
      render();
      return notify("该班成绩已确认，不可修改。", "amber");
    }
    const rows = demo.memberRows(ctx.data, ctx.course.id, ctx.group.id);
    const invalidRow = rows.find(row => !demo.parseScore(ctx.draft.values[row.student.id]).valid);
    if (invalidRow) {
      focusGrade(invalidRow.student.id);
      return notify(`${invalidRow.student.name}的分数须为 0–100 的整数`, "amber");
    }
    if (ctx.draft.version !== ctx.sheet.version) return markConflict(ctx);
    const scores = { ...ctx.sheet.scores };
    for (const id of ctx.draft.changed) {
      if (!rows.some(row => row.student.id === id)) continue;
      scores[id] = demo.parseScore(ctx.draft.values[id]).score;
    }
    ctx.data.sheets[ctx.key] = { ...ctx.sheet, scores, version: ctx.sheet.version + 1 };
    const summary = demo.countScores(rows.map(row => scores[row.student.id] ?? null));
    persist(ctx.data);
    draftStore().delete(ctx.key);
    render();
    notify(`已保存 ${summary.entered} 条，${summary.unentered} 人未录入`);
  }

  function showIncomplete(ctx) {
    const invalid = demo.memberRows(ctx.data, ctx.course.id, ctx.group.id).filter(({ score }) =>
      score === null || !Number.isInteger(score) || score < 0 || score > 100,
    );
    const empty = invalid.filter(row => row.score === null).length;
    openDialog({
      kind: "notice", title: empty === invalid.length ? `还有 ${empty} 名学生未录入` : "部分学生的成绩需要核对",
      description: "点击学生可返回录入位置。", body: `<ul class="dialog-list">${invalid.map(({ student, score }) =>
        `<li><button type="button" data-action="focus-grade" data-id="${h(student.id)}">
          <span><strong>${h(student.name)}</strong> <span class="mono">${h(student.studentNo)}</span></span>
          <span>${score === null ? "未录入" : "非法成绩"} ${icon("arrow-up-right")}</span>
        </button></li>`,
      ).join("")}</ul>`, controls: button("返回录入", "close-dialog", { look: "dark" }),
    });
  }

  function askConfirmSheet() {
    const ctx = getView();
    const count = demo.members(ctx.data, ctx.course.id, ctx.group.id).length;
    openDialog({ kind: "confirm-sheet", title: "最终确认班级成绩？",
      description: `${ctx.course.name} · ${ctx.group.name} · ${count} 人`,
      body: '<p>确认后，已暂存的成绩将向本班学生公布，成绩册和成员名单将锁定。</p>',
      submit: "确认并公布",
    });
  }

  function confirmSheet(form) {
    const ctx = getView();
    if (!ctx.sheet || ctx.sheet.status === "CONFIRMED") return setError(form, "该班成绩已确认。");
    if (ctx.draft.version !== ctx.sheet.version) return markConflict(ctx);
    if (ctx.draft.changed.size) return setError(form, "请先阶段性保存当前修改，再最终确认。");
    const rows = demo.memberRows(ctx.data, ctx.course.id, ctx.group.id);
    if (!rows.length) return setError(form, "该班没有成员，不能确认。");
    if (rows.some(({ score }) => score === null || !Number.isInteger(score) || score < 0 || score > 100)) return showIncomplete(ctx);
    ctx.data.sheets[ctx.key] = { ...ctx.sheet, version: ctx.sheet.version + 1, status: "CONFIRMED", confirmedAt: new Date().toISOString() };
    persist(ctx.data);
    draftStore().delete(ctx.key);
    closeDialog();
    render();
    notify("已确认并公布本班成绩");
  }

  function showLatestSheet() {
    const ctx = getView();
    const rows = demo.memberRows(ctx.data, ctx.course.id, ctx.group.id);
    const differences = rows.filter(row => ctx.draft.changed.has(row.student.id) && ctx.draft.values[row.student.id] !== String(row.score ?? ""));
    const body = differences.length ? `<ul class="dialog-list">${differences.map(({ student, score }) =>
      `<li><strong>${h(student.name)}</strong><span>最新记录 ${score ?? "未录入"} · 你的输入 ${h(ctx.draft.values[student.id] || "未录入")}</span></li>`,
    ).join("")}</ul>` : '<p>本次修改涉及的分数与最新记录一致。</p>';
    openDialog({ kind: "notice", title: `查看最新成绩 · v${ctx.sheet.version}`, body,
      description: ctx.sheet.status === "CONFIRMED" ? "此成绩册已在另一窗口确认。" : "核对分数后，可基于最新版本继续编辑。",
      controls: button("取消", "close-dialog") + button(ctx.sheet.status === "CONFIRMED" ? "查看已公布结果" : "保留输入并更新版本", "rebase-sheet", { look: "dark" }) });
  }

  function rebaseSheet() {
    const ctx = getView();
    const next = makeDraft(ctx.sheet, demo.memberRows(ctx.data, ctx.course.id, ctx.group.id));
    if (ctx.sheet.status !== "CONFIRMED") {
      for (const id of ctx.draft.changed) {
        if (!Object.hasOwn(next.values, id) || next.values[id] === ctx.draft.values[id]) continue;
        next.values[id] = ctx.draft.values[id];
        next.changed.add(id);
      }
    }
    draftStore().set(ctx.key, next);
    closeDialog();
    render();
    notify(`已切换到版本 v${next.version}`);
  }

  // 页面导航和弹窗使用事件委托；切换列表筛选时无需重绑按钮。
  document.addEventListener("click", event => {
    if (event.target.closest(".skip-link")) {
      event.preventDefault();
      root.querySelector("#main-content")?.focus();
      return;
    }
    const control = event.target.closest("[data-action]");
    if (!control) return;
    const { action, id, value } = control.dataset;
    switch (action) {
      case "close-dialog": closeDialog(); break;
      case "reset-state": resetState(); break;
      case "toggle-menu": menuOpen = !menuOpen; render(); break;
      case "logout": setSession(null); drafts.clear(); navigate("login"); break;
      case "demo-login": login(demo.getAccount(currentData(), id)); break;
      case "toggle-password": {
        const field = control.parentElement.querySelector("input");
        const showing = field.type === "password";
        field.type = showing ? "text" : "password";
        control.innerHTML = icon(showing ? "eye-slash" : "eye");
        control.setAttribute("aria-label", showing ? "隐藏密码" : "显示密码");
        break;
      }
      case "course-form": editCourse(id); break;
      case "class-form": editClass(id); break;
      case "delete-class": deleteClass(id); break;
      case "student-form": editStudent(id, value); break;
      case "member-form": addMemberModal(false); break;
      case "batch-form": addMemberModal(true, value); break;
      case "remove-member": openRemoveMember(id); break;
      case "grade-filter": gradeFilter = value; render(); break;
      case "save-sheet": saveSheet(); break;
      case "confirm-sheet": askConfirmSheet(); break;
      case "focus-grade": focusGrade(id); break;
      case "latest-sheet": showLatestSheet(); break;
      case "rebase-sheet": rebaseSheet(); break;
      default: break;
    }
  });

  document.addEventListener("input", event => {
    if (event.target.matches("[data-score]")) updateGrade(event.target);
  });

  document.addEventListener("change", event => {
    const control = event.target;
    if (control.id === "demo-state") {
      const params = { ...Object.fromEntries(route.params), state: control.value };
      navigate(route.page, route.parts, params);
    }
    if (control.dataset.select === "members-class") navigate("course", route.parts, { classId: control.value });
    if (control.dataset.select === "grade-class") navigate("grades", [route.parts[0], control.value]);
  });

  document.addEventListener("submit", event => {
    const form = event.target;
    const kind = form.dataset.form;
    if (!kind) return;
    event.preventDefault();
    const values = Object.fromEntries([...new FormData(form)].map(([key, value]) => [key, String(value).trim()]));
    if (kind === "login") {
      const store = currentData();
      const account = [...store.teachers, ...store.students].find(item =>
        item.username.toLowerCase() === values.username.toLowerCase() && item.password === values.password,
      );
      if (account) login(account);
      else setError(form, values.username && values.password ? "账号或密码不正确" : "请输入账号和密码。");
    } else if (kind === "course-search") {
      navigate("overview", [], { filter: route.params.get("filter"), q: values.q });
    } else if (kind === "student-search") {
      navigate("student", [], { filter: route.params.get("filter"), state: route.state, q: values.q });
    } else if (kind === "student-filter") {
      navigate("directory", [], { tab: "students", classId: values.classId, q: values.q });
    } else if (kind === "modal" && modal) {
      const id = modal.context.id;
      switch (modal.kind) {
        case "class": saveClass(form, values, id); break;
        case "course": saveCourse(form, values, id); break;
        case "student": saveStudent(form, values, id); break;
        case "member": saveMembers(form, values, false); break;
        case "batch-member": saveMembers(form, values, true); break;
        case "remove-member": removeMember(form, id); break;
        case "confirm-sheet": confirmSheet(form); break;
        case "delete-class": {
          const store = currentData();
          const error = classDeletionError(store, id);
          if (error) return setError(form, error);
          demo.getClass(store, id).deleted = true;
          persist(store);
          closeDialog();
          render();
          notify("已删除班级");
          break;
        }
        default: break;
      }
    }
  });

  dialog.addEventListener("close", () => {
    if (!dialog.open) {
      modal = null;
      dialog.replaceChildren();
    }
  });
  window.addEventListener("hashchange", activateRoute);
  window.addEventListener("storage", event => {
    if (event.key === demo.storageKey && !scenario && route.page !== "grades" && !dialog.open) render();
  });

  activateRoute();
})();
