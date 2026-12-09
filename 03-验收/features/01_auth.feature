# language: en
# 验收用例 1/6 · 登录与身份（S01—S04）
# 关键字用英文、内容用中文，任何 Gherkin 实现都能直接跑。
# 前置：schema.sql 已执行，种子数据已写入（见 04-计划/工程基线.md 第 5 节）。

Feature: 登录与身份
  系统在每一次请求中都必须从登录凭据判定"当前是谁"，
  不接受客户端自报身份；越界访问由服务端拒绝。

  Background:
    Given 系统中存在教师账号 "T1001"（王老师）与 "T1002"（李老师）
    And 学生 "24068240101"（张一）已加入王老师的课程 "CS201"

  @S01 @happy
  Scenario: 教师登录后只看到自己的课程
    When 王老师用 "T1001" 和正确密码登录
    Then 响应状态码为 200
    And 返回的角色为 "TEACHER"
    And 王老师的课程列表只包含 "CS201"
    And 课程列表不包含李老师的 "CS202"

  @S01 @boundary
  Scenario: 账号不存在与密码错误给出完全相同的响应
    When 用不存在的账号 "T9999" 登录
    Then 响应状态码为 401
    And 错误码为 "AUTH_INVALID_CREDENTIALS"
    When 用 "T1001" 和错误密码登录
    Then 响应状态码为 401
    And 错误码为 "AUTH_INVALID_CREDENTIALS"
    And 两次响应的 message 完全相同

  @S01 @boundary @permission
  Scenario: 教师手动改课程编号访问他人课程被拒绝
    Given 王老师已登录
    When 王老师请求李老师的课程 "CS202" 的成绩册
    Then 响应状态码为 403
    And 错误码为 "AUTH_FORBIDDEN_COURSE"
    And 响应体中不包含 "CS202" 的任何成员姓名与分数

  @S02 @happy
  Scenario: 学生登录后只看到自己已加入的课程
    When 学生 "24068240101" 登录
    Then 响应状态码为 200
    And 角色为 "STUDENT"
    And 我的课程列表中只有 "CS201"
    And 响应中不出现班级管理、成绩录入等教师端字段

  @S02 @boundary
  Scenario: 学生尚未加入任何课程
    Given 学生 "24068240203" 未加入任何课程
    When 该学生登录并打开"我的课程"
    Then 响应状态码为 200
    And 课程列表为空数组
    And 不返回任何错误码
    And 不显示其他学生的课程

  @S03 @boundary @permission
  Scenario: 学生调用教师接口被拒绝
    Given 学生 "24068240101" 已登录
    When 该学生请求 "GET /api/courses"
    Then 响应状态码为 403
    And 错误码为 "AUTH_FORBIDDEN_ROLE"

  @S03 @boundary @permission @critical
  Scenario: 请求中携带他人学号仍返回本人成绩
    Given 学生 "24068240101" 已登录，其 "CS201" 成绩已公布为 78 分
    When 该学生请求 "/api/student/courses/1/grade?studentId=24068240102"
    Then 响应状态码为 200
    And 返回的分数为 78
    And 与该学生不带该参数时的响应完全一致
    And 不返回 "24068240102" 的任何成绩

  @S03 @boundary
  Scenario: 伪造角色字段不能获得教师权限
    Given 请求未携带任何有效会话
    When 发送请求体为 {"role":"teacher","userId":1} 的 "GET /api/courses"
    Then 响应状态码为 401
    And 错误码为 "AUTH_UNAUTHENTICATED"

  @S04 @boundary
  Scenario: 会话过期后需要重新登录且不残留旧分数
    Given 学生 "24068240101" 的会话已过期
    When 该学生打开成绩页
    Then 响应状态码为 401
    And 页面跳转登录
    And 页面不显示此前渲染的 78 分

  @S04 @boundary
  Scenario: 退出登录后无法通过浏览器后退回到成绩页
    Given 学生 "24068240101" 已登录并已查看成绩
    When 该学生点击退出登录
    Then 响应状态码为 204
    When 该学生在同一浏览器按"后退"回到成绩页
    Then 响应状态码为 401
    And 页面不出现缓存中的旧分数
