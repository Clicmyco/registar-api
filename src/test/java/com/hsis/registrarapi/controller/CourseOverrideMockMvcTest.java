package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.SubmitOverridePetitionDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.CourseRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import com.hsis.registrarapi.service.CourseOverrideService;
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
class CourseOverrideMockMvcTest {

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
    private CourseOverrideService courseOverrideService;

    private MockMvc mockMvc;
    private AcademicTerm activeTerm;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();

        activeTerm = new AcademicTerm();
        activeTerm.setCode("2026-OVRMVC-TEST");
        activeTerm.setName("Override MockMvc Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
    }

    private User createStudent(String email) {
        Role studentRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_STUDENT".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });

        User student = new User();
        student.setFirstName("Birtukan");
        student.setLastName("Desta");
        student.setEmail(email);
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        return userRepository.save(student);
    }

    private Course createPrerequisitePair() {
        Course base = new Course();
        base.setCourseCode("OVRM101");
        base.setTitle("Base Computing");
        base.setCredits(3);
        base.setMaxCapacity(30);
        base.setTerm(activeTerm);
        base = courseRepository.save(base);

        Course advanced = new Course();
        advanced.setCourseCode("OVRM201");
        advanced.setTitle("Advanced Computing");
        advanced.setCredits(3);
        advanced.setMaxCapacity(30);
        advanced.setPrerequisite(base);
        advanced.setTerm(activeTerm);
        return courseRepository.save(advanced);
    }

    @Test
    @WithMockUser(username = "ovrmvc.student@university.edu", roles = {"STUDENT"})
    void studentCanSubmitAndViewOwnPetitions_butCannotAccessStaffQueueOrResolve() throws Exception {
        createStudent("ovrmvc.student@university.edu");
        Course advanced = createPrerequisitePair();

        String payload = """
                {
                  "petitionType": "PREREQUISITE_WAIVER",
                  "courseId": %d,
                  "termId": %d,
                  "studentJustification": "Prior industry and transfer coursework covers OVRM101."
                }
                """.formatted(advanced.getId(), activeTerm.getId());

        // Student submits petition -> 200 OK
        mockMvc.perform(post("/api/overrides")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.courseCode").value("OVRM201"));

        // Student lists own petitions -> 200 OK
        mockMvc.perform(get("/api/overrides/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].courseCode").value("OVRM201"));

        // Student cannot list all petitions -> 403 Forbidden
        mockMvc.perform(get("/api/overrides"))
                .andExpect(status().isForbidden());

        // Student cannot resolve petitions -> 403 Forbidden
        mockMvc.perform(patch("/api/overrides/1/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approved\": true}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "ovrmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorCanFilterAndApprovePendingOverridePetitions() throws Exception {
        User student = createStudent("ovrmvc.target@university.edu");

        var submitted = courseOverrideService.submitPetition(
                new SubmitOverridePetitionDto(
                        "CREDIT_OVERLOAD",
                        null,
                        activeTerm.getId(),
                        22,
                        "Honors capstone credit overload request."
                ),
                student.getEmail()
        );

        // Advisor filters pending petitions -> 200 OK
        mockMvc.perform(get("/api/overrides").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(submitted.id()))
                .andExpect(jsonPath("$[0].requestedMaxCredits").value(22));

        String decisionPayload = """
                {
                  "approved": true,
                  "approvedMaxCredits": 21,
                  "reviewerNote": "Approved for 21 credits based on honors standing"
                }
                """;

        // Advisor approves petition with adjusted cap -> 200 OK
        mockMvc.perform(patch("/api/overrides/{petitionId}/resolve", submitted.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(decisionPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.requestedMaxCredits").value(21));
    }

    @Test
    @WithMockUser(username = "ovrmvc.instructor@university.edu", roles = {"INSTRUCTOR"})
    void instructorCannotAccessOrResolveOverridePetitions() throws Exception {
        mockMvc.perform(get("/api/overrides"))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/overrides/1/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approved\": true}"))
                .andExpect(status().isForbidden());
    }
}