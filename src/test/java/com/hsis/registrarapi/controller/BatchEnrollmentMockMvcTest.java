package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class BatchEnrollmentMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private AcademicTermRepository academicTermRepository;

    private MockMvc mockMvc;
    private User batchAStudent;
    private Course batchACourse1;
    private Course batchACourse2;
    private Course batchBCourse;
    private Course openCourse;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        Role studentRole = roleRepository.findByName("ROLE_STUDENT")
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });

        batchAStudent = new User();
        batchAStudent.setEmail("batch.student.a@university.edu");
        batchAStudent.setPasswordHash("encoded_pass");
        batchAStudent.setFirstName("Abel");
        batchAStudent.setLastName("Bekele");
        batchAStudent.setActive(true);
        batchAStudent.setBatch("CS-2026-A");
        batchAStudent.setRoles(Set.of(studentRole));
        batchAStudent = userRepository.save(batchAStudent);

        AcademicTerm activeTerm = academicTermRepository.findByActiveTrue().orElse(null);

        batchACourse1 = createCourse("CS211A", "Algorithms (Batch A)", 3, "CS-2026-A", activeTerm);
        batchACourse2 = createCourse("CS212A", "Databases (Batch A)", 4, "CS-2026-A", activeTerm);
        batchBCourse = createCourse("CS211B", "Algorithms (Batch B)", 3, "CS-2026-B", activeTerm);
        openCourse = createCourse("GEN105", "Academic Writing (All Batches)", 2, null, activeTerm);
    }

    private Course createCourse(String code, String title, int credits, String targetBatch, AcademicTerm term) {
        Course c = new Course();
        c.setCourseCode(code);
        c.setTitle(title);
        c.setCredits(credits);
        c.setMaxCapacity(30);
        c.setTargetBatch(targetBatch);
        c.setTerm(term);
        return courseRepository.save(c);
    }

    @Test
    @WithMockUser(username = "batch.student.a@university.edu", roles = {"STUDENT"})
    void studentCannotEnrollInCourseReservedForDifferentBatch() throws Exception {
        mockMvc.perform(post("/api/enrollments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":" + batchBCourse.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Batch restriction")));
    }

@Test
    @WithMockUser(username = "batch.student.a@university.edu", roles = {"STUDENT"})
    void cohortStudentCannotEnrollInUnbatchedCourse_whileIndividualStudentCan() throws Exception {
        // Cohort student cannot enroll in an unbatched course outside their department
        mockMvc.perform(post("/api/enrollments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":" + openCourse.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("only register for your batch")));

        // Reassigning student to individual track (null batch) unlocks open courses
        batchAStudent.setBatch(null);
        userRepository.save(batchAStudent);

        mockMvc.perform(post("/api/enrollments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":" + openCourse.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("advisor approval")));
    }

    @Test
    @WithMockUser(username = "batch.student.a@university.edu", roles = {"STUDENT"})
    void academicFaultBlocksCohortBatchRegistration() throws Exception {
        com.hsis.registrarapi.entity.Enrollment failedPrior = new com.hsis.registrarapi.entity.Enrollment();
        failedPrior.setUser(batchAStudent);
        failedPrior.setCourse(openCourse);
        failedPrior.setStatus("ENROLLED");
        failedPrior.setGrade("F");
        failedPrior.setEnrollmentDate(java.time.LocalDateTime.now().minusMonths(4));
        context.getBean(com.hsis.registrarapi.repository.EnrollmentRepository.class).save(failedPrior);

        mockMvc.perform(post("/api/enrollments/enroll-batch"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Academic fault")));
    }

    @Test
    @WithMockUser(username = "batch.student.a@university.edu", roles = {"STUDENT"})
    void enrollBatchRegistersAllMatchingCohortCoursesAndSkipsDuplicates() throws Exception {
        // First run submits both CS-2026-A courses and ignores CS-2026-B / open courses
        mockMvc.perform(post("/api/enrollments/enroll-batch"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batch").value("CS-2026-A"))
                .andExpect(jsonPath("$.totalBatchCourses").value(2))
                .andExpect(jsonPath("$.submittedCount").value(2))
                .andExpect(jsonPath("$.waitlistedCount").value(0))
                .andExpect(jsonPath("$.skippedCount").value(0));

        // Second run safely skips already-submitted courses
        mockMvc.perform(post("/api/enrollments/enroll-batch"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submittedCount").value(0))
                .andExpect(jsonPath("$.skippedCount").value(2))
                .andExpect(jsonPath("$.outcomes[0].outcome").value("ALREADY_ACTIVE"));
    }

    @Test
    @WithMockUser(username = "registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanAssignAndNormalizeStudentBatch() throws Exception {
        mockMvc.perform(patch("/api/admin/users/" + batchAStudent.getId() + "/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batch\":\"se-2027-b\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batch").value("SE-2027-B"));
    }

    @Test
    @WithMockUser(username = "batch.student.a@university.edu", roles = {"STUDENT"})
    void studentProfileExposesAssignedBatchAndBlocksAdminBatchEndpoint() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batch").value("CS-2026-A"));

        mockMvc.perform(patch("/api/admin/users/" + batchAStudent.getId() + "/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batch\":\"CS-2026-B\"}"))
                .andExpect(status().isForbidden());
    }
    @Test
    @WithMockUser(username = "batch.student.a@university.edu", roles = {"STUDENT"})
    void cycle2ReturningOnlyTerm_blocksNewIntakeStudent_andAllowsReturningStudent() throws Exception {
        // Create a Cycle 2 term (Returning Students Only)
        AcademicTerm cycle2Term = new AcademicTerm();
        cycle2Term.setCode("2027-CYCLE2");
        cycle2Term.setName("Cycle 2 Returning 2027");
        cycle2Term.setRegistrationOpen(true);
        cycle2Term.setNewIntakeOpen(false);
        cycle2Term.setActive(false);
        cycle2Term = academicTermRepository.save(cycle2Term);

        Course cycle2Course = createCourse("CS220A", "Operating Systems (Batch A)", 3, "CS-2026-A", cycle2Term);

        // 1. Brand-new student with zero prior registrations is blocked in Cycle 2
        mockMvc.perform(post("/api/enrollments/enroll-batch")
                        .param("termId", String.valueOf(cycle2Term.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Cycle 2 (Returning Students Only)")));

        // 2. Give student prior ENROLLED history from Cycle 1 -> now eligible as a returning student
        com.hsis.registrarapi.entity.Enrollment prior = new com.hsis.registrarapi.entity.Enrollment();
        prior.setUser(batchAStudent);
        prior.setCourse(batchACourse1);
        prior.setStatus("ENROLLED");
        prior.setEnrollmentDate(java.time.LocalDateTime.now().minusMonths(4));
        context.getBean(com.hsis.registrarapi.repository.EnrollmentRepository.class).save(prior);

        mockMvc.perform(post("/api/enrollments/enroll-batch")
                        .param("termId", String.valueOf(cycle2Term.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submittedCount").value(1))
                .andExpect(jsonPath("$.outcomes[0].courseCode").value(cycle2Course.getCourseCode()));
    }
}