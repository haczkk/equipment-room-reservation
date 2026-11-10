package ph.edu.pup.reservation.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ph.edu.pup.reservation.entity.RegistrationCode;
import java.util.List;
import java.util.Optional;

public interface RegistrationCodeRepository extends JpaRepository<RegistrationCode, Long> {
    Optional<RegistrationCode> findByCodeAndIsUsedFalse(String code);

    // Checks if a code (used or unused) already exists for this section
    boolean existsByAssignedSectionIgnoreCase(String assignedSection);

    // Finds codes for a specific section
    List<RegistrationCode> findByAssignedSectionIgnoreCase(String assignedSection);
}