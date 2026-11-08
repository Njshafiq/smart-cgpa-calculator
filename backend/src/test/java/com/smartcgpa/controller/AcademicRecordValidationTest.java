package com.smartcgpa.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcgpa.dto.SemesterSaveRequest;
import com.smartcgpa.dto.SubjectSaveDto;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.security.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AcademicRecordValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtUtils jwtUtils;

    private String validJwtToken;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        UserEntity user = new UserEntity();
        user.setEmail("academic.student@annauniv.edu");
        user.setFullName("Academic Student");
        user = userRepository.save(user);

        validJwtToken = jwtUtils.generateToken(user.getId(), user.getEmail());
    }

    @Test
    @DisplayName("Should reject invalid semester numbers (0 or > 10) with HTTP 400 Bad Request")
    void shouldRejectInvalidSemesterNumber() throws Exception {
        SubjectSaveDto subject = new SubjectSaveDto("CS3351", "Digital Principles", BigDecimal.valueOf(4.0), "A", 1, false, true);

        // Semester number 0
        SemesterSaveRequest invalidSem0 = new SemesterSaveRequest(
                0, "2021", BigDecimal.valueOf(8.0), 4, 4, false, List.of(subject)
        );

        mockMvc.perform(post("/api/records/semesters")
                        .header("Authorization", "Bearer " + validJwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidSem0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.errors.semesterNumber", notNullValue()));

        // Semester number 11
        SemesterSaveRequest invalidSem11 = new SemesterSaveRequest(
                11, "2021", BigDecimal.valueOf(8.0), 4, 4, false, List.of(subject)
        );

        mockMvc.perform(post("/api/records/semesters")
                        .header("Authorization", "Bearer " + validJwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidSem11)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.semesterNumber", notNullValue()));
    }

    @Test
    @DisplayName("Should reject negative credits with HTTP 400 and field-level error")
    void shouldRejectNegativeCredits() throws Exception {
        SubjectSaveDto invalidSubject = new SubjectSaveDto("CS3351", "Digital Principles", BigDecimal.valueOf(-3.0), "A", 1, false, true);

        SemesterSaveRequest request = new SemesterSaveRequest(
                3, "2021", BigDecimal.valueOf(8.0), 4, 4, false, List.of(invalidSubject)
        );

        mockMvc.perform(post("/api/records/semesters")
                        .header("Authorization", "Bearer " + validJwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.errors['subjects[0].credits']", notNullValue()));
    }

    @Test
    @DisplayName("Should reject missing or empty subjects list with HTTP 400")
    void shouldRejectMissingOrEmptySubjects() throws Exception {
        SemesterSaveRequest emptySubjectsRequest = new SemesterSaveRequest(
                1, "2021", BigDecimal.ZERO, 0, 0, false, Collections.emptyList()
        );

        mockMvc.perform(post("/api/records/semesters")
                        .header("Authorization", "Bearer " + validJwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(emptySubjectsRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.errors.subjects", notNullValue()));
    }

    @Test
    @DisplayName("Should reject invalid letter grade with HTTP 400")
    void shouldRejectInvalidGrade() throws Exception {
        SubjectSaveDto invalidGradeSubject = new SubjectSaveDto("CS3351", "Digital Principles", BigDecimal.valueOf(4.0), "INVALID_GRADE", 1, false, true);

        SemesterSaveRequest request = new SemesterSaveRequest(
                1, "2021", BigDecimal.valueOf(8.0), 4, 4, false, List.of(invalidGradeSubject)
        );

        mockMvc.perform(post("/api/records/semesters")
                        .header("Authorization", "Bearer " + validJwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.errors['subjects[0].grade']", notNullValue()));
    }
}

