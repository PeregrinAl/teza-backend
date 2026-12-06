package org.teza.backend.cases;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface QuestionRepository extends JpaRepository<Question, UUID> {
    org.springframework.data.domain.Page<Question> findByCreatedBy(String owner, org.springframework.data.domain.Pageable page);
    java.util.Optional<Question> findByIdAndCreatedBy(UUID id, String owner);
    boolean existsByIdAndCreatedBy(UUID id, String owner);
}
