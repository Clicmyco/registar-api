package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;

import jakarta.mail.internet.MimeMessage;
import jakarta.mail.Session;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.Set;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TranscriptDispatchMockMvcTest {
    @MockitoBean
     private JavaMailSender mailSender;


    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setupMockMvc() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    private User createStudent(String email, String firstName, String lastName) {
        Role studentRole = roleRepository.findAll().stream()
                .filter(r -> "ROLE_STUDENT".equals(r.getName()))
                .findFirst()
                .orElseGet(() -> {
                    Role r = new Role();
                    r.setName("ROLE_STUDENT");
                    return roleRepository.save(r);
                });

        User student = new User();
        student.setFirstName(firstName);
        student.setLastName(lastName);
        student.setEmail(email);
        student.setPasswordHash("hashed");
        student.setActive(true);
        student.setRoles(Set.of(studentRole));
        return userRepository.save(student);
    }

    @Test
    @WithMockUser(username = "trnmvc.student@university.edu", roles = {"STUDENT"})
    void studentCanDispatchOwnTranscript_butCannotDispatchOtherStudentsOrSendInvalidEmail() throws Exception {
        User self = createStudent("trnmvc.student@university.edu", "Hanna", "Tadesse");
        User classmate = createStudent("trnmvc.other@university.edu", "Dawit", "Kassa");

        String validPayload = """
                {
                  "recipientName": "Graduate Admissions",
                  "recipientEmail": "grad.admissions@partner.edu",
                  "organizationName": "Partner Technical University",
                  "purposeNote": "Fall 2027 Fellowship Application"
                }
                """;

        // Student dispatches own official transcript -> 200 OK
        mockMvc.perform(post("/api/transcripts/my-dispatch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentEmail").value(self.getEmail()))
                .andExpect(jsonPath("$.recipientEmail").value("grad.admissions@partner.edu"))
                .andExpect(jsonPath("$.verificationCode").isNotEmpty());

        // Student cannot call staff student-id dispatch endpoint -> 403 Forbidden
        mockMvc.perform(post("/api/transcripts/student/{studentId}/dispatch", classmate.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isForbidden());

        // Malformed recipient email is rejected with 400 Bad Request
        String invalidEmailPayload = """
                {
                  "recipientName": "Admissions",
                  "recipientEmail": "not-an-email-address"
                }
                """;

        mockMvc.perform(post("/api/transcripts/my-dispatch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidEmailPayload))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "trnmvc.registrar@university.edu", roles = {"REGISTRAR"})
    void registrarCanDispatchStudentTranscriptById() throws Exception {
        User target = createStudent("trnmvc.target@university.edu", "Kidus", "Alemu");

        String payload = """
                {
                  "recipientName": "Credential Evaluation Board",
                  "recipientEmail": "records@credential-board.org",
                  "organizationName": "National Credential Evaluation Board",
                  "purposeNote": "Official Registrar-sealed copy"
                }
                """;

        mockMvc.perform(post("/api/transcripts/student/{studentId}/dispatch", target.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentName").value("Kidus Alemu"))
                .andExpect(jsonPath("$.dispatchedBy").value("trnmvc.registrar@university.edu"))
                .andExpect(jsonPath("$.recipientEmail").value("records@credential-board.org"));
    }

    @Test
    @WithMockUser(username = "trnmvc.advisor@university.edu", roles = {"ADVISOR"})
    void advisorCannotDispatchOfficialTranscripts() throws Exception {
        User target = createStudent("trnmvc.advtarget@university.edu", "Meron", "Haile");

        String payload = """
                {
                  "recipientName": "Employer HR",
                  "recipientEmail": "hr@company.com"
                }
                """;

        mockMvc.perform(post("/api/transcripts/student/{studentId}/dispatch", target.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());
    }

    @BeforeEach
void stubMailSender() {
    // without this, createMimeMessage() returns null on a mock
    when(mailSender.createMimeMessage())
            .thenAnswer(invocation -> new MimeMessage((Session) null));
}
}