package com.app.order.client;

import com.app.order.client.dto.UserSummaryDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Component
public class UserServiceClient {

    private final RestClient restClient;

    public UserServiceClient(
            RestClient.Builder restClientBuilder,
            @Value("${services.user.url:http://localhost:8081}") String userServiceUrl) {
        this.restClient = restClientBuilder.baseUrl(userServiceUrl).build();
    }

    public Optional<UserSummaryDTO> getUserById(Long userId) {
        try {
            UserSummaryDTO user = restClient.get()
                    .uri("/api/users/{id}", userId)
                    .retrieve()
                    .body(UserSummaryDTO.class);
            return Optional.ofNullable(user);
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        }
    }
}
