package com.smartcgpa.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcgpa.dto.CalculationResultDto;
import com.smartcgpa.dto.SubjectCalculationItem;
import com.smartcgpa.service.impl.CalculationServiceImpl;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ParityCalculationTest {

    private final CalculationService calculationService = new CalculationServiceImpl();
    private final ObjectMapper objectMapper = new ObjectMapper();

    record TestVectorSubject(String subjectCode, String subjectName, double credits, String grade, Boolean isAuditCourse) {}
    record TestVector(
            String id,
            String regulation,
            List<TestVectorSubject> subjects,
            String expectedSgpa,
            String expectedPercentage,
            String expectedEarnedCredits
    ) {}

    @Test
    void shouldMatchAllSharedTestVectorsExactly() throws Exception {
        File file = new File("../shared/test-vectors/calculation-test-vectors.json");
        if (!file.exists()) {
            file = new File("shared/test-vectors/calculation-test-vectors.json");
        }
        List<TestVector> vectors = objectMapper.readValue(file, new TypeReference<List<TestVector>>() {});

        assertEquals(12, vectors.size());

        for (TestVector vector : vectors) {
            List<SubjectCalculationItem> items = vector.subjects().stream()
                    .map(s -> new SubjectCalculationItem(
                            s.subjectCode(),
                            s.subjectName(),
                            BigDecimal.valueOf(s.credits()),
                            s.grade(),
                            Boolean.TRUE.equals(s.isAuditCourse())
                    ))
                    .toList();

            CalculationResultDto result = calculationService.calculateSgpa(vector.regulation(), items);

            assertEquals(
                    vector.expectedSgpa() == null ? null : new BigDecimal(vector.expectedSgpa()),
                    result.gpa(),
                    "Mismatch on vector: " + vector.id()
            );
            assertEquals(
                    vector.expectedPercentage() == null ? null : new BigDecimal(vector.expectedPercentage()),
                    result.percentageEquivalent(),
                    "Percentage mismatch on vector: " + vector.id()
            );
            assertEquals(
                    new BigDecimal(vector.expectedEarnedCredits()),
                    result.totalCreditsEarned(),
                    "Credits mismatch on vector: " + vector.id()
            );
        }
    }
}

