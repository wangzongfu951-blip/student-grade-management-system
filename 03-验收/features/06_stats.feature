# language: en
# 验收用例 6/6 · 统计（S22）
# 唯一必须守住的口径：未录入既不是 0 分，也不进不及格，也不参与任何均值。

Feature: 课程统计
  教师可以按课程看到学生总人数、未录入人数、不及格人数，
  统计口径必须与"未录入"的处理方式一致。

  Background:
    Given 教师 "T1001"（王老师）已登录
    And "CS201" 有 6 名成员：2401 班 5 人、2402 班 1 人
    And 2401 班成绩为：78、55、92、未录入、未录入
    And 2402 班成绩为：0

  @S22 @happy
  Scenario: 课程统计三项数字按口径计算
    When 王老师查看 "CS201" 的统计
    Then 响应状态码为 200
    And totalStudents 为 6
    And unentered 为 2
    And failed 为 2
    And 分班明细中 2401 班为 total 5、unentered 2、failed 1
    And 分班明细中 2402 班为 total 1、unentered 0、failed 1

  @S22 @boundary @critical
  Scenario: 全班未录入时不及格人数为 0
    Given "CS201" 的 2402 班 3 名学生全部未录入
    When 王老师查看该班统计
    Then total 为 3
    And unentered 为 3
    And failed 为 0
    And 未录入被计为不及格的情况不出现

  @S22 @boundary
  Scenario: 已确认与草稿班级分别标注
    Given 2401 班成绩已确认、2402 班仍为草稿
    When 王老师查看 "CS201" 的统计
    Then 分班明细中 2401 班的 sheetStatus 为 "CONFIRMED"
    And 2402 班的 sheetStatus 为 "DRAFT"
    And 课程级数字为两班之和

  @S22 @boundary
  Scenario: 刚及格的分数不计入不及格
    Given 某学生成绩为 60
    When 王老师查看统计
    Then 该学生不计入 failed
    And 成绩为 59 的学生计入 failed

  @S22 @boundary @permission
  Scenario: 查看他人课程统计被拒绝
    Given 教师 "T1002"（李老师）已登录
    When 李老师查看王老师的 "CS201" 统计
    Then 响应状态码为 403
    And 错误码为 "AUTH_FORBIDDEN_COURSE"
    And 响应中不返回任何人数与分数分布
