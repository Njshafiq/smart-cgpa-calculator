package com.smartcgpa.controller;

import com.smartcgpa.dto.CalculationResultDto;
import com.smartcgpa.dto.SubjectCalculationItem;
import com.smartcgpa.service.CalculationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;

class CalculatorControllerValidationTest {

    @Test
    @DisplayName("Fix A: CalculatorController should accept 0 credit mandatory audit courses and reject null credits")
    void testCreditValidation() {
        CalculationService calculationService = Mockito.mock(CalculationService.class);
        Mockito.when(calculationService.calculateSgpa(any(), any())).thenReturn(
                new CalculationResultDto(
                        BigDecimal.valueOf(8.50),
                        BigDecimal.valueOf(20.0),
                        BigDecimal.valueOf(20.0),
                        BigDecimal.valueOf(170.0),
                        BigDecimal.valueOf(85.0),
                        0,
                        false,
                        List.of()
                )
        );

        CalculatorController controller = new CalculatorController(calculationService);

        // 1. Valid: Mandatory course with 0 credits
        CalculatorController.SgpaRequest validZeroCreditRequest = new CalculatorController.SgpaRequest(
                "2021",
                List.of(
                        new SubjectCalculationItem("CS3351", "Digital Principles", BigDecimal.valueOf(4.0), "A", false),
                        new SubjectCalculationItem("MX3089", "Industrial Safety", BigDecimal.ZERO, "Pass", true)
                )
        );
        ResponseEntity<CalculationResultDto> res = controller.calculateSgpa(validZeroCreditRequest);
        assertNotNull(res);
        assertEquals(200, res.getStatusCode().value());

        // 2. Invalid: Null credits must be rejected with IllegalArgumentException
        CalculatorController.SgpaRequest nullCreditRequest = new CalculatorController.SgpaRequest(
                "2021",
                List.of(
                        new SubjectCalculationItem("CS3351", "Digital Principles", null, "A", false)
                )
        );
        assertThrows(IllegalArgumentException.class, () -> controller.calculateSgpa(nullCreditRequest));
    }
}
