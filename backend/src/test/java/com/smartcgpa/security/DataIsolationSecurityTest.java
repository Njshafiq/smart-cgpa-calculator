package com.smartcgpa.security;

import com.smartcgpa.entity.SemesterEntity;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.SemesterRepository;
import com.smartcgpa.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DataIsolationSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SemesterRepository semesterRepository;

    @Autowired
    private JwtUtils jwtUtils;

    private UserEntity userA;
    private UserEntity userB;
    private SemesterEntity semesterA;

    @BeforeEach
    void setUp() {
        semesterRepository.deleteAll();
        userRepository.deleteAll();

        userA = new UserEntity();
        userA.setEmail("usera@annauniv.edu");
        userA.setFullName("Student A");
        userA = userRepository.save(userA);

        userB = new UserEntity();
        userB.setEmail("userb@annauniv.edu");
        userB.setFullName("Student B");
        userB = userRepository.save(userB);

        semesterA = new SemesterEntity();
        semesterA.setUser(userA);
        semesterA.setSemesterNumber(1);
        semesterA.setRegulationYear("2021");
        semesterA.setSgpa(BigDecimal.valueOf(8.50));
        semesterA.setCgpa(BigDecimal.valueOf(8.50));
        semesterA.setTotalCreditsRegistered(22);
        semesterA.setTotalCreditsEarned(22);
        semesterA = semesterRepository.save(semesterA);
    }

    @Test
    @DisplayName("Should block User B from reading User A's semester record with HTTP 403 Forbidden")
    void shouldBlockCrossTenantAccess() throws Exception {
        String tokenB = "Bearer " + jwtUtils.generateToken(userB.getId(), userB.getEmail());

        mockMvc.perform(get("/api/records/semesters/" + semesterA.getId())
                        .header("Authorization", tokenB))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Should allow User A to read their own semester record with HTTP 200 OK")
    void shouldAllowOwnerAccess() throws Exception {
        String tokenA = "Bearer " + jwtUtils.generateToken(userA.getId(), userA.getEmail());

        mockMvc.perform(get("/api/records/semesters/" + semesterA.getId())
                        .header("Authorization", tokenA))
                .andExpect(status().isOk());
    }
}

