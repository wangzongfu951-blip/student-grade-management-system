# language: en
# 验收用例 5/6 · 学生成绩查询（S20、S21、S23）
# 全项目最容易出错的一组：未录入、草稿中的 0 分、已确认的 0 分，三者在学生端必须是三种不同结果。

Feature: 学生查询本人成绩
  学生只能看到本人已加入课程的最终成绩；
  教师未确认时统一显示"未公布"，任何响应都不得出现分数数字。

  Background:
    Given 学生 "24068240101"（张一）已加入 "CS201 数据结构"，分组为 "软件工程 2401 班"
    And 教师 "T1001" 仍在录入该班成绩（成绩册为草稿）

  @S20 @happy
  Scenario: 已公布时显示本人最终分数
    Given "软件工程 2401 班" 的成绩已最终确认，张一为 78 分
    When 张一查询 "CS201" 的成绩
    Then 响应状态码为 200
    And published 为 true
    And score 为 78
    And confirmedAt 非空
    And 响应中不出现其他学生的学号与姓名

  @S20 @boundary @critical
  Scenario: 草稿中填了 0 分也不得提前泄露
    Given 张一在草稿中的成绩被填为 0
    And 该班成绩册仍为草稿
    When 张一查询 "CS201" 的成绩
    Then 响应状态码为 200
    And published 为 false
    And score 为 null
    And 响应体的任何字段中都不出现数字 0 作为成绩

  @S20 @boundary
  Scenario: 尚未录入时显示未公布且不显示 0
    Given 张一在该班尚无成绩记录
    When 张一查询 "CS201" 的成绩
    Then 响应状态码为 200
    And published 为 false
    And score 为 null
    And 页面显示"未公布"，不是 0 分

  @S20 @boundary @permission
  Scenario: 查询他人成绩被拒绝
    Given 张一已登录
    When 张一请求携带 studentId 为 "24068240102" 的成绩查询
    Then 响应状态码为 200
    And 返回的仍是张一本人的成绩
    And 响应中不出现 "24068240102" 的任何成绩
    When 张一直接请求教师端接口 "GET /api/courses/1/students"
    Then 响应状态码为 403
    And 错误码为 "AUTH_FORBIDDEN_ROLE"

  @S20 @boundary
  Scenario: 未加入的课程不返回任何内容
    Given 张一未加入 "CS202 操作系统"
    When 张一查询 "CS202" 的成绩
    Then 响应状态码为 404
    And 错误码为 "RESOURCE_NOT_FOUND"
    And 响应中不包含该课程的任何分数或班级信息

  @S21 @happy @critical
  Scenario: 已确认的 0 分显示为数字 0
    Given 张一在 "CS202" 的成绩已确认且为 0 分
    When 张一查询 "CS202" 的成绩
    Then 响应状态码为 200
    And published 为 true
    And score 为 0
    And 页面显示数字 0 并标注"已公布"

  @S21 @boundary
  Scenario: 两门课一门已公布 0 分、一门仍是草稿
    Given 张一在 "CS202" 已确认 0 分
    And 张一在 "CS201" 的草稿成绩为 78 分
    When 张一查看"我的课程"
    Then "CS202" 的 published 为 true 且 score 为 0
    And "CS201" 的 published 为 false 且 score 为 null
    And 两项在状态文案上可区分

  @S21 @boundary
  Scenario: 未公布时不返回任何可反推分数的信息
    Given 该班成绩册仍为草稿
    When 张一查看 "CS201" 的课程详情
    Then 响应中不包含平均分、最高分、最低分、排名、班级人数等字段
    And 响应中不包含任何同学的分数

  @S23 @happy
  Scenario: 我的课程列表标注公布状态
    Given 张一加入 2 门课，其中 1 门已确认、1 门仍为草稿
    When 张一打开"我的课程"
    Then 列表共 2 条
    And 已确认那门标注"已公布"且可进入查看分数
    And 草稿那门标注"未公布"且 score 为 null
