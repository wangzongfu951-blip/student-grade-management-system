# 高校学生成绩管理系统答辩 · 设计说明

## 全局视觉约定

- 画布：1280×720，16:9；内容页安全边距60px。
- 场景：软件项目汇报答辩；受众为课程答辩老师与同学。
- 内容原则：评分锚点仅用于组织思路，不在页面展示评分维度、分值或档位。
- 风格：高对比现代蓝白风，与系统截图的浅蓝界面呼应；封面与结尾用深海军蓝，正文采用浅灰底与白色卡片。
- 主色：#2563EB；深色：#0B1220；标题：#0F172A；正文：#475569；辅助：#64748B；浅底：#F6F8FC；分隔线：#E2E8F0；亮青：#22D3EE。
- 字体：Microsoft YaHei；封面48pt，页面主标24–26pt，关键数字30–38pt，卡片标题14–20pt，正文11–13pt，注释9–11pt。
- 视觉母题：页面顶部用“章节号 + 页面主题”眉标；内容页底部统一来源与页码；不使用评分表、档位色或分数卡片。
- 素材：真实系统截图三张，不使用外部图片，不使用3D图表。

## 配图清单

| 文件 | 用途 | 生成方式 | 真实内容 | 使用页 | 核对 |
|---|---|---|---|---|---|
| assets/teacher-dashboard.png | 教师端证据 | material | 教学总览、录入进度、成绩分布、课程运行与预警 | P5 | 已核对 |
| assets/teacher-analytics.png | 分析能力证据 | material | 成绩分析中心、分布、及格率、班级对比与导出 | P6 | 已核对 |
| assets/student-dashboard.png | 学生端证据 | material | 学习总览、平均分、及格率、成绩结构与个人课程 | P7 | 已核对 |

## 分页结构

### P1 封面
- title: 高校学生成绩管理系统
- type: cover; role: hero; rhythm: peak
- layout: 深色非对称大字 + 双端流程短句
- visual: L1 纯排版，状态链作为主视觉
- density: 约65字 / 图片0 / 留白约40%
- anti_pattern: 禁止出现评分标准、分值和评分点
- description: 项目名称、项目定位、汇报人王宗富。

### P2 项目定位
- title: 把成绩录入、公布、查询和学业反馈连成一条线
- type: content; role: supporting; rhythm: valley
- layout: 左侧问题与目标 + 右侧教师/学生双角色
- visual: L1 双角色关系图
- density: 约180字 / 图片0 / 留白约30%
- anti_pattern: 禁止写成空泛背景口号
- description: 教师维护课程与成绩，学生查询本人结果；系统强调权限、状态与历史稳定。

### P3 功能全景
- title: 教师管过程，学生看结果，双端共享同一套业务规则
- type: content; role: supporting; rhythm: valley
- layout: 左侧教师功能组 + 中间状态枢纽 + 右侧学生功能组
- visual: L1 双端功能地图
- density: 约240字 / 图片0 / 留白约22%
- anti_pattern: 禁止堆砌十几张功能卡片
- description: 覆盖登录、班级学生、课程成员、成绩册、统计导出、通知异议与个人学业数据。

### P4 核心流程
- title: 成绩从录入到公布，状态全程受控
- type: content; role: hero; rhythm: peak
- layout: 横向主流程 + 下方三条规则带
- visual: L1 录入→暂存→校验→确认→公布→查询/统计
- density: 约190字 / 图片0 / 留白约28%
- anti_pattern: 禁止把确认后只读画成可随意回退
- description: 说明草稿、确认、公布和只读状态，并带出未录入、0分、异常校验。

### P5 教师端演示
- title: 教师总览把录入进度、成绩分布和预警放在一起
- type: content; role: supporting; rhythm: valley
- layout: 左侧大截图 + 右侧三组解读
- visual: L1 teacher-dashboard.png
- density: 约140字 / 图片1 / 留白约18%
- anti_pattern: 禁止截图过小；禁止覆盖截图关键内容
- description: 用实际界面说明总览、课程运行、录入进度、学业预警和最近操作。

### P6 成绩分析
- title: 成绩分析不仅看均分，还能定位班级与学生
- type: content; role: supporting; rhythm: valley
- layout: 左侧解读 + 右侧大截图
- visual: L1 teacher-analytics.png
- density: 约150字 / 图片1 / 留白约18%
- anti_pattern: 禁止重复P5的同向版式
- description: 课程切换、分数段、班级对比、多条件筛选、学生明细与UTF-8 CSV导出。

### P7 学生端演示
- title: 学生只看本人已公布成绩，也能看懂学分与绩点
- type: content; role: supporting; rhythm: valley
- layout: 上部截图 + 下部三条学业反馈
- visual: L1 student-dashboard.png
- density: 约140字 / 图片1 / 留白约20%
- anti_pattern: 禁止把未公布成绩显示为0分
- description: 个人平均分、及格率、课程表现、待公布状态、学分绩点与个人成绩单导出。

### P8 异常与权限
- title: 未录入、0分、越权和转班，都有明确处理
- type: content; role: supporting; rhythm: valley
- layout: 左侧四个边界问题 + 右侧处理结果
- visual: L1 问题—规则对照
- density: 约230字 / 图片0 / 留白约22%
- anti_pattern: 禁止只展示正常流程
- description: NULL与0分离、服务端身份判定、重复加入跳过、转班不改历史快照、0分原因必填。

### P9 技术架构与难点
- title: 用状态机、乐观锁和快照，守住成绩数据一致性
- type: content; role: supporting; rhythm: valley
- layout: 顶部技术栈 + 中部三项难点 + 底部数据约束
- visual: L1 技术架构与机制图
- density: 约250字 / 图片0 / 留白约20%
- anti_pattern: 禁止只罗列框架名称
- description: Java17/Spring Boot、Vue3/Vite、MySQL8/Flyway；状态与版本集中在成绩册，事务保证多行写入。

### P10 扩展功能
- title: 从成绩记录扩展到学业反馈与异议处理
- type: content; role: hero; rhythm: peak
- layout: 中央成绩数据 + 五项扩展放射
- visual: L1 学业反馈关系图
- density: 约200字 / 图片0 / 留白约28%
- anti_pattern: 禁止把换配色当创新
- description: 分项成绩、学分绩点、成绩异议工单、双端通知与补考信息、学期归档。

### P11 AI协作与验证
- title: AI负责提速，契约和测试负责兜底
- type: content; role: supporting; rhythm: valley
- layout: 左侧AI协作流程 + 右侧验证证据
- visual: L1 需求→契约→原型/代码→真实数据库验收
- density: 约220字 / 图片0 / 留白约25%
- anti_pattern: 禁止只写“AI生成很好用”；禁止声称未执行的测试已通过
- description: 原型由Codex辅助生成；用OpenAPI、数据不变量、75个场景和12条关键场景约束输出。

### P12 总结与答疑
- title: 从能录入，到敢公布，再到可追踪
- type: ending; role: hero; rhythm: peak
- layout: 深色收束金句 + 三条价值
- visual: L1 纯排版
- density: 约70字 / 图片0 / 留白约45%
- anti_pattern: 禁止只写谢谢；禁止出现评分内容
- description: 总结业务完整、数据可信、双端可用，进入Q&A。

## v2 视觉与证据强化（2026-11-18）

- 全局统一为 #0B1220 / #2563EB / #22D3EE / #F6F8FC 高对比体系；正文页使用浅灰底、白色卡片和细分隔线。
- P1 增加“23 条用户故事 / 75 个验收场景 / 双端业务闭环”证据短句，不改变封面主视觉。
- P3 将“23”提升为中心大数字，左右保留 6+6 类双端功能，功能完整度可直接识别。
- 流程页把最后一个节点改为“公布与反馈”，明确录入、校验、确认、公布、查询/统计的完整链路。
- P5–P7 扩大三张真实系统截图，截图页以界面为主、三条短解读为辅；页脚下移，避免与图片争空间。
- P8 标题直接点出 4 类关键异常；P9 将难点明确为状态机、乐观锁和历史快照；P10 点出 5 项扩展均接回成绩主流程。
- P11 用 75、12、MySQL 三组大数字/关键词呈现实证设计，不声称未执行项目已经通过。
- P12 补齐空白页，改为深色总结、三项价值和 Q&A 收尾。
- 已对 12 页逐页渲染检查，未发现文字溢出、遮挡或截图与页脚重叠。
