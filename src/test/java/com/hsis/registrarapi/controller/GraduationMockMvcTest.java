package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.DegreeRequirementRequestDto;
import com.hsis.registrarapi.dto.SubmitGraduationPetitionDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import com.hsis.registrarapi.service.DegreeAuditService;
import com.hsis.registrarapi.service.EnrollmentService;
import com.hsis.registrarapi.service.GraduationService;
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

import java.time.LocalDate;
import java.util.Set;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class GraduationMockMvcTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AcademicTermRepository academicTermRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private DegreeAuditService degreeAuditService;

    @Autowired
    private EnrollmentService enrollmentService;

    @Autowired
    private GraduationService graduationService;

    private MockMvc mockMvc;
    private AcademicTerm activeTerm;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        activeTerm = new AcademicTerm();
        activeTerm.setCode("2026-GRDMVC-TEST");
        activeTerm.setName("Graduation MockMvc Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
    }

    private User createEligibleCandidate(String email, String programCode) {
        Role studentRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_STUDENT".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });

        User student = new User();
        student.setFirstName("Kalkidan");
        student.setLastName("Mulugeta");
        student.setEmail(email);
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);

        Course course = new Course();
        course.setCourseCode("GRDM401");
        course.setTitle("Senior Design Project");
        course.setCredits(4);
        course.setMaxCapacity(30);
        course.setTerm(activeTerm);
        course = courseRepository.save(course);

        degreeAuditService.addRequirement(new DegreeRequirementRequestDto(
                programCode, "B.Sc. Computer Science", "CORE", course.getId(), 4, "Senior Design"
        ));

        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), course.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "OK", "advisor@university.edu");
        enrollmentService.assignGrade(enr.getId(), "A");

        return student;
    }

    @Test
    @WithMockUser(username = "grdmvc.student@university.edu", roles = {"STUDENT"})
    void studentCanSubmitAndTrackGraduationPetition_butCannotAccessStaffQueue() throws Exception {
        createEligibleCandidate("grdmvc.student@university.edu", "BSC-MVC1");

        String payload = """
                {
                  "programCode": "BSC-MVC1",
                  "diplomaName": "Kalkidan Mulugeta Tadesse",
                  "targetTermId": %d,
                  "studentNote": "Ready for commencement"
                }
                """.formatted(activeTerm.getId());

        mockMvc.perform(post("/api/graduation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.diplomaName").value("Kalkidan Mulugeta Tadesse"));

        mockMvc.perform(get("/api/graduation/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].programCode").value("BSC-MVC1"));

        mockMvc.perform(get("/api/graduation"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "grdmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorCanClearPetition_butReceives403WhenAttemptingConferral() throws Exception {
        User candidate = createEligibleCandidate("grdmvc.advtarget@university.edu", "BSC-MVC2");
        var submitted = graduationService.submitPetition(
                new SubmitGraduationPetitionDto("BSC-MVC2", "Kalkidan Mulugeta", activeTerm.getId(), null),
                candidate.getEmail()
        );

        mockMvc.perform(patch("/api/graduation/{id}/review", submitted.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\": \"CONFER\", \"reviewerNote\": \"Trying conferral\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/graduation/{id}/review", submitted.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\": \"APPROVE\", \"reviewerNote\": \"Departmental check complete\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test
    @WithMockUser(username = "grdmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanOfficiallyConferDegree() throws Exception {
        User candidate = createEligibleCandidate("grdmvc.regtarget@university.edu", "BSC-MVC3");
        var submitted = graduationService.submitPetition(
                new SubmitGraduationPetitionDto("BSC-MVC3", "Kalkidan Mulugeta", activeTerm.getId(), null),
                candidate.getEmail()
        );

        mockMvc.perform(patch("/api/graduation/{id}/review", submitted.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\": \"CONFER\", \"reviewerNote\": \"Degree conferred with honors\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFERRED"))
                .andExpect(jsonPath("$.conferredByEmail").value("grdmvc.registrar@university.edu"));
    }
}