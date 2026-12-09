package com.example.browser.ublock

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates CORS-clean MIME-aware surrogates (equivalent to uBlock Origin's web_accessible_resources)
 * and synthesizes document-start + cosmetic JS runtime including uBO `##+js(...)` scriptlets.
 */
internal object UBlockScriptlets {

  val TRANSPARENT_GIF_BYTES = byteArrayOf(
    0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00,
    0x80.toByte(), 0x00, 0x00, 0xff.toByte(), 0xff.toByte(), 0xff.toByte(),
    0x00, 0x00, 0x00, 0x21, 0xf9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00,
    0x00, 0x2c, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
    0x02, 0x02, 0x44, 0x01, 0x00, 0x3b,
  )

  val CORS_HEADERS =
    mapOf(
      "Cache-Control" to "no-store",
      "Access-Control-Allow-Origin" to "*",
      "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
    )

  val JS_SURROGATE_BYTES =
    """
    (function(){
      try {
        window.canRunAds = true;
        window.isAdBlockActive = false;
        window.adblock = false;
        window.adsBlocked = false;
        window.adsbygoogle = window.adsbygoogle || [];
        if (typeof window.adsbygoogle.push !== 'function') {
          window.adsbygoogle.push = function(){ return 0; };
        }
        window.googletag = window.googletag || {
          cmd: [],
          apiReady: true,
          pubadsReady: true,
          defineSlot: function(){ return { addService: function(){ return this; }, setTargeting: function(){ return this; }, defineSizeMapping: function(){ return this; } }; },
          defineOutOfPageSlot: function(){ return { addService: function(){ return this; } }; },
          pubads: function(){ return { enableSingleRequest: function(){}, collapseEmptyDivs: function(){}, setTargeting: function(){ return this; }, addEventListener: function(){}, refresh: function(){} }; },
          enableServices: function(){},
          display: function(){},
          destroySlots: function(){}
        };
        window.pbjs = window.pbjs || { que: [], requestBids: function(c){ if (c && c.bidsBackHandler) try { c.bidsBackHandler({}); } catch(_){} }, addAdUnits: function(){}, setConfig: function(){}, getBidResponses: function(){ return {}; } };
        if (!window.google) window.google = {};
        window.google.ima = window.google.ima || {
          AdDisplayContainer: function(){ this.initialize = function(){}; },
          AdsLoader: function(){ this.addEventListener = function(){}; this.requestAds = function(){}; this.contentComplete = function(){}; },
          AdsRequest: function(){},
          AdsManagerLoadedEvent: { Type: { ADS_MANAGER_LOADED: 'adsManagerLoaded' } },
          AdErrorEvent: { Type: { AD_ERROR: 'adError' } },
          AdEvent: { Type: { CONTENT_PAUSE_REQUESTED: 'contentPauseRequested', CONTENT_RESUME_REQUESTED: 'contentResumeRequested', ALL_ADS_COMPLETED: 'allAdsCompleted' } }
        };
        if (typeof window.gtag !== 'function') window.gtag = function(){};
        if (typeof window.ga !== 'function') window.ga = function(){};
        if (typeof window.fbq !== 'function') window.fbq = function(){};
        window.uetq = window.uetq || [];
      } catch(_) {}
    })();
    """.trimIndent().toByteArray(StandardCharsets.UTF_8)

  val EMPTY_JSON_BYTES = "{}".toByteArray(StandardCharsets.UTF_8)
  val EMPTY_VAST_BYTES = "<VAST version=\"3.0\"></VAST>".toByteArray(StandardCharsets.UTF_8)
  val EMPTY_CSS_BYTES = "/* blocked by NetCruiser AdBlocker */".toByteArray(StandardCharsets.UTF_8)
  val EMPTY_HTML_BYTES = "<!doctype html><html><head></head><body></body></html>".toByteArray(StandardCharsets.UTF_8)

  fun jsResponse() =
    WebResourceResponse("application/javascript", "utf-8", 200, "OK", CORS_HEADERS, ByteArrayInputStream(JS_SURROGATE_BYTES))

  fun gifResponse() =
    WebResourceResponse("image/gif", "utf-8", 200, "OK", CORS_HEADERS, ByteArrayInputStream(TRANSPARENT_GIF_BYTES))

  fun cssResponse() =
    WebResourceResponse("text/css", "utf-8", 200, "OK", CORS_HEADERS, ByteArrayInputStream(EMPTY_CSS_BYTES))

  fun vastResponse() =
    WebResourceResponse("application/xml", "utf-8", 200, "OK", CORS_HEADERS, ByteArrayInputStream(EMPTY_VAST_BYTES))

  fun jsonResponse() =
    WebResourceResponse("application/json", "utf-8", 200, "OK", CORS_HEADERS, ByteArrayInputStream(EMPTY_JSON_BYTES))

  fun htmlResponse() =
    WebResourceResponse("text/html", "utf-8", 200, "OK", CORS_HEADERS, ByteArrayInputStream(EMPTY_HTML_BYTES))

  fun emptyTextResponse() =
    WebResourceResponse("text/plain", "utf-8", 200, "OK", CORS_HEADERS, ByteArrayInputStream(ByteArray(0)))

  fun buildKillSwitchBlockScript(): String =
    """
      (function() {
        try {
          window.__netcruiserKillSwitch = true;
          if (window.__netcruiserKillSwitchInstalled) return;
          window.__netcruiserKillSwitchInstalled = true;
          var msg = 'Blocked by NetCruiser VPN Kill Switch';
          var wrapCtor = function(OrigCtor) {
            if (typeof OrigCtor !== 'function') return OrigCtor;
            var Wrapped = function() {
              if (window.__netcruiserKillSwitch) {
                throw new DOMException(msg, 'SecurityError');
              }
              var args = Array.prototype.slice.call(arguments);
              return new (Function.prototype.bind.apply(OrigCtor, [null].concat(args)))();
            };
            Wrapped.prototype = OrigCtor.prototype;
            return Wrapped;
          };
          if (window.WebSocket) window.WebSocket = wrapCtor(window.WebSocket);
          if (window.RTCPeerConnection) window.RTCPeerConnection = wrapCtor(window.RTCPeerConnection);
          if (window.webkitRTCPeerConnection) window.webkitRTCPeerConnection = wrapCtor(window.webkitRTCPeerConnection);
          if (window.mozRTCPeerConnection) window.mozRTCPeerConnection = wrapCtor(window.mozRTCPeerConnection);
          if (window.RTCDataChannel) window.RTCDataChannel = wrapCtor(window.RTCDataChannel);
          if (window.RTCSessionDescription) window.RTCSessionDescription = wrapCtor(window.RTCSessionDescription);
          if (navigator && navigator.mediaDevices && typeof navigator.mediaDevices.getUserMedia === 'function') {
            var origGetUserMedia = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
            navigator.mediaDevices.getUserMedia = function() {
              if (window.__netcruiserKillSwitch) {
                return Promise.reject(new DOMException(msg, 'SecurityError'));
              }
              return origGetUserMedia.apply(this, arguments);
            };
          }
          if (window.EventSource) window.EventSource = wrapCtor(window.EventSource);
          if (typeof window.fetch === 'function') {
            var origFetch = window.fetch;
            window.fetch = function() {
              if (window.__netcruiserKillSwitch) {
                return Promise.reject(new TypeError(msg));
              }
              return origFetch.apply(this, arguments);
            };
          }
          if (window.XMLHttpRequest && XMLHttpRequest.prototype && XMLHttpRequest.prototype.open) {
            var origOpen = XMLHttpRequest.prototype.open;
            XMLHttpRequest.prototype.open = function() {
              if (window.__netcruiserKillSwitch) {
                throw new DOMException(msg, 'NetworkError');
              }
              return origOpen.apply(this, arguments);
            };
          }
          if (navigator && typeof navigator.sendBeacon === 'function') {
            var origBeacon = navigator.sendBeacon.bind(navigator);
            navigator.sendBeacon = function(url, data) {
              if (window.__netcruiserKillSwitch) return false;
              return origBeacon(url, data);
            };
          }
        } catch(_) {}
      })();
    """.trimIndent()

  fun buildKillSwitchReleaseScript(): String =
    "try { window.__netcruiserKillSwitch = false; } catch(_) {}"

  fun buildDocumentStartScript(
    genericCosmeticSelectors: List<String>,
    domainCosmeticRules: List<UBlockCosmeticRule>,
    cosmeticExceptions: List<UBlockCosmeticRule>,
    scriptlets: List<UBlockScriptletRule>,
    scriptletExceptions: List<UBlockScriptletRule>,
    documentExceptionHosts: List<String>,
    trackingParamKeys: List<String>,
    pausedHosts: Set<String>,
    activeSolutions: Set<AdBlockSolution> = AdBlockSolution.entries.toSet(),
  ): String {
    val uboActive = AdBlockSolution.UBLOCK_ORIGIN in activeSolutions
    val ghosteryActive = AdBlockSolution.GHOSTERY in activeSolutions
    val adblockActive = AdBlockSolution.ADBLOCK in activeSolutions
    val urlPatterns = buildList {
      if (uboActive) {
        add("doubleclick\\.net|googlesyndication\\.com|googleadservices\\.com|adservice\\.google|popads\\.net|popcash\\.net|propellerads\\.com|propellerclick\\.com|onclkds\\.com|monetag\\.com|exoclick\\.com|adsterra\\.com|clickadu\\.com|hilltopads\\.net|juicyads\\.com|trafficjunky|tsyndicate\\.com|magsrv\\.com|pemsrv\\.com|realsrv\\.com|admaven\\.com|/pagead/|/gampad/|/ptracking|/api/stats/ads|/get_midroll_info|/ad_break|/vast|/vpaid|ima3\\.js")
      }
      if (ghosteryActive) {
        add("google-analytics\\.com|googletagmanager\\.com|analytics\\.tiktok\\.com|hotjar\\.com|fullstory\\.com|clarity\\.ms|mixpanel\\.com|amplitude\\.com|segment\\.io|heapanalytics\\.com|logrocket\\.com|fpjs\\.io|fingerprintjs\\.com|cookiebot\\.com|didomi\\.io|cookielaw\\.org|fbevents\\.js|/beacon|/telemetry/")
      }
      if (adblockActive) {
        add("doubleclick\\.net|googlesyndication\\.com|googleadservices\\.com|taboola\\.com|outbrain\\.com|mgid\\.com|revcontent\\.com|criteo\\.|pubmatic\\.com|rubiconproject\\.com|openx\\.net|adnxs\\.com|prebid|openrtb|/banner_ads/|/interstitial-ad")
      }
    }
    val adUrlRegexJs =
      if (urlPatterns.isEmpty()) "null"
      else "new RegExp(${JSONObject.quote(urlPatterns.joinToString("|"))}, 'i')"
    val pausedJson =
      JSONArray(
        (pausedHosts + documentExceptionHosts)
          .map { UBlockFilterParser.normalizeHost(it) }
          .filter { it.isNotEmpty() }
          .distinct()
      ).toString()
    val genericCosmeticCss = buildCosmeticCss(genericCosmeticSelectors)
    val domainCosmeticJson = buildCosmeticRulesJson(domainCosmeticRules)
    val cosmeticExcJson = buildCosmeticRulesJson(cosmeticExceptions)
    val scriptletCalls = buildScriptletInvocations(scriptlets, scriptletExceptions)
    val trackingKeysJson = JSONArray(trackingParamKeys).toString()
    val ghosteryPrivacySignalsJs =
      if (ghosteryActive) {
        """
          try {
            Object.defineProperty(navigator, 'doNotTrack', { get: function(){ return '1'; }, configurable: true });
            Object.defineProperty(navigator, 'globalPrivacyControl', { get: function(){ return true; }, configurable: true });
            Object.defineProperty(navigator, 'webdriver', { get: function(){ return false; }, configurable: true });
          } catch(_) {}
        """.trimIndent()
      } else {
        ""
      }

    return """
      (function() {
        try {
          if (window.__netcruiserUboInit) return;
          var __uboHostMatches = function(host, domains) {
            if (!domains || domains.length === 0) return false;
            if (!host) return false;
            for (var i = 0; i < domains.length; i++) {
              var d = domains[i];
              if (host === d || (host.length > d.length && host.endsWith('.' + d))) return true;
            }
            return false;
          };
          var __uboScopeMatches = function(host, inc, exc) {
            if (exc && exc.length > 0 && __uboHostMatches(host, exc)) return false;
            if (!inc || inc.length === 0) return true;
            return __uboHostMatches(host, inc);
          };
          var pausedHosts = $pausedJson;
          var host = (window.location && window.location.hostname || '').toLowerCase().replace(/^www\./, '');
          if (__uboHostMatches(host, pausedHosts)) {
            return;
          }
          window.__netcruiserUboInit = true;

          // 1. uBO Scriptlet Primitives (set, aopr, acis, json-prune, nowoif, nofab)
          var __uboSetConstant = function(prop, rawVal) {
            try {
              var val = rawVal;
              if (rawVal === 'true') val = true;
              else if (rawVal === 'false') val = false;
              else if (rawVal === 'null') val = null;
              else if (rawVal === 'undefined') val = undefined;
              else if (rawVal === '0') val = 0;
              else if (rawVal === '1') val = 1;
              else if (rawVal === 'noopFunc') val = function(){};
              else if (rawVal === 'trueFunc') val = function(){ return true; };
              else if (rawVal === 'falseFunc') val = function(){ return false; };
              else if (rawVal === 'emptyObj') val = {};
              else if (rawVal === 'emptyArr') val = [];
              var parts = String(prop || '').split('.');
              var owner = window;
              for (var p = 0; p < parts.length - 1; p++) {
                if (!owner[parts[p]] || typeof owner[parts[p]] !== 'object') {
                  owner[parts[p]] = {};
                }
                owner = owner[parts[p]];
              }
              var leaf = parts[parts.length - 1];
              if (leaf) {
                Object.defineProperty(owner, leaf, {
                  get: function() { return val; },
                  set: function() {},
                  configurable: true
                });
              }
            } catch(_) {}
          };

          var __uboAopr = function(prop) {
            try {
              var parts = String(prop || '').split('.');
              var owner = window;
              for (var p = 0; p < parts.length - 1; p++) {
                if (!owner) return;
                owner = owner[parts[p]];
              }
              var leaf = parts[parts.length - 1];
              if (owner && leaf) {
                var magic = '__ubo_abort_' + Math.random().toString(36).slice(2);
                Object.defineProperty(owner, leaf, {
                  get: function() { throw new ReferenceError(magic); },
                  set: function() {},
                  configurable: true
                });
              }
            } catch(_) {}
          };

          var __uboNofab = function() {
            var noopBab = function() {
              this.onDetected = function() { return this; };
              this.onNotDetected = function(fn) { if (typeof fn === 'function') try { fn(); } catch(_) {} return this; };
              this.on = function(detected, fn) { if (!detected && typeof fn === 'function') try { fn(); } catch(_) {} return this; };
              this.check = function() { return false; };
            };
            window.BlockAdBlock = noopBab;
            window.FuckAdBlock = noopBab;
            window.blockAdBlock = new noopBab();
            window.fuckAdBlock = new noopBab();
          };

          var __uboJsonPrunePaths = [];
          var __uboInstallJsonPrune = function(pathsArg) {
            var tokens = String(pathsArg || '').split(/\s+/).filter(Boolean);
            for (var t = 0; t < tokens.length; t++) {
              if (__uboJsonPrunePaths.indexOf(tokens[t]) === -1) __uboJsonPrunePaths.push(tokens[t]);
            }
          };

          var __uboPruneObj = function(root) {
            if (!root || typeof root !== 'object' || __uboJsonPrunePaths.length === 0) return root;
            for (var p = 0; p < __uboJsonPrunePaths.length; p++) {
              var segs = __uboJsonPrunePaths[p].split('.');
              var cur = root;
              for (var s = 0; s < segs.length - 1; s++) {
                if (!cur || typeof cur !== 'object') { cur = null; break; }
                cur = cur[segs[s]];
              }
              var last = segs[segs.length - 1];
              if (cur && typeof cur === 'object' && last in cur) {
                if (Array.isArray(cur[last])) cur[last] = [];
                else delete cur[last];
              }
            }
            return root;
          };

          var __uboNowoifEnabled = false;
          var __uboInstallNowoif = function() {
            if (__uboNowoifEnabled) return;
            __uboNowoifEnabled = true;
            var popupAdRe = /(?:popads\.net|popcash\.net|propeller|onclkds|monetag|exoclick|adsterra|clickadu|hilltopads|juicyads|trafficjunky|realsrv|tsyndicate|magsrv|pemsrv|admaven|doubleclick\.net|googleadservices|\/popunder|\/afu\.php)/i;
            var origOpen = window.open;
            window.open = function(url, name, specs) {
              try {
                var u = url ? String(url) : '';
                if (!u || u === 'about:blank' || popupAdRe.test(u)) return null;
                if (navigator.userActivation && !navigator.userActivation.isActive) return null;
              } catch(_) {}
              return origOpen ? origOpen.apply(this, arguments) : null;
            };
          };

          // Execute matched uBO scriptlets (including per-host scoped scriptlets)
          $scriptletCalls

          // Hook JSON.parse & Response.prototype.json when json-prune rules are active
          if (__uboJsonPrunePaths.length > 0) {
            var origJsonParse = JSON.parse;
            JSON.parse = function(text, reviver) {
              var parsed = origJsonParse.call(this, text, reviver);
              try { __uboPruneObj(parsed); } catch(_) {}
              return parsed;
            };
            if (window.Response && Response.prototype && Response.prototype.json) {
              var origRespJson = Response.prototype.json;
              Response.prototype.json = function() {
                return origRespJson.apply(this, arguments).then(function(data) {
                  try { return __uboPruneObj(data); } catch(_) { return data; }
                });
              };
            }
          }

          // 2. Network Fetch / XHR / Beacon Filter (scoped to enabled AdBlockSolutions)
          var adUrlRe = $adUrlRegexJs;
          if (adUrlRe && typeof window.fetch === 'function') {
            var origFetch = window.fetch;
            window.fetch = function(input) {
              try {
                var reqUrl = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                if (reqUrl && adUrlRe.test(reqUrl)) {
                  return Promise.resolve(new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } }));
                }
              } catch(_) {}
              return origFetch.apply(this, arguments);
            };
          }
          if (adUrlRe && window.XMLHttpRequest && XMLHttpRequest.prototype) {
            var origXhrOpen = XMLHttpRequest.prototype.open;
            var origXhrSend = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open = function(method, url) {
              try {
                if (url && adUrlRe.test(String(url))) {
                  this.__uboBlocked = true;
                  return;
                }
              } catch(_) {}
              this.__uboBlocked = false;
              return origXhrOpen.apply(this, arguments);
            };
            XMLHttpRequest.prototype.send = function() {
              if (this.__uboBlocked) {
                try {
                  Object.defineProperty(this, 'readyState', { value: 4 });
                  Object.defineProperty(this, 'status', { value: 200 });
                  Object.defineProperty(this, 'responseText', { value: '{}' });
                } catch(_) {}
                if (typeof this.onreadystatechange === 'function') try { this.onreadystatechange(); } catch(_) {}
                if (typeof this.onload === 'function') try { this.onload(); } catch(_) {}
                return;
              }
              return origXhrSend.apply(this, arguments);
            };
          }
          if (adUrlRe && navigator && typeof navigator.sendBeacon === 'function') {
            var origBeacon = navigator.sendBeacon.bind(navigator);
            navigator.sendBeacon = function(url, data) {
              try {
                if (url && adUrlRe.test(String(url))) return true;
              } catch(_) {}
              return origBeacon(url, data);
            };
          }

          // 3. Ghostery Anti-Tracking Privacy Signals & URL Parameter Scrubbing
          $ghosteryPrivacySignalsJs
          try {
            var stripKeys = $trackingKeysJson;
            if (stripKeys.length > 0 && window.location && window.location.search && window.history && typeof window.history.replaceState === 'function') {
              var curUrl = new URL(window.location.href);
              var changed = false;
              for (var k = 0; k < stripKeys.length; k++) {
                if (curUrl.searchParams.has(stripKeys[k])) {
                  curUrl.searchParams.delete(stripKeys[k]);
                  changed = true;
                }
              }
              if (changed) window.history.replaceState(null, '', curUrl.toString());
            }
          } catch(_) {}

          // 4. Cosmetic CSS Injection, Video Ad Auto-Skip & Clickjack Guard
          var genericCssText = ${JSONObject.quote(genericCosmeticCss)};
          var domainCosmeticRules = $domainCosmeticJson;
          var cosmeticExcRules = $cosmeticExcJson;
          var buildEffectiveCss = function() {
            var excMap = {};
            for (var e = 0; e < cosmeticExcRules.length; e++) {
              var er = cosmeticExcRules[e];
              if (__uboScopeMatches(host, er.i, er.e)) {
                excMap[er.s] = true;
              }
            }
            var extraSelectors = [];
            for (var d = 0; d < domainCosmeticRules.length; d++) {
              var dr = domainCosmeticRules[d];
              if (__uboScopeMatches(host, dr.i, dr.e) && !excMap[dr.s]) {
                extraSelectors.push(dr.s);
              }
            }
            var combined = genericCssText || '';
            if (extraSelectors.length > 0) {
              combined += '\n' + extraSelectors.join(', ') + ' { display: none !important; visibility: hidden !important; height: 0 !important; overflow: hidden !important; pointer-events: none !important; }';
            }
            return combined;
          };
          var cssText = buildEffectiveCss();
          var injectCosmeticStyle = function() {
            try {
              if (cssText && !document.getElementById('netcruiser-ubo-cosmetic')) {
                var style = document.createElement('style');
                style.id = 'netcruiser-ubo-cosmetic';
                style.type = 'text/css';
                style.textContent = cssText;
                (document.head || document.documentElement).appendChild(style);
              }
            } catch(_) {}
          };

          var skipVideoAds = function() {
            try {
              var skipBtns = document.querySelectorAll('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, .videoAdUiSkipButton, [class*="skip-ad-button"], [aria-label*="Skip ad" i]');
              for (var b = 0; b < skipBtns.length; b++) {
                try { skipBtns[b].click(); } catch(_) {}
              }
              var adPlayer = document.querySelector('.ad-showing video, .ad-interrupting video');
              if (adPlayer) {
                adPlayer.muted = true;
                if (isFinite(adPlayer.duration) && adPlayer.duration > 0.2) {
                  adPlayer.currentTime = adPlayer.duration - 0.05;
                }
              }
            } catch(_) {}
          };

          var cleanClickjackOverlays = function() {
            try {
              var vw = window.innerWidth || 0;
              var vh = window.innerHeight || 0;
              if (vw === 0 || vh === 0) return;
              var candidates = document.querySelectorAll('body > div, body > a');
              for (var idx = 0; idx < candidates.length && idx < 40; idx++) {
                var el = candidates[idx];
                if (!el || el.id === 'netcruiser-ubo-cosmetic') continue;
                var cs = window.getComputedStyle(el);
                if (!cs) continue;
                var zi = parseInt(cs.zIndex, 10);
                if ((cs.position === 'fixed' || cs.position === 'absolute') && zi >= 9999) {
                  var r = el.getBoundingClientRect();
                  var coversMost = r.width >= vw * 0.85 && r.height >= vh * 0.85;
                  var isEmptyOrTransparent = (el.textContent || '').trim().length === 0 && parseFloat(cs.opacity || '1') < 0.25;
                  if (coversMost && isEmptyOrTransparent) {
                    el.style.setProperty('display', 'none', 'important');
                    el.style.setProperty('pointer-events', 'none', 'important');
                  }
                }
              }
            } catch(_) {}
          };

          var runDomSweep = function() {
            injectCosmeticStyle();
            if ($uboActive) skipVideoAds();
            if ($uboActive || $adblockActive) cleanClickjackOverlays();
          };

          if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', runDomSweep, { once: true });
          } else {
            runDomSweep();
          }

          var sweepScheduled = false;
          var observer = new MutationObserver(function(mutations) {
            if (sweepScheduled) return;
            var relevant = false;
            for (var m = 0; m < mutations.length; m++) {
              var mut = mutations[m];
              if ((mut.addedNodes && mut.addedNodes.length > 0) || mut.type === 'attributes') {
                relevant = true;
                break;
              }
            }
            if (!relevant) return;
            sweepScheduled = true;
            requestAnimationFrame(function() {
              sweepScheduled = false;
              runDomSweep();
            });
          });
          var rootNode = document.documentElement || document;
          if (rootNode) {
            observer.observe(rootNode, { childList: true, subtree: true, attributes: true, attributeFilter: ['class'] });
          }
        } catch(_) {}
      })();
    """.trimIndent()
  }

  fun buildCosmeticFallbackScript(cosmeticSelectors: List<String>): String {
    val css = buildCosmeticCss(cosmeticSelectors)
    return """
      (function() {
        try {
          if (!document.getElementById('netcruiser-ubo-cosmetic')) {
            var style = document.createElement('style');
            style.id = 'netcruiser-ubo-cosmetic';
            style.type = 'text/css';
            style.textContent = ${JSONObject.quote(css)};
            (document.head || document.documentElement).appendChild(style);
          }
          var skipBtns = document.querySelectorAll('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, .videoAdUiSkipButton, [class*="skip-ad-button"]');
          for (var i = 0; i < skipBtns.length; i++) {
            try { skipBtns[i].click(); } catch(_) {}
          }
          var adPlayer = document.querySelector('.ad-showing video, .ad-interrupting video');
          if (adPlayer) {
            adPlayer.muted = true;
            if (isFinite(adPlayer.duration) && adPlayer.duration > 0.2) {
              adPlayer.currentTime = adPlayer.duration - 0.05;
            }
          }
        } catch(_) {}
      })();
    """.trimIndent()
  }

  private fun buildCosmeticCss(selectors: List<String>): String {
    if (selectors.isEmpty()) return ""
    val joined = selectors.joinToString(",\n")
    return """
      $joined {
        display: none !important;
        visibility: hidden !important;
        height: 0 !important;
        min-height: 0 !important;
        max-height: 0 !important;
        overflow: hidden !important;
        pointer-events: none !important;
      }
      html.fc-ab-root,
      body.fc-ab-root {
        overflow: auto !important;
      }
    """.trimIndent()
  }

  private fun buildCosmeticRulesJson(rules: List<UBlockCosmeticRule>): String {
    if (rules.isEmpty()) return "[]"
    val arr = JSONArray()
    for (r in rules) {
      val obj = JSONObject()
      obj.put("i", JSONArray(r.includeDomains.toList()))
      obj.put("e", JSONArray(r.excludeDomains.toList()))
      obj.put("s", r.selector)
      arr.put(obj)
    }
    return arr.toString()
  }

  private fun buildScriptletInvocations(
    scriptlets: List<UBlockScriptletRule>,
    exceptions: List<UBlockScriptletRule>,
  ): String {
    if (scriptlets.isEmpty()) return ""
    val excByKey = exceptions.groupBy { "${it.name}|${it.args.joinToString("|")}" }
    val sb = StringBuilder()
    for (s in scriptlets) {
      val call =
        when (s.name) {
          "set", "set-constant" -> {
            val prop = s.args.getOrNull(0) ?: continue
            val valArg = s.args.getOrNull(1) ?: "undefined"
            "__uboSetConstant(${JSONObject.quote(prop)}, ${JSONObject.quote(valArg)});"
          }
          "aopr", "abort-on-property-read" -> {
            val prop = s.args.getOrNull(0) ?: continue
            "__uboAopr(${JSONObject.quote(prop)});"
          }
          "json-prune" -> {
            val paths = s.args.getOrNull(0) ?: continue
            "__uboInstallJsonPrune(${JSONObject.quote(paths)});"
          }
          "nowoif", "no-window-open-if" -> "__uboInstallNowoif();"
          "nofab", "fuckadblock" -> "__uboNofab();"
          else -> continue
        }
      val key = "${s.name}|${s.args.joinToString("|")}"
      val scopedExceptions = excByKey[key].orEmpty()
      val needsScopeCheck =
        s.includeDomains.isNotEmpty() || s.excludeDomains.isNotEmpty() || scopedExceptions.isNotEmpty()
      if (!needsScopeCheck) {
        sb.append(call).append('\n')
      } else {
        val incJson = JSONArray(s.includeDomains.toList()).toString()
        val excJson = JSONArray(s.excludeDomains.toList()).toString()
        val excCheck =
          if (scopedExceptions.isEmpty()) {
            ""
          } else {
            scopedExceptions.joinToString(" || ") { ex ->
              "__uboScopeMatches(host, ${JSONArray(ex.includeDomains.toList())}, ${JSONArray(ex.excludeDomains.toList())})"
            }
          }
        sb.append("if (__uboScopeMatches(host, $incJson, $excJson)")
        if (excCheck.isNotEmpty()) sb.append(" && !($excCheck)")
        sb.append(") { ").append(call).append(" }\n")
      }
    }
    return sb.toString()
  }
}
