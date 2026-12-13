package com.communicationnotebook.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import com.communicationnotebook.backend.config.SecurityConfig;
import com.communicationnotebook.backend.entity.User;
import com.communicationnotebook.backend.repository.UserRepository;
import com.communicationnotebook.backend.security.UserPrincipal;
import com.communicationnotebook.backend.service.UserService;
import jakarta.servlet.http.Cookie;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * CSRFトークンのCookieの発行・削除を、フロントエンドと同じ手順(Cookieの値をX-XSRF-TOKENヘッダーで送り返す)で確認するテストです。
 *
 * <p>spring-security-testの{@code csrf()}は、使用したコンテキストのCsrfFilterのトークン保存先をテスト用のもの(セッション保存)に
 * 差し替えたままにするため、同じコンテキストを共有する他のテストの後では、Cookieが発行されなくなります。
 * そのため、このクラスでは{@code csrf()}を使用せず、{@link DirtiesContext}で差し替えられていないコンテキストを使用します。
 */
@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class AuthControllerCsrfTest {

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AuthenticationManager authenticationManager;

    @MockitoBean
    private UserService userService;

    private UserPrincipal loginAs(Integer id, String employeeId) {
        User user = new User();
        user.setId(id);
        user.setEmployeeId(employeeId);
        user.setName("テスト太郎");
        user.setPassword("hashed");
        user.setAdmin(false);
        user.setDeleted(false);
        when(userRepository.findById(id)).thenReturn(Optional.of(user));
        UserPrincipal principal = new UserPrincipal(user);
        when(authenticationManager.authenticate(org.mockito.ArgumentMatchers.any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return principal;
    }

    private Cookie issueCsrfTokenCookie() {
        MvcTestResult result = mockMvc.get().uri("/api/auth/csrf").exchange();
        assertThat(result).hasStatus(204);
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    @Test
    void csrf_issuesTokenCookieReadableFromJavaScript() {
        Cookie cookie = issueCsrfTokenCookie();

        assertThat(cookie.getValue()).isNotBlank();
        //フロントエンドがdocument.cookieから読み取れるよう、HttpOnlyは付かない
        assertThat(cookie.isHttpOnly()).isFalse();
    }

    @Test
    void csrf_doesNotRequireLogin() {
        //ログイン前(画面を開いた直後)でもトークンを取得できる
        mockMvc.get().uri("/api/auth/csrf").assertThat().hasStatus(204);
    }

    @Test
    void login_succeeds_whenTokenIssuedByCsrfEndpointIsSentInHeader() {
        loginAs(1, "E001");
        Cookie csrfCookie = issueCsrfTokenCookie();

        //フロントエンドと同じく、Cookieの値をX-XSRF-TOKENヘッダーに付けて送信する
        mockMvc.post()
                .uri("/api/auth/login")
                .cookie(csrfCookie)
                .header("X-XSRF-TOKEN", csrfCookie.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatusOk();
    }

    @Test
    void login_returnsForbidden_whenHeaderDoesNotMatchCookie() {
        loginAs(1, "E001");
        Cookie csrfCookie = issueCsrfTokenCookie();

        //攻撃者はCookieの値を読めないため、正しいトークンをヘッダーに付けられない
        mockMvc.post()
                .uri("/api/auth/login")
                .cookie(csrfCookie)
                .header("X-XSRF-TOKEN", "attacker-guessed-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"password123\"}")
                .assertThat()
                .hasStatus(403);
    }

    @Test
    void login_discardsCsrfToken_afterLogin() {
        loginAs(1, "E001");
        Cookie csrfCookie = issueCsrfTokenCookie();

        MvcTestResult result = mockMvc.post()
                .uri("/api/auth/login")
                .cookie(csrfCookie)
                .header("X-XSRF-TOKEN", csrfCookie.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"E001\",\"password\":\"password123\"}")
                .exchange();

        assertThat(result).hasStatusOk();
        //ログイン前のトークンをログイン後に使えないよう、Cookieが削除される
        Cookie discarded = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(discarded).isNotNull();
        assertThat(discarded.getMaxAge()).isZero();
        assertThat(discarded.getValue()).isEmpty();
    }

    @Test
    void logout_discardsCsrfToken() {
        UserPrincipal principal = loginAs(1, "E001");
        Cookie csrfCookie = issueCsrfTokenCookie();

        MvcTestResult result = mockMvc.post()
                .uri("/api/auth/logout")
                .with(user(principal))
                .cookie(csrfCookie)
                .header("X-XSRF-TOKEN", csrfCookie.getValue())
                .exchange();

        assertThat(result).hasStatus(204);
        Cookie discarded = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(discarded).isNotNull();
        assertThat(discarded.getMaxAge()).isZero();
    }
}
