package com.substring.docmind.repository;

import com.substring.docmind.entity.DocumentMetadata;
import com.substring.docmind.entity.DocumentStatus;

import com.substring.docmind.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DocumentMetadataRepo extends JpaRepository<DocumentMetadata, UUID> {

    List<DocumentMetadata> findByStatus(DocumentStatus documentStatus);

    List<DocumentMetadata> findAllByOrderByCreatedAtDesc();

    List<DocumentMetadata> findByUserOrderByCreatedAtDesc(User user);

    Optional<DocumentMetadata> findByIdAndUser(UUID id,User user);

}
