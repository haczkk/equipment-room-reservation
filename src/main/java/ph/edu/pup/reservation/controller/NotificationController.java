package ph.edu.pup.reservation.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import ph.edu.pup.reservation.entity.Notification;
import ph.edu.pup.reservation.service.NotificationService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    // GET /api/notifications?userId=2
    @GetMapping
    public ResponseEntity<?> getNotifications(@RequestParam Long userId) {
        List<Notification> list = notificationService.getUserNotifications(userId);
        long unread = notificationService.getUnreadCount(userId);

        List<Map<String, Object>> items = new ArrayList<>();
        for (Notification n : list) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", n.getId());
            map.put("title", n.getTitle());
            map.put("message", n.getMessage());
            map.put("type", n.getType() != null ? n.getType() : "INFO");
            map.put("isRead", n.isRead());
            map.put("time", n.getCreatedAt() != null ? n.getCreatedAt().toString().replace('T', ' ').substring(0, 16) : "");
            items.add(map);
        }

        Map<String, Object> response = new HashMap<>();
        response.put("unreadCount", unread);
        response.put("notifications", items);

        return ResponseEntity.ok(response);
    }

    // POST /api/notifications/{id}/read
    @PostMapping("/{id}/read")
    public ResponseEntity<?> markRead(@PathVariable Long id) {
        notificationService.markAsRead(id);
        return ResponseEntity.ok(Map.of("success", true));
    }

    // POST /api/notifications/read-all (Supports both JSON Body from Navbar.tsx and Query Params)
    @PostMapping("/read-all")
    public ResponseEntity<?> markAllRead(
            @RequestParam(required = false) Long userId,
            @RequestBody(required = false) Map<String, Object> body) {
        
        Long targetId = userId;
        if (targetId == null && body != null && body.containsKey("userId")) {
            targetId = Long.valueOf(body.get("userId").toString());
        }

        if (targetId != null) {
            notificationService.markAllAsRead(targetId);
        }
        return ResponseEntity.ok(Map.of("success", true));
    }

    // POST /api/notifications/{id}/delete
    @PostMapping("/{id}/delete")
    public ResponseEntity<?> deleteNotification(@PathVariable Long id) {
        notificationService.deleteNotification(id);
        return ResponseEntity.ok(Map.of("success", true, "message", "Notification deleted."));
    }

    // POST /api/notifications/clear-all?userId=2
    @PostMapping("/clear-all")
    public ResponseEntity<?> clearAllNotifications(@RequestParam Long userId) {
        notificationService.clearAllNotifications(userId);
        return ResponseEntity.ok(Map.of("success", true, "message", "All notifications cleared."));
    }
}