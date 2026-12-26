"use strict";

(() => {
  const isMainForumOrigin = location.origin === "https://linux.do";
  const isWebmailOrigin = location.origin === "https://webmail.linux.do" || location.origin === "https://mail.linux.do";
  if (window.top !== window || (!isMainForumOrigin && !location.hostname.endsWith(".linux.do"))) return;
  // 初始化纯文本不参与展示；只遮盖 pre，真实的安全验证表单仍可见。
  if (isMainForumOrigin && location.pathname === "/robots.txt") {
    const hideBootstrapText = () => {
      if (!document.documentElement) return false;
      if (!document.getElementById("linuxdo-bootstrap-cover")) {
        const style = document.createElement("style");
        style.id = "linuxdo-bootstrap-cover";
        style.textContent = "body > pre { visibility: hidden !important; }";
        document.documentElement.append(style);
      }
      return true;
    };
    if (!hideBootstrapText()) {
      const observer = new MutationObserver(() => {
        if (hideBootstrapText()) observer.disconnect();
      });
      observer.observe(document, { childList: true, subtree: true });
    }
  }
  // 挑战页禁止长按/点击误触发文本选词气泡（「复制 / 全选」），避免遮挡 Turnstile 点击区域。
  if (isMainForumOrigin && location.pathname === "/challenge") {
    const applyChallengeTouchStyle = () => {
      if (!document.documentElement) return false;
      if (!document.getElementById("linuxdo-challenge-ux")) {
        const style = document.createElement("style");
        style.id = "linuxdo-challenge-ux";
        style.textContent = "html,body{user-select:none!important;-webkit-user-select:none!important;-moz-user-select:none!important;-webkit-touch-callout:none!important}";
        document.documentElement.append(style);
      }
      return true;
    };
    if (!applyChallengeTouchStyle()) {
      const observer = new MutationObserver(() => {
        if (applyChallengeTouchStyle()) observer.disconnect();
      });
      observer.observe(document, { childList: true, subtree: true });
    }
  }
  const port = browser.runtime.connectNative("linuxdoAuth");
  const page = window.wrappedJSObject;
  let preclearanceLoading = false;
  let preclearanceWidgetId = null;
  let lastTurnstileInteractiveEvent = "";
  const callbackNames = [
    "onHcaptchaPass", "onAuthResult", "onAuthAborted", "onDiagnostic",
    "onChallengeOriginReached", "onChallengeNavigating", "onTurnstileProbe",
    "onPreclearanceEvent", "onTurnstileChallengeSignal"
  ];

  // 在 document_start 最早期抢先监听 Cloudflare Turnstile iframe postMessage，精准区分静默算力等待与真实需点选交互。
  if (isMainForumOrigin) {
    window.addEventListener("message", event => {
      try {
        if (!event || event.origin !== "https://challenges.cloudflare.com") return;
        let data = event.data;
        if (typeof data === "string") {
          if (!data.startsWith("{") || data.length > 4096) return;
          data = JSON.parse(data);
        }
        if (!data || typeof data !== "object") return;
        const evName = typeof data.event === "string" ? data.event : "";
        const source = typeof data.source === "string" ? data.source : "";
        const widgetId = data.widgetId == null ? "" : String(data.widgetId);
        if (!evName || (source !== "cloudflare-challenge" && !widgetId)) return;
        // 排除自身注入的 Preclearance 辅助 widget，它由 before-interactive-callback 独立汇报。
        if (preclearanceWidgetId !== null && widgetId && String(preclearanceWidgetId) === widgetId) return;
        if (evName !== "interactiveBegin" && evName !== "interactiveTimeout") return;
        const sigKey = `${widgetId}:${evName}`;
        if (sigKey === lastTurnstileInteractiveEvent) return;
        lastTurnstileInteractiveEvent = sigKey;
        port.postMessage({
          type: "callback",
          name: "onTurnstileChallengeSignal",
          payload: JSON.stringify({ event: evName, widgetId })
        });
      } catch (_) {}
    }, true);
  }

  function installPageBridge() {
    if (!isMainForumOrigin) return;
    const callbacks = {};
    for (const name of callbackNames) {
      callbacks[name] = payload => port.postMessage({ type: "callback", name, payload: String(payload || "") });
    }
    Object.defineProperty(page, "__ldb", {
      value: cloneInto(callbacks, page, { cloneFunctions: true }),
      configurable: true
    });
  }

  // 在扩展隔离环境里读 DOM，不受页面 CSP 对 eval 的限制；标记词由 Native 传入，与 WebView 探测脚本同源。
  function matchMarkers(groups) {
    let html = "";
    try { html = ((document.documentElement && document.documentElement.innerHTML) || "") + " " + (document.title || ""); } catch (e) {}
    html = html.toLowerCase();
    const result = {};
    for (const [name, words] of Object.entries(groups || {})) {
      result[name] = (words || []).some(word => html.indexOf(String(word).toLowerCase()) !== -1);
    }
    result.__preclearanceMounted = Boolean(document.getElementById("__linuxdo_preclearance"));
    return result;
  }

  let inAppObserver;
  let miniAppDomObserver;
  let lastInAppState = "";
  let miniAppLoader;
  let miniAppAncestors = [];
  let miniAppInnerAncestors = [];
  let observationStartedAt = 0;
  const inAppDocumentId = `${Date.now()}-${Math.random()}`;
  const sizedFrames = new WeakSet();
  const observedHostDocs = new WeakSet();

  function matchMiniAppRoute(pathname = location.pathname) {
    const match = (pathname || "").match(
      /^\/(apps(?:-sandbox)?)\/([a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})(?:\/|$)/i
    ) || (pathname || "").match(/^\/(apps-sandbox)\/([^/?#]+)(?:\/|$)/i);
    return match ? { prefix: match[1].toLowerCase(), appId: match[2] } : null;
  }

  function setImportantStyles(element, styles) {
    if (!element || !element.style) return;
    for (const [property, value] of Object.entries(styles)) {
      if (element.style.getPropertyValue(property) !== value ||
          element.style.getPropertyPriority(property) !== "important") {
        element.style.setProperty(property, value, "important");
      }
    }
  }

  function sizeFrameHost(frame) {
    try {
      const doc = frame.contentDocument;
      if (!doc || doc.location.origin !== location.origin || !/^\/mini-app-api\/.*frame-host/i.test(doc.location.pathname)) return;
      // 仅排版同源宿主桥文档，沙箱微应用自身保持独立文档与权限隔离。
      if (doc.documentElement && !doc.getElementById("linuxdo-frame-host-presentation")) {
        const style = doc.createElement("style");
        style.id = "linuxdo-frame-host-presentation";
        style.textContent = `
          html,body{width:100%!important;height:100%!important;min-height:0!important;max-height:100%!important;margin:0!important;padding:0!important;overflow:hidden!important;display:flex!important;flex-direction:column!important;box-sizing:border-box!important}
          body>:not(script):not(style),iframe{flex:1 1 0%!important;width:100%!important;height:100%!important;min-height:0!important;max-height:100%!important;margin:0!important;padding:0!important;border:0!important;display:block!important;box-sizing:border-box!important}
        `;
        (doc.head || doc.documentElement).append(style);
      }
      const applyInline = () => {
        const containerStyles = {
          width: "100%", height: "100%", "min-height": "0", "max-height": "100%",
          margin: "0", padding: "0", overflow: "hidden",
          display: "flex", "flex-direction": "column", "box-sizing": "border-box"
        };
        setImportantStyles(doc.documentElement, containerStyles);
        setImportantStyles(doc.body, containerStyles);
        for (const iframe of doc.querySelectorAll("iframe")) {
          if (iframe.getAttribute("scrolling") === "no") iframe.removeAttribute("scrolling");
          for (let parent = iframe.parentElement; parent && parent !== doc.body && parent !== doc.documentElement; parent = parent.parentElement) {
            setImportantStyles(parent, {
              flex: "1 1 0%", width: "100%", height: "100%", "min-height": "0", "max-height": "100%",
              margin: "0", padding: "0", border: "0", display: "flex", "flex-direction": "column", "box-sizing": "border-box"
            });
          }
          setImportantStyles(iframe, {
            flex: "1 1 0%", width: "100%", height: "100%", "min-height": "0", "max-height": "100%",
            margin: "0", padding: "0", border: "0", display: "block", "box-sizing": "border-box"
          });
        }
      };
      applyInline();
      if (doc.documentElement && !observedHostDocs.has(doc)) {
        observedHostDocs.add(doc);
        const hostObserver = new MutationObserver(() => {
          if (doc.documentElement && !doc.getElementById("linuxdo-frame-host-presentation")) {
            sizeFrameHost(frame);
            return;
          }
          applyInline();
        });
        hostObserver.observe(doc.documentElement, {
          childList: true, subtree: true,
          attributes: true, attributeFilter: ["style", "class", "height", "scrolling"]
        });
      }
    } catch (_) {}
  }

  function syncMiniAppFrames(root) {
    const frameSelector = '.mini-app-frame-host, iframe[src*="/mini-app-api/"]';
    const frames = new Set();
    if (root?.matches?.(frameSelector)) frames.add(root);
    for (const frame of root?.querySelectorAll?.(frameSelector) || []) frames.add(frame);
    for (const frame of document.querySelectorAll(frameSelector)) frames.add(frame);
    const keepInner = new Set();
    for (const frame of frames) {
      if (root && root !== frame && root.contains(frame)) {
        for (let element = frame.parentElement; element && element !== root && element !== document.documentElement; element = element.parentElement) {
          keepInner.add(element);
          if (!element.classList.contains("linuxdo-mini-app-inner-path")) element.classList.add("linuxdo-mini-app-inner-path");
          if (!miniAppInnerAncestors.includes(element)) miniAppInnerAncestors.push(element);
        }
      }
      sizeFrameHost(frame);
      if (!sizedFrames.has(frame)) {
        sizedFrames.add(frame);
        frame.addEventListener("load", () => sizeFrameHost(frame));
      }
    }
    miniAppInnerAncestors = miniAppInnerAncestors.filter(element => {
      if (keepInner.has(element)) return true;
      element.classList.remove("linuxdo-mini-app-inner-path");
      return false;
    });
  }

  function ensureMiniAppDomObserver() {
    if (miniAppDomObserver || !document.documentElement) return;
    miniAppDomObserver = new MutationObserver(() => {
      if (!document.documentElement?.hasAttribute("data-linuxdo-mini-app")) return;
      if (miniAppLoader && miniAppLoader.isConnected) {
        syncMiniAppFrames(miniAppLoader);
      } else if (matchMiniAppRoute(location.pathname)) {
        inAppState();
      }
    });
    miniAppDomObserver.observe(document.documentElement, {
      childList: true, subtree: true,
      attributes: true, attributeFilter: ["src", "class"]
    });
  }

  function presentMiniApp(loader) {
    if (!document.getElementById("linuxdo-mini-app-presentation")) {
      const style = document.createElement("style");
      style.id = "linuxdo-mini-app-presentation";
      style.textContent = `
        html[data-linuxdo-mini-app],html[data-linuxdo-mini-app] body{width:100%!important;height:100%!important;min-height:0!important;max-height:100%!important;margin:0!important;padding:0!important;overflow:hidden!important;box-sizing:border-box!important}
        html[data-linuxdo-mini-app] .linuxdo-mini-app-path{display:block!important;position:static!important;transform:none!important;contain:none!important;width:100%!important;height:100%!important;min-height:0!important;max-width:none!important;max-height:100%!important;margin:0!important;padding:0!important;border:0!important;box-sizing:border-box!important}
        html[data-linuxdo-mini-app] .linuxdo-mini-app-path>:not(.linuxdo-mini-app-path):not(.linuxdo-mini-app-root):not(.mini-app-loader):not(dialog):not([role="dialog"]):not(.modal-container):not(.d-modal){display:none!important}
        html[data-linuxdo-mini-app] .linuxdo-mini-app-root,html[data-linuxdo-mini-app] .mini-app-loader{position:fixed!important;inset:0!important;display:flex!important;flex-direction:column!important;width:100%!important;height:100%!important;min-height:0!important;max-width:none!important;max-height:100%!important;margin:0!important;padding:0!important;border:0!important;border-radius:0!important;box-sizing:border-box!important;overflow:hidden!important}
        html[data-linuxdo-mini-app] .linuxdo-mini-app-inner-path,html[data-linuxdo-mini-app] .mini-app-loader__viewport,html[data-linuxdo-mini-app] .mini-app-loader__frame{flex:1 1 0%!important;display:flex!important;flex-direction:column!important;width:100%!important;height:100%!important;min-height:0!important;max-width:none!important;max-height:100%!important;margin:0!important;padding:0!important;border:0!important;border-radius:0!important;box-sizing:border-box!important}
        html[data-linuxdo-mini-app] .mini-app-frame-host,html[data-linuxdo-mini-app] iframe[src*="/mini-app-api/"]{flex:1 1 0%!important;display:block!important;width:100%!important;height:100%!important;min-height:0!important;max-width:none!important;max-height:100%!important;margin:0!important;padding:0!important;border:0!important;border-radius:0!important;box-sizing:border-box!important}
      `;
      document.documentElement.append(style);
    }
    if (miniAppLoader !== loader) {
      miniAppLoader?.classList?.remove("linuxdo-mini-app-root");
      for (const element of miniAppAncestors) element.classList.remove("linuxdo-mini-app-path");
      for (const element of miniAppInnerAncestors) element.classList.remove("linuxdo-mini-app-inner-path");
      miniAppAncestors = [];
      miniAppInnerAncestors = [];
      miniAppLoader = loader;
    }
    if (!loader.classList.contains("linuxdo-mini-app-root")) loader.classList.add("linuxdo-mini-app-root");
    for (let element = loader.parentElement; element && element !== document.documentElement; element = element.parentElement) {
      if (!element.classList.contains("linuxdo-mini-app-path")) element.classList.add("linuxdo-mini-app-path");
      if (!miniAppAncestors.includes(element)) miniAppAncestors.push(element);
    }
    if (!document.documentElement.hasAttribute("data-linuxdo-mini-app")) {
      document.documentElement.setAttribute("data-linuxdo-mini-app", "");
    }
    syncMiniAppFrames(loader);
    ensureMiniAppDomObserver();
  }

  const observedWebmailDocs = new WeakSet();
  let suppressWebmailCapture = false;
  let lastTypedWebmailCreds = { address: "", password: "" };

  function isDedicatedWebmailLoginRoute(loc = location) {
    const pathname = (loc && loc.pathname) || "";
    const search = (loc && loc.search) || "";
    const hash = (loc && loc.hash) || "";
    return /^\/(?:sso\/login|admin\/ui\/login|login)(?:\/|$)/i.test(pathname) ||
      /[?&](?:_task|action)=login\b/i.test(search) ||
      /^#\/?login\b/i.test(hash);
  }

  function isWebmailLoginPath(pathname = location.pathname, search = location.search, hash = location.hash) {
    return isDedicatedWebmailLoginRoute({ pathname, search, hash }) ||
      /^\/(?:$|webmail(?:\/|$)|roundcube(?:\/|$)|snappymail(?:\/|$)|mail(?:\/|$))/i.test(pathname || "");
  }

  function isWebmailLogoutUrl(urlStr = location.href) {
    return /[?&](?:_task|action)=logout\b|\/(?:sso\/)?logout\b/i.test(urlStr || "");
  }

  function isWebmailLogoutTarget(target) {
    const el = target?.closest?.('a, button, input[type="button"], input[type="submit"], [role="button"], [role="menuitem"]');
    if (!el) return false;
    const attrSig = [
      el.getAttribute?.("href"),
      el.getAttribute?.("data-command"),
      el.getAttribute?.("onclick"),
      el.id,
      el.name,
      el.className,
      el.getAttribute?.("aria-label"),
      el.getAttribute?.("title"),
    ].filter(Boolean).join(" ");
    if (/\blogout\b|\bsign[-_ ]?out\b|退出登录|注销登录/i.test(attrSig)) return true;
    const label = ((el.value || el.textContent || "") + "").replace(/\s+/g, " ").trim();
    return label.length > 0 && label.length <= 20 &&
      /^(?:log\s*out|sign\s*out|退出登录|退出邮箱|退出|注销登录|注销)$/i.test(label);
  }

  function isHiddenElement(el) {
    const win = el?.ownerDocument?.defaultView || window;
    for (let cur = el; cur && cur.nodeType === 1; cur = cur.parentElement) {
      if (cur.hidden || cur.getAttribute?.("aria-hidden") === "true") return true;
      if (cur.tagName === "DIALOG" && !cur.open) return true;
      const styleAttr = cur.getAttribute?.("style") || "";
      if (/display\s*:\s*none/i.test(styleAttr) || /visibility\s*:\s*hidden/i.test(styleAttr)) return true;
      try {
        const cs = win.getComputedStyle(cur);
        if (cs && (cs.display === "none" || cs.visibility === "hidden")) return true;
      } catch (_) {}
    }
    return false;
  }

  function isFatalWebmailError(root = document) {
    const selectors = '.alert-danger, .alert-warning, .alert-error, .toast-error, .invalid-feedback, .has-error, .error-message, [role="alert"].alert, #message div.error, #message div.warning';
    for (const el of root.querySelectorAll(selectors)) {
      if (isHiddenElement(el)) continue;
      const text = (el.textContent || "").trim();
      if (!text) continue;
      const isExpiredNotice = /(?:session|cookie).*(?:expired|invalid|timeout)|会话.*(?:失效|过期)|登录.*(?:失效|过期)|请(?:先|重新)?登录/i.test(text);
      const hasAuthFailure = /password|密码|账号|凭据|认证失败|login failed|authentication failed|incorrect|invalid\s+(?:user|login|address|credentials)/i.test(text);
      if (isExpiredNotice && !hasAuthFailure) continue;
      return true;
    }
    return false;
  }

  function findWebmailLoginElementsInDoc(doc = document) {
    if (!doc) return null;
    const loc = doc.location || location;
    const loginPath = isWebmailLoginPath(loc.pathname, loc.search, loc.hash);
    const dedicatedLogin = isDedicatedWebmailLoginRoute(loc);
    const allPass = Array.from(doc.querySelectorAll('input[type="password"]:not([disabled]):not([readonly])'));
    const visiblePass = allPass.filter(el => !isHiddenElement(el));
    const passCandidates = visiblePass.length ? visiblePass : (dedicatedLogin && allPass.length === 1 ? allPass : []);
    // 严格要求单密码框，排除邮箱后台修改密码页（含原密码/新密码/确认密码多个密码框或命名特征）
    if (passCandidates.length !== 1) return null;
    const passInput = passCandidates[0];
    const passSig = `${passInput.name || ""} ${passInput.id || ""} ${passInput.getAttribute?.("autocomplete") || ""}`;
    if (/new[-_]?pass|confirm|repeat|old[-_]?pass|current[-_]?pass/i.test(passSig)) return null;
    const realForm = passInput.closest("form");
    if (realForm) {
      const formPasses = Array.from(realForm.querySelectorAll('input[type="password"]:not([disabled]):not([readonly])'))
        .filter(el => visiblePass.length ? !isHiddenElement(el) : true);
      if (formPasses.length !== 1) return null;
    }
    const scopeRoot = realForm ||
      passInput.closest('[role="form"], .login, .login-form, #login-form, .boxcontent, .b-login-content, main') ||
      doc;
    const textInputs = Array.from(scopeRoot.querySelectorAll('input[type="email"], input[type="text"], input:not([type])'))
      .filter(el => !el.disabled && !el.readOnly && !isHiddenElement(el) && el.getAttribute?.("role") !== "searchbox");
    const isExplicitUserField = el => {
      const type = (el.getAttribute?.("type") || "").toLowerCase();
      const ac = (el.getAttribute?.("autocomplete") || "").toLowerCase();
      const sig = `${el.name || ""} ${el.id || ""} ${el.placeholder || ""}`;
      return type === "email" ||
        /\b(?:username|email)\b/i.test(ac) ||
        /^(?:_?user(?:name)?|address|e?-?mail|login|account|rcmloginuser|rl-loginemail)$/i.test(el.name || "") ||
        /^(?:_?user(?:name)?|address|e?-?mail|login|account|rcmloginuser|rl-loginemail)$/i.test(el.id || "") ||
        /(?:user|mail|login|account|address)/i.test(sig);
    };
    let userInput = textInputs.find(isExplicitUserField) || null;
    if (!userInput) {
      const fallbackUsers = textInputs.filter(el => {
        const sig = `${el.name || ""} ${el.id || ""} ${el.placeholder || ""}`;
        return !/captcha|otp|totp|2fa|token|code|search|query|验证/i.test(sig);
      });
      if (fallbackUsers.length === 1) userInput = fallbackUsers[0];
    }
    if (!userInput) return null;
    const btnCandidates = Array.from(
      scopeRoot.querySelectorAll('input[type="submit"], button[type="submit"], button:not([type]), button[type="button"], a[role="button"], [role="button"]')
    ).filter(el => !el.disabled && !isHiddenElement(el));
    const btnSig = el => `${el.name || ""} ${el.id || ""} ${el.className || ""} ${el.value || ""} ${el.textContent || ""}`;
    const isExcludedBtn = el => /\badmin\b|管理后台|forgot|reset|找回|忘记|cancel|取消|register|sign\s*up|注册|toggle|show\s*pass|显示密码/i.test(btnSig(el));
    const visibleBtns = btnCandidates.filter(el => !isExcludedBtn(el));
    const webmailBtn = visibleBtns.find(el => {
      const sig = btnSig(el);
      return el.name === "submitWebmail" || el.id === "submitWebmail" ||
        el.id === "rcmloginsubmit" || el.classList?.contains?.("buttonLogin") || /webmail/i.test(sig);
    });
    const textLoginBtn = visibleBtns.find(el => /\blog\s*in\b|\bsign\s*in\b|登录|登入/i.test(btnSig(el)));
    const submitTypeBtn = visibleBtns.find(el => (el.getAttribute?.("type") || "").toLowerCase() === "submit");
    const fallbackBtn = loginPath
      ? (visibleBtns.find(el => (el.getAttribute?.("type") || "").toLowerCase() !== "button") || visibleBtns[0] || null)
      : null;
    const submitBtn = webmailBtn || textLoginBtn || submitTypeBtn || fallbackBtn || null;
    if (!submitBtn && !realForm && !loginPath) return null;
    const hasError = isFatalWebmailError(doc) || (doc !== document && isFatalWebmailError(document));
    return { doc, realForm, form: realForm || scopeRoot, userInput, passInput, submitBtn, hasError };
  }

  function findWebmailLoginElements() {
    if (!isWebmailOrigin) return null;
    const direct = findWebmailLoginElementsInDoc(document);
    if (direct) return direct;
    for (const frame of document.querySelectorAll("iframe")) {
      try {
        const doc = frame.contentDocument;
        if (doc && doc.location && doc.location.origin === location.origin) {
          const nested = findWebmailLoginElementsInDoc(doc);
          if (nested) return nested;
        }
      } catch (_) {}
    }
    return null;
  }

  function fillInputValue(input, value) {
    if (!input || typeof value !== "string") return;
    try { input.focus?.(); } catch (_) {}
    try {
      const targetWin = input.ownerDocument?.defaultView?.wrappedJSObject || page;
      const targetInput = input.wrappedJSObject || input;
      const targetSetter = targetWin?.HTMLInputElement &&
        Object.getOwnPropertyDescriptor(targetWin.HTMLInputElement.prototype, "value")?.set;
      if (targetSetter) targetSetter.call(targetInput, value);
    } catch (_) {}
    if (input.value !== value) {
      try {
        const localSetter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")?.set;
        if (localSetter) localSetter.call(input, value);
      } catch (_) {}
    }
    if (input.value !== value) {
      try { input.value = value; } catch (_) {}
    }
    try {
      input.dispatchEvent(new Event("input", { bubbles: true, composed: true }));
      input.dispatchEvent(new Event("change", { bubbles: true, composed: true }));
    } catch (_) {}
  }

  function installWebmailCaptureInDoc(doc = document) {
    if (!isWebmailOrigin || !doc || observedWebmailDocs.has(doc)) return;
    observedWebmailDocs.add(doc);
    const snapshotInputs = () => {
      if (suppressWebmailCapture) return;
      const els = findWebmailLoginElementsInDoc(doc);
      if (!els) return;
      const address = (els.userInput.value || "").trim();
      const password = els.passInput.value || "";
      if (address || password) {
        lastTypedWebmailCreds = {
          address: address || lastTypedWebmailCreds.address,
          password: password || lastTypedWebmailCreds.password
        };
      }
    };
    const reportIfValid = () => {
      if (suppressWebmailCapture) return;
      const els = findWebmailLoginElementsInDoc(doc);
      if (!els) return;
      const address = ((els.userInput.value || "").trim()) || lastTypedWebmailCreds.address;
      const password = (els.passInput.value || "") || lastTypedWebmailCreds.password;
      if (address && password) {
        port.postMessage({
          type: "callback",
          name: "onWebmailCredentials",
          payload: JSON.stringify({ address, password })
        });
      }
    };
    doc.addEventListener("input", snapshotInputs, true);
    doc.addEventListener("change", snapshotInputs, true);
    doc.addEventListener("submit", reportIfValid, true);
    doc.addEventListener("click", event => {
      if (isWebmailLogoutTarget(event.target)) {
        if (!isDedicatedWebmailLoginRoute(doc.location || location)) {
          port.postMessage({ type: "callback", name: "onWebmailLogout", payload: "" });
        }
        return;
      }
      const target = event.target?.closest?.(
        'input[type="submit"], button[type="submit"], button:not([type]), button[type="button"], a[role="button"], [role="button"]'
      );
      if (target) reportIfValid();
    }, true);
    doc.addEventListener("keydown", event => {
      if (event.key !== "Enter") return;
      const els = findWebmailLoginElementsInDoc(doc);
      if (els && (event.target === els.userInput || event.target === els.passInput)) {
        reportIfValid();
      }
    }, true);
  }

  function installWebmailCapture() {
    if (!isWebmailOrigin) return;
    installWebmailCaptureInDoc(document);
    for (const frame of document.querySelectorAll("iframe")) {
      try {
        const doc = frame.contentDocument;
        if (doc && doc.location && doc.location.origin === location.origin) {
          installWebmailCaptureInDoc(doc);
        }
      } catch (_) {}
      if (!sizedFrames.has(frame)) {
        sizedFrames.add(frame);
        frame.addEventListener("load", () => {
          try {
            const doc = frame.contentDocument;
            if (doc && doc.location && doc.location.origin === location.origin) {
              installWebmailCaptureInDoc(doc);
            }
          } catch (_) {}
        });
      }
    }
  }

  function inAppState() {
    const route = matchMiniAppRoute(location.pathname);
    const appId = route?.appId;
    const bootstrap = location.pathname === "/robots.txt";
    const loader = appId && document.querySelector(
      ".mini-app-page .mini-app-loader, .mini-app-loader, .mini-app-embed, .mini-app-container, .mini-app-sandbox"
    );
    const miniAppFrame = appId && (
      loader?.querySelector('.mini-app-frame-host, iframe[src*="/mini-app-api/"], iframe') ||
      document.querySelector('.mini-app-frame-host, iframe[src*="/mini-app-api/"], #main-outlet iframe')
    );
    const rawWebmailEls = isWebmailOrigin ? findWebmailLoginElements() : null;
    // 源站主文档容器已渲染时（如轻应用加载器、Discourse 主视图、邮箱界面或 *.linux.do 子站业务页），不再误判为全屏 CF 拦截页。
    const hasWebmailDom = isWebmailOrigin && (
      !!rawWebmailEls ||
      !!document.querySelector("#submitWebmail, .main-sidebar, #layout, #messagelist, #mailboxlist, #rcmloginuser, #rcmloginsubmit, .RL-App, .buttonLogin, .Application, [data-view='mail']")
    );
    const hasSubsiteOriginDom = !isMainForumOrigin && !!document.querySelector(
      '#__next, script[src*="/_next/"], #app, #root, form[action*="/oauth2/"], a[href*="/oauth2/approve/"]'
    );
    const hasOriginDom = !!loader || !!miniAppFrame || hasWebmailDom || hasSubsiteOriginDom ||
      !!document.querySelector("#main-outlet, .d-header, meta[name='discourse_theme_id'], #layout, #rcmloginuser, #rcmloginsubmit, .buttonLogin");
    const challengeTitle = /^(just a moment|checking your browser|verifying you are human|请稍候|请稍等|正在验证(?:您的浏览器|您是否是真人|$)|attention required)/i.test((document.title || "").trim());
    const challengeDom = !!document.querySelector(
      "#challenge-running, #challenge-stage, form#challenge-form, #cf-error-details, .cf-error-overview"
    );
    const challenge = !hasOriginDom && (challengeDom || challengeTitle);
    const presentationRoot = loader || (
      miniAppFrame
        ? (miniAppFrame.parentElement && miniAppFrame.parentElement !== document.body && miniAppFrame.parentElement !== document.documentElement
          ? miniAppFrame.parentElement
          : miniAppFrame)
        : null
    );
    if (appId && presentationRoot) {
      presentMiniApp(presentationRoot);
    } else if (!appId) {
      document.documentElement?.removeAttribute("data-linuxdo-mini-app");
      miniAppLoader?.classList?.remove("linuxdo-mini-app-root");
      for (const element of miniAppAncestors) element.classList.remove("linuxdo-mini-app-path");
      for (const element of miniAppInnerAncestors) element.classList.remove("linuxdo-mini-app-inner-path");
      miniAppAncestors = []; miniAppInnerAncestors = []; miniAppLoader = undefined;
    }
    if (isWebmailOrigin) installWebmailCapture();
    const loading = loader?.querySelector(".mini-app-loader__loading");
    const permission = !!document.querySelector(".mini-app-permission-dialog[open]");
    const notFound = appId && !!document.querySelector(".page-not-found, .not-found-container");
    const elapsedMs = observationStartedAt > 0 ? Date.now() - observationStartedAt : 0;
    const outlet = appId && document.querySelector("#main-outlet");
    const outletHasRenderedApp = !!outlet && outlet.children.length > 0 &&
      !outlet.querySelector(".spinner, .loading-indicator, .mini-app-loader__loading:not([hidden])");
    const phase = challenge ? "challenge" : bootstrap ? "bootstrap" : permission ? "permission" :
      loader?.classList.contains("is-error") ? "error" :
      notFound ? "error" :
      loader ? (loader.classList.contains("is-loading") || (loading && !loading.hidden) ? "loading" : "ready") :
      miniAppFrame ? "ready" :
      appId ? (
        document.readyState === "complete" && outletHasRenderedApp && elapsedMs >= 6000 ? "ready" :
        document.readyState === "complete" && elapsedMs >= 30000 ? "unavailable" : "loading"
      ) :
      document.readyState === "loading" ? "loading" : "ready";
    const webmailEls = !challenge ? rawWebmailEls : null;
    const webmailLogout = !challenge && isWebmailOrigin && isWebmailLogoutUrl();
    const webmailAuthenticated = !challenge && isWebmailOrigin && !webmailEls &&
      !isDedicatedWebmailLoginRoute(location) && !webmailLogout && document.readyState === "complete" &&
      (location.pathname !== "/" || !!document.querySelector("#layout, #messagelist, #mailboxlist, .RL-App, .Application, [data-view='mail']"));
    // 验证组件是否已渲染（尽力而为：组件可能位于封闭 Shadow DOM 中而查不到，结果仅用于诊断，不参与放行判断）。
    const challengeWidget = challenge && !!document.querySelector(
      'input[name="cf-turnstile-response"], iframe[src*="challenges.cloudflare.com"], #challenge-stage iframe, .cf-turnstile iframe'
    );
    return { url: location.href, documentId: inAppDocumentId, title: document.title || "", phase, challengeWidget,
      webmailLogin: !!webmailEls, webmailLoginError: !!webmailEls?.hasError,
      webmailAuthenticated, webmailLogout,
      detail: phase === "error" ? (
        notFound ? "未找到该小程序或无权访问" :
        loader?.querySelector('[data-role="detail"]')?.textContent.trim().slice(0, 300) || "小程序启动失败"
      ) : "" };
  }

  function observeInAppPage() {
    const publish = () => {
      const state = inAppState();
      const encoded = JSON.stringify(state);
      if (encoded !== lastInAppState) {
        lastInAppState = encoded;
        port.postMessage({ type: "callback", name: "onInAppPageState", payload: encoded });
      }
      return state;
    };
    if (!inAppObserver) {
      observationStartedAt = Date.now();
      inAppObserver = new MutationObserver(publish);
      inAppObserver.observe(document, { childList: true, subtree: true, characterData: true,
        attributes: true, attributeFilter: ["class", "hidden", "open", "disabled", "style"] });
      addEventListener("load", publish, { once: true });
      addEventListener("hashchange", publish);
      addEventListener("popstate", publish);
      setTimeout(publish, 6200);
      setTimeout(publish, 30200);
    }
    return publish();
  }

  function stopPreclearanceAssist() {
    const widgetId = preclearanceWidgetId;
    preclearanceWidgetId = null;
    preclearanceLoading = false;
    lastTurnstileInteractiveEvent = "";
    try {
      if (widgetId !== null && page && page.turnstile && typeof page.turnstile.remove === "function") {
        page.turnstile.remove(widgetId);
      }
    } catch (_) {}
    try {
      const box = document.getElementById("__linuxdo_preclearance");
      if (box) box.remove();
    } catch (_) {}
  }

  function mountPreclearanceWidget(rawSitekey, cssText) {
    const sitekey = String(rawSitekey || "").trim();
    if (!/^0x4[0-9A-Za-z_-]{12,72}$/.test(sitekey)) return "invalid_sitekey";
    if (document.getElementById("__linuxdo_preclearance") || preclearanceLoading) return "already";
    try { browser.runtime.sendMessage({ command: "markPreclearanceMounted" }).catch(() => {}); } catch (_) {}

    const report = (event, extra) => {
      try {
        port.postMessage({
          type: "callback",
          name: "onPreclearanceEvent",
          payload: JSON.stringify({ event, ...(extra || {}) })
        });
      } catch (_) {}
    };

    const box = document.createElement("div");
    box.id = "__linuxdo_preclearance";
    box.setAttribute("aria-hidden", "true");
    box.style.cssText = cssText;
    (document.body || document.documentElement).appendChild(box);

    const render = () => {
      preclearanceLoading = false;
      const currentBox = document.getElementById("__linuxdo_preclearance");
      if (!currentBox) return;
      if (document.body && currentBox.parentElement !== document.body) {
        document.body.appendChild(currentBox);
      }
      if (!page || !page.turnstile || typeof page.turnstile.render !== "function") {
        report("error", { error: "turnstile api missing" });
        stopPreclearanceAssist();
        return;
      }
      try {
        const options = cloneInto({
          sitekey,
          appearance: "interaction-only",
          "refresh-expired": "auto",
          "refresh-timeout": "auto",
          callback: token => { report("token", { length: token ? String(token).length : 0 }); },
          "before-interactive-callback": () => { report("interactive"); stopPreclearanceAssist(); },
          "error-callback": error => {
            report("error", { error: String(error || "unknown") });
            stopPreclearanceAssist();
            return true;
          },
          "unsupported-callback": () => {
            report("error", { error: "unsupported" });
            stopPreclearanceAssist();
          }
        }, page, { cloneFunctions: true });
        preclearanceWidgetId = page.turnstile.render("#__linuxdo_preclearance", options);
        report("rendered");
      } catch (e) {
        report("error", { error: String(e && e.message ? e.message : e) });
        stopPreclearanceAssist();
      }
    };

    if (page && page.turnstile && typeof page.turnstile.render === "function") {
      render();
      return "rendered";
    }

    preclearanceLoading = true;
    const script = document.createElement("script");
    script.src = "https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit";
    script.async = true;
    script.onload = () => {
      try {
        render();
      } catch (e) {
        preclearanceLoading = false;
        report("error", { error: String(e && e.message ? e.message : e) });
        stopPreclearanceAssist();
      }
    };
    script.onerror = () => {
      preclearanceLoading = false;
      report("error", { error: "api load failed" });
      stopPreclearanceAssist();
    };
    (document.head || document.documentElement).appendChild(script);
    return "loading";
  }

  function injectPreclearanceAssist(rawSitekey) {
    if (!isMainForumOrigin || window.top !== window) return "not_main";
    const isChallenge = Boolean(page && page._cf_chl_opt) ||
      !!document.querySelector("#challenge-form, #challenge-running, #challenge-stage");
    if (!isChallenge) return "not_challenge";
    return mountPreclearanceWidget(
      rawSitekey,
      "position:fixed;left:0;bottom:0;width:300px;height:65px;overflow:hidden;pointer-events:none;opacity:0.01;"
    );
  }

  function injectStandalonePreclearance(rawSitekey) {
    if (!isMainForumOrigin || window.top !== window) return "not_main";
    const sitekey = String(rawSitekey || "").trim();
    if (!/^0x4[0-9A-Za-z_-]{12,72}$/.test(sitekey)) return "invalid_sitekey";
    const isChallenge = Boolean(page && page._cf_chl_opt) ||
      !!document.querySelector("#challenge-form, #challenge-running, #challenge-stage");
    if (isChallenge) return injectPreclearanceAssist(sitekey);
    if (location.pathname !== "/robots.txt") return "not_bootstrap";
    if (document.getElementById("__linuxdo_preclearance") || preclearanceLoading) return "already";

    try {
      if (page && page.document && typeof page.document.open === "function") {
        page.document.open();
        page.document.write(
          '<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">' +
          '<style>html,body{margin:0;padding:0;width:320px;min-height:100px;background:transparent;overflow:hidden}</style>' +
          "</head><body></body></html>"
        );
        page.document.close();
        installPageBridge();
      }
    } catch (_) {
      const pre = document.querySelector("body > pre");
      if (pre) pre.style.display = "none";
      if (document.head && !document.querySelector('meta[name="viewport"]')) {
        const meta = document.createElement("meta");
        meta.name = "viewport";
        meta.content = "width=device-width, initial-scale=1";
        document.head.appendChild(meta);
      }
    }

    return mountPreclearanceWidget(
      sitekey,
      "width:300px;min-height:65px;overflow:hidden;pointer-events:none;"
    );
  }

  installPageBridge();
  port.onMessage.addListener(async request => {
    if (request && request.command === "disconnect") {
      try { port.disconnect(); } catch (_) {}
      return;
    }
    try {
      let value;
      if (request.command === "evaluate") {
        value = page.eval(String(request.script));
        // document.write 替换认证文档后重新安装桥，沿用 master 的原始内联页面。
        if (isMainForumOrigin) installPageBridge();
      } else if (request.command === "markers") {
        value = matchMarkers(request.groups);
      } else if (request.command === "observeInAppPage") {
        value = observeInAppPage();
      } else if (request.command === "fillWebmailLogin") {
        const els = findWebmailLoginElements();
        if (!els) {
          value = { filled: false, submitted: false };
        } else {
          suppressWebmailCapture = true;
          lastTypedWebmailCreds = { address: "", password: "" };
          fillInputValue(els.userInput, String(request.address || ""));
          fillInputValue(els.passInput, String(request.password || ""));
          const filled = !!els.userInput.value && !!els.passInput.value;
          const shouldSubmit = filled && !!request.autoSubmit && !els.hasError && (!!els.submitBtn || !!els.realForm);
          if (shouldSubmit) {
            setTimeout(() => {
              suppressWebmailCapture = true;
              try {
                if (els.submitBtn) els.submitBtn.click();
                else if (els.realForm?.requestSubmit) els.realForm.requestSubmit();
                else if (els.realForm?.submit) els.realForm.submit();
              } catch (_) {}
              setTimeout(() => { suppressWebmailCapture = false; }, 150);
            }, 80);
          } else {
            setTimeout(() => { suppressWebmailCapture = false; }, 150);
          }
          value = { filled, submitted: shouldSubmit };
        }
      } else if (request.command === "trace") {
        const response = await fetch("https://linux.do/cdn-cgi/trace", { credentials: "include", cache: "no-store" });
        value = (await response.text()).slice(0, 2048);
      } else if (request.command === "injectPreclearanceAssist") {
        value = injectPreclearanceAssist(request.sitekey);
      } else if (request.command === "injectStandalonePreclearance") {
        value = injectStandalonePreclearance(request.sitekey);
      } else if (request.command === "stopPreclearanceAssist") {
        stopPreclearanceAssist();
        value = true;
      } else {
        value = await browser.runtime.sendMessage(request);
      }
      port.postMessage({ type: "response", id: request.id, value: JSON.stringify(value ?? null) });
    } catch (error) {
      port.postMessage({ type: "response", id: request.id, error: String(error.message || error) });
    }
  });

  let lastTurnstileProbeEncoded = "";
  let lastTurnstileTabStateKey = "";

  function probePublicTurnstileSitekey() {
    if (!isMainForumOrigin || !document.documentElement) return;
    try {
      const html = ((document.documentElement && document.documentElement.innerHTML) || "") + " " + (document.title || "");
      const lower = html.toLowerCase();
      const titleLower = (document.title || "").trim().toLowerCase();
      const isManagedChallenge =
        !!document.querySelector("#challenge-running, #challenge-stage, form#challenge-form") ||
        lower.indexOf("cf_chl_opt") !== -1 ||
        /^(just a moment|checking your browser|verifying you are human|请稍候|请稍等|正在验证|attention required)/i.test(titleLower);
      const isOrigin404 =
        !isManagedChallenge && (
          lower.indexOf("page-not-found") !== -1 ||
          lower.indexOf("discourse-no-results") !== -1 ||
          lower.indexOf('"errortype":"notfound"') !== -1 ||
          lower.indexOf("404-body") !== -1
        );
      const pageType = isManagedChallenge ? "managed_challenge" : (isOrigin404 ? "origin_404" : "normal_origin");
      const tabStateKey = pageType + "|" + (isManagedChallenge ? "1" : "0") + "|" + (location.pathname || "/");
      if (tabStateKey !== lastTurnstileTabStateKey) {
        lastTurnstileTabStateKey = tabStateKey;
        try {
          browser.runtime.sendMessage({
            command: "reportTurnstileTabState",
            pageType,
            managedChallenge: isManagedChallenge
          }).catch(() => {});
        } catch (_) {}
      }
      const hasTurnstileScript = !!document.querySelector('script[src*="challenges.cloudflare.com/turnstile"]');
      const keys = [];
      const addKey = raw => {
        const value = String(raw || "").trim();
        if (/^0x4[0-9A-Za-z_-]{12,72}$/.test(value) && !keys.includes(value) && keys.length < 4) {
          keys.push(value);
        }
      };
      const inContent = el => !!(el && el.closest && el.closest("article, blockquote, pre, code, .cooked, .post-stream"));
      for (const el of document.querySelectorAll(".cf-turnstile[data-sitekey], [data-cf-turnstile-sitekey], [data-sitekey]")) {
        if (inContent(el)) continue;
        addKey(el.getAttribute("data-sitekey") || el.getAttribute("data-cf-turnstile-sitekey"));
      }
      if (!isManagedChallenge) {
        for (const frame of document.querySelectorAll('iframe[src*="challenges.cloudflare.com/turnstile"], iframe[src*="challenges.cloudflare.com/cdn-cgi/challenge-platform"]')) {
          if (inContent(frame)) continue;
          const match = String(frame.getAttribute("src") || "").match(/\/(0x4[0-9A-Za-z_-]{12,72})\b/);
          if (match) addKey(match[1]);
        }
        for (const scriptEl of document.querySelectorAll("script:not([src])")) {
          if (inContent(scriptEl)) continue;
          const type = (scriptEl.getAttribute("type") || "").toLowerCase();
          if (type && type !== "text/javascript" && type !== "module") continue;
          const text = scriptEl.textContent || "";
          if (!/\bturnstile\s*\.\s*render\s*\(/.test(text)) continue;
          const scriptMatches = text.match(/sitekey['"]?\s*[:=]\s*['"](0x4[0-9A-Za-z_-]{12,72})['"]/g) || [];
          for (const m of scriptMatches) {
            const inner = m.match(/0x4[0-9A-Za-z_-]{12,72}/);
            if (inner) addKey(inner[0]);
          }
        }
      }
      const payload = JSON.stringify({
        path: location.pathname || "/",
        pageType,
        managedChallenge: isManagedChallenge,
        hasTurnstileScript,
        publicSitekeys: keys
      });
      if (payload !== lastTurnstileProbeEncoded && (hasTurnstileScript || keys.length > 0 || pageType !== "managed_challenge")) {
        lastTurnstileProbeEncoded = payload;
        port.postMessage({ type: "callback", name: "onTurnstileProbe", payload });
      }
    } catch (_) {}
  }

  const ready = () => {
    if (isWebmailOrigin) installWebmailCapture();
    port.postMessage({ type: "ready", url: location.href });
    probePublicTurnstileSitekey();
    setTimeout(probePublicTurnstileSitekey, 1200);
  };
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", ready, { once: true });
  } else {
    ready();
  }
})();
