package ph.edu.pup.reservation.service;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ph.edu.pup.reservation.dto.CreateAdminDTO;
import ph.edu.pup.reservation.entity.*;
import ph.edu.pup.reservation.repository.*;

import java.util.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class SuperAdminService {

    private final RegistrationCodeRepository codeRepository;
    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final NotificationRepository notificationRepository;
    private final ReservationRepository reservationRepository;
    private final ResourceItemRepository resourceRepository;

    public SuperAdminService(RegistrationCodeRepository codeRepository, 
                             AuditLogRepository auditLogRepository,
                             UserRepository userRepository,
                             PasswordEncoder passwordEncoder,
                             NotificationRepository notificationRepository,
                             ReservationRepository reservationRepository,
                             ResourceItemRepository resourceRepository) {
        this.codeRepository = codeRepository;
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.notificationRepository = notificationRepository;
        this.reservationRepository = reservationRepository;
        this.resourceRepository = resourceRepository;
    }

    private void verifySuperAdminPrivileges(String adminEmail) {
        User user = userRepository.findByEmail(adminEmail)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + adminEmail));
        if (user.getRole() != Role.SUPER_ADMIN) {
            throw new IllegalArgumentException("Access Denied: Super Administrator privileges required.");
        }
    }

    @PersistenceContext
    private EntityManager entityManager;

    // 1. Generate section registration code
    @Transactional
    public RegistrationCode generateCodeForSection(String section, String adminEmail) {
        verifySuperAdminPrivileges(adminEmail);

        if (section == null || section.trim().isEmpty()) {
            throw new IllegalArgumentException("Section name cannot be empty.");
        }

        String cleanTrimmedSection = section.trim();

        // 1. Rule Check: Block if an active Class President already exists for this section
        if (userRepository.existsBySectionIgnoreCaseAndActiveTrue(cleanTrimmedSection)) {
            throw new IllegalArgumentException("An active Class President account already exists for section " + cleanTrimmedSection + ".");
        }

        // 2. Rule Check: Block if a registration code has already been issued for this section
        if (codeRepository.existsByAssignedSectionIgnoreCase(cleanTrimmedSection)) {
            throw new IllegalArgumentException("A registration code has already been generated for section " + cleanTrimmedSection + ". Please use or delete the existing code first.");
        }

        String cleanSection = cleanTrimmedSection.replaceAll("[^a-zA-Z0-9]", "").toUpperCase();
        String randomSuffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
        String generatedCode = "SEC-" + cleanSection + "-" + randomSuffix;

        RegistrationCode regCode = new RegistrationCode();
        regCode.setCode(generatedCode);
        regCode.setAssignedSection(cleanTrimmedSection);
        regCode.setUsed(false);

        RegistrationCode saved = codeRepository.save(regCode);
        logAction(adminEmail, "GENERATE_CODE", "Generated registration code " + generatedCode + " for section " + cleanTrimmedSection);
        return saved;
    }

    // 2. View all registration codes
    public List<RegistrationCode> getAllCodes() {
        return codeRepository.findAll();
    }

    // 3. View full audit trail
    public List<AuditLog> getAuditLogs() {
        return auditLogRepository.findAllByOrderByTimestampDesc();
    }

    // 4. View all registered accounts
    public List<Map<String, Object>> getAllUsers(String adminEmail) {
        verifySuperAdminPrivileges(adminEmail);

        List<User> users = userRepository.findAll();
        List<Map<String, Object>> result = new ArrayList<>();

        for (User u : users) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", u.getId());
            map.put("fullName", u.getFullName());
            map.put("email", u.getEmail());
            map.put("role", u.getRole().name());
            map.put("section", u.getSection() != null ? u.getSection() : "N/A");
            map.put("active", u.isActive());
            result.add(map);
        }

        return result;
    }

    // 5. Create new Staff Administrator account
    @Transactional
    public User createAdminAccount(CreateAdminDTO dto, String superAdminEmail) {
        verifySuperAdminPrivileges(superAdminEmail);

        if (userRepository.findByEmail(dto.getEmail()).isPresent()) {
            throw new IllegalArgumentException("An account with this email already exists.");
        }

        if (dto.getPassword() == null || dto.getPassword().length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters.");
        }

        User admin = new User();
        admin.setFullName(dto.getFullName().trim());
        admin.setEmail(dto.getEmail().trim());
        admin.setPassword(passwordEncoder.encode(dto.getPassword()));
        admin.setRole(Role.ADMIN);
        admin.setSection(null);
        admin.setActive(true);

        User saved = userRepository.save(admin);
        logAction(superAdminEmail, "CREATE_ADMIN", "Created new Staff Administrator account for " + saved.getEmail());
        return saved;
    }

    // 6. Delete created Staff Admin or Class President account
    @Transactional
    public void deleteAdminAccount(Long userId, String superAdminEmail) {
        verifySuperAdminPrivileges(superAdminEmail);

        User targetUser = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found."));

        User caller = userRepository.findByEmail(superAdminEmail).orElseThrow();
        if (targetUser.getId().equals(caller.getId())) {
            throw new IllegalArgumentException("You cannot delete your own Super Administrator account.");
        }

        if (targetUser.getRole() == Role.SUPER_ADMIN) {
            throw new IllegalArgumentException("Cannot delete a Super Administrator account.");
        }

        List<Reservation> userReservations = reservationRepository.findByPresidentIdOrderByCreatedAtDesc(userId);

        // 1. SAFETY CHECK: Block deletion if user has items currently checked out!
        boolean hasUnreturned = userReservations.stream()
                .anyMatch(r -> r.getStatus() == ReservationStatus.PICKED_UP);

        if (hasUnreturned) {
            throw new IllegalStateException("Cannot delete " + targetUser.getFullName() + 
                    ": This account currently has room keys or equipment checked out. They must be returned to the admin desk first.");
        }

        // Clean up linked notifications and past reservations
        notificationRepository.deleteAll(notificationRepository.findByRecipientIdOrderByCreatedAtDesc(userId));
        reservationRepository.deleteAll(userReservations);

        if (targetUser.getRole() == Role.CLASS_PRESIDENT && targetUser.getSection() != null) {
            List<RegistrationCode> oldCodes = codeRepository.findByAssignedSectionIgnoreCase(targetUser.getSection());
            codeRepository.deleteAll(oldCodes);
        }

        userRepository.delete(targetUser);
        logAction(superAdminEmail, "DELETE_USER", "Deleted " + targetUser.getRole().name() + " account: " + targetUser.getEmail());
    }

    // 7. Toggle account status (Active <-> Deactivated)
    @Transactional
    public boolean toggleUserStatus(Long userId, String superAdminEmail) {
        verifySuperAdminPrivileges(superAdminEmail);

        User targetUser = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found."));

        User caller = userRepository.findByEmail(superAdminEmail).orElseThrow();
        if (targetUser.getId().equals(caller.getId())) {
            throw new IllegalArgumentException("You cannot deactivate your own Super Admin account.");
        }

        targetUser.setActive(!targetUser.isActive());
        userRepository.save(targetUser);

        // If DEACTIVATING the account: cancel all future pending and approved bookings to release slots on the timetable
        if (!targetUser.isActive()) {
            List<Reservation> activeReservations = reservationRepository.findByPresidentIdOrderByCreatedAtDesc(userId);
            for (Reservation r : activeReservations) {
                if (r.getStatus() == ReservationStatus.AUTO_APPROVED 
                        || r.getStatus() == ReservationStatus.APPROVED 
                        || r.getStatus() == ReservationStatus.PENDING) {
                    
                    r.setStatus(ReservationStatus.CANCELLED);
                    reservationRepository.save(r);

                    logAction("SYSTEM", "AUTO_CANCEL", 
                              "Reservation #" + r.getId() + " for " + r.getResource().getName() + " was auto-cancelled due to account deactivation of " + targetUser.getEmail());
                }
            }
        }

        String statusStr = targetUser.isActive() ? "ACTIVATED" : "DEACTIVATED";
        logAction(superAdminEmail, "TOGGLE_USER_STATUS", "Super Admin set account " + targetUser.getEmail() + " to " + statusStr);

        return targetUser.isActive();
    }

    // 8. Academic Year Rollover & System Reset
    @Transactional
    public String resetAcademicYear(String superAdminEmail) {
        verifySuperAdminPrivileges(superAdminEmail);

        // 1. Delete all notifications and reservation records
        notificationRepository.deleteAll();
        reservationRepository.deleteAll();

        // 2. Delete all section registration codes from past year
        codeRepository.deleteAll();

        // 3. Delete all graduating Class President accounts (preserves ADMIN and SUPER_ADMIN)
        List<User> presidents = userRepository.findAll().stream()
                .filter(u -> u.getRole() == Role.CLASS_PRESIDENT)
                .toList();
        userRepository.deleteAll(presidents);

        // 4. Wipe campus facilities & equipment inventory so fresh resources can be set up
        resourceRepository.deleteAll();

        // 5. Clear old audit trail logs from the past school year
        auditLogRepository.deleteAll();

        entityManager.createNativeQuery("ALTER TABLE resources AUTO_INCREMENT = 1").executeUpdate();
        entityManager.createNativeQuery("ALTER TABLE reservations AUTO_INCREMENT = 1").executeUpdate();
        entityManager.createNativeQuery("ALTER TABLE notifications AUTO_INCREMENT = 1").executeUpdate();
        entityManager.createNativeQuery("ALTER TABLE registration_codes AUTO_INCREMENT = 1").executeUpdate();
        entityManager.createNativeQuery("ALTER TABLE audit_logs AUTO_INCREMENT = 1").executeUpdate();
        entityManager.createNativeQuery("ALTER TABLE users AUTO_INCREMENT = 1").executeUpdate();

        // 6. Record the fresh rollover start in the new audit trail
        logAction(superAdminEmail, "ACADEMIC_YEAR_RESET", 
                  "Executed annual system rollover: Cleared president accounts, past reservations, audit trail, and campus inventory.");

        return "Academic Year Rollover completed successfully. System is completely fresh for the new school year.";
    }

    // Delete an unused section registration code
    @Transactional
    public void deleteCode(Long codeId, String superAdminEmail) {
        verifySuperAdminPrivileges(superAdminEmail);

        RegistrationCode regCode = codeRepository.findById(codeId)
                .orElseThrow(() -> new IllegalArgumentException("Registration code not found."));

        if (regCode.isUsed()) {
            throw new IllegalStateException("Cannot delete this code because it has already been used by a Class President.");
        }

        String codeStr = regCode.getCode();
        codeRepository.delete(regCode);

        logAction(superAdminEmail, "DELETE_CODE", "Deleted unused registration code: " + codeStr);
    }

    private void logAction(String user, String action, String details) {
        AuditLog log = new AuditLog();
        log.setPerformedBy(user);
        log.setAction(action);
        log.setDetails(details);
        auditLogRepository.save(log);
    }
}