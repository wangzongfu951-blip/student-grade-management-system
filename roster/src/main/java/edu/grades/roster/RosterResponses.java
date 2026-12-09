package edu.grades.roster;

import java.util.List;

/** 目录响应只公开约定的学生档案字段。 */
final class RosterResponses {
    private RosterResponses() {}

    record ClassGroup(long id, String name, int studentCount) {}

    record Student(long id, String studentNo, String name, Long classId, String className) {}

    record StudentPage(List<Student> items, int page, int size, long total) {}

    record Account(String username, String initialPassword) {}

    record StudentCreated(long id, String studentNo, String name, Long classId, String className, Account account) {}
}
