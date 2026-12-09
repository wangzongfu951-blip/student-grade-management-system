"use strict";

window.GradeDemo = (() => {
  const storageKey = "grade-management-prototype-data-v1";
  const sheetKey = (courseId, classId) => `${courseId}/${classId}`;

  // 两位教师与八名学生对应交付包中的演示账号。
  function createData() {
    const roster = [
      ["s01", "24068240101", "张一", "2401"],
      ["s02", "24068240102", "张二", "2401"],
      ["s03", "24068240103", "张三", "2401"],
      ["s04", "24068240104", "张四", "2401"],
      ["s05", "24068240105", "张五", "2401"],
      ["s06", "24068240201", "李一", "2402"],
      ["s07", "24068240202", "李二", "2402"],
      ["s08", "24068240203", "李三", "2402"],
    ];

    const students = roster.map(([id, studentNo, name, currentClassId]) => ({
      id, studentNo, name, currentClassId, username: studentNo, password: initialPassword(studentNo), role: "STUDENT",
    }));
    const group2401 = students.slice(0, 5).map(student => student.id);
    return addPublishedExamples({
      teachers: [
        { id: "t1", name: "王老师", username: "T1001", password: "123456", role: "TEACHER" },
        { id: "t2", name: "李老师", username: "T1002", password: "123456", role: "TEACHER" },
      ],
      classes: [
        { id: "2401", name: "软件工程 2401 班" },
        { id: "2402", name: "软件工程 2402 班" },
        { id: "2403", name: "软件工程 2403 班" },
      ],
      students,
      courses: [
        { id: "cs201", code: "CS201", name: "数据结构", teacherId: "t1" },
        { id: "cs203", code: "CS203", name: "编译原理", teacherId: "t1" },
        { id: "cs204", code: "CS204", name: "数据库原理", teacherId: "t1" },
        { id: "cs202", code: "CS202", name: "操作系统", teacherId: "t2" },
      ],
      enrollments: [
        ...group2401.map(id => makeEnrollment("cs201", id, "2401")),
        makeEnrollment("cs201", "s06", "2402"),
        ...group2401.map(id => makeEnrollment("cs203", id, "2401")),
        makeEnrollment("cs202", "s07", "2402"),
      ],
      sheets: {
        "cs201/2401": makeSheet("cs201", "2401", { s01: 78, s02: 55, s03: 92 }, 3),
        "cs201/2402": makeSheet("cs201", "2402", { s06: 0 }, 1),
        "cs203/2401": makeSheet("cs203", "2401", { s01: 0, s02: 76, s03: 59, s04: 92, s05: 61 }, 2, "2026-11-17T06:20:00Z"),
      },
    });
  }

  // 给张一补齐可比较的已公布课程。旧版浏览器数据也可以增量加入示例。
  function addPublishedExamples(data) {
    if (data.studentExamplesAdded) return data;
    data.studentExamplesAdded = true;
    const student = data.students.find(item => item.id === "s01");
    const group = data.classes.find(item => item.id === student?.currentClassId && !item.deleted);
    if (!group) return data;

    const examples = [
      ["cs211", "CS211", "Java Web 开发", 95],
      ["cs212", "CS212", "人工智能导论", 86],
      ["cs213", "CS213", "软件测试", 72],
    ];
    for (const [id, code, name, score] of examples) {
      if (data.courses.some(course => course.id === id || (course.teacherId === "t2" && course.code === code))) continue;
      data.courses.push({ id, code, name, teacherId: "t2" });
      data.enrollments.push(makeEnrollment(id, student.id, group.id));
      data.sheets[sheetKey(id, group.id)] = makeSheet(id, group.id, { [student.id]: score }, 1, "2026-11-17T06:20:00Z");
    }
    return data;
  }

  function initialPassword(studentNo) {
    return studentNo.slice(-6).padStart(6, "0");
  }

  function makeEnrollment(courseId, studentId, groupClassId) {
    return { courseId, studentId, groupClassId, status: "ACTIVE" };
  }

  function makeSheet(courseId, classId, scores = {}, version = 0, confirmedAt = null) {
    return { courseId, classId, version, scores, confirmedAt, status: confirmedAt ? "CONFIRMED" : "DRAFT" };
  }

  // 双窗口演示使用同一浏览器存储；禁用存储时当前窗口仍可操作。
  function readData(fallback) {
    try {
      const stored = localStorage.getItem(storageKey);
      if (stored) return addPublishedExamples(JSON.parse(stored));
    } catch {
      // 浏览器可能禁用了本地存储。
    }
    return fallback ?? createData();
  }

  function writeData(data) {
    try {
      localStorage.setItem(storageKey, JSON.stringify(data));
    } catch {
      // 内存由调用方保存。
    }
  }

  function getAccount(data, id) {
    return data.teachers.find(teacher => teacher.id === id) ?? data.students.find(student => student.id === id);
  }

  function ownedCourses(data, teacherId) {
    return data.courses.filter(course => course.teacherId === teacherId);
  }

  function getClass(data, id) {
    return data.classes.find(group => group.id === id);
  }

  function activeClasses(data) {
    return data.classes.filter(group => !group.deleted);
  }

  function sheetClasses(data, courseId) {
    const enrolledGroups = new Set(members(data, courseId).map(member => member.groupClassId));
    return data.classes.filter(group => !group.deleted || enrolledGroups.has(group.id));
  }

  function getSheet(data, courseId, classId) {
    return data.sheets[sheetKey(courseId, classId)] ?? makeSheet(courseId, classId);
  }

  function members(data, courseId, classId) {
    return data.enrollments.filter(member =>
      member.courseId === courseId && member.status === "ACTIVE" && (!classId || member.groupClassId === classId),
    );
  }

  // 课程内查分始终取加入时的班级，当前班级仅用于目录与新增成员。
  function memberRows(data, courseId, classId) {
    return members(data, courseId, classId).map(member => ({
      member,
      student: data.students.find(student => student.id === member.studentId),
      score: getSheet(data, courseId, member.groupClassId).scores[member.studentId] ?? null,
    })).filter(row => row.student).sort((a, b) => a.student.studentNo.localeCompare(b.student.studentNo, "zh-CN"));
  }

  function countScores(scores) {
    const entered = scores.filter(score => score !== null).length;
    return {
      total: scores.length,
      entered,
      unentered: scores.length - entered,
      failed: scores.filter(score => score !== null && score < 60).length,
    };
  }

  function courseStats(data, course) {
    const rows = memberRows(data, course.id);
    const classIds = [...new Set(rows.map(row => row.member.groupClassId))];
    const groups = classIds.map(id => {
      const sheet = data.sheets[sheetKey(course.id, id)];
      return {
        id,
        name: getClass(data, id)?.name ?? "班级",
        status: sheet?.status ?? "NONE",
        ...countScores(rows.filter(row => row.member.groupClassId === id).map(row => row.score)),
      };
    });
    return {
      groups,
      ...countScores(rows.map(row => row.score)),
      confirmed: groups.filter(group => group.status === "CONFIRMED").reduce((sum, group) => sum + group.total, 0),
      allConfirmed: groups.length > 0 && groups.every(group => group.status === "CONFIRMED"),
    };
  }

  // 学生视图仅携带本人的公布状态与允许显示的分数。
  function studentCourses(data, studentId) {
    return data.enrollments.filter(member => member.studentId === studentId && member.status === "ACTIVE").map(member => {
      const course = data.courses.find(item => item.id === member.courseId);
      const sheet = getSheet(data, member.courseId, member.groupClassId);
      const published = sheet.status === "CONFIRMED";
      return {
        id: course.id, code: course.code, name: course.name,
        teacherName: getAccount(data, course.teacherId)?.name ?? "",
        published,
        score: published ? (sheet.scores[studentId] ?? null) : null,
        confirmedAt: published ? sheet.confirmedAt : null,
      };
    });
  }

  function parseScore(value) {
    const raw = String(value ?? "").trim();
    if (!raw) return { valid: true, score: null };
    const score = Number(raw);
    return { valid: /^\d+$/.test(raw) && Number.isInteger(score) && score <= 100, score };
  }

  function formatTime(timestamp) {
    if (!timestamp) return "";
    return new Intl.DateTimeFormat("zh-CN", {
      timeZone: "Asia/Shanghai", year: "numeric", month: "2-digit", day: "2-digit",
      hour: "2-digit", minute: "2-digit", hourCycle: "h23",
    }).format(new Date(timestamp));
  }

  // 原型状态使用独立数据，切回常规时可继续原来的操作。
  function gradeScenario(data, courseId, classId, state) {
    const preview = structuredClone(data);
    const demoIds = ["s01", "s02", "s03", "s04", "s05"].filter(id => preview.students.some(student => student.id === id));
    preview.enrollments = preview.enrollments.filter(member => member.courseId !== courseId ||
      (member.groupClassId !== classId && !demoIds.includes(member.studentId)));
    if (state !== "no-members") {
      preview.enrollments.push(...demoIds.map(id => makeEnrollment(courseId, id, classId)));
    }

    const standard = { s01: 78, s02: 55, s03: 92 };
    const scores = state === "empty-sheet" || state === "no-members" ? {} : { ...standard };
    const confirmedAt = state === "confirmed" ? "2026-11-17T06:20:00Z" : null;
    if (confirmedAt) Object.assign(scores, { s01: 0, s04: 88, s05: 61 });
    const sheet = makeSheet(courseId, classId, scores, state === "saved" ? 4 : 3, confirmedAt);
    const localEdits = {};
    if (state === "invalid") localEdits.s02 = "120";
    if (state === "conflict") {
      sheet.version = 4;
      sheet.scores.s01 = 81;
      localEdits.s01 = "87";
    }
    preview.sheets[sheetKey(courseId, classId)] = sheet;
    return { data: preview, localEdits, baseVersion: state === "conflict" ? 3 : sheet.version };
  }

  return {
    storageKey, sheetKey, createData, readData, writeData, initialPassword, makeEnrollment,
    getAccount, ownedCourses, getClass, activeClasses, sheetClasses, getSheet, members,
    memberRows, countScores, courseStats, studentCourses, parseScore, formatTime, gradeScenario,
  };
})();
