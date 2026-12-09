package edu.grades.course;

import edu.grades.platform.Actor;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AcademicTermService {
    public record Term(long id, String code, String name, LocalDate startDate, LocalDate endDate,
                       String makeupAt, boolean current) {}

    private final JdbcTemplate jdbc;

    AcademicTermService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Term> terms(Actor actor) {
        if (!"TEACHER".equals(actor.role()) && !"STUDENT".equals(actor.role())) {
            actor.requireRole("TEACHER");
        }
        return jdbc.query("""
            SELECT id, code, name, start_date, end_date,
                   DATE_FORMAT(makeup_at, '%Y-%m-%d %H:%i:%s') AS makeup_at, is_current
            FROM academic_term ORDER BY start_date DESC, id DESC
            """, (rs, row) -> new Term(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
            rs.getDate("start_date").toLocalDate(), rs.getDate("end_date").toLocalDate(),
            rs.getString("makeup_at"), rs.getBoolean("is_current")));
    }
}
