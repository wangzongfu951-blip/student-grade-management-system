package edu.grades.course;

import java.util.List;

// 教师和学生的查询响应分别声明，避免把教师端的名单和统计字段带到学生接口。
final class CourseResponses {
    private CourseResponses() {}

    record Summary(long id, String code, String name, long termId, String termName, java.math.BigDecimal credits,
                   String category, int studentCount, int unentered, int failed, boolean allConfirmed) {}

    record ClassGroup(long classId, String className, String sheetStatus, int studentCount) {}

    record Detail(long id, String code, String name, long termId, String termName, java.math.BigDecimal credits,
                  String category, int studentCount, int unentered, int failed, boolean allConfirmed,
                  List<ClassGroup> classes) {}

    record Member(long studentId, String studentNo, String name, long groupClassId, String groupClassName,
                  Integer score, String zeroReason, Integer regularScore, Integer attendanceScore,
                  Integer finalScore, Integer otherScore) {}

    record SkippedStudent(String studentNo, String name, String reason) {}

    record BatchResult(int added, int skipped, List<SkippedStudent> skippedStudents, int total) {}

    record ClassStats(long classId, String className, String sheetStatus, int total, int entered, int unentered,
                      int failed) {}

    record Stats(long courseId, String code, String name, int totalStudents, int unentered, int failed,
                 List<ClassStats> classes) {}

    record StudentCourse(long courseId, String code, String name, long termId, String termName,
                         java.math.BigDecimal credits, String category, String teacherName, boolean published,
                         Integer score, String zeroReason, Integer regularScore, Integer attendanceScore,
                         Integer finalScore, Integer otherScore, java.math.BigDecimal gradePoint,
                         boolean creditEarned, String makeupAt) {}

    record StudentGrade(long courseId, String code, String name, long termId, String termName,
                        java.math.BigDecimal credits, String category, boolean published, Integer score,
                        String zeroReason, Integer regularScore, Integer attendanceScore, Integer finalScore,
                        Integer otherScore, java.math.BigDecimal gradePoint, boolean creditEarned,
                        String confirmedAt, String makeupAt) {}
}
