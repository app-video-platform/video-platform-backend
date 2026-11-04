package com.myproject.video.video_platform.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
class OpenApiDocsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void apiDocs_includesOperationSummariesFromDocInterfaces() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());

        JsonNode register = root.path("paths").path("/api/auth/register").path("post");
        assertEquals("Register new user", register.path("summary").asText());
        JsonNode registrationFailures = register.path("responses").path("400")
                .path("content").path("application/json").path("schema").path("oneOf");
        java.util.Set<String> failureSchemas = new java.util.HashSet<>();
        registrationFailures.forEach(schema -> failureSchemas.add(schema.path("$ref").asText()));
        assertEquals(java.util.Set.of("#/components/schemas/ValidationErrorResponse",
                "#/components/schemas/ErrorResponse"), failureSchemas);

        JsonNode createProduct = root.path("paths").path("/api/products").path("post");
        assertFalse(createProduct.isMissingNode());
        assertEquals("Create product", createProduct.path("summary").asText());

        JsonNode upsertQuiz = root.path("paths").path("/api/lessons/{lessonId}/quiz").path("put");
        assertFalse(upsertQuiz.isMissingNode());
        assertEquals("Upsert quiz", upsertQuiz.path("summary").asText());

        JsonNode membershipAggregate = root.path("paths")
                .path("/api/products/{productId}/membership").path("get");
        assertFalse(membershipAggregate.isMissingNode());
        assertEquals("Get the complete Membership authoring aggregate",
                membershipAggregate.path("summary").asText());

        assertFalse(root.path("components").path("schemas")
                .path("MembershipProductRequestDto").isMissingNode());
        assertFalse(root.path("components").path("schemas")
                .path("MembershipProductResponseDto").isMissingNode());

        JsonNode creatorOrders = root.path("paths").path("/api/creator/orders").path("get");
        assertFalse(creatorOrders.isMissingNode());
        assertEquals("List Creator Orders", creatorOrders.path("summary").asText());

        JsonNode creatorCustomers = root.path("paths").path("/api/creator/customers").path("get");
        assertFalse(creatorCustomers.isMissingNode());
        assertEquals("List Creator customers", creatorCustomers.path("summary").asText());

        JsonNode creatorAnalytics = root.path("paths").path("/api/creator/analytics/overview").path("get");
        assertFalse(creatorAnalytics.isMissingNode());
        assertEquals("Get Creator Analytics overview", creatorAnalytics.path("summary").asText());

        assertEquals("Get Creator Dashboard summary", root.path("paths")
                .path("/api/creator/dashboard/summary").path("get").path("summary").asText());
        assertEquals("Get Creator Storefront configuration", root.path("paths")
                .path("/api/creator/storefront").path("get").path("summary").asText());
        assertEquals("Get a Creator's public Storefront", root.path("paths")
                .path("/api/storefronts/{creatorId}").path("get").path("summary").asText());
        assertEquals("Get Product Landing Page configuration for management", root.path("paths")
                .path("/api/creator/products/{productId}/landing-page").path("get").path("summary").asText());
        assertEquals("Get a published Product's public Landing Page configuration", root.path("paths")
                .path("/api/products/{productId}/landing-page").path("get").path("summary").asText());
    }
}
