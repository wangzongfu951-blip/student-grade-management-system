# language: en
# 验收用例 2/6 · 学生与班级管理（S05—S09）

Feature: 班级与学生管理
  班级是全局目录；学生档案与登录账号在"添加学生"时一并建立。
  删除班级不得破坏已有学生与成绩；学生转班不得改写历史课程分组与成绩。

  Background:
    Given 教师 "T1001"（王老师）已登录
    And 班级 "软件工程 2401 班" 内有 5 名学生："24068240101" 至 "24068240105"

  @S05 @happy
  Scenario: 新建班级
    When 王老师新建班级 "软件工程 2407 班"
    Then 响应状态码为 201
    And 班级列表中出现 "软件工程 2407 班"
    And 该班学生人数为 0

  @S05 @boundary
  Scenario: 新建同名班级被拒绝
    When 王老师再次新建班级 "软件工程 2401 班"
    Then 响应状态码为 409
    And 错误码为 "CLASS_NAME_DUPLICATE"
    And 班级列表中 "软件工程 2401 班" 只有一条

  @S05 @boundary
  Scenario: 班级名称为空被拒绝
    When 王老师提交名称为 "   " 的新建班级请求
    Then 响应状态码为 400
    And 错误码为 "VALIDATION_FAILED"
    And 未产生任何班级记录

  @S06 @happy
  Scenario: 重命名班级不影响学生与成绩
    Given "软件工程 2401 班" 已录入 3 条草稿成绩
    When 王老师把该班改名为 "软件工程 2401 班（卓越）"
    Then 响应状态码为 200
    And 该班学生人数仍为 5
    And 3 条草稿成绩的分数与归属班级保持不变

  @S06 @boundary
  Scenario: 重命名为已存在的班级名被拒绝
    When 王老师把 "软件工程 2401 班" 改名为已被占用的 "软件工程 2402 班"
    Then 响应状态码为 409
    And 错误码为 "CLASS_NAME_DUPLICATE"
    And 原名称仍为 "软件工程 2401 班"

  @S07 @happy
  Scenario: 添加学生同时建立档案与登录账号
    When 王老师在 "软件工程 2401 班" 添加学生 学号 "24068240106"、姓名 "张六"
    Then 响应状态码为 201
    And 返回的初始密码为 "240106"
    And 该班人数由 5 变为 6
    When 用 "24068240106" 与初始密码登录
    Then 登录成功且角色为 "STUDENT"

  @S07 @boundary
  Scenario: 学号已存在于其他班级时拒绝并提示所在班级
    When 王老师在 "软件工程 2401 班" 添加学号 "24068240201"（已属 2402 班）
    Then 响应状态码为 409
    And 错误码为 "STUDENT_NO_DUPLICATE"
    And 提示信息中包含该学号当前所在班级 "软件工程 2402 班"
    And 未建立重复账号
    And "24068240201" 的班级归属仍为 2402 班

  @S07 @boundary
  Scenario: 姓名为空时逐字段说明原因
    When 王老师提交 学号 "24068240107"、姓名 "" 的新增学生请求
    Then 响应状态码为 400
    And 错误码为 "VALIDATION_FAILED"
    And 错误详情中的字段名为 "name"

  @S07 @boundary
  Scenario: 同一学生重复提交到同一班级
    When 王老师再次添加 学号 "24068240101"、姓名 "张一" 到 "软件工程 2401 班"
    Then 响应状态码为 409
    And 该班人数仍为 5
    And 该学号只有一条学生档案

  @S08 @happy
  Scenario: 删除空班级
    Given 王老师新建了空班级 "软件工程 2409 班"
    When 王老师删除该班
    Then 响应状态码为 204
    And 班级列表中不再出现 "软件工程 2409 班"
    And 其他班级与学生记录不受影响

  @S08 @boundary
  Scenario: 删除仍有学生的班级被拒绝
    When 王老师删除仍有 5 名学生的 "软件工程 2401 班"
    Then 响应状态码为 409
    And 错误码为 "CLASS_NOT_EMPTY"
    And 提示信息中包含学生人数 5
    And 该班与 5 名学生记录均不变

  @S08 @boundary
  Scenario: 删除存在已确认成绩的班级被拒绝
    Given "软件工程 2401 班" 在 "CS201" 中的成绩已最终确认
    When 王老师删除该班
    Then 响应状态码为 409
    And 错误码为 "CLASS_HAS_CONFIRMED_GRADES"
    And 该班成绩仍可查询

  @S08 @boundary
  Scenario: 学生已转出后删除班级，历史成绩仍可查
    Given "软件工程 2401 班" 的 5 名学生已全部转出到其他班级
    And 该班在 "CS201" 的历史成绩仍存在
    When 王老师删除该班
    Then 响应状态码为 204
    And 这 5 名学生的档案仍然存在
    And 这 5 名学生在 "CS201" 的历史成绩仍可查询

  @S09 @happy @critical
  Scenario: 学生转班后历史课程分组与成绩不变
    Given 张一 "24068240101" 属于 "软件工程 2401 班"
    And 张一已加入 "CS201"，分组为 "软件工程 2401 班"，草稿成绩为 78
    When 王老师把张一的当前班级改为 "软件工程 2402 班"
    Then 响应状态码为 200
    And 张一的当前班级为 "软件工程 2402 班"
    And 打开 "CS201" 的 "软件工程 2401 班" 成绩册，张一仍在名单中且分数为 78
    And 打开 "CS201" 的 "软件工程 2402 班" 成绩册，名单中不出现张一

  @S09 @boundary
  Scenario: 修改为他人已使用的学号被拒绝
    When 王老师把 "24068240101" 的学号改为 "24068240102"
    Then 响应状态码为 409
    And 错误码为 "STUDENT_NO_DUPLICATE"
    And 原学号 "24068240101" 保持不变

  @S09 @boundary
  Scenario: 查询不存在的学生不返回他人信息
    When 王老师按学号 "99999999999" 查询学生
    Then 响应状态码为 200
    And 返回列表为空且 total 为 0
    And 响应中不出现任何其他学生的学号或姓名
