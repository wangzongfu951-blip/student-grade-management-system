package edu.grades.grade;

import edu.grades.roster.ConfirmedGradeLookup;
import org.springframework.stereotype.Component;

/** 成绩模块向目录提供班级删除保护所需的确认状态。 */
@Component
class ConfirmedGradeQuery implements ConfirmedGradeLookup {
    private final GradeSheetRepository sheets;

    ConfirmedGradeQuery(GradeSheetRepository sheets) {
        this.sheets = sheets;
    }

    @Override
    public boolean hasConfirmedGrades(long classId) {
        return sheets.hasConfirmedGrades(classId);
    }
}
