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
    private final Map<String, SubjectInfo> curriculumCache = new HashMap<>();

    record CurriculumEntry(String regulation, String department, int semester, String subjectCode, String subjectName, double credits, String category) {}

    @PostConstruct
    public void init() {
        try {
            ClassPathResource resource = new ClassPathResource("data/curriculumData.json");
            if (resource.exists()) {
                try (InputStream is = resource.getInputStream()) {
                    List<CurriculumEntry> entries = objectMapper.readValue(is, new TypeReference<List<CurriculumEntry>>() {});
                    for (CurriculumEntry entry : entries) {
                        String key = makeKey(entry.regulation(), entry.subjectCode());
                        curriculumCache.put(key, new SubjectInfo(
                                entry.subjectCode(),
                                entry.subjectName(),
                                BigDecimal.valueOf(entry.credits()),
                                true,
                                entry.category(),
                                entry.semester(),
                                entry.department()
                        ));
                    }
                }
            }
        } catch (Exception e) {
            // fallback
        }
    }

    private String makeKey(String regulation, String subjectCode) {
        String reg = regulation != null ? regulation.trim() : "2021";
        String code = subjectCode != null ? subjectCode.trim().toUpperCase(Locale.ROOT) : "";
        return reg + ":" + code;
    }

    @Override
    public Optional<SubjectInfo> lookupSubject(String regulationYear, String subjectCode) {
        String key = makeKey(regulationYear, subjectCode);
        return Optional.ofNullable(curriculumCache.get(key));
    }

    @Override
    public boolean isCurriculumSupported(String university, String regulationYear, String department) {
        if (university == null || !university.toLowerCase(Locale.ROOT).contains("anna")) {
            return false;
        }
        if (!"2021".equals(regulationYear) && !"2017".equals(regulationYear)) {
            return false;
        }
        return department != null && department.toUpperCase(Locale.ROOT).contains("CSE");
    }
}

