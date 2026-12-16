package ph.edu.pup.reservation.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import ph.edu.pup.reservation.dto.ResourceRequestDTO;
import ph.edu.pup.reservation.entity.Reservation;
import ph.edu.pup.reservation.entity.ResourceItem;
import ph.edu.pup.reservation.entity.User;
import ph.edu.pup.reservation.repository.ResourceItemRepository;
import ph.edu.pup.reservation.service.AdminService;

import java.util.*;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService adminService;
    private final ResourceItemRepository resourceRepository;

    public AdminController(AdminService adminService, ResourceItemRepository resourceRepository) {
        this.adminService = adminService;
        this.resourceRepository = resourceRepository;
    }

    @GetMapping("/dashboard/stats")
    public ResponseEntity<?> getDashboardStats() {
        return ResponseEntity.ok(adminService.getDashboardStats());
    }

    @GetMapping("/reservations/pending")
    public ResponseEntity<List<Reservation>> getPending() {
        return ResponseEntity.ok(adminService.getPendingReservations());
    }

    @GetMapping("/reservations/active-pickups")
    public ResponseEntity<?> getActivePickups() {
        List<Reservation> list = adminService.getActivePickups();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Reservation r : list) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", r.getId());
            map.put("presidentName", r.getPresident() != null ? r.getPresident().getFullName() : "N/A");
            map.put("section", r.getPresident() != null ? r.getPresident().getSection() : "N/A");
            map.put("resourceName", r.getResource() != null ? r.getResource().getName() : "Unknown");
            map.put("resourceType", r.getResource() != null ? r.getResource().getType().name() : "");
            map.put("quantity", r.getRequestedQuantity());
            map.put("reservationDate", r.getReservationDate().toString());
            map.put("startTime", r.getStartTime().toString());
            map.put("endTime", r.getEndTime().toString());
            map.put("pickupToken", r.getPickupToken());
            result.add(map);
        }
        return ResponseEntity.ok(result);
    }

    @PostMapping("/reservations/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable Long id, Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        Reservation res = adminService.approveReservation(id, admin.getEmail());
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Reservation approved! Pickup token generated.",
                "generatedPickupToken", res.getPickupToken()
        ));
    }

    @PostMapping("/reservations/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable Long id, @RequestParam String reason, Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        adminService.rejectReservation(id, admin.getEmail(), reason);
        return ResponseEntity.ok(Map.of("success", true, "message", "Reservation rejected."));
    }

    @PostMapping("/pickup")
    public ResponseEntity<?> pickup(@RequestParam String token, Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        Reservation res = adminService.redeemTokenAndPickup(token, admin.getEmail());
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Token verified! Key/equipment released.",
                "status", res.getStatus()
        ));
    }

    @PostMapping("/reservations/{id}/return")
    public ResponseEntity<?> returnItem(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean damaged,
            @RequestParam(required = false) Integer damagedQuantity,
            Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        Reservation res = adminService.returnResource(id, admin.getEmail(), damaged, damagedQuantity);
        return ResponseEntity.ok(Map.of("success", true, "message", "Resource successfully returned.", "status", res.getStatus()));
    }

    @PostMapping("/resources")
    public ResponseEntity<?> createResource(@Valid @RequestBody ResourceRequestDTO dto, Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        ResourceItem created = adminService.createResource(dto, admin.getEmail());
        return ResponseEntity.ok(Map.of("success", true, "message", "Successfully added " + created.getName(), "resource", created));
    }

    @PostMapping("/resources/{id}/toggle-maintenance")
    public ResponseEntity<?> toggleMaintenance(@PathVariable Long id, Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        ResourceItem updated = adminService.toggleMaintenance(id, admin.getEmail());
        return ResponseEntity.ok(Map.of("success", true, "message", updated.getName() + " status updated.", "status", updated.getStatus().name()));
    }

    @PostMapping("/resources/{id}/set-maintenance")
    public ResponseEntity<?> setMaintenance(@PathVariable Long id, @RequestParam(defaultValue = "1") int units, Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        ResourceItem item = adminService.setMaintenanceUnits(id, units, admin.getEmail());
        return ResponseEntity.ok(Map.of("success", true, "message", units + " unit(s) moved to maintenance.", "resource", item));
    }

    @PostMapping("/resources/{id}/repair")
    public ResponseEntity<?> repairUnits(@PathVariable Long id, @RequestParam(defaultValue = "1") int units, Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        ResourceItem item = adminService.repairResourceUnits(id, units, admin.getEmail());
        return ResponseEntity.ok(Map.of("success", true, "message", units + " unit(s) repaired.", "resource", item));
    }

    @PostMapping("/resources/{id}/delete")
    public ResponseEntity<?> deleteResource(@PathVariable Long id, @RequestParam(required = false) Integer quantity, Authentication authentication) {
        User admin = (User) authentication.getPrincipal();
        adminService.deleteResource(id, quantity, admin.getEmail());
        return ResponseEntity.ok(Map.of("success", true, "message", quantity != null && quantity > 0 ? "Removed " + quantity + " unit(s)." : "Resource deleted."));
    }

    @GetMapping(value = "/inventory/export-csv", produces = "text/csv")
    public ResponseEntity<String> exportInventoryCsv() {
        List<ResourceItem> resources = resourceRepository.findAll();
        StringBuilder csv = new StringBuilder();
        csv.append("Resource ID,Facility / Equipment Name,Type,Total Quantity,Available Quantity,Status\n");
        for (ResourceItem r : resources) {
            csv.append(r.getId()).append(",")
               .append("\"").append(r.getName().replace("\"", "\"\"")).append("\",")
               .append(r.getType().name()).append(",")
               .append(r.getTotalQuantity()).append(",")
               .append(r.getAvailableQuantity()).append(",")
               .append(r.getStatus().name()).append("\n");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"pup_inventory_report.csv\"")
                .body(csv.toString());
    }
}