package com.selassies.table;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class OpenApiContractTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;

    @Test
    void generatedContractMatchesSubmission() throws Exception {
        var response = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse();
        JsonNode spec = mapper.readTree(response.getContentAsByteArray());

        var paths = spec.path("paths");
        var operation = paths.path("/api/tables/{tableId}/reservations").path("post");
        var tableId = operation.path("parameters").valueStream()
                .filter(parameter -> "tableId".equals(parameter.path("name").asString()))
                .findFirst().orElseThrow();
        assertThat(tableId.at("/schema/type").asString()).isEqualTo("integer");
        assertThat(tableId.at("/schema/format").asString()).isEqualTo("int64");
        var booking = operation.path("responses");
        assertThat(booking.propertyNames()).containsExactlyInAnyOrder("201", "200", "400", "404", "409");
        for (String code : new String[]{"201", "200"}) {
            assertThat(booking.path(code).path("headers").has("Location")).isTrue();
        }
        for (String code : new String[]{"400", "404", "409"}) {
            assertThat(booking.path(code).at("/content/application~1json/schema/$ref").asString())
                    .isEqualTo("#/components/schemas/ApiError");
        }
        for (String collection : new String[]{"/api/reservations", "/api/tables"}) {
            assertThat(paths.path(collection).at("/post/responses").has("201")).isTrue();
            assertThat(paths.path(collection + "/{id}").at("/delete/responses").has("204")).isTrue();
        }
        assertThat(paths.path("/api/reservations").at("/get/responses/400/content/application~1json/schema/$ref")
                .asString()).isEqualTo("#/components/schemas/ApiError");
        var published = mapper.readTree(Files.readString(Path.of("openapi.json")));
        assertThat(spec).as("Review the OpenAPI export using the Maven goal in README.md")
                .isEqualTo(published);
    }
}
