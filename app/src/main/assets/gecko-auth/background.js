"use strict";

const FORUM_ORIGIN = "https://linux.do";
const isolatedAuthTabs = new Map();
const sharedAuthTabs = new Map();
const responseSyncTabs = new Set();
const authOnlyTabs = new Set();
const authRequestSessions = new Map();
let latestHeaderCfClearance = "";
let lastHeaderClearanceAt = 0;
let latestHeaderCfExpiresAtMs = 0;
let lastChallengePlatformCompletedAt = 0;
const tabTurnstileStates = new Map();
let pendingObservedTurnstile = null;
let lastReportedObservedSitekey = "";
let lastReportedObservedHostPath = "";
let lastReportedObservedAt = 0;

function isExcludedTurnstileHostPath(rawUrl) {
  try {
    const path = new URL(rawUrl).pathname.toLowerCase();
    return path === "/robots.txt" || path.startsWith("/cdn-cgi/");
  } catch (error) {
    return true;
  }
}

function extractTurnstileSitekeyFromUrl(rawUrl) {
  try {
    const url = new URL(rawUrl);
    if (url.origin !== "https://challenges.cloudflare.com") return "";
    const idx = url.pathname.indexOf("/turnstile/");
    if (idx < 0) return "";
    const after = url.pathname.slice(idx + "/turnstile/".length);
    const matches = after.split("/").filter(seg => /^0x4[0-9A-Za-z_-]{12,72}$/.test(seg));
    return matches.length === 1 ? matches[0] : "";
  } catch (error) {
    return "";
  }
}

function flushObservedTurnstile() {
  if (!cookieControlPort || !pendingObservedTurnstile) return;
  const payload = pendingObservedTurnstile;
  pendingObservedTurnstile = null;
  try {
    cookieControlPort.postMessage({ type: "turnstileSitekeyObserved", ...payload });
  } catch (error) {
    pendingObservedTurnstile = payload;
  }
}

function reportObservedTurnstileSitekey(sitekey, hostPath, pageStatus) {
  const now = Date.now();
  if (
    sitekey === lastReportedObservedSitekey &&
    hostPath === lastReportedObservedHostPath &&
    now - lastReportedObservedAt < 60_000
  ) {
    return;
  }
  lastReportedObservedSitekey = sitekey;
  lastReportedObservedHostPath = hostPath;
  lastReportedObservedAt = now;
  pendingObservedTurnstile = { sitekey, hostPath, pageStatus };
  flushObservedTurnstile();
  connectCookieControl();
}

function parseSetCookieExpiresAtMs(line) {
  const maxAgeMatch = String(line || "").match(/;\s*max-age\s*=\s*(-?\d+)/i);
  if (maxAgeMatch) {
    const sec = Number(maxAgeMatch[1]);
    if (Number.isFinite(sec)) return sec <= 0 ? -1 : Date.now() + sec * 1000;
  }
  const expiresMatch = String(line || "").match(/;\s*expires\s*=\s*([^;]+)/i);
  if (expiresMatch) {
    const parsed = Date.parse(expiresMatch[1].trim());
    if (Number.isFinite(parsed)) return parsed > 0 ? parsed : -1;
  }
  return 0;
}

function isForumUrl(value) {
  try {
    const url = new URL(value);
    return url.origin === FORUM_ORIGIN && !url.username && !url.password;
  } catch (error) { return false; }
}

function isAuthorizationRequest(details) {
  const sameOriginDocument = details.frameId === 0 && isForumUrl(details.documentUrl || details.originUrl);
  const topNavigation = details.frameId === 0 && details.type === "main_frame" &&
    (details.method === "GET" || details.method === "HEAD");
  return isForumUrl(details.url) && (sameOriginDocument || topNavigation);
}

function isAuthTransitionRequest(details) {
  const path = new URL(details.url).pathname.replace(/\.json$/, "");
  if (/^\/(?:login|logout|auth)(?:\/|$)/.test(path) ||
      /^\/u\/(?:admin-login|activate-account|email-login|password-reset)(?:\/|$)/.test(path) ||
      /^\/admin\/users\/[^/]+\/impersonate(?:\/|$)/.test(path)) return true;
  return (path === "/session" || path.startsWith("/session/")) &&
    !(["GET", "HEAD"].includes(details.method) &&
      ["/session/current", "/session/csrf", "/session/sso_provider"].includes(path));
}

function validCookieEntries(incoming) {
  if (!incoming || typeof incoming !== "object" || Array.isArray(incoming)) return [];
  return Object.entries(incoming || {}).filter(([name, value]) =>
    /^[!#$%&'*+\-.^_\x60|~0-9a-zA-Z]+$/.test(name) &&
    typeof value === "string" && value.length > 0 && !/[\x00-\x20\x7f;,]/.test(value));
}

function requestCookieEntries(headers) {
  return headers.filter(header => header.name.toLowerCase() === "cookie")
    .flatMap(header => (header.value || "").split(";")).map(entry => {
      const separator = entry.indexOf("=");
      return separator < 1 ? null : [entry.slice(0, separator).trim(), entry.slice(separator + 1).trim()];
    }).filter(Boolean);
}

function withCookieEntries(headers, cookies) {
  const result = headers.filter(header => header.name.toLowerCase() !== "cookie");
  if (cookies.length) result.push({ name: "Cookie", value: cookies.map(([name, value]) => name + "=" + value).join("; ") });
  return { requestHeaders: result };
}

function withoutAuthResponseCookies(headers) {
  const responseHeaders = [];
  for (const header of headers) {
    if (header.name.toLowerCase() !== "set-cookie") {
      responseHeaders.push(header);
      continue;
    }
    const lines = String(header.value || "").split(/\r?\n/)
      .filter(line => line.split(";", 1)[0].split("=", 1)[0].trim() !== "_t");
    for (const line of lines) responseHeaders.push({ ...header, value: line });
  }
  return { responseHeaders };
}

// 每次发送前取宿主当代 _t；隔离分区仍只对原有的主站授权请求提供登录态。
browser.webRequest.onBeforeSendHeaders.addListener(async details => {
  authRequestSessions.delete(details.requestId);
  const authorization = isolatedAuthTabs.get(details.tabId);
  const headers = details.requestHeaders || [];
  const existing = requestCookieEntries(headers);
  if (!isForumUrl(details.url) || authOnlyTabs.has(details.tabId)) return {};
  if (authorization && !isAuthorizationRequest(details)) {
    return withCookieEntries(headers, existing.filter(([name]) => name !== "_t"));
  }
  if (isAuthTransitionRequest(details)) {
    if (isAuthorizationRequest(details) && details.tabId >= 0) {
      authOnlyTabs.add(details.tabId);
      sharedAuthTabs.delete(details.tabId);
      responseSyncTabs.delete(details.tabId);
    }
    return {};
  }
  // 普通容器只刷新浏览器原本携带的 _t，不能给 credentials:omit 等匿名请求补登录态。
  if (!authorization && !existing.some(([name]) => name === "_t")) return {};
  const generation = authorization ? authorization.generation : sharedAuthTabs.get(details.tabId);
  let response;
  try {
    response = await requestNativeAuth({
      command: "readAuthCookies", generation: generation || null,
      mode: authorization ? "isolated" : "shared",
      presentTokens: existing.filter(([name]) => name === "_t").map(([, value]) => value)
    });
  } catch (error) { return { cancel: true }; }
  if (!response.value || !response.generation || authOnlyTabs.has(details.tabId) ||
      (authorization && isolatedAuthTabs.get(details.tabId) !== authorization) ||
      (!authorization && generation !== undefined && sharedAuthTabs.get(details.tabId) !== generation)) return { cancel: true };
  const token = new Map(validCookieEntries(response.cookies)).get("_t");
  if (authorization) {
    if (token) authorization.cookies.set("_t", token);
    else authorization.cookies.delete("_t");
  } else if (details.tabId >= 0 && response.bound !== false) {
    sharedAuthTabs.set(details.tabId, response.generation);
    responseSyncTabs.add(details.tabId);
  }
  const incoming = authorization ? authorization.cookies : new Map();
  const cookies = existing.filter(([name, value]) => name !== "_t" &&
    !(authorization && name === "cf_clearance" && authorization.challenged.has(value)));
  for (const [name, value] of incoming) {
    if (name === "_t") continue;
    if (name === "cf_clearance") {
      const expiresAtMs = authorization.cfClearanceExpiresAtMs;
      if (expiresAtMs > 0 && expiresAtMs <= Date.now()) continue;
      if (authorization.challenged.has(value) || cookies.some(([key]) => key === name)) continue;
    } else if (/^(cf_|__?cf)/i.test(name)) {
      continue;
    } else if (name !== "_t" && cookies.some(([key]) => key === name)) {
      continue; // 保留服务端更新的 _forum_session，避免覆盖 OAuth 状态和 CSRF 会话。
    }
    cookies.push([name, value]);
  }
  if (token) {
    cookies.push(["_t", token]);
    authRequestSessions.set(details.requestId, {
      generation: response.generation, sentToken: token,
      mode: !authorization && responseSyncTabs.has(details.tabId) ? "shared" : "oneWay"
    });
  }
  return withCookieEntries(headers, cookies);
}, { urls: [FORUM_ORIGIN + "/*"] }, ["blocking", "requestHeaders"]);

// 隔离 H5 保持单向授权；普通容器仅回传日常请求的主站 _t 轮换。
browser.webRequest.onHeadersReceived.addListener(async details => {
  if (details.type === "main_frame" && details.tabId >= 0 && isForumUrl(details.url)) {
    const status = Number(details.statusCode) || 0;
    if (status >= 300 && status < 400) {
      tabTurnstileStates.delete(details.tabId);
    } else {
      const headers = details.responseHeaders || [];
      const hasChallengeHeader = headers.some(header =>
        header.name && header.name.toLowerCase() === "cf-mitigated" && /challenge/i.test(header.value || "")
      );
      const isChallenge = hasChallengeHeader || status === 403 || status === 503;
      const confirmedNormal = !isChallenge &&
        !isolatedAuthTabs.has(details.tabId) &&
        !isExcludedTurnstileHostPath(details.url) &&
        ((status >= 200 && status < 300) || status === 404);
      tabTurnstileStates.set(details.tabId, {
        url: details.url,
        statusCode: status,
        isChallenge,
        confirmedNormal,
        preclearanceInjected: false
      });
    }
  }
  const authHeaders = [];
  if (isForumUrl(details.url)) {
    for (const header of details.responseHeaders || []) {
      if (header.name.toLowerCase() !== "set-cookie") continue;
      for (const line of String(header.value || "").split(/\r?\n/)) {
        const pair = line.split(";", 1)[0];
        const separator = pair.indexOf("=");
        if (separator < 1) continue;
        const name = pair.slice(0, separator).trim();
        const value = pair.slice(separator + 1).trim();
        if (name.toLowerCase() === "cf_clearance" && value) {
          const expiresAtMs = parseSetCookieExpiresAtMs(line);
          const isolated = isolatedAuthTabs.get(details.tabId);
          if (expiresAtMs === 0 || expiresAtMs > Date.now()) {
            if (isolated) {
              isolated.cookies.set("cf_clearance", value);
              isolated.cfClearanceExpiresAtMs = expiresAtMs;
              isolated.challenged.delete(value);
            } else {
              latestHeaderCfClearance = value;
              lastHeaderClearanceAt = Date.now();
              latestHeaderCfExpiresAtMs = expiresAtMs;
            }
          }
        }
        if (name === "_t") authHeaders.push(line);
      }
    }
  }
  const snapshot = authRequestSessions.get(details.requestId);
  authRequestSessions.delete(details.requestId);
  if (!snapshot || !authHeaders.length) return {};
  const challenged = (details.responseHeaders || []).some(header =>
    header.name.toLowerCase() === "cf-mitigated" && /challenge/i.test(header.value || ""));
  if (snapshot.mode !== "shared" || !responseSyncTabs.has(details.tabId) ||
      sharedAuthTabs.get(details.tabId) !== snapshot.generation || authOnlyTabs.has(details.tabId) ||
      isAuthTransitionRequest(details) || challenged) {
    return withoutAuthResponseCookies(details.responseHeaders || []);
  }
  try {
    const response = await requestNativeAuth({
      command: "applyAuthCookieResponse", generation: snapshot.generation, sentToken: snapshot.sentToken,
      mode: snapshot.mode, method: details.method, challenged,
      url: details.url, status: details.statusCode, headers: authHeaders
    });
    if (response.value && !authOnlyTabs.has(details.tabId) &&
        sharedAuthTabs.get(details.tabId) === snapshot.generation &&
        typeof response.cookieHeader === "string" && response.cookieHeader.startsWith("_t=")) {
      const result = withoutAuthResponseCookies(details.responseHeaders || []);
      result.responseHeaders.push({ name: "Set-Cookie", value: response.cookieHeader });
      return result;
    }
  } catch (error) {}
  // 迟到的旧响应不能再次把 Gecko 的 Cookie 库降回旧令牌，也不能清掉已轮换的新令牌。
  return withoutAuthResponseCookies(details.responseHeaders || []);
}, { urls: [FORUM_ORIGIN + "/*"] }, ["blocking", "responseHeaders"]);

const forgetAuthRequest = details => authRequestSessions.delete(details.requestId);
browser.webRequest.onCompleted.addListener(details => {
  forgetAuthRequest(details);
  if (
    isForumUrl(details.url) &&
    details.url.includes("/cdn-cgi/challenge-platform/") &&
    details.statusCode >= 200 &&
    details.statusCode < 400
  ) {
    lastChallengePlatformCompletedAt = Date.now();
  }
}, { urls: [FORUM_ORIGIN + "/*"] });
browser.webRequest.onErrorOccurred.addListener(forgetAuthRequest, { urls: [FORUM_ORIGIN + "/*"] });
browser.webRequest.onBeforeRequest.addListener(details => {
  if (details.tabId >= 0) tabTurnstileStates.delete(details.tabId);
}, { urls: ["<all_urls>"], types: ["main_frame"] });
browser.webRequest.onBeforeRequest.addListener(details => {
  if (details.tabId < 0 || isolatedAuthTabs.has(details.tabId)) return;
  const sitekey = extractTurnstileSitekeyFromUrl(details.url);
  if (!sitekey) return;
  const tabState = tabTurnstileStates.get(details.tabId);
  if (!tabState || !tabState.confirmedNormal || tabState.isChallenge || tabState.preclearanceInjected) return;
  const parentUrl = details.documentUrl || details.originUrl || "";
  if (!isForumUrl(parentUrl) || isExcludedTurnstileHostPath(parentUrl)) return;
  if (!isForumUrl(tabState.url) || isExcludedTurnstileHostPath(tabState.url)) return;
  let hostPath = "/";
  try { hostPath = new URL(tabState.url).pathname || "/"; } catch (error) { return; }
  reportObservedTurnstileSitekey(sitekey, hostPath, tabState.statusCode || 200);
}, { urls: ["https://challenges.cloudflare.com/*"], types: ["sub_frame"] });
browser.tabs.onRemoved.addListener(tabId => {
  isolatedAuthTabs.delete(tabId);
  sharedAuthTabs.delete(tabId);
  responseSyncTabs.delete(tabId);
  authOnlyTabs.delete(tabId);
  tabTurnstileStates.delete(tabId);
});

async function cookiesInStore(store) {
  const scope = { storeId: store };
  const unpartitioned = await browser.cookies.getAll({ domain: "linux.do", ...scope });
  let partitioned = [];
  try {
    // 使用完整 originAttributes 的准确分区；partitionKey:{} 会连同 H5 contextId 一起遍历。
    partitioned = await browser.cookies.getAll({
      domain: "linux.do", url: FORUM_ORIGIN + "/",
      partitionKey: { topLevelSite: FORUM_ORIGIN }, ...scope
    });
  } catch (error) {}
  const seen = new Set();
  return unpartitioned.concat(partitioned).filter(cookie => {
    if (cookie.storeId !== store || cookie.domain.replace(/^\./, "") !== "linux.do") return false;
    const key = JSON.stringify([cookie.name, cookie.value, cookie.domain, cookie.path, cookie.storeId, cookie.partitionKey || null]);
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

function removeCookie(cookie, store) {
  return browser.cookies.remove({
    url: FORUM_ORIGIN + cookie.path, name: cookie.name, storeId: store,
    ...(cookie.partitionKey ? { partitionKey: cookie.partitionKey } : {})
  });
}

let bypassProxyMode = "off";
let bypassProxyPort = 0;

function proxyOnRequestListener(details) {
  if (bypassProxyMode === "off") return undefined;
  try {
    const url = new URL(details.url);
    const isHttpProtocol = url.protocol === "https:" || url.protocol === "http:" ||
      url.protocol === "wss:" || url.protocol === "ws:";
    if (!isHttpProtocol ||
        url.hostname === "127.0.0.1" ||
        url.hostname === "localhost" ||
        url.hostname === "::1" ||
        url.hostname === "[::1]") {
      return undefined;
    }
    if (bypassProxyMode === "direct") {
      // ProxyChannelFilter 仅在返回 null 时剥离 defaultProxyInfo，返回 undefined 或 {type:"direct"} 仍会走系统代理
      return null;
    }
    if (bypassProxyMode === "http" && bypassProxyPort > 0 && url.protocol === "https:") {
      return { type: "http", host: "127.0.0.1", port: bypassProxyPort };
    }
    return undefined;
  } catch (error) {
    return undefined;
  }
}

function updateBypassProxy(modeOrPort, portArg) {
  let nextMode = "off";
  let nextPort = 0;
  if (typeof modeOrPort === "string") {
    nextPort = Number.isInteger(portArg) && portArg > 0 ? portArg : 0;
    if (modeOrPort === "direct") {
      nextMode = "direct";
      nextPort = 0;
    } else if (modeOrPort === "http" && nextPort > 0) {
      nextMode = "http";
    }
  } else {
    nextPort = Number.isInteger(modeOrPort) && modeOrPort > 0 ? modeOrPort : 0;
    nextMode = nextPort > 0 ? "http" : "off";
  }
  bypassProxyMode = nextMode;
  bypassProxyPort = nextPort;
  if (!browser.proxy || !browser.proxy.onRequest) return false;
  const registered = browser.proxy.onRequest.hasListener(proxyOnRequestListener);
  if (nextMode !== "off" && !registered) {
    browser.proxy.onRequest.addListener(proxyOnRequestListener, { urls: ["<all_urls>"] });
  } else if (nextMode === "off" && registered) {
    browser.proxy.onRequest.removeListener(proxyOnRequestListener);
  }
  return true;
}

// 背景原生端口无需打开网页，也不会用全站清理误删持久 H5 容器。
let cookieControlPort = null;
let cookieControlRetry = null;
let cookieControlAttempts = 0;
let nativeAuthRequestId = 0;
const nativeAuthRequests = new Map();

function flushNativeAuthRequests() {
  if (!cookieControlPort) return;
  for (const pending of nativeAuthRequests.values()) {
    if (pending.port) continue;
    pending.port = cookieControlPort;
    try { cookieControlPort.postMessage(pending.request); }
    catch (error) { pending.fail(error); }
  }
}

function requestNativeAuth(arguments_) {
  return new Promise((resolve, reject) => {
    const id = "auth-" + (++nativeAuthRequestId);
    const finish = (result, error) => {
      const pending = nativeAuthRequests.get(id);
      if (!pending) return;
      clearTimeout(pending.timeout);
      nativeAuthRequests.delete(id);
      if (error) reject(error); else resolve(result);
    };
    nativeAuthRequests.set(id, {
      request: { ...arguments_, id, type: "authCookieRequest" }, port: null,
      timeout: setTimeout(() => finish(null, new Error("Authentication cookie bridge timed out")), 5000),
      complete: result => finish(result, null), fail: error => finish(null, error)
    });
    flushNativeAuthRequests();
    connectCookieControl();
  });
}

function connectCookieControl() {
  if (cookieControlPort || cookieControlRetry) return;
  const retry = () => {
    if (cookieControlAttempts >= 25) return;
    const delayMs = Math.min(2000, 250 * Math.pow(2, Math.min(cookieControlAttempts, 3)));
    cookieControlAttempts++;
    cookieControlRetry = setTimeout(() => {
      cookieControlRetry = null;
      connectCookieControl();
    }, delayMs);
  };
  try {
    const port = browser.runtime.connectNative("linuxdoCookieControl");
    let retiredByHost = false;
    cookieControlPort = port;
    port.onMessage.addListener(async request => {
      if (request && request.command === "authCookieResult") {
        const pending = nativeAuthRequests.get(request.id);
        if (pending) pending.complete(request);
        return;
      }
      if (request && request.command === "disconnect") {
        retiredByHost = true;
        if (cookieControlPort === port) cookieControlPort = null;
        try { port.disconnect(); } catch (error) {}
        return;
      }
      cookieControlAttempts = 0;
      try {
        if (request.command === "clearSiteCookies") {
          latestHeaderCfClearance = "";
          lastHeaderClearanceAt = 0;
          latestHeaderCfExpiresAtMs = 0;
          lastChallengePlatformCompletedAt = 0;
          const cookies = await cookiesInStore("firefox-default");
          for (const cookie of cookies) await removeCookie(cookie, "firefox-default");
          port.postMessage({ id: request.id, value: true });
        } else if (request.command === "clearCfClearance") {
          latestHeaderCfClearance = "";
          lastHeaderClearanceAt = 0;
          latestHeaderCfExpiresAtMs = 0;
          lastChallengePlatformCompletedAt = 0;
          const store = "firefox-default";
          const cookies = await cookiesInStore(store);
          const filterSet = Array.isArray(request.onlyValues) && request.onlyValues.length > 0
            ? new Set(request.onlyValues)
            : null;
          const stripAuth = request.stripAuthCookies === true;
          for (const cookie of cookies) {
            const lowerName = cookie.name ? cookie.name.toLowerCase() : "";
            const isTargetClearance = lowerName === "cf_clearance" && (!filterSet || filterSet.has(cookie.value));
            const isTargetAuth = stripAuth && (lowerName === "_t" || lowerName === "_forum_session");
            if (isTargetClearance || isTargetAuth) {
              try { await removeCookie(cookie, store); } catch (error) {}
            }
          }
          port.postMessage({ id: request.id, value: true });
        } else if (request.command === "prepareTargetChallenge") {
          latestHeaderCfClearance = "";
          lastHeaderClearanceAt = 0;
          latestHeaderCfExpiresAtMs = 0;
          lastChallengePlatformCompletedAt = 0;
          const store = "firefox-default";
          const scope = { storeId: store };
          const cookies = await cookiesInStore(store);
          for (const cookie of cookies) {
            if (cookie.name && cookie.name.toLowerCase() === "cf_clearance") {
              try { await removeCookie(cookie, store); } catch (error) {}
            }
          }
          for (const [name, value] of validCookieEntries(request.cookies)) {
            if (/^(cf_|__?cf)/i.test(name)) continue;
            if (cookies.some(cookie => cookie.name === name && cookie.value === value)) continue;
            for (const old of cookies.filter(cookie => cookie.name === name)) {
              try { await removeCookie(old, store); } catch (error) {}
            }
            try {
              await browser.cookies.set({
                url: FORUM_ORIGIN + "/", name, value, path: "/", secure: true,
                httpOnly: name === "_t" || name === "_forum_session", ...scope
              });
            } catch (error) {}
          }
          port.postMessage({ id: request.id, value: true });
        } else if (request.command === "readCfClearances") {
          const nowMs = Date.now();
          const cookies = await cookiesInStore("firefox-default");
          const values = [];
          const clearanceExpiriesMs = {};
          for (const cookie of cookies) {
            if (!cookie.name || cookie.name.toLowerCase() !== "cf_clearance" || !cookie.value) continue;
            let expMs = 0;
            if (typeof cookie.expirationDate === "number" && Number.isFinite(cookie.expirationDate)) {
              expMs = Math.round(cookie.expirationDate * 1000);
              if (expMs > 0 && expMs <= nowMs) continue;
            }
            if (!values.includes(cookie.value)) values.push(cookie.value);
            if (expMs > nowMs) {
              clearanceExpiriesMs[cookie.value] = Math.max(clearanceExpiriesMs[cookie.value] || 0, expMs);
            }
          }
          if (latestHeaderCfClearance && (latestHeaderCfExpiresAtMs === 0 || latestHeaderCfExpiresAtMs > nowMs)) {
            if (!values.includes(latestHeaderCfClearance)) values.push(latestHeaderCfClearance);
            if (latestHeaderCfExpiresAtMs > nowMs) {
              clearanceExpiriesMs[latestHeaderCfClearance] = Math.max(
                clearanceExpiriesMs[latestHeaderCfClearance] || 0,
                latestHeaderCfExpiresAtMs
              );
            }
          }
          port.postMessage({
            id: request.id,
            value: true,
            clearances: values,
            clearanceExpiriesMs,
            challengeCompletedAt: lastChallengePlatformCompletedAt,
            headerClearanceAt: lastHeaderClearanceAt
          });
        } else if (request.command === "setBypassProxy") {
          const applied = updateBypassProxy(request.mode != null ? request.mode : request.port, request.port);
          port.postMessage({ id: request.id, value: applied });
        } else {
          throw new Error("Unsupported cookie control command");
        }
      } catch (error) {
        port.postMessage({ id: request.id, error: String(error.message || error), value: false });
      }
    });
    port.onDisconnect.addListener(() => {
      if (cookieControlPort === port) cookieControlPort = null;
      for (const pending of nativeAuthRequests.values()) {
        if (pending.port === port) pending.fail(new Error("Authentication cookie bridge disconnected"));
      }
      if (!retiredByHost) retry();
    });
    flushNativeAuthRequests();
    flushObservedTurnstile();
  } catch (error) { retry(); }
}
connectCookieControl();

browser.runtime.onMessage.addListener(async (request, sender) => {
  if (sender.id !== browser.runtime.id || new URL(sender.url).origin !== FORUM_ORIGIN) {
    throw new Error("Unsupported authentication origin");
  }
  const tabId = sender.tab && sender.tab.id;
  if (request.command === "markPreclearanceMounted") {
    if (Number.isInteger(tabId) && tabId >= 0) {
      const prev = tabTurnstileStates.get(tabId) || { url: sender.url, statusCode: 200, isChallenge: false };
      tabTurnstileStates.set(tabId, {
        ...prev,
        confirmedNormal: false,
        preclearanceInjected: true
      });
    }
    return true;
  }
  if (request.command === "reportTurnstileTabState") {
    if (Number.isInteger(tabId) && tabId >= 0 && !isolatedAuthTabs.has(tabId)) {
      const existingState = tabTurnstileStates.get(tabId);
      if (request.managedChallenge === true) {
        const prev = existingState || { url: sender.url, statusCode: 0, preclearanceInjected: false };
        tabTurnstileStates.set(tabId, {
          ...prev,
          isChallenge: true,
          confirmedNormal: false
        });
      } else if (!existingState && !isExcludedTurnstileHostPath(sender.url)) {
        tabTurnstileStates.set(tabId, {
          url: sender.url,
          statusCode: 200,
          isChallenge: false,
          confirmedNormal: true,
          preclearanceInjected: false
        });
      }
    }
    return true;
  }
  if (request.command === "prepareIsolatedInAppSession") {
    if (!Number.isInteger(tabId) || tabId < 0 || typeof request.contextId !== "string" ||
        !/^linuxdo-h5-[a-z0-9-]+-[0-9]+$/.test(request.contextId)) {
      throw new Error("Unsupported isolated authentication context");
    }
    isolatedAuthTabs.set(tabId, {
      cookies: new Map(validCookieEntries(request.cookies)),
      generation: request.generation || null,
      cfClearanceExpiresAtMs: Number(request.cfClearanceExpiresAtMs) || 0,
      challenged: new Set(Array.isArray(request.challengedClearances) ? request.challengedClearances : [])
    });
    sharedAuthTabs.delete(tabId);
    responseSyncTabs.delete(tabId);
    authOnlyTabs.delete(tabId);
    tabTurnstileStates.delete(tabId);
    return true;
  }
  if (isolatedAuthTabs.has(tabId)) throw new Error("Isolated H5 cannot read or clear main-site cookies");
  const store = sender.tab && sender.tab.cookieStoreId;
  if (!store) throw new Error("Authentication cookie store is unavailable");
  const scope = { storeId: store };
  const cookies = await cookiesInStore(store);
  const remove = cookie => removeCookie(cookie, store);
  switch (request.command) {
    case "cookies":
      return cookies;
    case "clearCf":
      latestHeaderCfClearance = "";
      lastHeaderClearanceAt = 0;
      latestHeaderCfExpiresAtMs = 0;
      lastChallengePlatformCompletedAt = 0;
      for (const cookie of cookies.filter(cookie => cookie.name === "cf_clearance")) await remove(cookie);
      return true;
    case "prepareAuth": {
      authOnlyTabs.add(tabId);
      sharedAuthTabs.delete(tabId);
      responseSyncTabs.delete(tabId);
      // 主站登录只重建默认存储内的账号会话。
      const authNames = new Set(["_t", "_forum_session", "h_captcha_temp_id"]);
      for (const cookie of cookies.filter(cookie => authNames.has(cookie.name))) await remove(cookie);
      const existing = new Set(cookies.map(cookie => cookie.name));
      for (const [name, value] of validCookieEntries(request.cookies)) {
        if (authNames.has(name) || existing.has(name) || /^(cf_|__?cf)/i.test(name)) continue;
        await browser.cookies.set({ url: FORUM_ORIGIN + "/", name, value, path: "/", secure: true, ...scope });
      }
      return true;
    }
    case "prepareInAppSession": {
      sharedAuthTabs.set(tabId, request.generation || null);
      if (Number.isInteger(tabId) && tabId >= 0) responseSyncTabs.add(tabId);
      authOnlyTabs.delete(tabId);
      const challenged = new Set(Array.isArray(request.challengedClearances) ? request.challengedClearances : []);
      const incomingEntries = validCookieEntries(request.cookies);
      const incomingCfEntry = incomingEntries.find(([name, value]) => name === "cf_clearance" && !challenged.has(value));
      const incomingCf = incomingCfEntry ? incomingCfEntry[1] : "";
      const nowSec = Date.now() / 1000;
      let hasValidCf = false;
      for (const cookie of cookies) {
        if (cookie.name === "cf_clearance") {
          const expired = typeof cookie.expirationDate === "number" && cookie.expirationDate > 0 && cookie.expirationDate <= nowSec;
          if (challenged.has(cookie.value) || expired || (incomingCf && cookie.value !== incomingCf)) {
            try { await remove(cookie); } catch (error) {}
          } else if (cookie.value) {
            hasValidCf = true;
          }
        }
      }
      for (const [name, value] of incomingEntries) {
        if (name === "cf_clearance") {
          if (!hasValidCf && !challenged.has(value)) {
            try {
              const setOptions = {
                url: FORUM_ORIGIN + "/", domain: ".linux.do", name, value,
                path: "/", secure: true, httpOnly: true, ...scope
              };
              const reqExpMs = Number(request.cfClearanceExpiresAtMs);
              if (Number.isFinite(reqExpMs) && reqExpMs > Date.now()) {
                setOptions.expirationDate = Math.max(Math.floor(Date.now() / 1000) + 1, Math.floor(reqExpMs / 1000));
              }
              await browser.cookies.set(setOptions);
              hasValidCf = true;
            } catch (error) {}
          }
          continue;
        }
        if (/^(cf_|__?cf)/i.test(name)) continue;
        if (cookies.some(cookie => cookie.name === name && cookie.value === value)) continue;
        for (const old of cookies.filter(cookie => cookie.name === name)) {
          try { await remove(old); } catch (error) {}
        }
        try {
          await browser.cookies.set({
            url: FORUM_ORIGIN + "/", name, value, path: "/", secure: true,
            httpOnly: name === "_t" || name === "_forum_session", ...scope
          });
        } catch (error) {}
      }
      return true;
    }
    default:
      throw new Error("Unknown authentication cookie command");
  }
});
