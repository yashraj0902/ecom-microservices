package com.app.user;

import com.app.user.dto.AddressDTO;
import com.app.user.dto.UserRequest;
import com.app.user.dto.UserResponse;
import com.app.user.model.UserRole;
import com.app.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UserServiceApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
    }

    @Test
    void contextLoads() {
    }

    @Test
    void shouldCreateRetrieveUpdateAndDeleteUserWithAddress() throws Exception {
        UserRequest request = new UserRequest();
        request.setFirstName("Yashraj");
        request.setLastName("Dev");
        request.setEmail("yashraj@example.com");
        request.setPhone("9876543210");
        request.setRole(UserRole.CUSTOMER);

        AddressDTO address = new AddressDTO();
        address.setStreet("123 MG Road");
        address.setCity("Pune");
        address.setState("MH");
        address.setCountry("India");
        address.setZipcode("411001");
        request.setAddress(address);

        String createResponse = mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.firstName").value("Yashraj"))
                .andExpect(jsonPath("$.email").value("yashraj@example.com"))
                .andExpect(jsonPath("$.address.city").value("Pune"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        UserResponse created = objectMapper.readValue(createResponse, UserResponse.class);

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        mockMvc.perform(get("/api/users/{id}", created.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("9876543210"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));

        request.setFirstName("Yashraj Updated");
        request.getAddress().setCity("Mumbai");

        mockMvc.perform(put("/api/users/{id}", created.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Yashraj Updated"))
                .andExpect(jsonPath("$.address.city").value("Mumbai"));

        mockMvc.perform(delete("/api/users/{id}", created.getId()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/users/{id}", created.getId()))
                .andExpect(status().isNotFound());
    }
}
