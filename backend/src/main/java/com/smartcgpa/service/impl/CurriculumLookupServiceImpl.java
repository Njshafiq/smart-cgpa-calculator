package com.smartcgpa.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcgpa.service.CurriculumLookupService;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.*;

@Service
public class CurriculumLookupServiceImpl implements CurriculumLookupService {

    private final ObjectMapper objectMapper = new ObjectMapper();
    // key: regulation:department:code
    private final Map<String, SubjectInfo> curriculumCache = new HashMap<>();
    private final List<SubjectInfo> allEntries = new ArrayList<>();
    private final List<String> entryRegulations = new ArrayList<>();

    record CurriculumEntry(String regulation, String department, int semester, String subjectCode, String subjectName, double credits, String category) {}

    @PostConstruct
    public void init() {
        try {
            ClassPathResource resource = new ClassPathResource("data/curriculumData.json");
            if (resource.exists()) {
                try (InputStream is = resource.getInputStream()) {
                    List<CurriculumEntry> entries = objectMapper.readValue(is, new TypeReference<List<CurriculumEntry>>() {});
                    for (CurriculumEntry entry : entries) {
                        SubjectInfo info = new SubjectInfo(
                                entry.subjectCode(),
                                entry.subjectName(),
                                BigDecimal.valueOf(entry.credits()),
                                true,
                                entry.category(),
                                entry.semester(),
                                entry.department()
                        );
                        curriculumCache.put(makeKey(entry.regulation(), entry.department(), entry.subjectCode()), info);
                        allEntries.add(info);
                        entryRegulations.add(entry.regulation() != null ? entry.regulation().trim() : "");
                    }
                }
            }
        } catch (Exception e) {
            // fallback: no curriculum correction rather than wrong correction
        }
    }

    private String makeKey(String regulation, String department, String subjectCode) {
        String reg = regulation != null ? regulation.trim() : "";
        String dept = department != null ? department.trim().toUpperCase(Locale.ROOT) : "";
        String code = subjectCode != null ? subjectCode.replaceAll("\\s+", "").toUpperCase(Locale.ROOT) : "";
        return reg + ":" + dept + ":" + code;
    }

    @Override
    public Optional<SubjectInfo> lookupSubject(String regulationYear, String department, String subjectCode) {
        if (regulationYear == null || regulationYear.isBlank() || subjectCode == null || subjectCode.isBlank()) {
            return Optional.empty();
        }
        String dept = CurriculumLookupService.normalizeDepartment(department);
        if (dept != null) {
            return Optional.ofNullable(curriculumCache.get(makeKey(regulationYear, dept, subjectCode)));
        }
        // Unknown department: only a code every department agrees on
        // (same name and credits) may be used for correction.
        String reg = regulationYear.trim();
        String code = subjectCode.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        SubjectInfo agreed = null;
        for (int i = 0; i < allEntries.size(); i++) {
            SubjectInfo info = allEntries.get(i);
            if (!entryRegulations.get(i).equals(reg) || !info.subjectCode().equalsIgnoreCase(code)) {
                continue;
            }
            if (agreed == null) {
                agreed = info;
            } else if (!agreed.subjectName().equalsIgnoreCase(info.subjectName())
                    || agreed.defaultCredits().compareTo(info.defaultCredits()) != 0) {
                return Optional.empty();
            }
        }
        return Optional.ofNullable(agreed);
    }

    @Override
    public Optional<SubjectInfo> lookupSubjectByName(String regulationYear, String department, String subjectName) {
        if (regulationYear == null || regulationYear.isBlank()
                || subjectName == null || subjectName.isBlank()) {
            return Optional.empty();
        }
        String cleanTarget = cleanName(subjectName);
        if (cleanTarget.length() < 3) {
            return Optional.empty();
        }
        String reg = regulationYear.trim();
        String dept = CurriculumLookupService.normalizeDepartment(department);
        SubjectInfo bestMatch = null;
        int bestScore = 0;
        Set<String> bestCodes = new HashSet<>();

        for (int i = 0; i < allEntries.size(); i++) {
            if (!entryRegulations.get(i).equals(reg)) {
                continue;
            }
            SubjectInfo info = allEntries.get(i);
            if (dept != null && !dept.equals(info.department())) {
                continue;
            }
            String cleanInfo = cleanName(info.subjectName());
            if (cleanInfo.equals(cleanTarget)) {
                if (dept != null) {
                    return Optional.of(info);
                }
                // Unknown department: exact name must map to one code only.
                if (bestMatch != null && !bestMatch.subjectCode().equals(info.subjectCode())) {
                    return Optional.empty();
                }
                bestMatch = info;
                bestScore = Integer.MAX_VALUE;
                continue;
            }
            if (bestScore == Integer.MAX_VALUE) {
                continue;
            }
            if (cleanInfo.contains(cleanTarget) || cleanTarget.contains(cleanInfo)) {
                int score = Math.min(cleanInfo.length(), cleanTarget.length());
                if (score > bestScore) {
                    bestScore = score;
                    bestMatch = info;
                    bestCodes.clear();
                    bestCodes.add(info.subjectCode());
                } else if (score == bestScore && bestMatch != null
                        && !bestMatch.subjectCode().equals(info.subjectCode())) {
                    bestCodes.add(info.subjectCode());
                }
            }
        }
        if (dept == null && bestCodes.size() > 1) {
            return Optional.empty();
        }
        return Optional.ofNullable(bestMatch);
    }

    @Override
    public Collection<SubjectInfo> getAllSubjects(String regulationYear, String department) {
        if (regulationYear == null || regulationYear.isBlank()) {
            return List.of();
        }
        String reg = regulationYear.trim();
        String dept = CurriculumLookupService.normalizeDepartment(department);
        // A named but unknown department gets nothing, not another department.
        if (department != null && !department.isBlank() && dept == null) {
            return List.of();
        }
        List<SubjectInfo> results = new ArrayList<>();
        for (int i = 0; i < allEntries.size(); i++) {
            SubjectInfo info = allEntries.get(i);
            if (!entryRegulations.get(i).equals(reg)) {
                continue;
            }
            if (dept != null && !dept.equals(info.department())) {
                continue;
            }
            results.add(info);
        }
        return results;
    }

    private String cleanName(String name) {
        return name.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    @Override
    public boolean isCurriculumSupported(String university, String regulationYear, String department) {
        if (university == null || !university.toLowerCase(Locale.ROOT).contains("anna")) {
            return false;
        }
        String dept = CurriculumLookupService.normalizeDepartment(department);
        if (dept == null) {
            return false;
        }
        if ("2021".equals(regulationYear) || "2025".equals(regulationYear)) {
            return SUPPORTED_DEPARTMENTS.contains(dept);
        }
        // Regulation 2017 has no AIML programme; the other six departments
        // are covered from official Anna University curriculum PDFs.
        return "2017".equals(regulationYear) && !"AIML".equals(dept);
    }
}
