package com.communicationnotebook.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import com.communicationnotebook.backend.config.SecurityConfig;
import com.communicationnotebook.backend.dto.PasswordChangeRequest;
import com.communicationnotebook.backend.dto.SignupRequest;
import com.communicationnotebook.backend.entity.User;
import com.communicationnotebook.backend.repository.UserRepository;
import com.communicationnotebook.backend.security.UserPrincipal;
import com.communicationnotebook.backend.service.UserService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthControllerTest {

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AuthenticationManager authenticationManager;

    @MockitoBean
    private UserService userService;

    private User newUser(Integer id, String employeeId, String name, boolean admin) {
        User user = new User();
        user.setId(id);
        user.setEmployeeId(employeeId);
        user.setName(name);
        user.setPassword("hashed");
        user.setAdmin(admin);
        user.setDeleted(false);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    //ログインに関するテスト
    @Test
    void login_returnsUser_whenCredentialsAreValid() {
        User user = newUser(1, "E001", "テスト太郎", false);
        UserPrincipal principal = new UserPrincipal(user);
        when(authenticationManager.authenticate(org.mockito.ArgumentMatchers.any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        mockMvc.post()
                .uri("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.employeeId")
                .isEqualTo("E001");
    }

    @Test
    void login_changesSessionId_whenSessionAlreadyExists() {
        User user = newUser(1, "E001", "テスト太郎", false);
        UserPrincipal principal = new UserPrincipal(user);
        when(authenticationManager.authenticate(org.mockito.ArgumentMatchers.any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        //攻撃者が用意したセッションIDを持った状態でログインする想定
        MockHttpSession session = new MockHttpSession();
        String sessionIdBeforeLogin = session.getId();

        mockMvc.post()
                .uri("/api/auth/login")
                .with(csrf())
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatusOk();

        assertThat(session.getId()).isNotEqualTo(sessionIdBeforeLogin);
        assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNotNull();
    }

    @Test
    void login_returnsUnauthorized_whenCredentialsAreInvalid() {
        when(authenticationManager.authenticate(org.mockito.ArgumentMatchers.any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        mockMvc.post()
                .uri("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"wrong\"}")
                .assertThat()
                .hasStatus(401);
    }

    @Test
    void login_returnsBadRequest_whenPasswordIsBlank() {
        mockMvc.post()
                .uri("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"\"}")
                .assertThat()
                .hasStatus(400);
    }

    //サインアップに関するテスト
    @Test
    void signup_returnsCreatedUser_whenValid() {
        User user = newUser(3, "E003", "テスト花子", false);
        when(userService.signup(org.mockito.ArgumentMatchers.any(SignupRequest.class))).thenReturn(user);

        mockMvc.post()
                .uri("/api/auth/signup")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E003\",\"name\":\"テスト花子\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatus(201)
                .bodyJson()
                .extractingPath("$.employeeId")
                .isEqualTo("E003");
    }

    @Test
    void signup_changesSessionId_whenSessionAlreadyExists() {
        User user = newUser(3, "E003", "テスト花子", false);
        when(userService.signup(org.mockito.ArgumentMatchers.any(SignupRequest.class))).thenReturn(user);
        //攻撃者が用意したセッションIDを持った状態でサインアップする想定
        MockHttpSession session = new MockHttpSession();
        String sessionIdBeforeSignup = session.getId();

        mockMvc.post()
                .uri("/api/auth/signup")
                .with(csrf())
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E003\",\"name\":\"テスト花子\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatus(201);

        assertThat(session.getId()).isNotEqualTo(sessionIdBeforeSignup);
        assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNotNull();
    }

    @Test
    void signup_returnsConflict_whenEmployeeIdDuplicate() {
        when(userService.signup(org.mockito.ArgumentMatchers.any(SignupRequest.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "職員IDは既に使用されています"));

        mockMvc.post()
                .uri("/api/auth/signup")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"name\":\"テスト太郎\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatus(409);
    }

    @Test
    void signup_returnsBadRequest_whenRequiredFieldIsBlank() {
        mockMvc.post()
                .uri("/api/auth/signup")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E003\",\"name\":\"テスト花子\",\"password\":\"\"}")
                .assertThat()
                .hasStatus(400);
    }

    //ログイン中のユーザー情報取得に関するテスト
    @Test
    void me_returnsUnauthorized_whenNotAuthenticated() {
        mockMvc.get()
                .uri("/api/auth/me")
                .assertThat()
                .hasStatus(401)
                .bodyJson()
                .extractingPath("$.message")
                .isEqualTo("認証が必要です");
    }

    @Test
    void me_returnsUser_whenAuthenticated() {
        User user = newUser(1, "E001", "テスト太郎", false);

        mockMvc.get()
                .uri("/api/auth/me")
                .with(user(new UserPrincipal(user)))
                .assertThat()
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.name")
                .isEqualTo("テスト太郎");
    }

    @Test
    void me_returnsLatestUser_whenNameWasUpdatedAfterLogin() {
        User loggedInUser = newUser(1, "E001", "変更前の名前", false);
        //ログイン後に名前が変更され、DBには最新の名前が保存されている状態
        User updatedUser = newUser(1, "E001", "変更後の名前", false);
        when(userRepository.findById(1)).thenReturn(Optional.of(updatedUser));

        mockMvc.get()
                .uri("/api/auth/me")
                .with(user(new UserPrincipal(loggedInUser)))
                .assertThat()
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.name")
                .isEqualTo("変更後の名前");
    }

    @Test
    void me_returnsUnauthorized_whenUserWasDeletedAfterLogin() {
        User loggedInUser = newUser(1, "E001", "テスト太郎", false);
        //ログイン後に管理者によって削除された状態
        User deletedUser = newUser(1, "E001", "テスト太郎", false);
        deletedUser.setDeleted(true);
        when(userRepository.findById(1)).thenReturn(Optional.of(deletedUser));

        mockMvc.get()
                .uri("/api/auth/me")
                .with(user(new UserPrincipal(loggedInUser)))
                .assertThat()
                .hasStatus(401);
    }

    //パスワード変更に関するテスト
    @Test
    void changePassword_returnsNoContent_whenValid() {
        User user = newUser(1, "E001", "テスト太郎", false);

        mockMvc.put()
                .uri("/api/auth/password")
                .with(csrf())
                .with(user(new UserPrincipal(user)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"oldPassword\",\"newPassword\":\"newPassword\"}")
                .assertThat()
                .hasStatus(204);
    }

    @Test
    void changePassword_returnsUnauthorized_whenCurrentPasswordMismatch() {
        User user = newUser(1, "E001", "テスト太郎", false);
        org.mockito.Mockito.doThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "現在のパスワードが正しくありません"))
                .when(userService)
                .changePassword(org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.any(PasswordChangeRequest.class));

        mockMvc.put()
                .uri("/api/auth/password")
                .with(csrf())
                .with(user(new UserPrincipal(user)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"wrongPassword\",\"newPassword\":\"newPassword\"}")
                .assertThat()
                .hasStatus(401);
    }

    @Test
    void changePassword_returnsBadRequest_whenRequiredFieldIsBlank() {
        User user = newUser(1, "E001", "テスト太郎", false);

        mockMvc.put()
                .uri("/api/auth/password")
                .with(csrf())
                .with(user(new UserPrincipal(user)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"oldPassword\",\"newPassword\":\"\"}")
                .assertThat()
                .hasStatus(400);
    }

    @Test
    void changePassword_returnsUnauthorized_whenNotAuthenticated() {
        mockMvc.put()
                .uri("/api/auth/password")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"oldPassword\",\"newPassword\":\"newPassword\"}")
                .assertThat()
                .hasStatus(401);
    }

    //CSRF対策に関するテスト(Cookieの発行・削除を確認するテストはAuthControllerCsrfTestに記載)
    @Test
    void login_returnsForbidden_whenCsrfTokenIsMissing() {
        mockMvc.post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatus(403)
                .bodyJson()
                .extractingPath("$.message")
                .isEqualTo("CSRFトークンが無効です");

        verifyNoInteractions(authenticationManager);
    }

    @Test
    void login_returnsForbidden_whenCsrfTokenIsInvalid() {
        mockMvc.post()
                .uri("/api/auth/login")
                .with(csrf().useInvalidToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatus(403);

        verifyNoInteractions(authenticationManager);
    }

    @Test
    void signup_returnsForbidden_whenCsrfTokenIsMissing() {
        mockMvc.post()
                .uri("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E003\",\"name\":\"テスト花子\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatus(403);

        verifyNoInteractions(userService);
    }

    @Test
    void changePassword_returnsForbidden_whenCsrfTokenIsMissingEvenIfAuthenticated() {
        User user = newUser(1, "E001", "テスト太郎", false);

        mockMvc.put()
                .uri("/api/auth/password")
                .with(user(new UserPrincipal(user)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"oldPassword\",\"newPassword\":\"newPassword\"}")
                .assertThat()
                .hasStatus(403);

        verifyNoInteractions(userService);
    }

    @Test
    void logout_returnsForbidden_whenCsrfTokenIsMissing() {
        User user = newUser(1, "E001", "テスト太郎", false);

        mockMvc.post()
                .uri("/api/auth/logout")
                .with(user(new UserPrincipal(user)))
                .assertThat()
                .hasStatus(403);
    }
}
