# HSIS University Registrar Portal — Backend API (`registrarapi`)

Enterprise Spring Boot REST API powering the full university academic lifecycle: term management, course catalog, prerequisite and credit-limit enforcement, FIFO waitlist promotion, advisor approval workflows, academic holds, weighted gradebooks, SHA-256 verifiable PDF transcripts, final exam scheduling and hall occupancy matrices, tuition billing, and immutable compliance audit logging.

---

## Tech Stack

- **Runtime & Framework:** Java 21, Spring Boot 3.x, Spring Security (Stateless JWT + `@PreAuthorize` RBAC), Spring Data JPA / Hibernate
- **Database:** PostgreSQL 16 (Production / Docker), H2 In-Memory (`test` profile)
- **Documents & Exports:** OpenPDF (Official Transcripts), RFC-4180 CSV Generators (Audit Logs, Master Exam Timetable, Bursar Ledger, Course Rosters & Utilization)
- **Notifications & Email:** JavaMailSender (`smtp.gmail.com` SSL) for automated official transcript PDF dispatch + in-app notification center
- **API Docs & Testing:** Springdoc OpenAPI / Swagger UI, JUnit 5, Spring Security MockMvc (`115` automated integration & controller tests)
- **Containerization:** Docker & Docker Compose (`postgres:16-alpine`, `registrar-backend`, `registrar-frontend`)

---

## Role-Based Access Control (RBAC)

| Role | Access Scope |
| :--- | :--- |
| **`ROLE_ADMIN`** | Full system governance, user/role management, course creation, bulk CSV imports, term management, grading, bursar ledger, holds, graduation conferral, and audit log exports. |
| **`ROLE_REGISTRAR`** | Term & catalog administration, bulk CSV imports, section capacity & exam scheduling, official grading, bursar ledger & payments, hold management, degree conferral, and compliance CSV exports. |
| **`ROLE_ADVISOR`** | Pending enrollment approval/rejection queue, prerequisite & credit-overload petition review, hold clearance review, student statement inspection, and exam conflict monitoring. |
| **`ROLE_INSTRUCTOR`** | Assigned course rosters, weighted assessment gradebook, batch grade updates, and exam proctor sign-in sheets. |
| **`ROLE_STUDENT`** | Course registration & drops, waitlist tracking, weekly class timetable, GPA simulator, degree audit, override/hold petitions, tuition statement, exam admission slip, and official PDF transcript download/email dispatch. |

---

## Quick Start (Docker Compose)

1. **Create your `.env` file from the template:**
   ```powershell
   copy .env.example .env