# language: en
# 验收用例 4/6 · 成绩录入、保存与确认（S15—S19）
# 本文件是全项目最核心的验收：草稿可反复保存、确认前必须完整、确认后只读、并发不覆盖。

Feature: 成绩录入与确认
  教师按班录入成绩，允许留空；阶段性保存可反复执行；
  整班成绩合法后才能最终确认，确认后该班只读，其他班级不受影响。

  Background:
    Given 教师 "T1001"（王老师）已登录
    And 课程 "CS201 数据结构" 的 "软件工程 2401 班" 有 5 名学生
    And 该班草稿成绩为：张一 78、张二 55、张三 92、张四 未录入、张五 未录入
    And 该班成绩册状态为 "DRAFT"，version 为 3

  @S15 @happy
  Scenario: 按班打开录入页只显示本班学生
    When 王老师打开 "CS201" 的 "软件工程 2401 班" 录入页
    Then 响应状态码为 200
    And 返回 5 行学生，按学号升序
    And 张四与张五的 score 为 null
    And 名单中不出现 "软件工程 2402 班" 的学生

  @S15 @boundary
  Scenario: 非法成绩被拒绝并定位到学生
    When 王老师提交保存，其中张二的成绩为 120
    Then 响应状态码为 400
    And 错误码为 "GRADE_OUT_OF_RANGE"
    And 错误详情包含学号 "24068240102"、姓名 "张二"、非法值 120
    And 本次提交的任何一行都未写入数据库

  @S15 @boundary
  Scenario: 小数成绩被拒绝
    When 王老师提交张三的成绩为 88.5
    Then 响应状态码为 400
    And 错误码为 "GRADE_OUT_OF_RANGE"

  @S15 @boundary
  Scenario: 清空单元格退回未录入
    Given 张一的成绩当前为 78
    When 王老师把张一的成绩清空并保存
    Then 响应状态码为 200
    And 张一的 score 为 null
    And 张一的成绩不显示为 0

  @S16 @happy @critical
  Scenario: 阶段性保存允许存在未录入项
    Given 该班 5 人中已填 3 人
    When 王老师点击阶段性保存
    Then 响应状态码为 200
    And 返回 saved 为 3、empty 为 2
    And 返回的 version 为 4
    When 王老师退出后重新打开该页
    Then 3 个分数仍在原位，张四与张五仍为未录入

  @S16 @boundary @critical
  Scenario: 阶段性保存后学生端仍是未公布
    When 王老师保存草稿成功
    Then 学生 "24068240101" 查询 "CS201"
    And 返回 published 为 false
    And 返回的 score 为 null
    And 响应中不出现 78 这个数字

  @S16 @boundary
  Scenario: 重复保存同一份内容结果一致
    When 王老师连续两次保存完全相同的成绩
    Then 两次响应状态码均为 200
    And 两次返回的 saved 相同
    And 成绩表中不产生重复记录

  @S16 @boundary
  Scenario: 全班留空也允许保存
    Given 该班 5 人全部未录入
    When 王老师点击阶段性保存
    Then 响应状态码为 200
    And 返回 saved 为 0、empty 为 5
    And 成绩册状态仍为 "DRAFT"

  @S17 @happy @critical
  Scenario: 全部合法时最终确认成功
    Given 张四补录 88、张五补录 61，且已保存
    When 王老师点击最终确认并二次确认
    Then 响应状态码为 200
    And 返回 status 为 "CONFIRMED"
    And 返回 confirmedAt 非空
    And 学生 "24068240101" 查询时 published 为 true 且 score 为 78

  @S17 @boundary @critical
  Scenario: 有未录入项时拒绝确认并列出学生
    Given 张四与张五仍为未录入
    When 王老师点击最终确认
    Then 响应状态码为 409
    And 错误码为 "SHEET_INCOMPLETE"
    And message 中包含未录入人数 2
    And 详情逐条包含 "24068240104" 张四 与 "24068240105" 张五
    And 每条的 reason 为 "NOT_ENTERED"
    And 成绩册状态仍为 "DRAFT"
    And 学生端仍显示未公布

  @S17 @boundary
  Scenario: 存在非法值时拒绝确认并定位到学生
    Given 成绩表中张二的成绩被写为 120（历史脏数据）
    When 王老师点击最终确认
    Then 响应状态码为 409
    And 错误码为 "SHEET_INCOMPLETE"
    And 详情中张二的 reason 为 "INVALID" 且 value 为 120
    And 其余 4 名学生的成绩保持不变

  @S17 @boundary
  Scenario: 重复确认不产生二次公布
    Given 该班成绩已确认
    When 王老师再次点击最终确认
    Then 响应状态码为 409
    And 错误码为 "SHEET_CONFIRMED"
    And confirmedAt 不变

  @S17 @boundary
  Scenario: 空成绩册不能确认
    Given "CS201" 的 "软件工程 2402 班" 尚无任何成员
    When 王老师确认该班成绩
    Then 响应状态码为 409
    And 错误码为 "SHEET_EMPTY"

  @S18 @happy
  Scenario: 确认后录入页变为只读
    Given "软件工程 2401 班" 成绩已确认
    When 王老师再次打开该班录入页
    Then 响应状态码为 200
    And status 为 "CONFIRMED"
    And 页面无可编辑的分数输入框
    And 页面不显示"阶段性保存"与"最终确认"按钮

  @S18 @boundary @critical
  Scenario: 绕过页面直接调接口修改已确认成绩被拒绝
    Given "软件工程 2401 班" 成绩已确认
    When 直接调用保存接口提交张一为 100
    Then 响应状态码为 409
    And 错误码为 "SHEET_CONFIRMED"
    And 张一的成绩仍为 78

  @S18 @boundary
  Scenario: 同课程其他班级不受影响
    Given "软件工程 2401 班" 已确认、"软件工程 2402 班" 仍为草稿
    When 王老师修改并保存 "软件工程 2402 班" 的成绩
    Then 响应状态码为 200
    And "24068240201" 的成绩保存成功
    And "软件工程 2401 班" 的成绩与确认状态均未改变

  @S19 @happy @critical
  Scenario: 并发保存时后写的旧内容被拒绝
    Given 两个窗口都读到 version 为 3
    When 窗口 A 保存成功，version 变为 4
    And 窗口 B 以 expectedVersion 3 提交保存
    Then 窗口 B 的响应状态码为 409
    And 错误码为 "SHEET_VERSION_CONFLICT"
    And 详情中 currentVersion 为 4
    And 详情中 changedStudents 包含窗口 A 改动的学号
    And 数据库中保存的是窗口 A 的分数

  @S19 @boundary
  Scenario: 冲突后刷新可基于最新版本重新提交
    Given 窗口 B 收到版本冲突
    When 窗口 B 刷新页面，读到 version 为 4
    And 窗口 B 以 expectedVersion 4 重新提交
    Then 响应状态码为 200
    And 返回的 version 为 5
    And 窗口 B 的修改生效

  @S19 @boundary
  Scenario: 不同班级同时保存互不干扰
    When 王老师同时保存 "软件工程 2401 班" 与 "软件工程 2402 班" 的成绩
    Then 两次响应状态码均为 200
    And 不存在误报的版本冲突
