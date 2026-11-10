package ph.edu.pup.reservation.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import ph.edu.pup.reservation.entity.Role;
import ph.edu.pup.reservation.entity.User;
import ph.edu.pup.reservation.repository.UserRepository;

@Component
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public DataInitializer(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) throws Exception {
        // 1. Upgrade any existing plain-text passwords to secure BCrypt hashes
        userRepository.findAll().forEach(user -> {
            if (user.getPassword() != null && !user.getPassword().startsWith("$2a$")) {
                user.setPassword(passwordEncoder.encode(user.getPassword()));
                userRepository.save(user);
                System.out.println(">>> Upgraded password for " + user.getEmail() + " to secure BCrypt hash!");
            }
        });

        // 2. Ensure Super Administrator account always exists (prevents lockout)
        if (userRepository.findByEmail("superadmin@pup.edu.ph").isEmpty()) {
            User superAdmin = new User();
            superAdmin.setFullName("System Super Administrator");
            superAdmin.setEmail("superadmin@pup.edu.ph");
            superAdmin.setPassword(passwordEncoder.encode("admin123"));
            superAdmin.setRole(Role.SUPER_ADMIN);
            userRepository.save(superAdmin);
            System.out.println(">>> Default Super Admin created: superadmin@pup.edu.ph <<<");
        }

        // 3. Ensure Staff Administrator account always exists
        if (userRepository.findByEmail("admin@pup.edu.ph").isEmpty()) {
            User staffAdmin = new User();
            staffAdmin.setFullName("Campus Admin Staff");
            staffAdmin.setEmail("admin@pup.edu.ph");
            staffAdmin.setPassword(passwordEncoder.encode("admin123"));
            staffAdmin.setRole(Role.ADMIN);
            userRepository.save(staffAdmin);
            System.out.println(">>> Default Staff Admin created: admin@pup.edu.ph <<<");
        }
    }
}