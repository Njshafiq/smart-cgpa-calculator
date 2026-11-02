package com.smartcgpa.repository;

import com.smartcgpa.entity.UniversityEntity;
import com.smartcgpa.entity.UserEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@ActiveProfiles("test")
class RepositoryIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UniversityRepository universityRepository;

    @Test
    @DisplayName("Should persist and retrieve user entity with academic details")
    void shouldPersistAndRetrieveUser() {
        UserEntity user = new UserEntity();
        user.setEmail("repo-test@annauniv.edu");
        user.setFullName("Repo Student");
        user.setDepartmentName("CSE");
        user.setRegulationYear("2021");

        UserEntity saved = userRepository.save(user);
        assertNotNull(saved.getId());

        UserEntity found = userRepository.findByEmail("repo-test@annauniv.edu").orElseThrow();
        assertEquals("Repo Student", found.getFullName());
        assertEquals("CSE", found.getDepartmentName());
    }

    @Test
    @DisplayName("Should persist and retrieve university entity")
    void shouldPersistAndRetrieveUniversity() {
        UniversityEntity university = new UniversityEntity();
        university.setCode("ANNA_UNIV");
        university.setName("Anna University Chennai");
        university.setOfficialPortalUrl("https://cac.annauniv.edu");

        UniversityEntity saved = universityRepository.save(university);
        assertNotNull(saved.getId());

        UniversityEntity found = universityRepository.findByCode("ANNA_UNIV").orElseThrow();
        assertEquals("Anna University Chennai", found.getName());
    }
}

