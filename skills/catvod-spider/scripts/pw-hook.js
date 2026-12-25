/**
 * 页面注入 hook（通过 context.addInitScript 在页面脚本执行前加载）。
 * 作用：
 *  1. 打印 fetch / XMLHttpRequest 请求（url、method、body）与响应状态
 *  2. 打印 atob / btoa 编解码内容
 *  3. 拦截 CryptoJS 赋值并包住 AES.encrypt/decrypt、MD5、SHA256、enc.Utf8.parse
 *  4. 屏蔽 navigator.webdriver 等常见自动化检测
 * 输出统一以 [PW-HOOK] 前缀打到 console，pw-capture.mjs 会转发出来。
 */
(() => {
  if (window.__PW_HOOKED__) return;
  window.__PW_HOOKED__ = true;

  const PREFIX = '[PW-HOOK]';
  const safe = (v) => {
    try {
      if (typeof v === 'string') return v.length > 1500 ? v.slice(0, 1500) + '...' : v;
      if (v === undefined || v === null) return String(v);
      return JSON.stringify(v).slice(0, 1500);
    } catch (e) {
      return String(v);
    }
  };
  const log = (type, ...args) => {
    try {
      console.log(PREFIX + ' ' + type + ' ' + args.map(safe).join(' '));
    } catch (e) {}
  };

  // ---- 1. fetch ----
  const _fetch = window.fetch;
  if (typeof _fetch === 'function') {
    window.fetch = function (input, init) {
      try {
        const url = typeof input === 'string' ? input : (input && input.url) || '';
        const method = (init && init.method) || (input && input.method) || 'GET';
        const body = init && init.body ? init.body : '';
        log('fetch>', method, url, body);
      } catch (e) {}
      const p = _fetch.apply(this, arguments);
      if (p && typeof p.then === 'function') {
        p.then((res) => {
          try {
            log('fetch<', res.status, res.url);
            if (res && res.clone) {
              res.clone().text().then((t) => {
                if (t && /m3u8|EXTM3U|\/api\/|sign|token/i.test(t)) log('fetch-body', res.url, t.slice(0, 1000));
              }).catch(() => {});
            }
          } catch (e) {}
        }).catch(() => {});
      }
      return p;
    };
  }

  // ---- 2. XMLHttpRequest ----
  const XHR = window.XMLHttpRequest && window.XMLHttpRequest.prototype;
  if (XHR) {
    const _open = XHR.open;
    const _send = XHR.send;
    XHR.open = function (method, url) {
      try {
        this.__pw_method = method;
        this.__pw_url = url;
      } catch (e) {}
      return _open.apply(this, arguments);
    };
    XHR.send = function (body) {
      try {
        log('xhr>', this.__pw_method || '', this.__pw_url || '', body || '');
        this.addEventListener('load', () => {
          try {
            const t = this.responseType === '' || this.responseType === 'text' ? this.responseText : '';
            log('xhr<', this.status, this.__pw_url || '', t ? t.slice(0, 1000) : '[' + this.responseType + ']');
          } catch (e) {}
        });
      } catch (e) {}
      return _send.apply(this, arguments);
    };
  }

  // ---- 3. atob / btoa ----
  const _atob = window.atob;
  if (typeof _atob === 'function') {
    window.atob = function (s) {
      const out = _atob.call(this, s);
      try {
        log('atob', s, '=>', out);
      } catch (e) {}
      return out;
    };
  }
  const _btoa = window.btoa;
  if (typeof _btoa === 'function') {
    window.btoa = function (s) {
      const out = _btoa.call(this, s);
      try {
        log('btoa', s, '=>', out);
      } catch (e) {}
      return out;
    };
  }

  // ---- 4. CryptoJS（在脚本赋值时拦截）----
  const wrapFn = (obj, name, label) => {
    try {
      if (!obj || typeof obj[name] !== 'function' || obj[name].__pw_wrapped) return;
      const orig = obj[name];
      const wrapped = function () {
        const args = Array.prototype.slice.call(arguments);
        const out = orig.apply(this, args);
        try {
          log(label, 'args=', args, 'out=', out && out.toString ? out.toString() : out);
        } catch (e) {}
        return out;
      };
      wrapped.__pw_wrapped = true;
      obj[name] = wrapped;
    } catch (e) {}
  };

  const hookCryptoJS = (v) => {
    try {
      if (!v || v.__pw_hooked) return;
      v.__pw_hooked = true;
      wrapFn(v.AES, 'encrypt', 'AES.encrypt');
      wrapFn(v.AES, 'decrypt', 'AES.decrypt');
      wrapFn(v, 'MD5', 'MD5');
      wrapFn(v, 'SHA256', 'SHA256');
      wrapFn(v, 'SHA1', 'SHA1');
      if (v.enc && v.enc.Utf8) wrapFn(v.enc.Utf8, 'parse', 'Utf8.parse');
      log('CryptoJS hooked');
    } catch (e) {}
  };

  let _cryptoJs;
  try {
    Object.defineProperty(window, 'CryptoJS', {
      configurable: true,
      get: () => _cryptoJs,
      set: (v) => {
        _cryptoJs = v;
        hookCryptoJS(v);
      },
    });
  } catch (e) {}

  // ---- 5. 常见自动化检测 ----
  try {
    Object.defineProperty(navigator, 'webdriver', { get: () => undefined });
  } catch (e) {}
  try {
    if (!navigator.languages || navigator.languages.length === 0) {
      Object.defineProperty(navigator, 'languages', { get: () => ['zh-CN', 'zh', 'en'] });
    }
  } catch (e) {}

  // ---- 6. 右键 / 选择限制清理 ----
  try {
    Object.defineProperty(document, 'oncontextmenu', { get: () => null, set: () => {} });
    Object.defineProperty(document, 'onselectstart', { get: () => null, set: () => {} });
  } catch (e) {}

  log('init done');
})();
