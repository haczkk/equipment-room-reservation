package ph.edu.pup.reservation.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import ph.edu.pup.reservation.entity.Notification;
import ph.edu.pup.reservation.entity.User;
import ph.edu.pup.reservation.service.NotificationService;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ResponseEntity<?> getNotifications(Authentication authentication) {
        User loggedIn = (User) authentication.getPrincipal();
        List<Notification> list = notificationService.getUserNotifications(loggedIn.getId());
        long unread = notificationService.getUnreadCount(loggedIn.getId());

        List<Map<String, Object>> items = list.stream().map(n -> Map.<String, Object>of(
                "id", n.getId(),
                "title", n.getTitle(),
                "message", n.getMessage(),
                "type", n.getType() != null ? n.getType() : "INFO",
                "isRead", n.isRead(),
                "time", n.getCreatedAt() != null ? n.getCreatedAt().toString().replace('T', ' ').substring(0, 16) : ""
        )).toList();

        return ResponseEntity.ok(Map.of("unreadCount", unread, "notifications", items));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<?> markRead(@PathVariable Long id, Authentication authentication) {
        User loggedIn = (User) authentication.getPrincipal();
        notificationService.markAsRead(id, loggedIn.getId());
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/read-all")
    public ResponseEntity<?> markAllRead(Authentication authentication) {
        User loggedIn = (User) authentication.getPrincipal();
        notificationService.markAllAsRead(loggedIn.getId());
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/{id}/delete")
    public ResponseEntity<?> deleteNotification(@PathVariable Long id, Authentication authentication) {
        User loggedIn = (User) authentication.getPrincipal();
        notificationService.deleteNotification(id, loggedIn.getId());
        return ResponseEntity.ok(Map.of("success", true, "message", "Notification deleted."));
    }

    @PostMapping("/clear-all")
    public ResponseEntity<?> clearAllNotifications(Authentication authentication) {
        User loggedIn = (User) authentication.getPrincipal();
        notificationService.clearAllNotifications(loggedIn.getId());
        return ResponseEntity.ok(Map.of("success", true, "message", "All notifications cleared."));
    }
}