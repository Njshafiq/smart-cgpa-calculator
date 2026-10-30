package com.smartcgpa.controller;

import com.smartcgpa.dto.CalculationResultDto;
import com.smartcgpa.dto.SubjectCalculationItem;
import com.smartcgpa.service.CalculationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/calculator")
public class CalculatorController {

    private final CalculationService calculationService;

    public CalculatorController(CalculationService calculationService) {
        this.calculationService = calculationService;
    }

    public record SgpaRequest(String regulation, List<SubjectCalculationItem> subjects) {}
    public record CgpaRequest(String regulation, List<List<SubjectCalculationItem>> semesters) {}

    @PostMapping("/sgpa")
    public ResponseEntity<CalculationResultDto> calculateSgpa(@RequestBody SgpaRequest request) {
        if (request.subjects() != null) {
            for (SubjectCalculationItem item : request.subjects()) {
                if (item.credits() == null || item.credits().compareTo(java.math.BigDecimal.ZERO) <= 0) {
                    throw new IllegalArgumentException("Cannot calculate SGPA: subject '" + item.subjectCode() + "' has missing or unconfirmed credits. Please review and provide credits.");
                }
            }
        }
        CalculationResultDto result = calculationService.calculateSgpa(
                request.regulation(),
                request.subjects()
        );
        return ResponseEntity.ok(result);
    }

    @PostMapping("/cgpa")
    public ResponseEntity<CalculationResultDto> calculateCgpa(@RequestBody CgpaRequest request) {
        if (request.semesters() != null) {
            for (List<SubjectCalculationItem> sem : request.semesters()) {
                if (sem != null) {
                    for (SubjectCalculationItem item : sem) {
                        if (item.credits() == null || item.credits().compareTo(java.math.BigDecimal.ZERO) <= 0) {
                            throw new IllegalArgumentException("Cannot calculate CGPA: subject '" + item.subjectCode() + "' has missing or unconfirmed credits. Please review and provide credits.");
                        }
                    }
                }
            }
        }
        CalculationResultDto result = calculationService.calculateCgpa(
                request.regulation(),
                request.semesters()
        );
        return ResponseEntity.ok(result);
    }
}

