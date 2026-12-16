package ph.edu.pup.reservation.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ph.edu.pup.reservation.entity.Notification;
import ph.edu.pup.reservation.entity.Role;
import ph.edu.pup.reservation.entity.User;
import ph.edu.pup.reservation.repository.NotificationRepository;
import ph.edu.pup.reservation.repository.UserRepository;

import java.util.List;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository; // <-- Added to find admin accounts

    public NotificationService(NotificationRepository notificationRepository, UserRepository userRepository) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public void sendNotification(User recipient, String title, String message, String type) {
        if (recipient == null) return;
        Notification n = new Notification();
        n.setRecipient(recipient);
        n.setTitle(title);
        n.setMessage(message);
        n.setType(type);
        notificationRepository.save(n);
    }

    // Broadcasts an operational alert to all active Staff Admins & Super Admins
    @Transactional
    public void sendNotificationToAdmins(String title, String message, String type) {
        List<User> admins = userRepository.findAll().stream()
                .filter(u -> u.isActive() && (u.getRole() == Role.ADMIN || u.getRole() == Role.SUPER_ADMIN))
                .toList();

        for (User admin : admins) {
            sendNotification(admin, title, message, type);
        }
    }

    public List<Notification> getUserNotifications(Long userId) {
        return notificationRepository.findByRecipientIdOrderByCreatedAtDesc(userId);
    }

    public long getUnreadCount(Long userId) {
        return notificationRepository.countByRecipientIdAndIsReadFalse(userId);
    }

    @Transactional
    public void markAsRead(Long notificationId, Long userId) {
        notificationRepository.findById(notificationId).ifPresent(n -> {
            if (n.getRecipient().getId().equals(userId)) {
                n.setRead(true);
                notificationRepository.save(n);
            }
        });
    }

    @Transactional
    public void markAllAsRead(Long userId) {
        List<Notification> list = notificationRepository.findByRecipientIdOrderByCreatedAtDesc(userId);
        for (Notification n : list) {
            n.setRead(true);
        }
        notificationRepository.saveAll(list);
    }

    // Delete a single notification
    @Transactional
    public void deleteNotification(Long notificationId, Long userId) {
        notificationRepository.findById(notificationId).ifPresent(n -> {
            if (n.getRecipient().getId().equals(userId)) {
                notificationRepository.delete(n);
            }
        });
    }

    // Clear all notifications belonging to a specific user
    @Transactional
    public void clearAllNotifications(Long userId) {
        List<Notification> list = notificationRepository.findByRecipientIdOrderByCreatedAtDesc(userId);
        notificationRepository.deleteAll(list);
    }
}