package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.AcademicTermRequest;
import com.hsis.registrarapi.dto.TermStatusUpdateRequest;
import com.hsis.registrarapi.entity.AcademicTerm;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AcademicTermUpdateIntegrationTest {

    @Autowired
    private AcademicTermService academicTermService;

    @Test
    void updateTermStatus_updatesNameAndShiftsOrClearsAddDropDeadline() {
        AcademicTerm created = academicTermService.createTerm(
                new AcademicTermRequest(
                        "2027-UPD-TEST",
                        "Original Spring 2027",
                        true,
                        LocalDate.of(2027, 2, 1),
                        false
                )
        );

        AcademicTerm updated = academicTermService.updateTermStatus(
                created.getId(),
                new TermStatusUpdateRequest(
                        null,
                        null,
                        LocalDate.of(2027, 2, 15),
                        "Updated Spring Semester 2027",
                        false
                )
        );

        assertEquals("Updated Spring Semester 2027", updated.getName());
        assertEquals(LocalDate.of(2027, 2, 15), updated.getAddDropDeadline());
        assertTrue(updated.isRegistrationOpen());

        AcademicTerm cleared = academicTermService.updateTermStatus(
                created.getId(),
                new TermStatusUpdateRequest(null, null, null, null, true)
        );

        assertEquals("Updated Spring Semester 2027", cleared.getName());
        assertNull(cleared.getAddDropDeadline());
    }

    @Test
    void updateTermStatus_rejectsBlankNameAndUnknownTerm() {
        AcademicTerm created = academicTermService.createTerm(
                new AcademicTermRequest(
                        "2027-VAL-TEST",
                        "Validation Term",
                        true,
                        LocalDate.of(2027, 3, 1),
                        false
                )
        );

        RuntimeException blankEx = assertThrows(
                RuntimeException.class,
                () -> academicTermService.updateTermStatus(
                        created.getId(),
                        new TermStatusUpdateRequest(null, null, null, "   ", false)
                )
        );
        assertEquals("Academic term name cannot be blank.", blankEx.getMessage());

        RuntimeException missingEx = assertThrows(
                RuntimeException.class,
                () -> academicTermService.updateTermStatus(
                        999999L,
                        new TermStatusUpdateRequest(true, null, null)
                )
        );
        assertEquals("Academic term not found.", missingEx.getMessage());
    }
}