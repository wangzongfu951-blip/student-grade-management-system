package edu.grades.grade;

import edu.grades.platform.Actor;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class GradeAppealController {
    private final GradeAppealService appeals;

    GradeAppealController(GradeAppealService appeals) {
        this.appeals = appeals;
    }

    @PostMapping("/student/appeals")
    public GradeAppealService.AppealView create(Actor actor, @RequestBody(required = false) byte[] body) {
        return appeals.create(actor, body);
    }

    @GetMapping("/student/appeals")
    public List<GradeAppealService.AppealView> myAppeals(Actor actor,
                                                         @RequestParam(required = false) String courseId) {
        return appeals.listMine(actor, courseId);
    }

    @GetMapping("/teacher/appeals")
    public List<GradeAppealService.AppealView> teacherAppeals(Actor actor,
                                                              @RequestParam(required = false) String courseId,
                                                              @RequestParam(required = false) String status) {
        return appeals.listForTeacher(actor, courseId, status);
    }

    @PatchMapping("/appeals/{appealId}")
    public GradeAppealService.AppealView handle(Actor actor, @PathVariable String appealId,
                                                @RequestBody(required = false) byte[] body) {
        return appeals.handle(actor, appealId, body);
    }
}
