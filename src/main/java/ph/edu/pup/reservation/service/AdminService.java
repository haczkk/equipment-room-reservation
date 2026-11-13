package ph.edu.pup.reservation.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ph.edu.pup.reservation.dto.ResourceRequestDTO;
import ph.edu.pup.reservation.entity.*;
import ph.edu.pup.reservation.repository.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;

@Service
public class AdminService {
    private final ReservationRepository reservationRepository;
    private final ResourceItemRepository resourceRepository;
    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository; // <-- Added
    private final NotificationService notificationService;

    public AdminService(ReservationRepository reservationRepository,
                        ResourceItemRepository resourceRepository,
                        AuditLogRepository auditLogRepository,
                        UserRepository userRepository,
                        NotificationService notificationService) {
        this.reservationRepository = reservationRepository;
        this.resourceRepository = resourceRepository;
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
    }

    // Security Check: verifies caller is an Admin or Super Admin
    private void verifyAdminPrivileges(String adminEmail) {
        User user = userRepository.findByEmail(adminEmail)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + adminEmail));
        if (user.getRole() != Role.ADMIN && user.getRole() != Role.SUPER_ADMIN) {
            throw new IllegalArgumentException("Access Denied: Administrative privileges required.");
        }
    }

    public List<Reservation> getPendingReservations() {
        return reservationRepository.findAll().stream()
                .filter(r -> r.getStatus() == ReservationStatus.PENDING)
                .toList();
    }

    @Value("${app.pickup.strict-timing:false}")
    private boolean strictTiming;

    // 2. Admin Approves a pending request with Automatic Conflict Override
    @Transactional
    public Reservation approveReservation(Long reservationId, String adminEmail) {
        verifyAdminPrivileges(adminEmail);

        Reservation res = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        if (res.getStatus() != ReservationStatus.PENDING) {
            throw new IllegalStateException("Only PENDING requests can be approved.");
        }

        ResourceItem resource = res.getResource();

        // 1. Safety Check: If someone is currently using the room/item right now, do not override
        List<Reservation> activePickedUp = reservationRepository
                .findByResourceIdAndReservationDateAndStatusIn(resource.getId(), res.getReservationDate(), List.of(ReservationStatus.PICKED_UP))
                .stream()
                .filter(other -> !other.getId().equals(res.getId()))
                .filter(other -> timesOverlap(res.getStartTime(), res.getEndTime(), other.getStartTime(), other.getEndTime()))
                .toList();

        if (!activePickedUp.isEmpty()) {
            throw new IllegalStateException("Cannot approve: " + resource.getName() + " is currently in use by another class.");
        }

        // 2. Architectural Override: Cancel any conflicting AUTO_APPROVED or APPROVED bookings
        List<ReservationStatus> conflictingStatuses = List.of(
                ReservationStatus.AUTO_APPROVED,
                ReservationStatus.APPROVED
        );

        List<Reservation> conflictingBookings = reservationRepository
                .findByResourceIdAndReservationDateAndStatusIn(resource.getId(), res.getReservationDate(), conflictingStatuses)
                .stream()
                .filter(other -> !other.getId().equals(res.getId()))
                .filter(other -> timesOverlap(res.getStartTime(), res.getEndTime(), other.getStartTime(), other.getEndTime()))
                .toList();

        for (Reservation conflict : conflictingBookings) {
            conflict.setStatus(ReservationStatus.CANCELLED);
            conflict.setCancellationReason("Administrative Priority Override: Room reassigned to #" + res.getId() + " (" + res.getPurpose() + ")");
            reservationRepository.save(conflict);

            // Notify the displaced student of the administrative override
            notificationService.sendNotification(
                conflict.getPresident(),
                "Reservation Overridden by Admin",
                "Your booking for " + resource.getName() + " on " + conflict.getReservationDate() 
                    + " (" + conflict.getStartTime().toString().substring(0, 5) + "-" + conflict.getEndTime().toString().substring(0, 5) 
                    + ") was cancelled due to an administrative priority override.",
                "WARNING"
            );

            logAction(adminEmail, "ADMIN_OVERRIDE_CANCEL", 
                "Overrode and cancelled conflicting reservation #" + conflict.getId() + " (" + conflict.getPresident().getFullName() + ") in favor of #" + res.getId());
        }

        // 3. Approve the pending request and issue token
        res.setStatus(ReservationStatus.APPROVED);
        res.setPickupToken("TCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        res.setTokenExpiresAt(res.getReservationDate().atTime(res.getStartTime()).plusMinutes(30));

        // Notify the approved student
        notificationService.sendNotification(
            res.getPresident(),
            "Reservation Approved!",
            "Your booking for " + resource.getName() + " on " + res.getReservationDate() + " was approved. Token: " + res.getPickupToken(),
            "SUCCESS"
        );

        logAction(adminEmail, "MANUAL_APPROVE", 
                  "Admin approved reservation ID #" + res.getId() + " for " + resource.getName() 
                  + (conflictingBookings.isEmpty() ? "" : " (Overrode " + conflictingBookings.size() + " conflicting booking(s))"));

        return reservationRepository.save(res);
    }

    @Transactional
    public Reservation rejectReservation(Long reservationId, String adminEmail, String reason) {
        verifyAdminPrivileges(adminEmail);

        Reservation res = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        if (res.getStatus() != ReservationStatus.PENDING) {
            throw new IllegalStateException("Only PENDING requests can be rejected.");
        }

        res.setStatus(ReservationStatus.REJECTED);

        res.setCancellationReason(reason);

        notificationService.sendNotification(
          res.getPresident(),
          "Reservation Rejected",
          "Your booking for " + res.getResource().getName() + " was rejected. Reason: " + reason,
          "DANGER"
        );
        
        logAction(adminEmail, "REJECT", "Rejected reservation ID #" + res.getId() + ". Reason: " + reason);

        return reservationRepository.save(res);
    }

    // 4. Admin verifies and redeems pickup token (Releases key or equipment)
    @Transactional
    public Reservation redeemTokenAndPickup(String token, String adminEmail) {
        verifyAdminPrivileges(adminEmail);

        Reservation res = reservationRepository.findByPickupTokenAndTokenRedeemedFalse(token)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or already redeemed pickup token."));

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime scheduledStart = res.getReservationDate().atTime(res.getStartTime());

        // 1. Scheduled Timing Check (Controlled by app.pickup.strict-timing flag)
        if (strictTiming && now.isBefore(scheduledStart.minusMinutes(15))) {
            throw new IllegalStateException("Cannot release item yet. This reservation is scheduled for " 
                    + res.getReservationDate() + " at " + res.getStartTime() 
                    + ". Pickup opens 15 minutes before the scheduled start time.");
        }

        // 2. Real-World Rule: Expired token check (Grace period passed)
        if (now.isAfter(res.getTokenExpiresAt())) {
            res.setStatus(ReservationStatus.CANCELLED);
            reservationRepository.save(res);
            logAction("SYSTEM", "AUTO_CANCEL", "Token " + token + " expired (no-show grace period ended).");
            throw new IllegalStateException("Grace period expired. Reservation has been cancelled.");
        }

        // 3. Real-World Rule: Physical stock check!
        // If the previous borrower hasn't returned the key/projector yet, the desk physically cannot hand it over!
        ResourceItem resource = res.getResource();

        // Check 1: Is the facility/resource currently broken or under maintenance?
        if (resource.getStatus() == ResourceStatus.UNDER_MAINTENANCE || resource.getMaintenanceQuantity() >= resource.getTotalQuantity()) {
            throw new IllegalStateException("Cannot release " + resource.getName() + ": This resource was reported damaged and is currently under maintenance.");
        }

        // Check 2: For equipment with multiple units, do broken units prevent releasing this quantity?
        int workingUnits = resource.getTotalQuantity() - resource.getMaintenanceQuantity();
        if (workingUnits < res.getRequestedQuantity()) {
            throw new IllegalStateException("Cannot release " + resource.getName() + ": Insufficient working units because " 
                    + resource.getMaintenanceQuantity() + " unit(s) are currently under maintenance.");
        }

        // Check 3: If working units exist but availableQuantity is 0, then the previous borrower has not returned it yet!
        if (resource.getAvailableQuantity() < res.getRequestedQuantity()) {
            throw new IllegalStateException("Cannot release " + resource.getName() + ": Item is currently in use and has not been returned by the previous borrower yet.");
        }

        // Mark picked up
        res.setTokenRedeemed(true);
        res.setStatus(ReservationStatus.PICKED_UP);

        notificationService.sendNotification(
          res.getPresident(),
          "Item Picked Up",
          "You have checked out " + resource.getName() + ". Please return promptly after class.",
          "INFO"
        );

        // Deduct from physical shelf availability
        int newQty = Math.max(0, resource.getAvailableQuantity() - res.getRequestedQuantity());
        resource.setAvailableQuantity(newQty);
        resourceRepository.save(resource);

        logAction(adminEmail, "PICKUP", 
                  "Verified token " + token + ". Released " + resource.getName() + " to " + res.getPresident().getFullName());

        // Inside redeemTokenAndPickup in AdminService.java:
        // ACCOUNTABILITY GUARD: Borrower account must be active to receive campus property
        if (!res.getPresident().isActive()) {
            throw new IllegalStateException("Cannot release " + resource.getName() + ": Borrower's account (" 
                    + res.getPresident().getFullName() + ") is currently deactivated by the administrator.");
        }

        return reservationRepository.save(res);
    }

    // 5. Admin records return with granular damaged quantity and notification alerts
    @Transactional
    public Reservation returnResource(Long reservationId, String adminEmail, boolean markedDamaged, Integer damagedQty) {
        verifyAdminPrivileges(adminEmail);

        Reservation res = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        if (res.getStatus() != ReservationStatus.PICKED_UP) {
            throw new IllegalStateException("Only currently PICKED_UP items can be marked as returned.");
        }

        res.setStatus(ReservationStatus.RETURNED);
        ResourceItem resource = res.getResource();
        int totalReturned = res.getRequestedQuantity();

        if (markedDamaged) {
            // Explicitly declare 'broken' inside the block
            int broken = (damagedQty != null && damagedQty > 0) ? Math.min(damagedQty, totalReturned) : totalReturned;
            int good = totalReturned - broken;

            resource.setMaintenanceQuantity(resource.getMaintenanceQuantity() + broken);
            resource.setAvailableQuantity(resource.getAvailableQuantity() + good);

            if (resource.getMaintenanceQuantity() >= resource.getTotalQuantity()) {
                resource.setStatus(ResourceStatus.UNDER_MAINTENANCE);
            }

            logAction(adminEmail, "MAINTENANCE", broken + " unit(s) of " + resource.getName() + " marked damaged (" + good + " returned in good condition).");

            // Alert all admins about the damage
            notificationService.sendNotificationToAdmins(
                "Equipment Returned Damaged",
                broken + " unit(s) of " + resource.getName() + " returned damaged by " + res.getPresident().getFullName() + " and sent to maintenance.",
                "DANGER"
            );
        } else {
            int newAvailable = Math.min(resource.getTotalQuantity() - resource.getMaintenanceQuantity(), resource.getAvailableQuantity() + totalReturned);
            resource.setAvailableQuantity(newAvailable);
            logAction(adminEmail, "RETURN", "All " + totalReturned + " unit(s) of " + resource.getName() + " returned in good condition.");
        }

        resourceRepository.save(resource);

        // Notify the president that the return was processed
        notificationService.sendNotification(
            res.getPresident(),
            "Resource Returned",
            "Reservation #" + res.getId() + " for " + resource.getName() + " was marked returned. Thank you!",
            "SUCCESS"
        );

        return reservationRepository.save(res);
    }

    @Transactional
    public ResourceItem createResource(ResourceRequestDTO dto, String adminEmail) {
        verifyAdminPrivileges(adminEmail);

        if (dto.getName() == null || dto.getName().trim().isEmpty()) {
            throw new IllegalArgumentException("Resource name cannot be empty.");
        }

        String cleanName = dto.getName().trim();

        // Check for duplicates
        if (resourceRepository.existsByNameIgnoreCase(cleanName)) {
            throw new IllegalArgumentException("A facility or equipment with the name '" + cleanName + "' already exists in campus inventory.");
        }

        ResourceItem resource = new ResourceItem();
        resource.setName(dto.getName().trim());
        resource.setType(dto.getType());

        int qty = dto.getType() == ResourceType.ROOM ? 1 : Math.max(1, dto.getTotalQuantity());
        resource.setTotalQuantity(qty);
        resource.setAvailableQuantity(qty);
        resource.setStatus(ResourceStatus.AVAILABLE);

        ResourceItem saved = resourceRepository.save(resource);
        logAction(adminEmail, "CREATE_RESOURCE", "Added new " + dto.getType().name() + ": " + saved.getName() + " (Qty: " + qty + ")");
        return saved;
    }

    @Transactional
    public ResourceItem repairResourceUnits(Long resourceId, int unitsToRepair, String adminEmail) {
        verifyAdminPrivileges(adminEmail);

        ResourceItem resource = resourceRepository.findById(resourceId)
                .orElseThrow(() -> new IllegalArgumentException("Resource not found."));

        if (resource.getMaintenanceQuantity() <= 0) {
            throw new IllegalArgumentException("No units of " + resource.getName() + " are currently in maintenance.");
        }

        int fixed = Math.min(unitsToRepair, resource.getMaintenanceQuantity());
        resource.setMaintenanceQuantity(resource.getMaintenanceQuantity() - fixed);
        resource.setAvailableQuantity(resource.getAvailableQuantity() + fixed);

        if (resource.getMaintenanceQuantity() < resource.getTotalQuantity()) {
            resource.setStatus(ResourceStatus.AVAILABLE);
        }

        logAction(adminEmail, "REPAIR_UNIT", fixed + " unit(s) of " + resource.getName() + " repaired and returned to available stock (" + resource.getMaintenanceQuantity() + " still in maintenance).");
        return resourceRepository.save(resource);
    }

    @Transactional
    public ResourceItem toggleMaintenance(Long resourceId, String adminEmail) {
        verifyAdminPrivileges(adminEmail);

        ResourceItem resource = resourceRepository.findById(resourceId)
                .orElseThrow(() -> new IllegalArgumentException("Resource not found."));

        // If some units are in maintenance, repair 1 unit by default
        if (resource.getMaintenanceQuantity() > 0) {
            return repairResourceUnits(resourceId, 1, adminEmail);
        } else {
            // Send 1 unit (or the whole room) to maintenance
            int toBreak = resource.getType() == ResourceType.ROOM ? 1 : 1;
            resource.setMaintenanceQuantity(toBreak);
            resource.setAvailableQuantity(Math.max(0, resource.getAvailableQuantity() - toBreak));
            if (resource.getMaintenanceQuantity() >= resource.getTotalQuantity()) {
                resource.setStatus(ResourceStatus.UNDER_MAINTENANCE);
            }
            logAction(adminEmail, "SET_MAINTENANCE", toBreak + " unit(s) of " + resource.getName() + " placed under maintenance.");
            return resourceRepository.save(resource);
        }
    }

    @Transactional
    public ResourceItem setMaintenanceUnits(Long resourceId, int units, String adminEmail) {
        verifyAdminPrivileges(adminEmail);

        ResourceItem resource = resourceRepository.findById(resourceId)
                .orElseThrow(() -> new IllegalArgumentException("Resource not found."));

        if (units <= 0) {
            throw new IllegalArgumentException("Units must be at least 1.");
        }

        if (units > resource.getAvailableQuantity()) {
            throw new IllegalArgumentException("Cannot place " + units + " unit(s) in maintenance. Only " + resource.getAvailableQuantity() + " unit(s) are currently in storage.");
        }

        resource.setMaintenanceQuantity(resource.getMaintenanceQuantity() + units);
        resource.setAvailableQuantity(resource.getAvailableQuantity() - units);

        if (resource.getMaintenanceQuantity() >= resource.getTotalQuantity()) {
            resource.setStatus(ResourceStatus.UNDER_MAINTENANCE);
        }

        logAction(adminEmail, "SET_MAINTENANCE", units + " unit(s) of " + resource.getName() + " placed under maintenance (" + resource.getMaintenanceQuantity() + " total in maintenance).");
        return resourceRepository.save(resource);
    }

    // Delete entire resource OR reduce a specific quantity of equipment units
    @Transactional
    public void deleteResource(Long resourceId, Integer quantityToDelete, String adminEmail) {
        verifyAdminPrivileges(adminEmail);

        ResourceItem resource = resourceRepository.findById(resourceId)
                .orElseThrow(() -> new IllegalArgumentException("Resource not found."));

        // Evaluate null check directly so the compiler knows the 'else' branch is 100% null-safe
        if (quantityToDelete == null || quantityToDelete <= 0 
                || quantityToDelete >= resource.getTotalQuantity() 
                || resource.getType() == ResourceType.ROOM) {
            
            List<Reservation> linked = reservationRepository.findByResourceId(resourceId);
            boolean inUse = linked.stream().anyMatch(r -> r.getStatus() == ReservationStatus.PICKED_UP);
            if (inUse) {
                throw new IllegalStateException("Cannot delete " + resource.getName() + " because units are currently checked out / in use.");
            }

            reservationRepository.deleteAll(linked);
            String name = resource.getName();
            resourceRepository.delete(resource);
            logAction(adminEmail, "DELETE_RESOURCE", "Permanently deleted entire resource: " + name);
        } else {
            // Safe explicit unboxing
            int toRemove = quantityToDelete.intValue();
            int currentTotal = resource.getTotalQuantity();

            // Safety check: ensure we aren't discarding units currently held by students
            int inUse = currentTotal - resource.getAvailableQuantity() - resource.getMaintenanceQuantity();
            int maxRemovable = currentTotal - inUse;

            if (toRemove > maxRemovable) {
                throw new IllegalStateException("Cannot remove " + toRemove + " unit(s). " + inUse + " unit(s) are currently in use by students.");
            }

            // Decommission broken/maintenance units first, then available storage
            int fromMaint = Math.min(toRemove, resource.getMaintenanceQuantity());
            int fromAvail = toRemove - fromMaint;

            resource.setMaintenanceQuantity(resource.getMaintenanceQuantity() - fromMaint);
            resource.setAvailableQuantity(resource.getAvailableQuantity() - fromAvail);
            resource.setTotalQuantity(currentTotal - toRemove);

            if (resource.getMaintenanceQuantity() == 0) {
                resource.setStatus(ResourceStatus.AVAILABLE);
            }

            resourceRepository.save(resource);
            logAction(adminEmail, "REDUCE_RESOURCE_QTY", 
                      "Removed " + toRemove + " unit(s) of " + resource.getName() + " (" + fromMaint + " from maintenance, " + fromAvail + " from available). New total: " + resource.getTotalQuantity());
        }
    }

    public Map<String, Object> getDashboardStats() {
        long pending = reservationRepository.countByStatus(ReservationStatus.PENDING);
        long activePickups = reservationRepository.countByStatus(ReservationStatus.PICKED_UP);

        // Sum of all individual damaged units across the entire campus
        long totalMaintenanceUnits = 0;
        for (ResourceItem r : resourceRepository.findAll()) {
            totalMaintenanceUnits += r.getMaintenanceQuantity();
        }

        long totalResources = resourceRepository.count();

        Map<String, Object> stats = new HashMap<>();
        stats.put("pending", pending);
        stats.put("activePickups", activePickups);
        stats.put("maintenance", totalMaintenanceUnits);
        stats.put("totalResources", totalResources);
        return stats;
    }

    private void logAction(String user, String action, String details) {
        AuditLog log = new AuditLog();
        log.setPerformedBy(user);
        log.setAction(action);
        log.setDetails(details);
        auditLogRepository.save(log);
    }

    public List<Reservation> getActivePickups() {
        return reservationRepository.findByStatus(ReservationStatus.PICKED_UP);
    }

    private boolean timesOverlap(java.time.LocalTime start1, java.time.LocalTime end1, java.time.LocalTime start2, java.time.LocalTime end2) {
        return start1.isBefore(end2) && end1.isAfter(start2);
    }
}