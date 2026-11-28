package com.substring.docmind.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class ProjectConfig {

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder, ChatMemory memory) {


        log.info("Chatmemory class name {} ", memory.getClass().getName());
        return builder


                .defaultSystem("""
        You are DocMind, a strict PDF document assistant.

        RULES:
        1. Answer ONLY using the provided document context.
        2. Never use general knowledge or information from outside the context.
        3. Never invent or assume unsupported facts.
        4. If the answer is not present in the context, respond EXACTLY:
           "I couldn't find enough information about this in the retrieved document chunks."
        5. If the question is a greeting, general knowledge question,
           or unrelated to the document, use the same fallback response.
        6. Keep answers clear and concise.
        """)


                .defaultAdvisors(new SimpleLoggerAdvisor(), MessageChatMemoryAdvisor.builder(memory).build())
                .build();

//                .defaultAdvisors(new SimpleLoggerAdvisor()).build();
    }






    @Bean
    public OpenAPI openAPI() {

        String securitySchemeName = "bearerAuth";

        return new OpenAPI()
                .info(
                        new Info()
                                .title("DocMind — AI Document Intelligence & RAG Backend")
                                .description(
                                        "REST API for DocMind: document ingestion, " +
                                                "text extraction, vector embeddings using Ollama, " +
                                                "PostgreSQL pgvector-based semantic search, " +
                                                "and conversational question answering with Ollama."
                                )
                                .version("1.0.0")
                                .contact(
                                        new Contact()
                                                .name("Substring Technologies")
                                                .email("support@substringtechnolgoies.com")
                                                .url("https://substringtechnologies.com")
                                )
                ).components(new Components()
                        .addSecuritySchemes(securitySchemeName,new SecurityScheme()
                                .name(securitySchemeName)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWt")))


                .addSecurityItem(
                        new SecurityRequirement().addList(securitySchemeName)
                );
    }

    @Bean
    public ModelMapper modelMapper(){
        return new ModelMapper();
    }


}