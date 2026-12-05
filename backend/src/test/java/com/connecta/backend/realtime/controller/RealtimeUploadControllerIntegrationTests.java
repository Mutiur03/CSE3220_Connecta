package com.connecta.backend.realtime.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.realtime.service.PendingUploads;
import com.connecta.backend.support.MockRepositories;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/** The upload slot endpoint: public, the slot id is the credential; a slot takes one file, anything else is 404. */
@SpringBootTest
@AutoConfigureMockMvc
@MockRepositories
class RealtimeUploadControllerIntegrationTests {

    private final MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[] {1, 2});

    @Autowired
    MockMvc mvc;

    @Autowired
    PendingUploads uploads;

    private MockMultipartHttpServletRequestBuilder put(String uploadId) {
        MockMultipartHttpServletRequestBuilder request = multipart(HttpMethod.PUT, "/api/realtime/uploads/" + uploadId);
        request.file(file);
        return request;
    }

    @Test
    void aReservedSlotTakesTheFileWithoutAToken() throws Exception {
        String slot = uploads.reserve(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        mvc.perform(put(slot)).andExpect(status().isNoContent());
    }

    @Test
    void anUnknownOrAlreadyFilledSlotIsNotFound() throws Exception {
        String slot = uploads.reserve(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        mvc.perform(put(slot)).andExpect(status().isNoContent());

        mvc.perform(put(slot)).andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
        mvc.perform(put("unknown")).andExpect(status().isNotFound());
    }
}
