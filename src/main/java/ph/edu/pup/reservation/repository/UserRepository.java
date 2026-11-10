package ph.edu.pup.reservation.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ph.edu.pup.reservation.entity.User;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    boolean existsBySectionAndActiveTrue(String section);
    
    // Case-insensitive check to prevent "bsit 2-1" bypassing "BSIT 2-1"
    boolean existsBySectionIgnoreCaseAndActiveTrue(String section);
}