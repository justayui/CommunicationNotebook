export const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8080";

// セッション切れ(401 Unauthorized)を表すエラー
export class SessionExpiredError extends Error {
  constructor() {
    super("セッションの有効期限が切れました");
    this.name = "SessionExpiredError";
  }
}

let sessionExpiredHandler: (() => void) | null = null;

// セッション切れを検知した際に呼び出す処理を登録する(AuthContextから登録する)
export function setSessionExpiredHandler(handler: (() => void) | null) {
  sessionExpiredHandler = handler;
}

export function notifySessionExpired() {
  sessionExpiredHandler?.();
}

// CSRF対策: バックエンドがCookie(XSRF-TOKEN)に発行したトークンを、変更系リクエストのヘッダー(X-XSRF-TOKEN)に付けて送り返す
const CSRF_COOKIE_NAME = "XSRF-TOKEN";
const CSRF_HEADER_NAME = "X-XSRF-TOKEN";
// トークンが不要なメソッド(データを変更しないリクエスト)
const SAFE_METHODS = ["GET", "HEAD", "OPTIONS", "TRACE"];

function readCsrfTokenFromCookie(): string | null {
  const prefix = `${CSRF_COOKIE_NAME}=`;
  const cookie = document.cookie.split("; ").find((c) => c.startsWith(prefix));
  return cookie ? decodeURIComponent(cookie.slice(prefix.length)) : null;
}

// 同時に複数の変更系リクエストが発生しても、トークンの発行依頼は1回にまとめる
// (別々に発行されると、Cookieが後から届いたトークンで上書きされ、ヘッダーと食い違うため)
let csrfTokenRequest: Promise<void> | null = null;

// Cookieにトークンがない場合(初回・ログイン後・ログアウト後は削除されている)は、発行APIを呼んでから読み取る
async function getCsrfToken(): Promise<string | null> {
  const token = readCsrfTokenFromCookie();
  if (token) {
    return token;
  }
  csrfTokenRequest ??= fetch(`${API_BASE_URL}/api/auth/csrf`, { credentials: "include" })
    .then(() => undefined)
    .finally(() => {
      csrfTokenRequest = null;
    });
  await csrfTokenRequest;
  return readCsrfTokenFromCookie();
}

// Cookie(セッション)を送信し、変更系リクエストにはCSRFトークンを付けるfetch
export async function fetchWithCsrf(path: string, init: RequestInit = {}): Promise<Response> {
  const method = (init.method ?? "GET").toUpperCase();
  const headers = new Headers(init.headers);
  if (!SAFE_METHODS.includes(method)) {
    const token = await getCsrfToken();
    if (token) {
      headers.set(CSRF_HEADER_NAME, token);
    }
  }
  return fetch(`${API_BASE_URL}${path}`, { ...init, headers, credentials: "include" });
}

// ログイン中の画面から呼び出すAPI用のfetch。401が返った場合はセッション切れとして通知し、SessionExpiredErrorを投げる
export async function apiFetch(path: string, init: RequestInit = {}): Promise<Response> {
  const res = await fetchWithCsrf(path, init);
  if (res.status === 401) {
    notifySessionExpired();
    throw new SessionExpiredError();
  }
  return res;
}
