package com.example.browser.media

internal object MediaSnifferDomScript {

  val domSnifferScript: String =
    """
    (function() {
      function classifySrc(src) {
        var low = (src || '').toLowerCase();
        if (low.indexOf('.m3u8') !== -1) return 'STREAM_HLS';
        if (low.indexOf('.mpd') !== -1) return 'STREAM_DASH';
        if (low.indexOf('.m3u') !== -1 || low.indexOf('.pls') !== -1 || low.indexOf('.xspf') !== -1) return 'PLAYLIST';
        if (low.indexOf('.mp3') !== -1 || low.indexOf('.m4a') !== -1 || low.indexOf('.aac') !== -1 || low.indexOf('.ogg') !== -1 || low.indexOf('.opus') !== -1 || low.indexOf('.flac') !== -1) return 'AUDIO';
        return 'VIDEO';
      }

      function isMediaLink(href) {
        var low = (href || '').toLowerCase().split('?')[0].split('#')[0];
        return /\.(mp4|webm|mkv|mov|m4v|3gp|avi|flv|m3u8|mpd|m3u|pls|xspf)$/.test(low);
      }

      function resolveAbsolute(raw, baseUri) {
        if (!raw) return '';
        try { return new URL(raw, baseUri || location.href).href; } catch (e) { return raw; }
      }

      function isLikelyJunkOrAdUrl(rawUrl) {
        var low = (rawUrl || '').toLowerCase();
        if (!low) return true;
        if (/\.(?:jpg|jpeg|png|gif|webp|svg|ico|bmp|avif)(?:$|[?#])/.test(low)) return true;
        if (/[?&](?:adformat|ad_type|adunit|ad_break|adtag|vast|vpaid|preroll|midroll|postroll|preview=1|thumbnail=(?:1|true)|thumb=(?:1|true)|format=thumb|size=thumb)/.test(low)) return true;
        if (/(?:^|[/_.\-])(?:thumb(?:nail)?s?|thumbs?|preview(?:s|_clip|_video)?|teaser|storyboard|sprite|poster|avatar|banner|sticker|emoji|reaction|favicon|spinner|placeholder|loading|intro_loop|hover_preview|video_preview|mini_preview|micro|bumper|preroll|midroll|postroll|commercial|sponsored|ad_clip|advideo|adbreak|vast|vpaid|doubleclick|googlesyndication|googleads|pagead|adservice|adsystem)(?:$|[/_.\-\d])/.test(low)) {
          return true;
        }
        return false;
      }

      function isLikelyJunkVideoElement(v) {
        try {
          var dur = v.duration;
          if (isFinite(dur) && dur > 0 && dur < 4) return true;
          if (v.muted && v.loop && !v.controls && (!isFinite(dur) || dur <= 12)) return true;
          if (v.getBoundingClientRect) {
            var r = v.getBoundingClientRect();
            if (r.width > 0 && r.height > 0 && (r.width < 140 || r.height < 80)) return true;
          }
          var adPattern = /(?:^|[\s_-])(?:ad|ads|adslot|ad-container|ad-wrapper|preroll|midroll|postroll|sponsor|sponsored|promo|vast|vpaid|ima-ad|video-ads|ytp-ad|thumb|thumbnail|hover-preview|preview-video)(?:$|[\s_-])/i;
          var cur = v;
          for (var depth = 0; cur && depth < 5; depth++) {
            var idCls = ((cur.id || '') + ' ' + (typeof cur.className === 'string' ? cur.className : '')).trim();
            if (idCls && adPattern.test(idCls)) return true;
            if (cur.hasAttribute && (cur.hasAttribute('data-ad') || cur.hasAttribute('data-ad-slot') || cur.hasAttribute('data-vast'))) return true;
            cur = cur.parentElement;
          }
        } catch (e) {}
        return false;
      }

      function addCandidate(out, seen, rawUrl, baseUri, title, poster, duration, contentLength) {
        var url = resolveAbsolute(rawUrl, baseUri);
        if (!url || url.startsWith('blob:') || url.startsWith('data:')) return;
        if (!url.startsWith('http://') && !url.startsWith('https://')) return;
        if (isLikelyJunkOrAdUrl(url)) return;
        if (duration && duration > 0 && duration < 4) return;
        if (contentLength && contentLength > 0 && contentLength < 1048576) return;
        var kind = classifySrc(url);
        if (kind === 'AUDIO') return;
        if (seen[url]) return;
        seen[url] = true;
        out.push({
          url: url,
          kind: kind,
          title: title || 'Web Video',
          poster: poster || '',
          duration: duration || 0,
          contentLength: contentLength || 0
        });
      }

      function scanDoc(doc, out, seen, baseTitle) {
        try {
          var baseUri = doc.baseURI || location.href;
          var videos = doc.querySelectorAll('video');
          videos.forEach(function(v, idx) {
            if (isLikelyJunkVideoElement(v)) return;
            var candidates = [
              v.currentSrc, v.src,
              v.getAttribute('data-src'), v.getAttribute('data-mp4'),
              v.getAttribute('data-video'), v.getAttribute('data-hls'),
              v.getAttribute('data-stream'), v.getAttribute('data-url')
            ];
            v.querySelectorAll('source').forEach(function(s) {
              candidates.push(s.src, s.getAttribute('src'), s.getAttribute('data-src'));
            });
            var setup = v.getAttribute('data-setup');
            if (setup) {
              try {
                var parsed = JSON.parse(setup);
                if (parsed && Array.isArray(parsed.sources)) {
                  parsed.sources.forEach(function(srcObj) { if (srcObj && srcObj.src) candidates.push(srcObj.src); });
                }
              } catch (e) {}
            }
            var dur = isFinite(v.duration) ? Math.floor(v.duration) : 0;
            candidates.forEach(function(src) {
              addCandidate(out, seen, src, baseUri, baseTitle + (videos.length > 1 ? ' #' + (idx + 1) : ''), v.poster || '', dur, 0);
            });
          });

          doc.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"], meta[name="twitter:player:stream"]').forEach(function(m) {
            if (m && m.content) {
              addCandidate(out, seen, m.content, baseUri, baseTitle, '', 0, 0);
            }
          });

          doc.querySelectorAll('[data-mp4], [data-video], [data-stream], [data-file], [data-hls], [data-video-url]').forEach(function(el) {
            ['data-mp4', 'data-video', 'data-stream', 'data-file', 'data-hls', 'data-video-url'].forEach(function(attr) {
              var val = el.getAttribute(attr);
              if (val) {
                addCandidate(out, seen, val, baseUri, baseTitle, '', 0, 0);
              }
            });
          });

          doc.querySelectorAll('a[href]').forEach(function(a) {
            var href = a.href;
            if (href && isMediaLink(href)) {
              var linkTitle = (a.innerText || a.title || '').trim();
              addCandidate(out, seen, href, baseUri, linkTitle || baseTitle, '', 0, 0);
            }
          });

          var scannedScripts = window.__netcruiserScannedScripts || (window.WeakSet ? new WeakSet() : null);
          window.__netcruiserScannedScripts = scannedScripts;
          var urlPattern = /https?:\/\/[^"'\s<>\\]+(?:\.(?:mp4|webm|mkv|mov|m4v|m3u8|mpd)|videoplayback\?[^"'\s<>\\]+|googlevideo\.com\/videoplayback[^"'\s<>\\]*)(?:\?[^"'\s<>\\]*)?/gi;
          doc.querySelectorAll('script:not([src])').forEach(function(sc) {
            if (scannedScripts && scannedScripts.has(sc)) return;
            var txt = sc.textContent || '';
            if (scannedScripts && txt.length > 0) scannedScripts.add(sc);
            if (txt.length > 0 && txt.length < 500000) {
              if (txt.indexOf('ytInitialPlayerResponse') !== -1 || txt.indexOf('streamingData') !== -1) {
                try {
                  var jsonIdx = txt.indexOf('ytInitialPlayerResponse');
                  if (jsonIdx !== -1) {
                    var eqIdx = txt.indexOf('=', jsonIdx);
                    if (eqIdx !== -1) {
                      var sub = txt.substring(eqIdx + 1).trim();
                      if (sub.charAt(0) === '{') {
                        var braceCount = 0;
                        var endIdx = 0;
                        for (var i = 0; i < sub.length; i++) {
                          if (sub.charAt(i) === '{') braceCount++;
                          else if (sub.charAt(i) === '}') braceCount--;
                          if (braceCount === 0) {
                            endIdx = i + 1;
                            break;
                          }
                        }
                        if (endIdx > 0) {
                          var playerResp = JSON.parse(sub.substring(0, endIdx));
                          var sData = playerResp && playerResp.streamingData;
                          var vTitle = (playerResp.videoDetails && playerResp.videoDetails.title) || baseTitle;
                          var vDuration = (playerResp.videoDetails && parseInt(playerResp.videoDetails.lengthSeconds)) || 0;
                          if (sData) {
                            var formats = (sData.formats || []).concat(sData.adaptiveFormats || []);
                            formats.forEach(function(f) {
                              if (f && f.url) {
                                var fLen = f.contentLength ? parseInt(f.contentLength, 10) : 0;
                                var fDur = f.approxDurationMs ? Math.floor(parseInt(f.approxDurationMs, 10) / 1000) : vDuration;
                                addCandidate(out, seen, f.url, baseUri, vTitle, '', fDur, fLen);
                              }
                            });
                            if (sData.hlsManifestUrl) addCandidate(out, seen, sData.hlsManifestUrl, baseUri, vTitle, '', vDuration, 0);
                            if (sData.dashManifestUrl) addCandidate(out, seen, sData.dashManifestUrl, baseUri, vTitle, '', vDuration, 0);
                          }
                        }
                      }
                    }
                  }
                } catch (e) {}
              }
              if ((sc.type || '').indexOf('ld+json') !== -1) {
                try {
                  var ld = JSON.parse(txt);
                  var arr = Array.isArray(ld) ? ld : [ld];
                  arr.forEach(function(entry) {
                    if (entry && entry.contentUrl) addCandidate(out, seen, entry.contentUrl, baseUri, entry.name || baseTitle, entry.thumbnailUrl || '', 0, 0);
                  });
                } catch (e) {}
              }
              var clean = txt.replace(/\\\//g, '/').replace(/\\u002F/gi, '/').replace(/\\u0026/gi, '&');
              var m;
              while ((m = urlPattern.exec(clean)) !== null) {
                addCandidate(out, seen, m[0], baseUri, baseTitle, '', 0, 0);
              }
            }
          });
        } catch (e) {}
      }

      function postNetCruiserMessage(type, payload) {
        try {
          if (window.NetCruiserMediaChannel && typeof window.NetCruiserMediaChannel.postMessage === 'function') {
            window.NetCruiserMediaChannel.postMessage(JSON.stringify({ type: type, payload: payload }));
            return true;
          }
          if (window.NetCruiserMediaBridge) {
            if (type === 'mediaFound' && window.NetCruiserMediaBridge.onMediaFound) {
              window.NetCruiserMediaBridge.onMediaFound(JSON.stringify(payload));
              return true;
            }
            if (type === 'touchTarget' && window.NetCruiserMediaBridge.onTouchTargetDetected) {
              window.NetCruiserMediaBridge.onTouchTargetDetected(JSON.stringify(payload));
              return true;
            }
            if (type === 'loginFormDetected' && window.NetCruiserMediaBridge.onLoginFormDetected) {
              window.NetCruiserMediaBridge.onLoginFormDetected(!!(payload && payload.hasLoginForm));
              return true;
            }
          }
        } catch (e) {}
        return false;
      }

      function emitDynamicUrl(url) {
        try {
          if (!url || typeof url !== 'string') return;
          var abs = resolveAbsolute(url, location.href);
          if (isMediaLink(abs) && !isLikelyJunkOrAdUrl(abs)) {
            var kind = classifySrc(abs);
            if (kind !== 'AUDIO') {
              postNetCruiserMessage('mediaFound', [{
                url: abs,
                kind: kind,
                title: document.title || location.hostname || 'Web Video',
                poster: '',
                duration: 0,
                contentLength: 0
              }]);
            }
          }
        } catch (e) {}
      }

      if (!window.__netcruiserNetworkHooked) {
        window.__netcruiserNetworkHooked = true;
        try {
          var origFetch = window.fetch;
          if (origFetch) {
            window.fetch = function(input) {
              try {
                var u = typeof input === 'string' ? input : (input && input.url);
                emitDynamicUrl(u);
              } catch (e) {}
              return origFetch.apply(this, arguments);
            };
          }
          var origOpen = XMLHttpRequest.prototype.open;
          if (origOpen) {
            XMLHttpRequest.prototype.open = function(method, url) {
              try { emitDynamicUrl(url); } catch (e) {}
              return origOpen.apply(this, arguments);
            };
          }
        } catch (e) {}
      }

      function checkLoginFormInDoc(doc) {
        try {
          if (!doc || !doc.querySelector) return false;
          if (doc.querySelector('input[type="password"], input[autocomplete="current-password" i], input[autocomplete="new-password" i], input[autocomplete="username" i]')) {
            return true;
          }
          var forms = doc.querySelectorAll('form');
          for (var i = 0; i < forms.length; i++) {
            var action = (forms[i].getAttribute('action') || '').toLowerCase();
            var clsId = ((forms[i].id || '') + ' ' + (typeof forms[i].className === 'string' ? forms[i].className : '')).toLowerCase();
            if (/(?:login|signin|sign-in|log-in|auth)/.test(action) || /(?:login|signin|sign-in)/.test(clsId)) {
              if (forms[i].querySelector('input:not([type="hidden"]):not([type="submit"]):not([type="button"])')) {
                return true;
              }
            }
          }
        } catch (e) {}
        return false;
      }

      window.__netcruiserCheckLoginForm = function() {
        try {
          var hasLogin = checkLoginFormInDoc(document);
          if (!hasLogin) {
            var frames = document.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
              try {
                if (frames[i].contentDocument && checkLoginFormInDoc(frames[i].contentDocument)) {
                  hasLogin = true;
                  break;
                }
              } catch (e) {}
            }
          }
          if (window.__netcruiserHasLoginForm !== hasLogin) {
            window.__netcruiserHasLoginForm = hasLogin;
            postNetCruiserMessage('loginFormDetected', { hasLoginForm: hasLogin });
          }
        } catch (e) {}
      };

      window.__netcruiserScanMedia = function() {
        try {
          window.__netcruiserCheckLoginForm();
          var found = [];
          var seen = {};
          var pageTitle = document.title || location.hostname || 'Web Video';
          scanDoc(document, found, seen, pageTitle);
          var frames = document.querySelectorAll('iframe');
          frames.forEach(function(f) {
            try {
              if (f.contentDocument) scanDoc(f.contentDocument, found, seen, pageTitle);
            } catch (e) {}
          });
          if (found.length > 0) {
            postNetCruiserMessage('mediaFound', found.slice(0, 40));
          }
        } catch (e) {}
      };

      if (!window.__netcruiserSnifferActive) {
        window.__netcruiserSnifferActive = true;
        document.addEventListener('play', window.__netcruiserScanMedia, true);
        document.addEventListener('loadedmetadata', window.__netcruiserScanMedia, true);
        document.addEventListener('focusin', function(e) {
          var t = e && e.target;
          if (t && t.tagName && t.tagName.toUpperCase() === 'INPUT') {
            window.__netcruiserCheckLoginForm();
          }
        }, true);
        if (window.MutationObserver && document.body) {
          var obs = new MutationObserver(function() {
            clearTimeout(window.__netcruiserDebounce);
            window.__netcruiserDebounce = setTimeout(window.__netcruiserScanMedia, 600);
          });
          obs.observe(document.body, { childList: true, subtree: true });
        }
      }

      if (!window.__netcruiserContextTouchHooked) {
        window.__netcruiserContextTouchHooked = true;
        window.__netcruiserHadTouchTarget = false;
        function inspectTouchContext(target, clientX, clientY) {
          try {
            var linkUrl = '', linkText = '', imageUrl = '', mediaUrl = '', mediaTitle = '';
            var els = [];
            if (typeof clientX === 'number' && typeof clientY === 'number' && document.elementsFromPoint) {
              els = Array.prototype.slice.call(document.elementsFromPoint(clientX, clientY) || []);
            }
            if (target && els.indexOf(target) === -1) els.unshift(target);
            for (var i = 0; i < els.length; i++) {
              var el = els[i];
              if (!el || !el.tagName) continue;
              var tag = el.tagName.toUpperCase();
              if (!linkUrl) {
                var a = tag === 'A' ? el : (el.closest ? el.closest('a[href]') : null);
                if (a && a.href) {
                  linkUrl = a.href;
                  linkText = (a.innerText || a.getAttribute('aria-label') || a.title || '').trim();
                }
              }
              if (!imageUrl && tag === 'IMG' && (el.currentSrc || el.src)) {
                imageUrl = el.currentSrc || el.src;
              }
              if (!mediaUrl && (tag === 'VIDEO' || tag === 'AUDIO')) {
                var src = el.currentSrc || el.src;
                if (!src && el.querySelector) {
                  var s = el.querySelector('source[src]');
                  if (s) src = s.src || s.getAttribute('src') || '';
                }
                if (src) {
                  mediaUrl = src;
                  mediaTitle = el.getAttribute('title') || el.getAttribute('aria-label') || document.title || '';
                }
                if (!imageUrl && el.poster) imageUrl = el.poster;
              }
            }
            var hasTarget = !!(linkUrl || imageUrl || mediaUrl);
            if (!hasTarget && !window.__netcruiserHadTouchTarget) return;
            window.__netcruiserHadTouchTarget = hasTarget;
            if (hasTarget) {
              postNetCruiserMessage('touchTarget', {
                linkUrl: linkUrl || '',
                linkText: linkText || '',
                imageUrl: imageUrl || '',
                mediaUrl: mediaUrl || '',
                mediaTitle: mediaTitle || ''
              });
            }
          } catch (e) {}
        }
        document.addEventListener('touchstart', function(e) {
          var t = e.touches && e.touches[0];
          inspectTouchContext(e.target, t ? t.clientX : null, t ? t.clientY : null);
        }, { capture: true, passive: true });
        document.addEventListener('contextmenu', function(e) {
          inspectTouchContext(e.target, e.clientX, e.clientY);
        }, { capture: true, passive: true });
      }
      window.__netcruiserScanMedia();
      setTimeout(window.__netcruiserScanMedia, 1000);
    })();
    """
      .trimIndent()
}
