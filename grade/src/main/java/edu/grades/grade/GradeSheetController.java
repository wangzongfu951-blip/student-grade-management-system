package edu.grades.grade;

import edu.grades.platform.Actor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/courses/{courseId}/sheets/{classId}")
public class GradeSheetController {
    private final GradeSheetService sheets;

    GradeSheetController(GradeSheetService sheets) {
        this.sheets = sheets;
    }

    @GetMapping
    public GradeSheetService.SheetResponse getSheet(Actor actor, @PathVariable String courseId,
                                                    @PathVariable String classId) {
        return sheets.getSheet(actor, courseId, classId);
    }

    @PutMapping
    public GradeSheetService.SaveResult saveSheet(Actor actor, @PathVariable String courseId,
                                                  @PathVariable String classId,
                                                  @RequestBody(required = false) byte[] body) {
        return sheets.save(actor, courseId, classId, body);
    }

    @PostMapping("/confirm")
    public GradeSheetService.ConfirmResult confirmSheet(Actor actor, @PathVariable String courseId,
                                                        @PathVariable String classId,
                                                        @RequestBody(required = false) byte[] body) {
        return sheets.confirm(actor, courseId, classId, body);
    }
}
