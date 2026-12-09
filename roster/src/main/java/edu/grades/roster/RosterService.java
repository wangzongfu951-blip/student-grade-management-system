package edu.grades.roster;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.grades.identity.AccountService;
import edu.grades.platform.Actor;
import edu.grades.platform.ApiException;
import jakarta.validation.Validator;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RosterService {
    /** 课程模块只获取入课所需的在校档案快照。 */
    public record StudentReference(long id, String studentNo, String name, Long classId, String className) {}

    private final RosterRepository repository;
    private final ConfirmedGradeLookup gradeLookup;
    private final AccountService accounts;
    private final Validator validator;
    private final ObjectMapper mapper;

    RosterService(RosterRepository repository, ConfirmedGradeLookup gradeLookup, AccountService accounts,
                  Validator validator, ObjectMapper mapper) {
        this.repository = repository;
        this.gradeLookup = gradeLookup;
        this.accounts = accounts;
        this.validator = validator;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public Optional<StudentReference> findStudentForEnrollment(String studentNo) {
        return repository.findStudentByNo(studentNo).map(RosterService::reference);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<String> lockActiveClass(long classId) {
        // 调用方必须持有事务，确保保护班级的锁持续到业务写入结束。
        return repository.lockActiveClass(classId);
    }

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public List<StudentReference> listClassStudentsForEnrollment(long classId) {
        return repository.listClassStudents(classId).stream().map(RosterService::reference).toList();
    }

    @Transactional(readOnly = true)
    public List<RosterResponses.ClassGroup> listClasses(Actor actor) {
        actor.requireRole("TEACHER");
        return repository.listClasses();
    }

    @Transactional
    public RosterResponses.ClassGroup createClass(Actor actor, byte[] body) {
        actor.requireRole("TEACHER");
        String name = className(body);
        try {
            return new RosterResponses.ClassGroup(repository.insertClass(name), name, 0);
        } catch (DuplicateKeyException error) {
            throw duplicateClassName();
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RosterResponses.ClassGroup renameClass(Actor actor, String rawClassId, byte[] body) {
        actor.requireRole("TEACHER");
        long classId = RosterRequests.id(rawClassId, "classId");
        String oldName = requireActiveClass(classId);
        String name = className(body);
        if (!oldName.equals(name)) {
            try {
                repository.renameClass(classId, name);
            } catch (DuplicateKeyException error) {
                throw duplicateClassName();
            }
            repository.auditClassChange(actor.id(), "CLASS_RENAME", classId, oldName, name);
        }
        return new RosterResponses.ClassGroup(classId, name, repository.countClassStudents(classId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteClass(Actor actor, String rawClassId) {
        actor.requireRole("TEACHER");
        long classId = RosterRequests.id(rawClassId, "classId");
        String name = requireActiveClass(classId);
        // 已确认成绩的保护优先。该检查在共享班级行锁内完成。
        if (gradeLookup.hasConfirmedGrades(classId)) {
            throw new ApiException(HttpStatus.CONFLICT, "CLASS_HAS_CONFIRMED_GRADES", "该班存在已确认成绩，不能删除");
        }
        int count = repository.countClassStudents(classId);
        if (count > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "CLASS_NOT_EMPTY",
                "该班仍有 " + count + " 名学生，请先转出或调整归属",
                List.of(Map.of("field", "studentCount", "value", count)));
        }
        repository.deleteClass(classId);
        repository.auditClassChange(actor.id(), "CLASS_DELETE", classId, name, null);
    }

    @Transactional(readOnly = true)
    public RosterResponses.StudentPage listStudents(Actor actor, String keyword, String rawClassId,
                                                   String rawPage, String rawSize) {
        actor.requireRole("TEACHER");
        Long classId = rawClassId == null || rawClassId.isBlank() ? null : RosterRequests.id(rawClassId, "classId");
        var query = RosterRequests.validated(validator, new RosterRequests.StudentQuery(
            RosterRequests.pageValue(rawPage, 1, "page"), RosterRequests.pageValue(rawSize, 20, "size")));
        return repository.listStudents(keyword == null ? "" : keyword.strip(), classId, query.page(), query.size());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RosterResponses.StudentCreated createStudent(Actor actor, String rawClassId, byte[] rawBody) {
        actor.requireRole("TEACHER");
        long classId = RosterRequests.id(rawClassId, "classId");
        String className = requireActiveClass(classId);
        JsonNode body = RosterRequests.object(mapper, rawBody);
        var values = RosterRequests.validated(validator, new RosterRequests.StudentFields(
            RosterRequests.text(body, "name"), RosterRequests.text(body, "studentNo")));
        rejectDuplicateStudent(values.studentNo(), null);
        String initialPassword = initialPassword(values.studentNo());

        // 账号与档案共享同一事务。并发冲突仍由数据库唯一索引兜底。
        Actor account;
        try {
            account = accounts.create(values.studentNo(), initialPassword, "STUDENT", values.name());
        } catch (DataIntegrityViolationException error) {
            if (error.getMostSpecificCause() instanceof SQLException sqlError && sqlError.getErrorCode() == 1062) {
                rejectDuplicateStudent(values.studentNo(), null);
                throw new ApiException(HttpStatus.CONFLICT, "STUDENT_NO_DUPLICATE", "该学号已用作登录账号",
                    List.of(Map.of("field", "studentNo")));
            }
            throw error;
        }
        long studentId;
        try {
            studentId = repository.insertStudent(account.id(), values.studentNo(), values.name(), classId);
        } catch (DuplicateKeyException error) {
            throw duplicateStudentNo(values.studentNo());
        }
        return new RosterResponses.StudentCreated(studentId, values.studentNo(), values.name(), classId, className,
            new RosterResponses.Account(account.username(), initialPassword));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RosterResponses.Student updateStudent(Actor actor, String rawStudentId, byte[] rawBody) {
        actor.requireRole("TEACHER");
        long studentId = RosterRequests.id(rawStudentId, "studentId");
        if (!repository.studentExists(studentId)) {
            throw studentNotFound();
        }
        JsonNode body = RosterRequests.object(mapper, rawBody);
        var values = RosterRequests.validated(validator, new RosterRequests.StudentFields(
            body.has("name") ? RosterRequests.text(body, "name") : null,
            body.has("studentNo") ? RosterRequests.text(body, "studentNo") : null));
        Long requestedClass = RosterRequests.classId(body);
        // 先锁迁入班级，再锁学生。入课也沿用班级优先的锁顺序。
        if (requestedClass != null) {
            requireActiveClass(requestedClass);
        }
        var previous = repository.lockStudent(studentId).orElseThrow(RosterService::studentNotFound);
        String name = values.name() == null ? previous.name() : values.name();
        String studentNo = values.studentNo() == null ? previous.studentNo() : values.studentNo();
        Long classId = body.has("classId") ? requestedClass : previous.classId();
        if (values.studentNo() != null) {
            rejectDuplicateStudent(studentNo, studentId);
        }
        try {
            repository.updateStudent(studentId, studentNo, name, classId);
        } catch (DuplicateKeyException error) {
            throw duplicateStudentNo(studentNo);
        }
        if (!Objects.equals(name, previous.name())) {
            // 学生端顶栏来自登录资料，需与档案姓名同步，但不改动原登录名。
            accounts.updateDisplayName(previous.userId(), name);
        }
        if (!Objects.equals(classId, previous.classId())) {
            repository.auditStudentMove(actor.id(), studentId, previous.classId(), classId);
        }
        return repository.findStudentById(studentId).orElseThrow(RosterService::studentNotFound);
    }

    private static StudentReference reference(RosterResponses.Student student) {
        return new StudentReference(student.id(), student.studentNo(), student.name(), student.classId(), student.className());
    }

    private String className(byte[] rawBody) {
        JsonNode body = RosterRequests.object(mapper, rawBody);
        return RosterRequests.validated(validator, new RosterRequests.ClassNameRequest(RosterRequests.text(body, "name"))).name();
    }

    private String requireActiveClass(long classId) {
        return repository.lockActiveClass(classId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "班级不存在"));
    }

    private void rejectDuplicateStudent(String number, Long excludeId) {
        repository.findStudentByNo(number).filter(student -> !Objects.equals(student.id(), excludeId)).ifPresent(student -> {
            throw duplicateStudentNo(student);
        });
    }

    private ApiException duplicateStudentNo(String number) {
        return repository.findStudentByNo(number).map(RosterService::duplicateStudentNo)
            .orElseGet(() -> new ApiException(HttpStatus.CONFLICT, "STUDENT_NO_DUPLICATE", "该学号已存在",
                List.of(Map.of("field", "studentNo"))));
    }

    private static ApiException duplicateStudentNo(RosterResponses.Student student) {
        String className = student.className() == null ? "待分班" : student.className();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("field", "studentNo");
        detail.put("reason", "该学号已存在");
        detail.put("classId", student.classId());
        detail.put("className", className);
        return new ApiException(HttpStatus.CONFLICT, "STUDENT_NO_DUPLICATE",
            "该学号已存在（当前班级：" + className + "）", List.of(detail));
    }

    private static ApiException duplicateClassName() {
        return new ApiException(HttpStatus.CONFLICT, "CLASS_NAME_DUPLICATE", "班级名称已存在");
    }

    private static ApiException studentNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "学生不存在");
    }

    private static String initialPassword(String studentNo) {
        // 学号不足六位时按原型在左侧补零，保证符合登录密码的长度要求。
        String padded = "000000" + studentNo;
        return padded.substring(padded.length() - 6);
    }
}
