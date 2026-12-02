package fr.efrei.shop.product;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Chaque test s'exécute dans une transaction annulée à la fin : la base reste dans son état initial. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProductControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void listsSeededCatalog() throws Exception {
        mvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[0].name").value("Clavier mécanique"));
    }

    @Test
    void returns404ForUnknownProduct() throws Exception {
        mvc.perform(get("/api/products/999")).andExpect(status().isNotFound());
    }

    @Test
    void createsProduct() throws Exception {
        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Webcam\",\"price\":59.90,\"stock\":5}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value("Webcam"));
    }

    @Test
    void rejectsInvalidProduct() throws Exception {
        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"price\":-1,\"stock\":5}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reserveDecrementsStock() throws Exception {
        mvc.perform(post("/api/products/1/reserve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(21));
    }

    @Test
    void reserveFailsWhenStockIsInsufficient() throws Exception {
        mvc.perform(post("/api/products/3/reserve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":11}"))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/products/3")).andExpect(jsonPath("$.stock").value(10));
    }

    @Test
    void releaseRestoresStock() throws Exception {
        mvc.perform(post("/api/products/2/release")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(45));
    }
}
