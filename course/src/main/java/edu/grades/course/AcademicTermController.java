package edu.grades.course;

import edu.grades.platform.Actor;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AcademicTermController {
    private final AcademicTermService terms;

    AcademicTermController(AcademicTermService terms) {
        this.terms = terms;
    }

    @GetMapping("/terms")
    public List<AcademicTermService.Term> list(Actor actor) {
        return terms.terms(actor);
    }
}
