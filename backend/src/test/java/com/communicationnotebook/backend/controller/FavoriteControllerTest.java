package com.communicationnotebook.backend.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import com.communicationnotebook.backend.config.SecurityConfig;
import com.communicationnotebook.backend.entity.User;
import com.communicationnotebook.backend.repository.UserRepository;
import com.communicationnotebook.backend.security.UserPrincipal;
import com.communicationnotebook.backend.service.FavoriteService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(FavoriteController.class)
@Import(SecurityConfig.class)
class FavoriteControllerTest {

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private FavoriteService favoriteService;

    private UserPrincipal principal(Integer id) {
        User user = new User();
        user.setId(id);
        user.setEmployeeId("E00" + id);
        user.setName("テスト太郎");
        user.setPassword("hashed");
        user.setAdmin(false);
        user.setDeleted(false);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        return new UserPrincipal(user);
    }

    //お気に入り登録に関するテスト
    @Test
    void register_returnsCreated_whenSuccessful() {
        doNothing().when(favoriteService).register(eq(1), eq(1));

        mockMvc.post().uri("/api/notes/1/favorites").with(csrf()).with(user(principal(1))).assertThat().hasStatus(201);
    }

    @Test
    void register_returnsNotFound_whenServiceThrowsNotFound() {
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "投稿が見つかりません"))
                .when(favoriteService)
                .register(eq(1), eq(1));

        mockMvc.post().uri("/api/notes/1/favorites").with(csrf()).with(user(principal(1))).assertThat().hasStatus(404);
    }

    @Test
    void register_returnsConflict_whenServiceThrowsConflict() {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "すでにお気に入りに登録されています"))
                .when(favoriteService)
                .register(eq(1), eq(1));

        mockMvc.post().uri("/api/notes/1/favorites").with(csrf()).with(user(principal(1))).assertThat().hasStatus(409);
    }

    @Test
    void register_returnsUnauthorized_whenNotAuthenticated() {
        mockMvc.post().uri("/api/notes/1/favorites").with(csrf()).assertThat().hasStatus(401);
    }

    //お気に入り登録解除に関するテスト
    @Test
    void unregister_returnsNoContent_whenSuccessful() {
        doNothing().when(favoriteService).unregister(eq(1), eq(1));

        mockMvc.delete().uri("/api/notes/1/favorites").with(csrf()).with(user(principal(1))).assertThat().hasStatus(204);
    }

    @Test
    void unregister_returnsNotFound_whenServiceThrowsNotFound() {
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "お気に入りが見つかりません"))
                .when(favoriteService)
                .unregister(eq(1), eq(1));

        mockMvc.delete().uri("/api/notes/1/favorites").with(csrf()).with(user(principal(1))).assertThat().hasStatus(404);
    }

    @Test
    void unregister_returnsUnauthorized_whenNotAuthenticated() {
        mockMvc.delete().uri("/api/notes/1/favorites").with(csrf()).assertThat().hasStatus(401);
    }
}
