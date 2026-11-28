package com.substring.docmind.service;


import com.substring.docmind.config.AppProperties;
import com.substring.docmind.dto.*;
import com.substring.docmind.entity.Conversation;
import com.substring.docmind.entity.User;
import com.substring.docmind.repository.ConversationRepository;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RagService {
    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    private final VectorStore vectorStore;
    private final AppProperties appProperties;
    private final ChatClient chatClient;

    private final ConversationRepository conversationRepository;


    // To ask anything related to a document
    public ChatResponseDto askQuestion(ChatRequestDto request, User user) {

        long startTime = System.currentTimeMillis();

        String conversationId = request.getConversationId() != null
                ? request.getConversationId()
                : UUID.randomUUID().toString();

        ensureConversationExists(conversationId, user, request.getQuestion());

        log.info("Processing query: '{}', scoped documentId: {}",
                request.getQuestion(), request.getDocumentId());

        List<Document> similarDocuments = this.retrieveRelevantDocuments(
                request.getQuestion(),
                request.getDocumentId(),
                request.getTopK(),
                request.getMinSimilarity(),
                user
        );

        List<CitationDto> citationDtos = similarDocuments.stream()
                .map(this::mapToCitation)
                .toList();

        if (similarDocuments.isEmpty()) {

            return ChatResponseDto.builder()
                    .answer("I couldn't find enough information about this in the retrieved document chunks.")
                    .conversationId(conversationId)
                    .citations(Collections.emptyList())
                    .responseTimeMs(System.currentTimeMillis() - startTime)
                    .build();
        }

        String contextText = buildContextString(similarDocuments);

        log.info("Retrieved context length: {}", contextText.length());
        log.info("Retrieved context:\n{}", contextText);

        String prompt = buildPrompt(request.getQuestion(), contextText);

        log.info("FINAL PROMPT SENT TO MODEL:\n{}", prompt);

        String answer = this.chatClient
                .prompt()
                .user(prompt)
                .advisors(a -> a.param(
                        ChatMemory.CONVERSATION_ID,
                        conversationId
                ))
                .call()
                .content();

        long responseTime = System.currentTimeMillis() - startTime;

        log.info("Completed Q&A in {} ms with {} citations",
                responseTime, citationDtos.size());

        return ChatResponseDto.builder()
                .answer(answer)
                .conversationId(conversationId)
                .citations(citationDtos)
                .responseTimeMs(responseTime)
                .build();
    }


    private void ensureConversationExists(String conversationId, User user, @NotBlank(message = "Question cannot be empty") String question) {

        conversationRepository.findByIdAndUser(conversationId, user)
                .orElseGet(() -> {
                    String title = question.length() > 50 ? question.substring(0, 47) + "....." : question;
                    return conversationRepository.save(
                            Conversation.builder().id(conversationId)
                                    .title(title)
                                    .user(user)
                                    .createdAt(LocalDateTime.now())
                                    .updatedAt(LocalDateTime.now())
                                    .build()
                    );
                });


    }



    // This streams the answer
    public Flux<String> streamQuestionAnswer(ChatRequestDto requestDto, User user) {

        log.info("Streaming query: '{}'", requestDto.getQuestion());

        String conversationId = requestDto.getConversationId() != null
                ? requestDto.getConversationId()
                : UUID.randomUUID().toString();

        requestDto.setConversationId(conversationId);

        ensureConversationExists(
                conversationId,
                user,
                requestDto.getQuestion()
        );

        List<Document> relevantDocuments = retrieveRelevantDocuments(
                requestDto.getQuestion(),
                requestDto.getDocumentId(),
                requestDto.getTopK(),
                requestDto.getMinSimilarity(),
                user
        );

        // Handle the case where no relevant document chunks are found
        if (relevantDocuments.isEmpty()) {

            return Flux.just(
                    "I couldn't find enough information about this in the retrieved document chunks.",
                    "[DONE]"
            );
        }

        // Build context from retrieved documents
        String contextText = buildContextString(relevantDocuments);

        // Build the final prompt
        String userPrompt = buildPrompt(
                requestDto.getQuestion(),
                contextText
        );

        // Stream response and associate it with the conversation
        return chatClient.prompt()
                .user(userPrompt)
                .advisors(a -> a.param(
                        ChatMemory.CONVERSATION_ID,
                        conversationId
                ))
                .stream()
                .content()
                .concatWith(Flux.just("[DONE]"));
    }




    private String buildPrompt(String question, String contextText) {

        return String.format("""
            You are DocMind, a PDF question-answering assistant.

            STRICT RULES:
            1. Use ONLY facts explicitly stated in DOCUMENT CONTEXT.
            2. Do not use your general knowledge.
            3. Do not add examples, explanations, assumptions, or extra benefits.
            4. Do not infer information that is not directly stated.
            5. If the answer is not explicitly available in the context,
               respond exactly:
               "I couldn't find enough information about this in the retrieved document chunks."
            6. If the question asks for multiple points, list only the
               points explicitly available in the context.
            7. Keep the answer concise.

            DOCUMENT CONTEXT:
            -----------------
            %s
            -----------------

            USER QUESTION:
            %s

            Answer using only the document context.
            """, contextText, question);
    }



    private String buildContextString(List<Document> similarDocuments) {
        if (similarDocuments == null || similarDocuments.isEmpty()) {
            return "";
        }

        return similarDocuments.stream().map(doc -> {
            String fileName = (String) doc.getMetadata().getOrDefault("fileName", "Unknown File");
            Object page = doc.getMetadata().getOrDefault("pageNumber", "N/A");
            return String.format("[Source: %s | Page: %s]\n%s", fileName, page, doc.getText());
        }).collect(Collectors.joining("\n\n---\n\n"));

    }


    public SearchResultDto searchSimilarChunks(SearchRequestDto request, User user) {


        java.util.List<Document> matchedDocs = retrieveRelevantDocuments(request.getQuery(), request.getDocumentId(), request.getTopK(), request.getSimilaritySearch(), user);

        List<CitationDto> citations = matchedDocs.stream().map(this::mapToCitation).toList();

        return SearchResultDto.builder().query(request.getQuery()).totalMatches(citations.size()).matches(citations).build();

    }


    private CitationDto mapToCitation(Document document) {

        Map<String, Object> meta = document.getMetadata();
        UUID docId = null;
        if (meta.get("documentId") != null) {
            try {
                docId = UUID.fromString(meta.get("documentId").toString());
            } catch (Exception ignore) {

            }
        }
        Integer chunkIndex = null;
        if (meta.get("chunkIndex") instanceof Number n) {
            chunkIndex = n.intValue();
        }

        Integer pageNumber = null;
        if (meta.get("pageNumber") instanceof Number n) {
            pageNumber = n.intValue();
        } else if (meta.get("page_number") instanceof Number n) {
            pageNumber = n.intValue();
        }

        Double score = null;
        if (meta.get("distance") instanceof Number n) {
            score = 1.0 - n.doubleValue();
        }
        return CitationDto.builder().documentId(docId).fileName((String) meta.getOrDefault("fileName", "Unknown")).chunkIndex(chunkIndex).pageNumber(pageNumber).snippet(document.getText()).similarityScore(score).metadata(meta).build();
    }

    //    this is very important document that fetches the similar result from vector db
    // Fetch similar document chunks from the vector database
    private List<Document> retrieveRelevantDocuments(
            @NotBlank(message = "Query cannot be empty") String query,
            UUID documentId,
            Integer topK,
            Double similaritySearch,
            User user) {

        int effectiveTopK = (topK != null && topK > 0)
                ? topK
                : appProperties.getRag().getTopK();

        double effectiveSimilarity = (similaritySearch != null)
                ? similaritySearch
                : appProperties.getRag().getSimilarityThreshold();

        SearchRequest.Builder searchRequestBuilder = SearchRequest.builder()
                .query(query)
                .topK(effectiveTopK);

        if (effectiveSimilarity > 0.0) {
            searchRequestBuilder.similarityThreshold(effectiveSimilarity);
        }

        FilterExpressionBuilder b = new FilterExpressionBuilder();
        Filter.Expression filterExpression;

        if (documentId != null) {
            log.info("Searching within document ID: {}", documentId);

            filterExpression = b.and(
                    b.eq("userId", user.getId()),
                    b.eq("documentId", documentId.toString())
            ).build();

        } else {
            filterExpression = b.eq("userId", user.getId()).build();
        }

        searchRequestBuilder.filterExpression(filterExpression);

        try {
            log.info("RAG query: {}", query);
            log.info("User ID: {}", user.getId());
            log.info("Document ID: {}", documentId);
            log.info("Top K: {}", effectiveTopK);
            log.info("Similarity threshold: {}", effectiveSimilarity);

            List<Document> documents =
                    vectorStore.similaritySearch(searchRequestBuilder.build());

            log.info("Retrieved {} chunks for query: '{}'",
                    documents.size(), query);

            for (int i = 0; i < documents.size(); i++) {
                Document document = documents.get(i);

                log.info("Chunk {} metadata: {}", i + 1,
                        document.getMetadata());

                log.info("Chunk {} content: {}", i + 1,
                        document.getText());
            }

            return documents;

        } catch (Exception e) {
            log.error("Similarity search failed for query: '{}'",
                    query, e);

            return Collections.emptyList();
        }
    }


}