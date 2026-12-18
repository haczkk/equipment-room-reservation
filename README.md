# CAMPUSYNC: Web-Based Campus Resource Reservation and Management System

> **INTE 201 — Programming 3 | Final Project**  
> **Polytechnic University of the Philippines – San Pedro Campus**  
> Bachelor of Science in Information Technology

**CAMPUSYNC** is a centralized, full-stack web platform designed to replace manual room and instructional equipment requests at PUP San Pedro Campus. It automates availability validation, conflict resolution, single-use token verification, unit-level equipment maintenance tracking, and audit logging within a role-based institutional portal.

---

## Project Team & Contributions

| Member                            | Role                                             | Key Contributions                                                                                                                                                                                                                                               |
| :-------------------------------- | :----------------------------------------------- | :-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Caga-anan, Hans Uriel**         | **Lead Developer & System Architect**            | Conceptualized the system and organized the workflow flowchart; built the entire Spring Boot backend, MySQL persistence layer, security architecture (BCrypt, HMAC-SHA256 tokens, pessimistic locking), React frontend integration, and final `.jar` packaging. |
| **Hipolito, Jan Wilfred**         | **Proposal Compilation Lead & Co-Presenter**     | Compiled and organized the written Project Proposal, System Reservation Rules, and formal project requirements; co-leads the defense presentation.                                                                                                              |
| **Samar, Emmanuel Benedick**      | **QA Testing, Debugging Support & Co-Presenter** | Tested system workflows, assisted with minor debugging, and co-leads the defense presentation.                                                                                                                                                                  |
| **Arias, Gian Asher**             | **Documentation & Debugging Support**            | Handled system documentation and assisted with minor debugging.                                                                                                                                                                                                 |
| **Isurda, Krysse Ann Caryl**      | Listed Proponent                                 | No recorded technical or documentation contribution.                                                                                                                                                                                                            |
| **Micaller, Kylexy Anja Sherene** | Listed Proponent                                 | No recorded technical or documentation contribution.                                                                                                                                                                                                            |
| **Paras, Kyle Zanie**             | Listed Proponent                                 | No recorded technical or documentation contribution.                                                                                                                                                                                                            |

---

## System Roles & Core Features

### 1. Class Presidents (`CLASS_PRESIDENT`)

- **Single-Use Section Registration:** Registers exclusively using an unguessable, section-bound registration code issued by the Super Administrator (strictly 1 active president per academic section).
- **Real-Time Availability Timetable:** Visualizes hourly availability (`07:00 – 21:00`) for classrooms and multi-unit equipment, dynamically reflecting existing bookings and units under maintenance.
- **Separated Alphabetical Resource Selection:** Dedicated A–Z dropdowns for Rooms/Laboratories and Campus Equipment with exact-minute booking support (e.g., `09:30 – 11:20`).
- **Automated Approval & Conflict Routing:**
  - Requests within the **next 7 days** and **campus operating hours (`07:00–21:00`)** with no overlap are instantly `AUTO_APPROVED` and issued a single-use pickup token (`TCK-XXXXXXXX`).
  - Overlapping or insufficient-stock requests are automatically routed to `PENDING` for manual administrative review.
- **Official Reservation Slip & Cancellation:** Generates a printable tear-off pickup voucher with borrower undertaking, plus self-cancellation for unpicked bookings.
- **In-App Notification Center:** Real-time bell inbox for approvals, admin overrides, rejections, and auto-cancellations.

### 2. Campus Administrators (`ADMIN`)

- **Executive KPI Dashboard:** Real-time counters for Pending Reviews, Items In Use, Individual Units Under Maintenance, and Total Managed Facilities.
- **Pickup Token Verification:** Validates single-use `TCK-XXXXXXXX` tokens at the desk, enforces physical stock availability (prevents releasing unreturned items), and supports configurable timing windows (`app.pickup.strict-timing`).
- **Active Borrowed Items Ledger & 1-Click Return:** Displays all checked-out resources with Reservation IDs and a 1-click return modal supporting partial damaged-unit reporting.
- **Conflict Resolution Queue:** Approves or rejects `PENDING` requests; approving a prioritized pending request safely overrides unpicked conflicting bookings and notifies the affected president.
- **Granular Inventory & Maintenance Management:** Add rooms/equipment, place specific quantities into maintenance or restore repaired units individually, discard retired equipment quantities, and export inventory ledgers to CSV.

### 3. Super Administrator (`SUPER_ADMIN`)

- **Section Registration Code Management:** Issues unique `SEC-SECTION-XXXX` codes (blocking duplicates per section) and deletes unused codes.
- **Campus User & Admin Account Control:** Creates Staff Admin accounts, activates/deactivates accounts (triggering an instant 5-second session kick-out on active browsers), and deletes accounts safely.
- **System Audit Trail & CSV Export:** Immutable chronological log of all logins, registrations, bookings, approvals, overrides, pickups, returns, repairs, and deletions with search and action filters.
- **Academic Year Rollover:** One-click annual purge that clears graduating Class President accounts, past bookings, notifications, old codes, audit trail, and inventory while preserving Admin/Super Admin accounts.

---

## Backend Integrity & Security Architecture

- **HMAC-SHA256 Signed Stateless Bearer Tokens:** Custom pure-Java token authentication (`TokenService` & `TokenAuthFilter`) stored in `sessionStorage` for multi-tab isolation and protection against API/parameter spoofing.
- **Role-Based Route Protection (`SecurityConfig`):** Strictly locks `/api/superadmin/**` (`SUPER_ADMIN`), `/api/admin/**` (`ADMIN`, `SUPER_ADMIN`), and `/api/reservations/**` / `/api/notifications/**` (authenticated active users).
- **Database Concurrency Control:** Uses Spring Data JPA **Pessimistic Write Locking** (`@Lock(LockModeType.PESSIMISTIC_WRITE)` / `SELECT ... FOR UPDATE`) to eliminate double-booking race conditions.
- **Password Cryptography & Input Validation:** Uses **BCrypt** password hashing, **Jakarta Bean Validation (`@Valid`)** on all DTOs, and a centralized `@RestControllerAdvice` **`GlobalExceptionHandler`**.
- **Automated No-Show Scheduler:** Background `@Scheduled` worker runs every 60 seconds to automatically cancel approved reservations whose 30-minute pickup grace period has expired.

---

## Technology Stack

| Layer                 | Technologies                                                                                                                        |
| :-------------------- | :---------------------------------------------------------------------------------------------------------------------------------- |
| **Backend**           | Java 21 (JDK 21), Spring Boot, Spring Web, Spring Data JPA (Hibernate), Spring Security, Spring Task Scheduling, Jakarta Validation |
| **Database**          | MySQL Server 8.0+, HikariCP, Pessimistic Row-Level Locking                                                                          |
| **Frontend**          | React, TypeScript (`.tsx`), Vite, TanStack Start / Router, Tailwind CSS, Shadcn UI, Sonner, Lucide Icons                            |
| **Testing**           | JUnit 5 (Jupiter), Mockito, Maven Surefire                                                                                          |
| **Build & Packaging** | Apache Maven (`mvnw`), Single Executable Fat JAR (`spring-boot-maven-plugin`)                                                       |

---

## Getting Started (Local Setup)

### Prerequisites

- **Java 21 (JDK 21)**
- **MySQL Server 8.0+**
- **Node.js 18+ & npm** _(only required if modifying the frontend source)_

### 1. Create the Database

Open your MySQL client and create the empty schema (Hibernate will automatically generate all tables and `DataInitializer` will seed the default accounts and sample resources on first startup):

```sql
CREATE DATABASE reservation_system_db;
```

### 2. Configure `application.properties`

Update `src/main/resources/application.properties` with your MySQL credentials:

```properties
server.port=${PORT:8080}
spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:mysql://localhost:3306/reservation_system_db?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true}
spring.datasource.username=${SPRING_DATASOURCE_USERNAME:root}
spring.datasource.password=${SPRING_DATASOURCE_PASSWORD:YOUR_MYSQL_PASSWORD}
spring.jpa.hibernate.ddl-auto=update
spring.jpa.open-in-view=false
app.pickup.strict-timing=${STRICT_TIMING:false}
```

> **Note:** Set `app.pickup.strict-timing=false` during development/demonstrations to allow immediate token redemption, and `true` in live campus production to enforce the 15-minute pre-start pickup window.

### 3. Run the Application

#### Option A: Run from Source (Bundled Single Server)

1. _(Optional, if frontend changed)_ In the frontend directory (`uni-booking-dash`), run `npm run build` and copy `.output/public/*` into `src/main/resources/static/`.
2. In the backend directory (`equipment-room-reservation`), run:
   ```powershell
   .\mvnw.cmd spring-boot:run
   ```
3. Open your browser to **`http://localhost:8080`**.

#### Option B: Run the Packaged Standalone JAR

```powershell
.\mvnw.cmd clean package
java -jar target\equipment-room-reservation-0.0.1-SNAPSHOT.jar --spring.datasource.password=YOUR_MYSQL_PASSWORD
```

_(Or double-click `Start-CAMPUSYNC.bat` after updating your MySQL password inside the file.)_

### 4. Run Automated Unit Tests

```powershell
.\mvnw.cmd test
```

---

## Default Seeded Credentials

| Role                | Email                   | Password         | Notes                                          |
| :------------------ | :---------------------- | :--------------- | :--------------------------------------------- |
| **Super Admin**     | `superadmin@pup.edu.ph` | `admin123`       | Full system, code, user & rollover access      |
| **Staff Admin**     | `admin@pup.edu.ph`      | `admin123`       | Pickup verification, returns & inventory       |
| **Class President** | _(Register via Code)_   | _(User-defined)_ | Initial code for `BSIT 2-1`: `SEC-BSIT21-A1B2` |

---

## License

Developed for academic purposes under **INTE 201 — Programming 3** at the **Polytechnic University of the Philippines – San Pedro Campus**.
