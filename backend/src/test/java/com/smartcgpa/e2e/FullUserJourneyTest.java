package com.smartcgpa.e2e;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcgpa.dto.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public class FullUserJourneyTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void executeCompleteUserJourneyFromGuestToAuditHistory() throws Exception {
        // Step 1: Guest ephemeral marksheet parsing
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 10, 0, 0, 0, 10, 8, 2, 0, 0, 0, (byte) 0x90, 0x77, (byte) 0x8F, 0x61};
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "sem1_marksheet.png",
                "image/png",
                validPng
        );

        MvcResult parseResult = mockMvc.perform(multipart("/api/marksheet/parse-guest").file(file))
                .andExpect(status().isOk())
                .andReturn();

        ExtractionResultDto extraction = objectMapper.readValue(
                parseResult.getResponse().getContentAsString(),
                ExtractionResultDto.class
        );
        assertNotNull(extraction);
        assertFalse(extraction.subjects().isEmpty());

        // Step 2: Register student (AUTH-01, AUTH-02 zero phone requirement)
        RegisterRequest registerReq = new RegisterRequest(
                "e2e_student@annauniv.edu",
                "SecurePass123!",
                "E2E Test Student",
                "Anna University",
                "CEG Campus",
                "CSE",
                "2021",
                2021,
                "311521104001"
        );

        MvcResult regResult = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerReq)))
                .andExpect(status().isCreated())
                .andReturn();

        AuthResponse auth = objectMapper.readValue(regResult.getResponse().getContentAsString(), AuthResponse.class);
        String jwtToken = auth.token();
        assertNotNull(jwtToken);

        // Step 3: Persist Semester 1 with backlog (REC-01, REC-03)
        SubjectSaveDto sub1 = new SubjectSaveDto("HS3152", "Professional English", BigDecimal.valueOf(3.0), "O", 1, false, true);
        SubjectSaveDto sub2 = new SubjectSaveDto("MA3151", "Matrices and Calculus", BigDecimal.valueOf(4.0), "RA", 1, true, false);

        SemesterSaveRequest sem1Save = new SemesterSaveRequest(
                1,
                "2021",
                BigDecimal.valueOf(4.29),
                7,
                3,
                false,
                List.of(sub1, sub2)
        );

        mockMvc.perform(post("/api/records/semesters")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sem1Save)))
                .andExpect(status().isOk());

        // Step 4: Verify duplicate semester save rejection without force flag (REC-07 -> 500/409 handling)
        mockMvc.perform(post("/api/records/semesters")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sem1Save)))
                .andExpect(result -> assertTrue(result.getResponse().getStatus() >= 400));

        // Step 5: Save Semester 2 clearing previous arrear (REC-05, REC-06)
        SubjectSaveDto sem2Sub1 = new SubjectSaveDto("HS3252", "Professional English II", BigDecimal.valueOf(2.0), "A", 1, false, true);
        SubjectSaveDto sem2Sub2 = new SubjectSaveDto("MA3151", "Matrices and Calculus (Retake)", BigDecimal.valueOf(4.0), "A+", 2, false, true);

        SemesterSaveRequest sem2Save = new SemesterSaveRequest(
                2,
                "2021",
                BigDecimal.valueOf(8.67),
                6,
                6,
                false,
                List.of(sem2Sub1, sem2Sub2)
        );

        mockMvc.perform(post("/api/records/semesters")
                        .header("Authorization", "Bearer " + jwtToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sem2Save)))
                .andExpect(status().isOk());

        // Step 6: Verify student semester history is retrieved properly (REC-02)
        MvcResult historyResult = mockMvc.perform(get("/api/records/semesters")
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isOk())
                .andReturn();

        List<SemesterResponseDto> history = objectMapper.readValue(
                historyResult.getResponse().getContentAsString(),
                objectMapper.getTypeFactory().constructCollectionType(List.class, SemesterResponseDto.class)
        );
        assertEquals(2, history.size());

        // Step 7: Delete single semester result (recalculating remaining history)
        SemesterResponseDto sem1Dto = history.get(0);
        mockMvc.perform(delete("/api/records/semesters/" + sem1Dto.id())
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isNoContent());

        MvcResult remainingResult = mockMvc.perform(get("/api/records/semesters")
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isOk())
                .andReturn();
        List<SemesterResponseDto> remaining = objectMapper.readValue(
                remainingResult.getResponse().getContentAsString(),
                objectMapper.getTypeFactory().constructCollectionType(List.class, SemesterResponseDto.class)
        );
        assertEquals(1, remaining.size());

        // Step 8: Delete entire academic history
        mockMvc.perform(delete("/api/records/history")
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isNoContent());

        MvcResult emptyResult = mockMvc.perform(get("/api/records/semesters")
                        .header("Authorization", "Bearer " + jwtToken))
                .andExpect(status().isOk())
                .andReturn();
        List<SemesterResponseDto> emptyHistory = objectMapper.readValue(
                emptyResult.getResponse().getContentAsString(),
                objectMapper.getTypeFactory().constructCollectionType(List.class, SemesterResponseDto.class)
        );
        assertTrue(emptyHistory.isEmpty());
    }
}
