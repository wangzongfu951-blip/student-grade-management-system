package edu.grades.roster;

import edu.grades.platform.Actor;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class RosterController {
    private final RosterService roster;

    RosterController(RosterService roster) {
        this.roster = roster;
    }

    @GetMapping("/classes")
    List<RosterResponses.ClassGroup> listClasses(Actor actor) {
        return roster.listClasses(actor);
    }

    @PostMapping("/classes")
    @ResponseStatus(HttpStatus.CREATED)
    RosterResponses.ClassGroup createClass(Actor actor, @RequestBody(required = false) byte[] body) {
        return roster.createClass(actor, body);
    }

    @PatchMapping("/classes/{classId}")
    RosterResponses.ClassGroup renameClass(Actor actor, @PathVariable String classId,
                                            @RequestBody(required = false) byte[] body) {
        return roster.renameClass(actor, classId, body);
    }

    @DeleteMapping("/classes/{classId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteClass(Actor actor, @PathVariable String classId) {
        roster.deleteClass(actor, classId);
    }

    @GetMapping("/students")
    RosterResponses.StudentPage listStudents(Actor actor, @RequestParam(required = false) String keyword,
                                              @RequestParam(required = false) String classId,
                                              @RequestParam(required = false) String page,
                                              @RequestParam(required = false) String size) {
        return roster.listStudents(actor, keyword, classId, page, size);
    }

    @PostMapping("/classes/{classId}/students")
    @ResponseStatus(HttpStatus.CREATED)
    RosterResponses.StudentCreated createStudent(Actor actor, @PathVariable String classId,
                                                  @RequestBody(required = false) byte[] body) {
        return roster.createStudent(actor, classId, body);
    }

    @PatchMapping("/students/{studentId}")
    RosterResponses.Student updateStudent(Actor actor, @PathVariable String studentId,
                                          @RequestBody(required = false) byte[] body) {
        return roster.updateStudent(actor, studentId, body);
    }
}
