package com.kishan.backend.conversation;



import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {
    List<Message> findByConversationIdAndBusinessIdOrderByCreatedAtAsc(UUID conversationId, UUID businessId);
}
