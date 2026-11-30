package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.DegreeRequirementRequestDto;
import com.hsis.registrarapi.dto.ReviewGraduationPetitionDto;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DiplomaConferralMockMvcTest {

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
        activeTerm.setCode("2026-DIPMVC-TEST");
        activeTerm.setName("Diploma MockMvc Term");
        activeTerm.setRegistrationOpen(true);
        activeTerm.setAddDropDeadline(LocalDate.now().plusDays(14));
        activeTerm.setActive(true);
        activeTerm = academicTermRepository.save(activeTerm);
    }

    private User createCandidate(String email, String programCode, boolean confer) {
        Role studentRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_STUDENT".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });

        User student = new User();
        student.setFirstName("Robel");
        student.setLastName("Bekele");
        student.setEmail(email);
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        student = userRepository.save(student);

        Course capstone = new Course();
        capstone.setCourseCode("DIPM490");
        capstone.setTitle("Capstone Defense");
        capstone.setCredits(4);
        capstone.setMaxCapacity(30);
        capstone.setTerm(activeTerm);
        capstone = courseRepository.save(capstone);

        degreeAuditService.addRequirement(new DegreeRequirementRequestDto(
                programCode, "B.Sc. Computer Science", "CORE", capstone.getId(), 4, "Capstone"
        ));

        Enrollment enr = enrollmentService.enrollStudent(student.getEmail(), capstone.getId());
        enrollmentService.reviewEnrollment(enr.getId(), true, "OK", "advisor@university.edu");
        enrollmentService.assignGrade(enr.getId(), "A");

        if (confer) {
            var petition = graduationService.submitPetition(
                    new SubmitGraduationPetitionDto(programCode, "Robel Bekele", activeTerm.getId(), null),
                    student.getEmail()
            );
            graduationService.reviewPetition(
                    petition.id(),
                    new ReviewGraduationPetitionDto("CONFER", "Conferred"),
                    "registrar@university.edu",
                    true
            );
        }

        return student;
    }

    @Test
    @WithMockUser(username = "dipmvc.unconferred@university.edu", roles = {"STUDENT"})
    void unconferredStudentReceives400ForDiploma_and403ForStaffDiplomaRoute() throws Exception {
        User self = createCandidate("dipmvc.unconferred@university.edu", "BSC-DMVC1", false);

        mockMvc.perform(get("/api/transcripts/my-diploma-pdf"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/transcripts/student/{studentId}/diploma-pdf", self.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "dipmvc.conferred@university.edu", roles = {"STUDENT"})
    void conferredStudentDownloadsOfficialDiplomaPdf() throws Exception {
        createCandidate("dipmvc.conferred@university.edu", "BSC-DMVC2", true);

        mockMvc.perform(get("/api/transcripts/my-diploma-pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }

    @Test
    @WithMockUser(username = "dipmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanDownloadConferredStudentDiplomaPdf() throws Exception {
        User graduate = createCandidate("dipmvc.regtarget@university.edu", "BSC-DMVC3", true);

        mockMvc.perform(get("/api/transcripts/student/{studentId}/diploma-pdf", graduate.getId()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }
}