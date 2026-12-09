"use strict";

window.GradeViews = (() => {
  const demo = window.GradeDemo;
  const pages = {
    login: { number: "P1", title: "登录", stories: "S01–S04" },
    overview: { number: "P2", title: "我的课程", stories: "S10 · S11 · S22" },
    directory: { number: "P3", title: "班级与学生", stories: "S05–S09" },
    course: { number: "P4", title: "课程与成员", stories: "S12–S14" },
    grades: { number: "P5", title: "成绩录入", stories: "S15–S19" },
    student: { number: "P6", title: "我的成绩", stories: "S20 · S21 · S23" },
  };

  const standardStates = [["", "常规"], ["loading", "加载中"], ["empty", "空结果"], ["error", "加载失败"], ["forbidden", "无权限"]];
  const gradeStates = [
    ["empty-sheet", "空成绩册"], ["partial", "部分录入"], ["invalid", "非法输入"], ["saved", "暂存成功"],
    ["incomplete", "确认被拒"], ["confirmed", "已确认只读"], ["conflict", "版本冲突"], ["no-members", "无成员"],
  ];
  const pageStates = {
    login: [...standardStates, ["invalid-credentials", "错误凭据"], ["expired", "会话过期"]],
    grades: [...standardStates, ...gradeStates],
    student: [...standardStates, ["unpublished", "未公布"], ["published-zero", "已公布 0 分"], ["not-enrolled", "未加入课程"]],
  };

  const h = value => String(value ?? "").replace(/[&<>"']/g, char => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[char]);
  const icon = name => `<i class="icon i-${name}" aria-hidden="true"></i>`;
  const statesFor = page => pageStates[page] ?? standardStates;

  // 原型的哈希路由可以在本地文件和 HTTP 预览中使用。
  function url(page, parts = [], params = {}) {
    const path = [page, ...parts].filter(Boolean).map(encodeURIComponent).join("/");
    const search = new URLSearchParams(Object.entries(params).filter(([, value]) => value)).toString();
    return `#/${path}${search ? `?${search}` : ""}`;
  }

  function button(label, action, options = {}) {
    const { look = "soft", glyph, id, value, extra = "", type = "button" } = options;
    return `<button class="button button--${look} ${extra}" type="${type}"${action ? ` data-action="${action}"` : ""}
      ${id ? `data-id="${h(id)}"` : ""} ${value ? `data-value="${h(value)}"` : ""}>${glyph ? icon(glyph) : ""}${h(label)}</button>`;
  }

  function link(label, href, look = "soft", glyph = "") {
    return `<a class="button button--${look}" href="${h(href)}">${glyph ? icon(glyph) : ""}${h(label)}</a>`;
  }

  function badge(label, tone = "neutral") {
    return `<span class="badge badge--${tone}"><span class="status-dot"></span>${h(label)}</span>`;
  }

  function sheetBadge(status) {
    if (status === "CONFIRMED") return badge("已确认", "green");
    if (status === "NONE") return badge("未开始");
    return badge("草稿", "amber");
  }

  function segmented(label, items) {
    return `<nav class="segmented" aria-label="${h(label)}">${items.map(item =>
      `<a href="${h(item.url)}"${item.active ? ' class="selected" aria-current="page"' : ""}>${h(item.label)}</a>`,
    ).join("")}</nav>`;
  }

  function option(value, label, selected) {
    return `<option value="${h(value)}"${value === selected ? " selected" : ""}>${h(label)}</option>`;
  }

  function selectClass(groups, selected, attrs = "", first = null) {
    return `<select ${attrs}>${first ? option(first[0], first[1], selected) : ""}
      ${groups.map(group => option(group.id, group.name, selected)).join("")}</select>`;
  }

  function logo() {
    return `<span class="brand-icon">${icon("graduation-cap")}</span>`;
  }

  function title(text, description = "", controls = "", breadcrumb = "") {
    return `<div class="page-head">
      <div class="page-head-copy">
        ${breadcrumb ? `<div class="breadcrumbs">${breadcrumb}</div>` : ""}
        <h1>${h(text)}</h1>
        ${description ? `<p>${h(description)}</p>` : ""}
      </div>
      ${controls ? `<div class="page-actions">${controls}</div>` : ""}
    </div>`;
  }

  function breadcrumbs(course, includeCourse) {
    return `<a href="${url("overview")}">我的课程</a>${icon("caret-right")}
      ${includeCourse ? `<a href="${url("course", [course.id])}">${h(course.name)}</a>${icon("caret-right")}<span>成绩录入</span>`
        : `<span>${h(course.name)}</span>`}`;
  }

  function overviewPath(ctx) {
    return url(ctx.account?.role === "STUDENT" ? "student" : ctx.account ? "overview" : "login");
  }

  function topbar(ctx) {
    const page = pages[ctx.route.page];
    const choices = statesFor(ctx.route.page).map(([key, label]) => option(key, label, ctx.route.state)).join("");
    const signedIn = ctx.route.page !== "login" && ctx.account;
    return `<header class="topbar">
      <div class="topbar-start">
        ${signedIn ? `<button type="button" class="icon-button mobile-menu" aria-label="${ctx.menuOpen ? "收起导航" : "展开导航"}"
          aria-controls="sidebar" aria-expanded="${ctx.menuOpen}" data-action="toggle-menu">${icon("list")}</button>` : ""}
        <a class="workspace-link" href="${overviewPath(ctx)}">${logo()}<span>高校成绩管理</span></a>
      </div>
      <div class="topbar-end">
        <span class="story-tag">${page.number} <span>· ${page.stories}</span></span>
        <label class="state-control"><span>演示状态</span><select id="demo-state" aria-label="演示状态">${choices}</select></label>
      </div>
    </header>`;
  }

  function navItem(label, href, glyph, active) {
    return `<a class="nav-item${active ? " active" : ""}" href="${h(href)}"${active ? ' aria-current="page"' : ""}>
      ${icon(glyph)}<span>${h(label)}</span></a>`;
  }

  function navigation(ctx) {
    const { route, account, menuOpen } = ctx;
    const teacher = account.role === "TEACHER";
    const coursesActive = ["overview", "course", "grades"].includes(route.page);
    return `<aside class="sidebar${menuOpen ? " sidebar--open" : ""}" id="sidebar">
      <div class="sidebar-title">${teacher ? "教师工作台" : "学生空间"}</div>
      <nav class="sidebar-links" aria-label="主要导航">
        ${teacher ? navItem("我的课程", url("overview"), "book-open", coursesActive)
          + navItem("班级与学生", url("directory"), "users", route.page === "directory")
          : navItem("我的成绩", url("student"), "list-checks", route.page === "student")}
      </nav>
      <div class="profile">
        <span class="avatar" aria-hidden="true">${h(account.name.slice(0, 1))}</span>
        <span class="profile-copy"><strong>${h(account.name)}</strong><small>${teacher ? "教师" : "学生"}</small></span>
        <button type="button" class="icon-button" aria-label="退出登录" title="退出登录" data-action="logout">${icon("sign-out")}</button>
      </div>
    </aside>
    ${menuOpen ? `<button type="button" class="menu-backdrop" aria-label="关闭导航" data-action="toggle-menu"></button>` : ""}`;
  }

  function problemPanel(kind, heading, description, control = "") {
    if (kind === "loading") {
      return `<section class="panel skeleton-panel" aria-busy="true" aria-label="正在加载">
        <span class="skeleton skeleton-title"></span><span class="skeleton skeleton-hero"></span>
        <span class="skeleton"></span><span class="skeleton"></span><span class="skeleton"></span>
        <p class="sr-only">正在加载页面数据</p>
      </section>`;
    }
    const glyphs = { error: "warning-circle", forbidden: "lock-key", empty: "tray", "not-found": "magnifying-glass" };
    return `<section class="panel problem-panel"><span class="problem-icon">${icon(glyphs[kind] ?? "tray")}</span>
      <h2>${h(heading)}</h2><p>${h(description)}</p>${control}</section>`;
  }

  function pageProblem(ctx) {
    const { route, problem } = ctx;
    const names = pages[route.page];
    const reset = (label = "重试") => button(label, "reset-state", { glyph: "arrow-clockwise" });
    const safe = link(route.page === "student" ? "返回我的成绩" : "返回工作入口", overviewPath(ctx), "soft", "arrow-left");
    const empty = {
      overview: ["还没有课程", "创建课程后就可以加入学生并录入成绩。", button("新建课程", "course-form", { look: "dark", glyph: "plus" })],
      directory: ["暂无班级与学生", "先新建班级，再添加学生。", button("新建班级", "class-form", { look: "dark", glyph: "plus" })],
      course: ["课程还没有成员", "按班级或学号加入参加课程的学生。", button("加入成员", "member-form", { look: "dark", glyph: "plus" })],
      grades: ["该班还没有学生", "先去课程成员里加入学生。", ctx.course ? link("去课程成员", url("course", [ctx.course.id]), "soft", "arrow-right") : safe],
      student: ["暂未加入课程", "加入课程后可以在这里查看公布状态。", reset("重新查看")],
    };
    let panel;
    if (problem === "loading") panel = problemPanel("loading");
    else if (problem === "empty") panel = problemPanel("empty", ...empty[route.page]);
    else if (problem === "error") panel = problemPanel("error", "加载失败", "本次未能读取页面数据，请重试。", reset());
    else if (problem === "forbidden") {
      panel = problemPanel("forbidden", ["course", "grades"].includes(route.page) ? "无权访问该课程" : "无权访问此页面",
        "当前登录账号没有访问权限。", safe);
    } else panel = problemPanel("not-found", route.page === "student" ? "未找到这门课程" : "页面数据不存在",
      route.page === "student" ? "你尚未加入该课程。" : "这条课程或班级记录不可用。", safe);
    return title(names.title) + panel;
  }

  function loginPage(ctx) {
    const state = ctx.route.state;
    const notice = {
      "invalid-credentials": "账号或密码不正确",
      expired: "会话已过期，请重新登录。",
      forbidden: "请使用有权限的账号登录。",
      empty: "请输入账号和密码。",
    }[state];
    return `<main class="login-layout" id="main-content" tabindex="-1">
      ${state === "loading" ? problemPanel("loading")
      : state === "error" ? problemPanel("error", "登录页面加载失败", "请重试后继续登录。", button("重试", "reset-state", { glyph: "arrow-clockwise" }))
      : `<section class="panel login-panel">
          <h1>登录</h1>
          <form data-form="login" novalidate>
            ${notice ? `<div class="form-alert ${state === "empty" ? "form-alert--neutral" : ""}" role="alert">${icon("info")}${h(notice)}</div>` : ""}
            <div class="form-alert" data-form-error hidden></div>
            <label class="field"><span>账号</span><input name="username" autocomplete="username" placeholder="输入工号或学号" maxlength="32"></label>
            <label class="field"><span>密码</span><span class="password-field"><input name="password" type="password" autocomplete="current-password" placeholder="输入密码" maxlength="32">
              <button type="button" class="icon-button" data-action="toggle-password" aria-label="显示密码">${icon("eye")}</button></span></label>
            ${button("登录", "", { look: "dark", glyph: "arrow-right", type: "submit", extra: "login-submit" })}
          </form>
          <div class="demo-login">
            <span>演示账号</span><div>${button("教师 · 王老师", "demo-login", { id: "t1", glyph: "chalkboard-teacher" })}
            ${button("学生 · 张一", "demo-login", { id: "s01", glyph: "student" })}</div>
          </div>
      </section>`}
    </main>`;
  }

  function statsRow(items, cls = "metric-strip") {
    return `<dl class="${cls}">${items.map(([label, value]) => `<div><dt>${h(label)}</dt><dd>${h(value)}</dd></div>`).join("")}</dl>`;
  }

  function progress(value, max, label, cls = "") {
    return `<progress class="progress ${cls}" value="${value}" max="${max || 1}" aria-label="${h(label)}"></progress>`;
  }

  function stageBar(parts) {
    return `<div class="stage-bar" aria-hidden="true">${parts.map(([value, label], index) => value > 0
      ? `<span class="stage-bar-${index}" style="flex-grow:${value}" title="${h(label)}"></span>` : "").join("")}</div>
      <div class="stage-legend">${parts.map(([value, label], index) => `<span><i class="stage-dot stage-dot-${index}"></i>${h(label)} ${value}</span>`).join("")}</div>`;
  }

  // 总览和课程明细从成绩册成员实时聚合。
  function overviewPage(ctx) {
    const { data, account, route } = ctx;
    const activeFilter = route.params.get("filter") || "all";
    const q = route.params.get("q") ?? "";
    const filterUrl = filter => url("overview", [], { filter: filter === "all" ? "" : filter, q });
    const own = demo.ownedCourses(data, account.id).map(course => ({ course, stats: demo.courseStats(data, course) }));
    const items = own.filter(({ course, stats }) => {
      const matchesQuery = `${course.code} ${course.name}`.toLowerCase().includes(q.toLowerCase());
      const matchesStatus = activeFilter === "draft" ? stats.total > 0 && !stats.allConfirmed
        : activeFilter === "confirmed" ? stats.allConfirmed : true;
      return matchesQuery && matchesStatus;
    });
    const summary = items.reduce((sum, { stats }) => {
      for (const key of ["total", "entered", "unentered", "failed", "confirmed"]) sum[key] += stats[key];
      return sum;
    }, { total: 0, entered: 0, unentered: 0, failed: 0, confirmed: 0 });
    const groups = items.flatMap(({ course, stats }) => stats.groups.map(group => ({ ...group, course })))
      .sort((a, b) => Number(a.status === "CONFIRMED") - Number(b.status === "CONFIRMED") || b.unentered - a.unentered);
    const kpis = [
      ["课程数", items.length],
      ["涉及班级", new Set(groups.map(group => group.id)).size],
      ["待确认成绩册", groups.filter(group => group.status !== "CONFIRMED").length],
      ["不及格", summary.failed],
    ];
    const cases = [["all", "全部课程"], ["draft", "待确认"], ["confirmed", "已确认"]].map(([id, label]) => ({
      label, url: filterUrl(id), active: activeFilter === id,
    }));
    const search = `<form class="search-field" data-form="course-search">${icon("magnifying-glass")}
      <input name="q" type="search" value="${h(q)}" placeholder="搜索课程名称或代码" aria-label="搜索课程名称或代码">
      <button class="sr-only" type="submit">搜索</button></form>`;

    return title("我的课程", "",
      search + button("新建课程", "course-form", { look: "dark", glyph: "plus" }))
      + segmented("课程状态筛选", cases)
      + (items.length ? `<div class="overview-grid">
        <section class="panel courses-panel" aria-labelledby="overview-courses-heading">
          <div class="panel-heading"><h2 id="overview-courses-heading">课程清单</h2></div>
          <div class="course-items">${items.map(({ course, stats }) => courseCard(course, stats)).join("")}</div>
        </section>
        ${statsRow(kpis, "metric-strip dashboard-kpis")}
        <section class="olive-card overview-hero">
          <header><h2>录入概况</h2></header>
          <div class="hero-value"><strong>${summary.entered}<span> / ${summary.total}</span></strong><span>已录入</span></div>
          ${stageBar([[summary.confirmed, "已确认"], [summary.entered - summary.confirmed, "草稿已录"], [summary.unentered, "未录入"]])}
        </section>
        <section class="panel progress-panel">
          <div class="panel-heading"><h2>班级成绩册</h2></div>
          <div class="progress-list">${groups.length ? groups.map(group => `<a class="progress-item" href="${url("grades", [group.course.id, group.id])}">
            <div class="progress-label"><span>${h(group.course.name)} <small>· ${h(group.name)}</small></span><strong>${group.entered}<small> / ${group.total}</small></strong></div>
            ${progress(group.entered, group.total, `${group.course.name} ${group.name} 录入进度`, group.status === "CONFIRMED" ? "progress--olive" : "")}
            <span class="progress-meta">${group.status === "CONFIRMED" ? "已确认" : group.unentered ? `${group.unentered} 人待录入` : "可确认"} ${icon("caret-right")}</span>
          </a>`).join("") : `<p class="muted">加入成员后会显示分班进度。</p>`}</div>
        </section>
      </div>` : problemPanel("empty", q || activeFilter !== "all" ? "没有匹配的课程" : "还没有课程",
      q || activeFilter !== "all" ? "调整关键词或课程状态后再试。" : "新建一门由你负责的课程。", q || activeFilter !== "all"
        ? link("查看全部课程", url("overview"), "soft", "arrow-left")
        : button("新建课程", "course-form", { glyph: "plus", look: "dark" })));
  }

  function courseCard(course, stats) {
    const state = stats.allConfirmed ? "CONFIRMED" : stats.total ? "DRAFT" : "NONE";
    return `<a class="course-card" href="${url("course", [course.id])}" aria-label="${h(course.name)}">
      <div class="course-card-header"><small class="course-card-code mono">${h(course.code)}</small>${sheetBadge(state)}</div>
      <div class="course-card-copy"><strong>${h(course.name)}</strong></div>
      <div class="course-card-footer">
        ${statsRow([["人数", stats.total], ["未录入", stats.unentered], ["不及格", stats.failed]], "course-stats")}
        <span class="course-arrow" aria-hidden="true">${icon("caret-right")}</span>
      </div>
    </a>`;
  }

  function directoryPage(ctx) {
    const { data, route } = ctx;
    const studentsTab = route.params.get("tab") === "students";
    const groupId = route.params.get("classId") ?? "";
    const q = route.params.get("q") ?? "";
    const groups = demo.activeClasses(data);
    const tabs = segmented("目录类别", [
      { label: "班级", url: url("directory"), active: !studentsTab },
      { label: "学生", url: url("directory", [], { tab: "students" }), active: studentsTab },
    ]);
    const add = studentsTab ? button("添加学生", "student-form", { look: "dark", glyph: "user-plus", value: groupId })
      : button("新建班级", "class-form", { look: "dark", glyph: "plus" });
    const summary = studentsTab
      ? `<form class="toolbar" data-form="student-filter">
          <label class="search-field">${icon("magnifying-glass")}<input name="q" type="search" placeholder="搜索姓名或学号" aria-label="搜索姓名或学号" value="${h(q)}"></label>
          <label class="select-field"><span class="sr-only">当前班级</span>${selectClass(groups, groupId, 'name="classId" aria-label="当前班级筛选"', ["", "全部班级"])}</label>
          ${button("查询", "", { type: "submit" })}${q || groupId ? link("重置", url("directory", [], { tab: "students" }), "text") : ""}
        </form>` : "";
    const filtered = data.students.filter(student =>
      (!groupId || student.currentClassId === groupId) && `${student.name} ${student.studentNo}`.toLowerCase().includes(q.toLowerCase()),
    ).sort((left, right) => left.studentNo.localeCompare(right.studentNo, "zh-CN"));

    const table = studentsTab
      ? (filtered.length ? tableOf("学生目录", ["学号", "姓名", "当前班级", "操作"], filtered.map(student => `<tr>
        <td class="mono">${h(student.studentNo)}</td><td><strong>${h(student.name)}</strong></td>
        <td>${h(demo.getClass(data, student.currentClassId)?.name ?? "待分班")}</td>
        <td>${button("修改资料", "student-form", { id: student.id, look: "text" })}</td>
      </tr>`)) : problemPanel("empty", "未找到学生", "调整学号、姓名或班级后再试。",
        link("查看全部学生", url("directory", [], { tab: "students" }), "soft", "arrow-left")))
      : (groups.length ? tableOf("班级目录", ["班级", "当前学生", "操作"], groups.map(group => `<tr>
        <td><span class="table-name">${icon("users-three")}<strong>${h(group.name)}</strong></span></td>
        <td class="mono">${data.students.filter(student => student.currentClassId === group.id).length} 人</td>
        <td><div class="table-actions">${link("查看学生", url("directory", [], { tab: "students", classId: group.id }), "text")}
          ${button("改名", "class-form", { id: group.id, look: "text" })}
          ${button("删除", "delete-class", { id: group.id, look: "text", extra: "danger-text" })}</div></td>
      </tr>`)) : problemPanel("empty", "还没有班级", "新建班级后可添加学生。", add));

    return title("班级与学生", "维护教师共享的班级与学生目录。", add) + tabs
      + `<section class="panel table-panel">${summary}${table}</section>`;
  }

  function tableOf(label, columns, rows) {
    return `<div class="table-wrap"><table aria-label="${h(label)}"><thead><tr>
      ${columns.map(column => `<th scope="col">${h(column)}</th>`).join("")}</tr></thead>
      <tbody>${rows.join("")}</tbody></table></div>`;
  }

  function coursePage(ctx) {
    const { route, course, data } = ctx;
    const stats = demo.courseStats(data, course);
    const groupId = route.params.get("classId") || "";
    const groups = demo.sheetClasses(data, course.id);
    const rows = demo.memberRows(data, course.id, groupId);
    const add = button("单独加入", "member-form", { glyph: "user-plus" })
      + button("按班加入", "batch-form", { glyph: "users-three", look: "dark", value: groupId });
    const edit = button("编辑课程", "course-form", { glyph: "pencil-simple", id: course.id });
    return title(course.name, course.code, edit, breadcrumbs(course, false))
      + statsRow([["课程成员", stats.total], ["未录入", stats.unentered], ["不及格", stats.failed]])
      + `<div class="detail-grid">
        <section class="panel table-panel">
          <div class="panel-heading section-heading"><div><h2>课程成员</h2><p>按加入课程时的班级查询</p></div><div class="toolbar-actions">${add}</div></div>
          <div class="toolbar">
            ${selectClass(groups, groupId, 'data-select="members-class" aria-label="课程成员班级筛选"', ["", "全部班级"])}
            <span class="muted">${rows.length} 位成员</span>
          </div>
          ${rows.length ? tableOf("课程成员", ["学号", "姓名", "加入时班级", "成绩", "操作"], rows.map(({ member, student, score }) => `<tr>
            <td class="mono">${h(student.studentNo)}</td><td><strong>${h(student.name)}</strong></td>
            <td>${h(demo.getClass(data, member.groupClassId)?.name)}</td>
            <td>${score === null ? '<span class="muted">未录入</span>' : `<span class="mono">${score}</span>`}</td>
            <td>${button("移出", "remove-member", { id: student.id, look: "text" })}</td>
          </tr>`)) : problemPanel("empty", "暂无课程成员", "选择按班加入，或按学号加入一位学生。", add)}
        </section>
        <aside class="panel group-panel">
          <div class="panel-heading"><div><h2>班级成绩册</h2><p>选择班级录入或查看</p></div><span class="panel-icon">${icon("notebook")}</span></div>
          <div class="group-links">${groups.map(group => {
            const info = stats.groups.find(item => item.id === group.id);
            return `<a class="group-link" href="${url("grades", [course.id, group.id])}">
              <span><strong>${h(group.name)}</strong><small>${info?.total ? `${info.total} 位成员` : "暂无成员"}</small></span>
              ${sheetBadge(info?.status ?? "NONE")}${icon("caret-right")}
            </a>`;
          }).join("")}</div>
        </aside>
      </div>`;
  }

  function gradesPage(ctx) {
    const { route, course, data, group, sheet, draft, conflict, unsaved, filter } = ctx;
    const readonly = sheet.status === "CONFIRMED";
    const rows = demo.memberRows(data, course.id, group.id);
    const counts = demo.countScores(rows.map(row => {
      const result = demo.parseScore(draft.values[row.student.id]);
      return result.valid ? result.score : null;
    }));
    const gradeTabs = [["all", "全部"], ["empty", "未录入"], ["entered", "已录入"]];
    const filtered = rows.filter(row => {
      const value = demo.parseScore(draft.values[row.student.id]);
      const entered = value.valid && value.score !== null;
      return filter === "empty" ? !entered : filter === "entered" ? entered : true;
    });
    const gradeClassPicker = `<label class="grade-class-picker">${icon("users-three")}<span class="sr-only">成绩册班级</span>
      ${selectClass(demo.sheetClasses(data, course.id), group.id, 'data-select="grade-class" aria-label="选择成绩册班级"')}</label>`;

    const actions = readonly || !rows.length ? "" :
      button("阶段性保存", "save-sheet", { glyph: "floppy-disk" }) + button("最终确认", "confirm-sheet", { look: "dark", glyph: "check-circle" });
    const heading = title("成绩录入", `${course.code} · ${course.name}`, actions, breadcrumbs(course, true));
    const controls = `<div class="grade-tools">${gradeClassPicker}${sheetBadge(sheet.status)}
      <span class="version-tag">版本 v${draft.version}</span>
      <span class="unsaved" data-unsaved${unsaved ? "" : " hidden"}>${icon("pencil-simple")} 有未保存的修改</span>
      ${readonly ? `<span class="muted confirmed-time">公布于 ${h(demo.formatTime(sheet.confirmedAt))}</span>` : ""}
    </div>`;
    if (!rows.length) {
      return heading + controls + problemPanel("empty", "该班还没有学生", "先去课程成员里加入学生。",
        link("去课程成员", url("course", [course.id]), "dark", "arrow-right"));
    }

    const notice = conflict ? `<div class="inline-notice inline-notice--warning" role="alert">
      ${icon("warning-circle")}<span><strong>该班成绩已被更新，请刷新后重新提交</strong><small>页面保留了你刚填的内容。</small></span>
      ${button("查看最新", "latest-sheet", { glyph: "arrow-clockwise" })}</div>` : "";
    const tabs = `<div class="segmented" role="group" aria-label="录入状态筛选">${gradeTabs.map(([id, label]) =>
      `<button type="button" data-action="grade-filter" data-value="${id}" aria-pressed="${filter === id}">${label} <span data-filter-count="${id}">${id === "all" ? counts.total : id === "empty" ? counts.unentered : counts.entered}</span></button>`,
    ).join("")}</div>`;

    return heading + controls + notice + `<div class="detail-grid grades-grid">
      <section class="panel table-panel grade-panel">
        <div class="panel-heading section-heading"><div><h2>学生名单</h2><p data-grade-tally>已录入 ${counts.entered} 人 / 共 ${counts.total} 人</p></div>${tabs}</div>
        ${filtered.length ? tableOf("班级成绩录入", ["学号", "姓名", "分数", "录入状态"], filtered.map(row => gradeRow(row, draft, readonly)))
          : problemPanel("empty", "没有符合条件的学生", "可切回全部名单。", button("查看全部", "grade-filter", { value: "all" }))}
      </section>
      <aside class="grade-aside">
        <section class="olive-card sheet-hero">
          <header><span>本班录入进度</span><span class="hero-icon">${icon(readonly ? "lock-key" : "list-checks")}</span></header>
          <div class="hero-value"><strong data-grade-hero>${counts.entered}<span> / ${counts.total}</span></strong></div>
          <div class="sheet-progress">${progress(counts.entered, counts.total, "班级录入进度", "progress--light")}</div>
          <p data-grade-next>${readonly ? "本班成绩已确认并公布" : counts.unentered ? `还剩 ${counts.unentered} 人待录入` : "全部学生均已录入"}</p>
        </section>
        <section class="panel grade-note">${icon(readonly ? "lock-key" : "info")}
          <div><h2>${readonly ? "成绩已锁定" : "录入规则"}</h2>
          <p>${readonly ? "该班成绩仅供查看。" : "分数为 0–100 的整数。留空表示未录入，暂存后可继续填写。"}</p></div>
        </section>
      </aside>
    </div>`;
  }

  function gradeRow(row, draft, readonly) {
    const { student } = row;
    const raw = draft.values[student.id] ?? "";
    const result = demo.parseScore(raw);
    const isEntered = result.valid && result.score !== null;
    const fieldId = `grade-${student.id}`;
    return `<tr data-grade-row="${h(student.id)}"${result.valid ? "" : ' class="invalid-row"'}>
      <td class="mono">${h(student.studentNo)}</td><td><strong>${h(student.name)}</strong></td>
      <td class="grade-cell">${readonly
        ? `<span class="readonly-score mono">${row.score ?? "未录入"}</span>`
        : `<input class="score-input mono" type="text" inputmode="numeric" maxlength="6"
            id="${fieldId}" data-score="${h(student.id)}" value="${h(raw)}" placeholder="未录入"
            aria-label="${h(student.name)}的分数" aria-describedby="${fieldId}-error" aria-invalid="${!result.valid}">
          <small class="field-error" id="${fieldId}-error" data-grade-error${result.valid ? " hidden" : ""}>成绩须为 0–100 的整数</small>`}</td>
      <td data-grade-status>${readonly ? badge("已确认", "green") : gradeStatus(result.valid, isEntered)}</td>
    </tr>`;
  }

  function gradeStatus(valid, entered) {
    return !valid ? badge("非法分数", "red") : entered ? badge("已录入", "green") : badge("未录入");
  }

  const hasPublishedScore = item => item.published && Number.isInteger(item.score) && item.score >= 0 && item.score <= 100;

  // 每门课是一条独立记录，位置对应同一分数刻度。缺少公布分数时不创建图形。
  function studentScoreChart(courses, selected, courseUrl) {
    const signature = courses.map(item => `${item.id}:${item.score}`).join("|");
    return `<section class="panel student-chart" aria-labelledby="student-chart-title">
      <div class="panel-heading chart-heading">
        <h2 id="student-chart-title">课程成绩</h2>
        ${courses.length ? '<span class="chart-key"><i aria-hidden="true"></i>及格线 60 分</span>' : ""}
      </div>
      ${courses.length ? `<div class="score-chart" data-student-chart="${h(signature)}">
        <div class="chart-axis" aria-hidden="true">
          <span>课程</span><div class="chart-scale">${[0, 20, 40, 60, 80, 100].map(tick =>
            `<span style="--tick:${tick}%">${tick}</span>`,
          ).join("")}</div><span>分数</span>
        </div>
        <ul class="chart-list">${courses.map(item => {
          const failed = item.score < 60;
          const active = selected?.id === item.id;
          return `<li><a class="chart-row${failed ? " chart-row--low" : ""}" href="${courseUrl(item.id)}"
            ${active ? 'aria-current="true"' : ""} aria-label="${h(item.name)}，${item.score} 分，${failed ? "未及格" : "及格"}">
            <span class="chart-course" title="${h(item.name)}">${h(item.name)}</span>
            <span class="chart-track" aria-hidden="true" style="--score:${item.score}%">
              <span class="chart-bar"><span class="chart-marker"></span></span>
            </span>
            <strong class="chart-score mono" aria-hidden="true">${item.score}</strong>
          </a></li>`;
        }).join("")}</ul>
      </div>` : `<div class="chart-empty">
        <span class="panel-icon">${icon("clock")}</span><p>当前范围暂无已公布成绩</p>
      </div>`}
    </section>`;
  }

  function studentPublication(courses, selected) {
    const published = courses.filter(item => item.published).length;
    const pending = courses.length - published;
    const failed = courses.filter(item => hasPublishedScore(item) && item.score < 60).length;
    return `<aside class="panel publication-panel">
      <h2>公布情况</h2>
      <div class="publication-total mono"><strong>${published}</strong><span> / ${courses.length} 门已公布</span></div>
      ${progress(published, courses.length, "课程公布进度", "progress--olive")}
      ${statsRow([["未公布", pending], ["已公布中未及格", failed]], "publication-stats")}
      ${selected ? `<div class="selected-grade" id="selected-grade" tabindex="-1">
        <div><strong>${h(selected.name)}</strong><small>公布于 ${h(demo.formatTime(selected.confirmedAt))}</small></div>
        <strong class="mono">${selected.score}<span> 分</span></strong>
      </div>` : ""}
    </aside>`;
  }

  function studentRecord(item, selected, courseUrl) {
    const showScore = hasPublishedScore(item);
    return `<tr${selected?.id === item.id ? ' class="selected-record"' : ""}>
      <td><div class="student-record-name">
        ${showScore ? `<a href="${courseUrl(item.id)}" aria-label="查看${h(item.name)}成绩">${h(item.name)}</a>` : `<strong>${h(item.name)}</strong>`}
        <small>${h(item.code)}<span class="student-teacher-inline"> · ${h(item.teacherName)}</span></small>
      </div></td>
      <td>${h(item.teacherName)}</td>
      <td>${item.published ? badge("已公布", "green") : badge("未公布")}</td>
      <td>${showScore ? `<span class="record-score${item.score < 60 ? " record-score--low" : ""}">
        <strong class="mono">${item.score}</strong><small>${item.score < 60 ? "未及格" : "及格"}</small>
      </span>` : '<span class="muted">—</span>'}</td>
    </tr>`;
  }

  function studentPage(ctx) {
    const { route, account, data } = ctx;
    const courses = demo.studentCourses(data, account.id);
    const filter = route.state === "unpublished" ? "unpublished" : route.params.get("filter") || "all";
    const q = route.params.get("q") ?? "";
    const query = q.toLowerCase();
    const visible = courses.filter(item => {
      const statusMatches = filter === "all" || item.published === (filter === "published");
      return statusMatches && `${item.name} ${item.code}`.toLowerCase().includes(query);
    });
    const plotted = visible.filter(hasPublishedScore);
    const selected = plotted.find(item => item.id === route.parts[0])
      ?? (route.state === "published-zero" ? plotted.find(item => item.score === 0) : null);
    const courseUrl = id => url("student", [id], {
      filter: filter === "all" ? "" : filter, q, state: route.state === "published-zero" ? route.state : "",
    });
    const tabs = segmented("成绩公布状态", [["all", "全部课程"], ["published", "已公布"], ["unpublished", "未公布"]].map(([key, name]) => ({
      label: name, active: filter === key, url: url("student", [], { filter: key === "all" ? "" : key, q }),
    })));
    const search = `<form class="search-field student-search" data-form="student-search">
      <input name="q" type="search" value="${h(q)}" placeholder="课程名称或代码" aria-label="搜索课程名称或代码">
      <button class="icon-button" type="submit" aria-label="搜索课程" title="搜索课程">${icon("magnifying-glass")}</button>
    </form>`;
    const heading = title("我的成绩", `学号 ${account.studentNo}`, courses.length ? search : "");
    if (!courses.length) {
      return heading + problemPanel("empty", "暂未加入课程", "加入课程后可在这里查看成绩。");
    }
    if (!visible.length) {
      return heading + tabs + problemPanel("empty", "没有匹配的课程", "调整关键词或公布状态后再试。",
        link("清除筛选", url("student"), "soft"));
    }

    return heading + tabs + `<div class="student-grid">
      ${studentScoreChart(plotted, selected, courseUrl)}
      ${studentPublication(courses, selected)}
    </div>
    <section class="panel table-panel student-records">
      <div class="panel-heading section-heading"><h2>课程明细</h2><span class="muted">${visible.length} 门课程</span></div>
      ${tableOf("课程成绩明细", ["课程", "任课教师", "公布状态", "成绩"], visible.map(item => studentRecord(item, selected, courseUrl)))}
    </section>`;
  }

  function render(ctx) {
    const content = ctx.route.page === "login" ? loginPage(ctx)
      : ctx.problem ? pageProblem(ctx)
      : { overview: overviewPage, directory: directoryPage, course: coursePage, grades: gradesPage, student: studentPage }[ctx.route.page](ctx);
    const student = ctx.account?.role === "STUDENT";
    return `<a class="skip-link" href="#main-content">跳到主要内容</a>${topbar(ctx)}
      ${ctx.route.page === "login" ? content
        : `<div class="workspace${student ? " workspace--student" : ""}">
          ${navigation(ctx)}<main class="main-content" id="main-content" tabindex="-1">${content}</main></div>`}`;
  }

  return {
    pages, gradeStates, statesFor, url, h, icon, badge, button, link, render,
    gradeStatus, option, selectClass,
  };
})();
