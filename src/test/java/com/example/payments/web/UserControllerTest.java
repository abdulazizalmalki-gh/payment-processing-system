package com.example.payments.web;

import com.example.payments.domain.KycStatus;
import com.example.payments.service.UserService;
import com.example.payments.service.exception.EmailAlreadyExistsException;
import com.example.payments.service.exception.UserNotFoundException;
import com.example.payments.web.dto.CreateUserRequest;
import com.example.payments.web.dto.UpdateUserRequest;
import com.example.payments.web.dto.UserResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserController.class)
class UserControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private UserService userService;

    private UserResponse response(KycStatus kyc) {
        return new UserResponse(UUID.randomUUID(), "Test User", "test@example.com",
                kyc, new BigDecimal("10000"), Instant.parse("2026-01-15T12:00:00Z"));
    }

    @Test
    void createReturns201WithLocationHeader() throws Exception {
        UserResponse response = response(KycStatus.PENDING);
        when(userService.create(any())).thenReturn(response);

        mvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateUserRequest("Test User", "test@example.com", null, null))))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/users/" + response.id()))
                .andExpect(jsonPath("$.id").value(response.id().toString()))
                .andExpect(jsonPath("$.kycStatus").value("PENDING"));
    }

    @Test
    void duplicateEmailIs409() throws Exception {
        when(userService.create(any())).thenThrow(new EmailAlreadyExistsException());

        mvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateUserRequest("Dup", "dup@example.com", null, null))))
                .andExpect(status().isConflict());
    }

    @Test
    void validationErrorIs400() throws Exception {
        when(userService.create(any())).thenThrow(new IllegalArgumentException("name must not be blank"));

        mvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateUserRequest(" ", "a@b.com", null, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("name must not be blank"));
    }

    @Test
    void getReturnsUser() throws Exception {
        UserResponse response = response(KycStatus.VERIFIED);
        when(userService.get(response.id())).thenReturn(response);

        mvc.perform(get("/api/v1/users/" + response.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("test@example.com"))
                .andExpect(jsonPath("$.kycStatus").value("VERIFIED"));
    }

    @Test
    void getUnknownUserIs404() throws Exception {
        UUID id = UUID.randomUUID();
        when(userService.get(id)).thenThrow(new UserNotFoundException(id));

        mvc.perform(get("/api/v1/users/" + id))
                .andExpect(status().isNotFound());
    }

    @Test
    void patchUpdatesUser() throws Exception {
        UserResponse response = response(KycStatus.VERIFIED);
        when(userService.update(any(), any())).thenReturn(response);

        mvc.perform(patch("/api/v1/users/" + response.id()).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateUserRequest(null, "VERIFIED", new BigDecimal("50000")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kycStatus").value("VERIFIED"));
    }

    @Test
    void patchValidationErrorIs400() throws Exception {
        UUID id = UUID.randomUUID();
        when(userService.update(any(), any())).thenThrow(new IllegalArgumentException("kycStatus must be one of PENDING, VERIFIED, REJECTED"));

        mvc.perform(patch("/api/v1/users/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateUserRequest(null, "GOLD", null))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void malformedBodyIs400() throws Exception {
        mvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content("{invalid"))
                .andExpect(status().isBadRequest());
    }
}
