package com.smartcgpa.security;

import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.MarksheetFieldExtractionRepository;
import com.smartcgpa.repository.MarksheetUploadRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.security.google.GoogleTokenVerifier;
import com.smartcgpa.security.google.GoogleUserClaims;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthenticationAndExtractionFlowSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private MarksheetUploadRepository uploadRepository;

    @Autowired
    private MarksheetFieldExtractionRepository fieldRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtUtils jwtUtils;

    @MockBean
    private GoogleTokenVerifier googleTokenVerifier;

    private UserEntity testUser;

    @BeforeEach
    void setUp() {
        fieldRepository.deleteAll();
        uploadRepository.deleteAll();
        userRepository.deleteAll();

        testUser = new UserEntity();
        testUser.setEmail("student@annauniv.edu");
        testUser.setFullName("Test Student");
        testUser.setPasswordHash(passwordEncoder.encode("SecurePass123!"));
        testUser = userRepository.save(testUser);
    }

    private MockMultipartFile createValidPdf(String filename, String content) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                for (String line : content.split("\n")) {
                    cs.showText(line.trim());
                    cs.newLineAtOffset(0, -15);
                }
                cs.endText();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            return new MockMultipartFile("file", filename, "application/pdf", baos.toByteArray());
        }
    }

    @Test
    @DisplayName("1. POST /api/auth/google without existing JWT should succeed with valid token")
    void testGoogleLoginWithoutJwtSucceeds() throws Exception {
        String validGoogleToken = "valid.google.id.token";
        when(googleTokenVerifier.verify(eq(validGoogleToken)))
                .thenReturn(new GoogleUserClaims("g-sub-123", "student@annauniv.edu", true, "Test Student", null));

        mockMvc.perform(post("/api/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + validGoogleToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.email").value("student@annauniv.edu"));
    }

    @Test
    @DisplayName("2. POST /api/auth/google with invalid Google token should return HTTP 401 Unauthorized")
    void testGoogleLoginWithInvalidTokenReturns401() throws Exception {
        String invalidGoogleToken = "tampered.token";
        when(googleTokenVerifier.verify(eq(invalidGoogleToken)))
                .thenThrow(new com.smartcgpa.exception.InvalidGoogleTokenException("Invalid Google ID token"));

        mockMvc.perform(post("/api/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + invalidGoogleToken + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("3. POST /api/marksheet/parse-guest without JWT should succeed (public guest endpoint)")
    void testGuestExtractionWithoutJwtSucceeds() throws Exception {
        MockMultipartFile file = createValidPdf("sem1_sample.pdf", "CS3151 Problem Solving and Python Programming 3.0 A+\n");

        mockMvc.perform(multipart("/api/marksheet/parse-guest")
                        .file(file))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("4. POST /api/marksheet/upload without JWT should return HTTP 401 Unauthorized")
    void testUploadWithoutJwtReturns401() throws Exception {
        MockMultipartFile file = createValidPdf("marksheet.pdf", "CS3151 Problem Solving and Python Programming 3.0 A+\n");

        mockMvc.perform(multipart("/api/marksheet/upload")
                        .file(file))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    @DisplayName("5. POST /api/marksheet/upload with valid JWT should succeed")
    void testUploadWithValidJwtSucceeds() throws Exception {
        String token = "Bearer " + jwtUtils.generateToken(testUser.getId(), testUser.getEmail());
        MockMultipartFile file = createValidPdf("sem1_sample.pdf", "CS3151 Problem Solving and Python Programming 3.0 A+\n");

        mockMvc.perform(multipart("/api/marksheet/upload")
                        .file(file)
                        .header("Authorization", token))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("6. Protected endpoint with invalid or expired JWT should return HTTP 401 Unauthorized")
    void testProtectedEndpointWithInvalidJwtReturns401() throws Exception {
        mockMvc.perform(get("/api/records/semesters")
                        .header("Authorization", "Bearer invalid.expired.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    @DisplayName("7. Protected endpoint with valid JWT should succeed")
    void testProtectedEndpointWithValidJwtSucceeds() throws Exception {
        String token = "Bearer " + jwtUtils.generateToken(testUser.getId(), testUser.getEmail());

        mockMvc.perform(get("/api/records/semesters")
                        .header("Authorization", token))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("8. Standard email/password login should succeed")
    void testEmailPasswordLoginSucceeds() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"student@annauniv.edu\",\"password\":\"SecurePass123!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.email").value("student@annauniv.edu"));
    }

    @Test
    @DisplayName("9. CORS preflight OPTIONS request from allowed origin should succeed")
    void testCorsPreflightFromAllowedOriginSucceeds() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/api/auth/google")
                        .header("Origin", "http://localhost:5174")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk());
    }
}
