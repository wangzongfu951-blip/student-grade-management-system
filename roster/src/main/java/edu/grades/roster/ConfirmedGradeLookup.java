package edu.grades.roster;

/** 由成绩模块实现。目录删除检查不加载成绩明细。 */
public interface ConfirmedGradeLookup {
    boolean hasConfirmedGrades(long classId);
}
