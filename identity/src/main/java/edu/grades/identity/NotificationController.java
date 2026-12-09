package edu.grades.identity;

import edu.grades.platform.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 学生与教师共用的通知中心，以及教师课程公告入口。 */
@RestController
@RequestMapping("/api")
class NotificationController {
    private final NotificationService notifications;

    NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/notifications")
    List<NotificationService.NotificationView> list(Actor actor) {
        return notifications.list(actor);
    }

    @PatchMapping("/notifications/{notificationId}/read")
    ResponseEntity<Void> markRead(Actor actor, @PathVariable long notificationId) {
        notifications.markRead(actor, notificationId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/notifications/read-all")
    ReadAllResponse markAllRead(Actor actor) {
        return new ReadAllResponse(notifications.markAllRead(actor));
    }

    @PostMapping("/courses/{courseId}/notifications")
    PublishResponse publish(Actor actor, @PathVariable long courseId,
                            @Valid @RequestBody CourseNoticeRequest request) {
        return new PublishResponse(notifications.publishCourseNotice(actor, courseId, request.title(), request.content()));
    }

    record CourseNoticeRequest(
            @NotBlank(message = "请输入通知标题") @Size(max = 128, message = "通知标题最多 128 个字符") String title,
            @NotBlank(message = "请输入通知内容") @Size(max = 1000, message = "通知内容最多 1000 个字符") String content) {}

    record ReadAllResponse(int updated) {}
    record PublishResponse(int sent) {}
}
