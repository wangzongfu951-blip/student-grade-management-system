package edu.grades.server;

import edu.grades.grade.GradeSheetService;
import edu.grades.identity.AccountService;
import edu.grades.platform.Actor;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 将交付包的演示档案和成绩装入新建开发库。 */
@Component
@ConditionalOnProperty(name = "grade.seed-enabled", havingValue = "true")
public class DevelopmentSeed implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DevelopmentSeed.class);

    private final JdbcTemplate jdbc;
    private final AccountService accounts;
    private final GradeSheetService sheets;

    public DevelopmentSeed(JdbcTemplate jdbc, AccountService accounts, GradeSheetService sheets) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.sheets = sheets;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        // 仅在首次启动为空的数据库初始化，避免覆盖测试和开发记录。
        if (!accounts.isEmpty()) {
            return;
        }

        int totalStudents = 0;
        Actor wang = accounts.create("T1001", "123456", "TEACHER", "王老师");
        Actor li = accounts.create("T1002", "123456", "TEACHER", "李老师");
        long class2401 = classGroup("软件工程 2401 班");
        long class2402 = classGroup("软件工程 2402 班");
        long class2403 = classGroup("软件工程 2403 班");
        long class2404 = classGroup("软件工程 2404 班");
        long class2405 = classGroup("软件工程 2405 班");
        long class2406 = classGroup("软件技术 2501 班");
        List<Long> students2401 = students("240682401", class2401, List.of("张一", "张二", "张三", "张四", "张五"));
        List<Long> students2402 = students("240682402", class2402, List.of("李一", "李二", "李三"));
        List<Long> students2403 = students("240682403", class2403, List.of("陈晨", "周雨", "刘洋", "赵雪"));
        List<Long> students2404 = students("240682404", class2404, List.of("王浩", "孙悦", "吴桐", "郑凯", "冯雪", "蒋楠"));
        List<Long> students2405 = students("240682405", class2405, List.of("何川", "许晴", "马骏", "高宁", "罗佳", "谢宇"));
        List<Long> students2406 = students("250682406", class2406, List.of("唐睿", "邓雅", "曹越", "彭飞", "苏萌"));
        totalStudents = students2401.size() + students2402.size() + students2403.size()
            + students2404.size() + students2405.size() + students2406.size();

        // 既有课程与成绩保持原样，测试与手工走查依赖这些固定数据。
        long cs201 = course(wang, "CS201", "数据结构", "2025-2026-2", "3.0", "REQUIRED");
        long cs202 = course(li, "CS202", "操作系统", "2026-2027-1", "4.0", "REQUIRED");
        long cs203 = course(wang, "CS203", "编译原理", "2026-2027-1", "3.5", "ELECTIVE");
        seedGrades(wang, cs201, class2401, students2401, List.of(78, 55, 92), false);
        seedGrades(wang, cs201, class2402, students2402.subList(0, 1), List.of(0), false);
        seedGrades(wang, cs203, class2401, students2401, List.of(88, 76, 59, 92, 61), true);
        // 同时提供草稿 0 分与已公布 0 分，且李三仍没有任何课程。
        seedGrades(li, cs202, class2402, students2402.subList(1, 2), List.of(0), true);

        long cs204 = course(wang, "CS204", "Java 程序设计", "2025-2026-1", "4.0", "REQUIRED");
        long cs205 = course(wang, "CS205", "计算机网络", "2025-2026-2", "3.0", "REQUIRED");
        long cs301 = course(wang, "CS301", "Web 应用开发", "2026-2027-1", "3.0", "REQUIRED");
        long cs302 = course(wang, "CS302", "数据库系统", "2026-2027-1", "3.5", "ELECTIVE");
        long cs303 = course(wang, "CS303", "人工智能导论", "2026-2027-1", "2.0", "ELECTIVE");
        seedGrades(wang, cs204, class2401, students2401, List.of(82, 75, 66, 90, 71), true);
        seedGrades(wang, cs205, class2402, students2402.subList(0, 2), List.of(77, 59), true);
        seedGrades(wang, cs301, class2401, students2401, List.of(58, 76, 91, 73, 85), true);
        seedGrades(wang, cs302, class2402, students2402.subList(0, 2), List.of(67, 56), true);
        seedGrades(wang, cs303, class2403, students2403, List.of(95, 88, 61, 52), true);

        // 扩充班级与课程，覆盖不同学期、必修／选修、满分、0 分、不及格和未录入。
        long cs206 = course(wang, "CS206", "软件工程导论", "2025-2026-1", "2.5", "REQUIRED");
        long cs207 = course(li, "CS207", "离散数学", "2025-2026-1", "3.0", "REQUIRED");
        long cs304 = course(wang, "CS304", "算法设计", "2025-2026-2", "3.0", "REQUIRED");
        long cs305 = course(wang, "CS305", "软件测试", "2025-2026-2", "2.5", "ELECTIVE");
        long cs306 = course(wang, "CS306", "信息安全基础", "2026-2027-1", "2.0", "ELECTIVE");
        long cs307 = course(li, "CS307", "移动应用开发", "2026-2027-1", "3.0", "ELECTIVE");
        seedGrades(wang, cs206, class2404, students2404, List.of(96, 84, 72, 65, 58, 0), true);
        seedGrades(li, cs207, class2405, students2405, List.of(100, 92, 81, 77, 63, 49), true);
        seedGrades(wang, cs304, class2404, students2404, List.of(88, 79, 68, 61, 55, 91), true);
        // 草稿成绩册：部分成员未录入，便于演示暂存与确认前校验。
        seedGrades(wang, cs305, class2405, students2405, List.of(74, 82, 67, 59), false);
        seedGrades(wang, cs306, class2406, students2406, List.of(90, 85, 0), false);
        seedGrades(li, cs307, class2406, students2406, List.of(94, 87, 73, 66, 52), true);
        log.info("开发样例已初始化：6 个班级、%d 名学生、14 门课程、3 个学期及不同成绩场景", totalStudents);
    }

    private long classGroup(String name) {
        jdbc.update("INSERT INTO class_group (name) VALUES (?) ON DUPLICATE KEY UPDATE id = class_group.id", name);
        return jdbc.queryForObject("SELECT id FROM class_group WHERE name_active = ?", Long.class, name);
    }

    private List<Long> students(String prefix, long classId, List<String> names) {
        List<Long> ids = new ArrayList<>(names.size());
        for (int index = 0; index < names.size(); index++) {
            String studentNo = prefix + "0" + (index + 1);
            String name = names.get(index);
            Actor account = accounts.create(studentNo, studentNo.substring(studentNo.length() - 6), "STUDENT", name);
            jdbc.update("INSERT INTO student (user_id, student_no, name, current_class_id) VALUES (?, ?, ?, ?)",
                account.id(), studentNo, name, classId);
            ids.add(jdbc.queryForObject("SELECT id FROM student WHERE user_id = ?", Long.class, account.id()));
        }
        return ids;
    }

    private long course(Actor teacher, String code, String name, String termCode, String credits, String category) {
        jdbc.update("""
            INSERT INTO course (teacher_id, code, name, term_id, credits, category)
            VALUES (?, ?, ?, (SELECT id FROM academic_term WHERE code = ?), ?, ?)
            """, teacher.id(), code, name, termCode, new java.math.BigDecimal(credits), category);
        return jdbc.queryForObject("SELECT id FROM course WHERE teacher_id = ? AND code = ?", Long.class, teacher.id(), code);
    }

    private void seedGrades(Actor teacher, long courseId, long classId, List<Long> studentIds,
                            List<Integer> scores, boolean publish) {
        // 所有有效成员共用同一分组，未录入成员保留空成绩。
        jdbc.update("INSERT INTO course_class (course_id, class_group_id) VALUES (?, ?)", courseId, classId);
        jdbc.update("INSERT INTO grade_sheet (course_id, class_group_id) VALUES (?, ?)", courseId, classId);
        long sheetId = jdbc.queryForObject("SELECT id FROM grade_sheet WHERE course_id = ? AND class_group_id = ?",
            Long.class, courseId, classId);
        for (long studentId : studentIds) {
            jdbc.update("INSERT INTO enrollment (course_id, student_id, group_class_id) VALUES (?, ?, ?)",
                courseId, studentId, classId);
        }
        for (int index = 0; index < scores.size(); index++) {
            int score = scores.get(index);
            // 分项围绕总成绩小幅浮动，折算后仍落在同一分数，便于展示成绩构成；0 分保持全 0。
            int regular = score == 0 ? 0 : Math.max(0, Math.min(100, score + 4));
            int attendance = score == 0 ? 0 : Math.max(0, Math.min(100, score - 2));
            int finalScore = score == 0 ? 0 : Math.max(0, Math.min(100, score - 2));
            int other = score == 0 ? 0 : Math.max(0, Math.min(100, score));
            int total = Math.round((regular * 30 + attendance * 10 + finalScore * 50 + other * 10) / 100f);
            jdbc.update("""
                INSERT INTO grade (sheet_id, student_id, score, zero_reason,
                                   regular_score, attendance_score, final_score, other_score, updated_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, sheetId, studentIds.get(index), total, total == 0 ? "ABSENT" : null,
                regular, attendance, finalScore, other, teacher.id());
        }
        if (publish) {
            sheets.confirm(teacher, courseId, classId, 0);
        }
    }
}
