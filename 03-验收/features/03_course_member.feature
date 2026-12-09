# language: en
# 验收用例 3/6 · 课程与课程成员（S10—S14）

Feature: 课程与课程成员
  教师只能维护自己创建的课程；成员加入支持按班批量与单独两种方式；
  批量加入必须报告实际新增与跳过人数，且可重复执行。

  Background:
    Given 教师 "T1001"（王老师）已登录，且已创建课程 "CS201 数据结构"
    And 班级 "软件工程 2402 班" 有 3 名学生："24068240201"、"24068240202"、"24068240203"
    And 其中 "24068240201" 已单独加入 "CS201"

  @S10 @happy
  Scenario: 创建课程
    When 王老师创建课程 代码 "CS203"、名称 "计算机网络"
    Then 响应状态码为 201
    And 我的课程列表中出现 "CS203"
    And 该课程学生人数为 0

  @S10 @boundary
  Scenario: 同一教师内课程代码重复
    When 王老师再次创建课程 代码 "CS201"、名称 "数据结构（重复）"
    Then 响应状态码为 409
    And 错误码为 "COURSE_CODE_DUPLICATE"
    And 课程列表中 "CS201" 只有一条

  @S11 @happy
  Scenario: 修改课程名称保留成员与成绩
    Given "CS201" 已有 6 名成员，其中 3 条草稿成绩
    When 王老师把课程名称改为 "数据结构与算法"
    Then 响应状态码为 200
    And 课程名称更新为 "数据结构与算法"
    And 成员仍为 6 人
    And 3 条成绩的分数不变

  @S11 @boundary @permission
  Scenario: 修改他人课程被拒绝
    Given 教师 "T1002"（李老师）已创建课程 "CS202 操作系统"
    When 王老师修改 "CS202" 的名称
    Then 响应状态码为 403
    And 错误码为 "AUTH_FORBIDDEN_COURSE"
    And 响应体中不包含 "CS202" 的任何字段

  @S11 @boundary
  Scenario: 课程代码改为已被自己另一门课占用
    Given 王老师已创建课程 "CS203"
    When 王老师把 "CS203" 的代码改为 "CS201"
    Then 响应状态码为 409
    And 错误码为 "COURSE_CODE_DUPLICATE"
    And "CS203" 的代码仍为 "CS203"

  @S12 @happy @critical
  Scenario: 按班批量加入并报告新增与跳过人数
    When 王老师把 "软件工程 2402 班" 批量加入 "CS201"
    Then 响应状态码为 200
    And 返回 added 为 2
    And 返回 skipped 为 1
    And 被跳过名单包含 "24068240201"，原因 "ALREADY_ENROLLED"
    And "CS201" 学生人数由 1 变为 3

  @S12 @boundary
  Scenario: 重复执行批量加入结果稳定
    Given "软件工程 2402 班" 的 3 名学生都已在 "CS201" 中
    When 王老师再次把该班批量加入 "CS201"
    Then 响应状态码为 200
    And 返回 added 为 0
    And 返回 skipped 为 3
    And "CS201" 成员列表中不出现重复记录

  @S12 @boundary
  Scenario: 向空班级批量加入
    Given 王老师新建了空班级 "软件工程 2409 班"
    When 王老师把该班批量加入 "CS201"
    Then 响应状态码为 200
    And 返回 added 为 0
    And 返回 skipped 为 0
    And "CS201" 成员人数不变

  @S12 @boundary
  Scenario: 批量加入不覆盖已有草稿成绩
    Given "24068240201" 在 "CS201" 中的草稿成绩为 0
    When 王老师把 "软件工程 2402 班" 批量加入 "CS201"
    Then 响应状态码为 200
    And "24068240201" 的成绩仍为 0
    And 该成绩未被置为未录入

  @S13 @happy
  Scenario: 单独加入一名学生
    Given "24068240202" 尚未加入 "CS201"
    When 王老师按学号 "24068240202" 单独加入 "CS201"
    Then 响应状态码为 201
    And 返回的分组班级为 "软件工程 2402 班"
    And "CS201" 人数加 1

  @S13 @boundary
  Scenario: 重复单独加入同一学生
    When 王老师再次按学号 "24068240201" 加入 "CS201"
    Then 响应状态码为 409
    And 错误码为 "ENROLLMENT_DUPLICATE"
    And "CS201" 人数不变

  @S13 @boundary
  Scenario: 加入不存在的学号
    When 王老师按学号 "99999999999" 加入 "CS201"
    Then 响应状态码为 404
    And 错误码为 "RESOURCE_NOT_FOUND"
    And 未建立任何成员关系

  @S13 @boundary
  Scenario: 无班级学生不能加入课程
    Given 学生 "24068249981" 尚未分配班级
    When 王老师把该学生加入 "CS201"
    Then 响应状态码为 409
    And 错误码为 "STUDENT_WITHOUT_CLASS"
    And 未建立成员关系

  @S14 @happy
  Scenario: 草稿阶段移出成员
    Given "CS201" 的 "软件工程 2402 班" 成绩册为草稿
    When 王老师把 "24068240201" 移出 "CS201"
    Then 响应状态码为 204
    And "CS201" 人数减 1
    And 按班录入页与统计中不再出现该学生

  @S14 @boundary
  Scenario: 已确认班级不能移出成员
    Given "CS201" 的 "软件工程 2402 班" 成绩册已确认
    When 王老师把 "24068240201" 移出 "CS201"
    Then 响应状态码为 409
    And 错误码为 "SHEET_CONFIRMED"
    And 该学生仍在该班名单中

  @S14 @boundary
  Scenario: 移出成员时其草稿成绩一并移除
    Given "24068240201" 在草稿成绩册中的成绩为 0
    When 王老师把该学生移出 "CS201"
    Then 响应状态码为 204
    When 王老师重新把该学生加入 "CS201"
    Then 该学生的成绩显示为未录入
    And 不恢复此前的 0 分
