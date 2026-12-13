package com.communicationnotebook.backend.config;

import com.communicationnotebook.backend.repository.UserRepository;
import com.communicationnotebook.backend.security.CurrentUserRefreshFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;

/**
 * Security関連の設定クラスです。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * パスワードをハッシュ化するためのエンコーダーをBeanとして登録します。
     *
     * @return パスワードをハッシュ化するエンコーダー
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 認証用のコンポーネント（AuthenticationManager）をBeanとして登録します。
     *
     * @param config 認証に使用する設定情報
     * @return 認証を実行するコンポーネント（AuthenticationManager）
     * @throws Exception 処理に失敗した場合
     */
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    /**
     * 認証情報をHttpSessionに保存・管理するためのリポジトリをBeanとして登録します。
     *
     * @return 認証情報を保存・管理するリポジトリ
     */
    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /**
     * CSRFトークンをCookie(XSRF-TOKEN)に保存するためのリポジトリをBeanとして登録します。
     * フロントエンドがCookieからトークンを読み取ってヘッダー(X-XSRF-TOKEN)に付けられるよう、HttpOnlyは付けません。
     *
     * @return CSRFトークンを保存・管理するリポジトリ
     */
    @Bean
    public CsrfTokenRepository csrfTokenRepository() {
        return CookieCsrfTokenRepository.withHttpOnlyFalse();
    }

    /**
     * ログイン時に実行するセッション関連の処理をBeanとして登録します。
     * 以下の処理を順番に実行します。
     * <ol>
     *   <li>セッションIDを変更する(セッション固定攻撃の対策)</li>
     *   <li>CSRFトークンを破棄する(ログイン前のトークンをログイン後に使えないようにする)。
     *       新しいトークンは、次にトークンを要求されたとき(GET /api/auth/csrf など)に発行されます。</li>
     * </ol>
     * 標準のログインフィルターを使用せずAuthController内でログインするため、自前で呼び出す必要があります。
     *
     * @param csrfTokenRepository CSRFトークン保存・管理用のリポジトリ
     * @return ログイン時にセッションIDの変更とCSRFトークンの破棄を行う処理
     */
    @Bean
    public SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrfTokenRepository) {
        return new CompositeSessionAuthenticationStrategy(List.of(
                new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrfTokenRepository)));
    }

    /**
     * Webセキュリティのアクセス制御ルールを装備したオブジェクトをBeanとして登録します。
     *
     * @param http HTTPセキュリティ設定用のオブジェクト
     * @param securityContextRepository 認証情報保存・管理用のリポジトリ
     * @param csrfTokenRepository CSRFトークン保存・管理用のリポジトリ
     * @param userRepository ログイン中のユーザー情報を最新化するために使用するリポジトリ
     * @return セキュリティ設定をすべて装備したオブジェクト
     * @throws Exception セキュリティ設定時にエラーが発生した場合
     */
    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            SecurityContextRepository securityContextRepository,
            CsrfTokenRepository csrfTokenRepository,
            UserRepository userRepository)
            throws Exception {
        //１．基本的なセキュリティ機能の設定
        //CSRF対策をSPA向けの設定で有効化(CookieのトークンをX-XSRF-TOKENヘッダーで送り返す方式)
        //ログイン時のトークン再発行でも同じリポジトリを使うため、Bean登録したリポジトリに差し替える
        http.csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokenRepository))
                //CORSをデフォルト設定で有効化
                .cors(Customizer.withDefaults())

                //２．認証情報の保持・管理の設定
                //認証情報保存用のリポジトリをセット
                .securityContext(sc -> sc.securityContextRepository(securityContextRepository))
                //必要な場合のみセッションを作成する設定
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                //セッションから復元したユーザー情報をDBの最新の状態に更新（削除済みの場合は未認証として扱う）
                .addFilterAfter(
                        new CurrentUserRefreshFilter(userRepository, securityContextRepository),
                        SecurityContextHolderFilter.class)

                //３．URL毎のアクセス権限の設定
                .authorizeHttpRequests(auth -> auth
                        //ログイン・サインアップ・CSRFトークン発行APIはログインなしで誰でもアクセス可
                        .requestMatchers("/api/auth/login", "/api/auth/signup", "/api/auth/csrf")
                        .permitAll()
                        //ヘルスチェックは誰でもアクセス可
                        .requestMatchers("/actuator/health")
                        .permitAll()
                        //エラーページは誰でもアクセス可
                        .requestMatchers("/error")
                        .permitAll()
                        //Swagger(API仕様書)の確認画面は誰でもアクセス可
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                        .permitAll()
                        //上記以外の全てのリクエストはログイン認証が必要
                        .anyRequest()
                        .authenticated())
                //４．使用しないSpringSecurityの標準認証機能のオフ
                //画面付きの標準ログインフォームを無効化
                .formLogin(AbstractHttpConfigurer::disable)
                //ブラウザ標準のポップアップ認証の無効化
                .httpBasic(AbstractHttpConfigurer::disable)

                //５．ログアウト処理の設定
                .logout(logout -> logout
                        //ログアウトを実行するURLを指定
                        .logoutUrl("/api/auth/logout")
                        //ログアウト時にセッションを無効化
                        .invalidateHttpSession(true)
                        //ログアウト時にセッション用のクッキーを削除
                        .deleteCookies("JSESSIONID")
                        //ログアウト成功時は204 No Contentを返す（レスポンスボディ無し）
                        .logoutSuccessHandler(
                                (req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT)))

                //６．未ログイン時のエラーハンドリング設定
                //未認証状態でアクセス拒否された場合、401 Unauthorizedを返す
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint((req, res, ex) ->
                                writeErrorResponse(req, res, HttpStatus.UNAUTHORIZED, "認証が必要です"))
                        //CSRFトークンがない・不正な場合などにアクセス拒否された場合、403 Forbiddenを返す
                        .accessDeniedHandler((req, res, ex) -> writeErrorResponse(
                                req,
                                res,
                                HttpStatus.FORBIDDEN,
                                ex instanceof CsrfException ? "CSRFトークンが無効です" : "アクセスが拒否されました")));
        return http.build();
    }

    /**
     * エラー用のJSON(ErrorResponseと同じ形式)をレスポンスに書き出します。
     *
     * @param req リクエスト
     * @param res レスポンス
     * @param status 返却するHTTPステータス
     * @param message エラーメッセージ
     * @throws IOException レスポンスの書き出しに失敗した場合
     */
    private static void writeErrorResponse(
            HttpServletRequest req, HttpServletResponse res, HttpStatus status, String message) throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        //エラーメッセージ内のパス（URL）に含まれる特殊文字をエスケープ処理
        String path = req.getRequestURI().replace("\\", "\\\\").replace("\"", "\\\"");
        //エラー用JSONメッセージを作成
        String body =
                """
                {"timestamp":"%s","status":%d,"error":"%s","message":"%s","path":"%s"}"""
                        .formatted(Instant.now(), status.value(), status.getReasonPhrase(), message, path);
        //JSONを出力
        res.getWriter().write(body);
    }
}
