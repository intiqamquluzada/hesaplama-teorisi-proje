package dev.intigam.upmon;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Uçtan uca: HTTP isteği -> interceptor -> DFA -> controller. */
@SpringBootTest(properties = {"upmon.storage-dir=target/test-storage", "upmon.mode=STRICT"})
@AutoConfigureMockMvc
class UploadApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    private String init() throws Exception {
        String json = mvc.perform(post("/uploads").param("fileName", "test.bin"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.to").value("OPEN"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(json).get("uploadId").asText();
    }

    private void part(String id, int number) throws Exception {
        mvc.perform(put("/uploads/{id}/parts/{n}", id, number).content(new byte[]{1, 2, 3}))
                .andExpect(status().isOk());
    }

    @Test
    void validUploadIsAssembled() throws Exception {
        String id = init();
        part(id, 1);
        part(id, 2);
        mvc.perform(get("/uploads/{id}/parts", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parts.length()").value(2));
        mvc.perform(post("/uploads/{id}/complete", id).param("expectedParts", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(6));
    }

    @Test
    void completeWithoutPartsIsRefused() throws Exception {
        String id = init();
        mvc.perform(post("/uploads/{id}/complete", id).param("expectedParts", "0"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.to").value("TRAP"))
                .andExpect(jsonPath("$.verdict").value("VIOLATION"));
    }

    @Test
    void partAfterAbortIsRefused() throws Exception {
        String id = init();
        part(id, 1);
        mvc.perform(delete("/uploads/{id}", id)).andExpect(status().isOk());
        mvc.perform(put("/uploads/{id}/parts/{n}", id, 2).content(new byte[]{1}))
                .andExpect(status().isConflict());
    }

    @Test
    void wrongPartCountIsCaughtByTheCounter() throws Exception {
        String id = init();
        part(id, 1);
        mvc.perform(post("/uploads/{id}/complete", id).param("expectedParts", "5"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.rule").value("COUNTER"));
    }

    @Test
    void unknownUploadIdIsNotFound() throws Exception {
        mvc.perform(put("/uploads/{id}/parts/{n}", "bilinmeyen", 1).content(new byte[]{1}))
                .andExpect(status().isNotFound());
    }
}
