package com.jarves.mh.codebridge.browser

import com.jarves.mh.codebridge.settings.CodeBridgeSiteCalibration
import org.json.JSONArray

/**
 * Read-only diagnostic probe. It never clicks, edits, hides, removes, or
 * installs handlers in the page, and it exposes no native bridge.
 */
object BrowserDiagnosticScript {
    fun script(adapter: CodeBridgeSiteAdapter, calibration: CodeBridgeSiteCalibration): String {
        fun selectors(calibrated: String, defaults: List<String>): List<String> =
            listOf(calibrated.trim()).filter { it.isNotBlank() } + defaults
        return BODY
            .replace(
                "__CB_COMPOSER_SELECTORS__",
                JSONArray(selectors(calibration.composerSelector, adapter.composerSelectors)).toString(),
            )
            .replace(
                "__CB_SEND_SELECTORS__",
                JSONArray(selectors(calibration.sendSelector, adapter.sendSelectors)).toString(),
            )
            .replace(
                "__CB_RESPONSE_SELECTORS__",
                JSONArray(selectors(calibration.responseSelector, adapter.responseSelectors)).toString(),
            )
            .replace("__CB_GENERATING_SELECTORS__", JSONArray(adapter.generatingSelectors).toString())
    }

    private val BODY = """
        (function() {
          const composerSelectors = __CB_COMPOSER_SELECTORS__;
          const sendSelectors = __CB_SEND_SELECTORS__;
          const responseSelectors = __CB_RESPONSE_SELECTORS__;
          const generatingSelectors = __CB_GENERATING_SELECTORS__;
          const body = document.body;
          const root = document.documentElement;
          function styleOf(el) {
            try { return window.getComputedStyle(el); } catch (e) { return null; }
          }
          function rectOf(el) {
            try { return el.getBoundingClientRect(); }
            catch (e) { return {left:0,right:0,top:0,bottom:0,width:0,height:0}; }
          }
          function intersects(rect) {
            return rect.right > 0 && rect.bottom > 0 &&
              rect.left < window.innerWidth && rect.top < window.innerHeight &&
              Math.min(rect.right, window.innerWidth) - Math.max(rect.left, 0) > 2 &&
              Math.min(rect.bottom, window.innerHeight) - Math.max(rect.top, 0) > 2;
          }
          function painted(el) {
            const style = styleOf(el);
            const rect = rectOf(el);
            return !!style && style.display !== 'none' && style.visibility !== 'hidden' &&
              Number(style.opacity || '1') > 0.05 && rect.width > 2 && rect.height > 2;
          }
          function labelOf(el) {
            return [
              el.getAttribute && el.getAttribute('aria-label'),
              el.getAttribute && el.getAttribute('title'),
              el.getAttribute && el.getAttribute('data-testid'),
              el.id,
              typeof el.className === 'string' ? el.className : '',
              (el.textContent || '').trim().slice(0, 100)
            ].filter(Boolean).join(' ').slice(0, 180);
          }
          function querySelectors(selectors) {
            const found = [];
            const seen = new Set();
            selectors.forEach(selector => {
              try {
                document.querySelectorAll(selector).forEach(el => {
                  if (!seen.has(el)) { seen.add(el); found.push(el); }
                });
              } catch (e) {}
            });
            return found;
          }
          function coveredBy(el, rect) {
            if (!intersects(rect)) return null;
            const x = Math.min(window.innerWidth - 1, Math.max(0, rect.left + rect.width / 2));
            const y = Math.min(window.innerHeight - 1, Math.max(0, rect.top + rect.height / 2));
            try {
              const top = document.elementFromPoint(x, y);
              if (!top || top === el || el.contains(top) || top.contains(el)) return null;
              return (top.tagName || 'element').toLowerCase() + ' ' + labelOf(top);
            } catch (e) { return null; }
          }
          function describe(kind, el, composer) {
            const style = styleOf(el);
            const rect = rectOf(el);
            const editable = el.isContentEditable === true ||
              /^(TEXTAREA|INPUT)$/.test(el.tagName || '') ||
              el.getAttribute('role') === 'textbox';
            let associated = false;
            if (composer && el !== composer) {
              try {
                associated = !!(
                  (el.closest && composer.closest &&
                    el.closest('form,fieldset') &&
                    el.closest('form,fieldset') === composer.closest('form,fieldset')) ||
                  Math.abs((rect.top + rect.bottom) / 2 -
                    ((rectOf(composer).top + rectOf(composer).bottom) / 2)) < 160
                );
              } catch (e) {}
            }
            return {
              kind: kind,
              tagName: (el.tagName || '').toLowerCase(),
              role: el.getAttribute('role') || '',
              label: labelOf(el),
              placeholder: el.getAttribute('placeholder') || '',
              // Input type only (email/password/tel/...). The diagnostic
              // probe never reads entered text or any credential content.
              inputType: (el.getAttribute && el.getAttribute('type') || '').toLowerCase(),
              color: style ? style.color : '',
              backgroundColor: style ? style.backgroundColor : '',
              left: rect.left, top: rect.top, right: rect.right, bottom: rect.bottom,
              width: rect.width, height: rect.height,
              display: style ? style.display : '',
              visibility: style ? style.visibility : '',
              opacity: style ? Number(style.opacity || '1') : 0,
              insideViewport: rect.left >= 0 && rect.top >= 0 &&
                rect.right <= window.innerWidth && rect.bottom <= window.innerHeight,
              intersectsViewport: intersects(rect),
              nonZeroDimensions: rect.width > 2 && rect.height > 2,
              disabled: !!el.disabled || el.getAttribute('aria-disabled') === 'true',
              editable: editable,
              coveredBy: coveredBy(el, rect),
              associatedWithComposer: associated
            };
          }
          const all = body ? Array.from(body.querySelectorAll('*')) : [];
          const visible = all.filter(painted);
          const inViewport = visible.filter(el => intersects(rectOf(el)));
          const interactiveSelector =
            "input,button,a[href],textarea,select,[role='button'],[contenteditable='true']";
          const interactive = body ? Array.from(body.querySelectorAll(interactiveSelector)) : [];
          const editableSelector =
            "textarea,input:not([type='hidden']),[contenteditable='true'],[role='textbox']";
          const editable = body ? Array.from(body.querySelectorAll(editableSelector)) : [];
          let inViewportTextLength = 0;
          if (body) {
            const walker = document.createTreeWalker(body, NodeFilter.SHOW_TEXT);
            let node;
            while ((node = walker.nextNode())) {
              const text = (node.nodeValue || '').trim();
              const parent = node.parentElement;
              if (!text || !parent || !painted(parent)) continue;
              if (intersects(rectOf(parent))) {
                inViewportTextLength += text.length;
                if (inViewportTextLength > 10000) break;
              }
            }
          }
          const composers = querySelectors(composerSelectors);
          const sends = querySelectors(sendSelectors).filter(el => {
            const label = labelOf(el).toLowerCase();
            const exactSubmit = el.id === 'composer-submit-button' ||
              ['send-button','composer-submit-button'].includes(
                (el.getAttribute && el.getAttribute('data-testid') || '').toLowerCase());
            if (exactSubmit) return true;
            const inDialog = !!(el.closest && el.closest(
              "dialog,[role='dialog'],[role='alertdialog'],.mobile-auth-dialog,[class*='auth-dialog']"
            ));
            return !inDialog &&
              !/(^|\b)(close|ignore|continue|phone|login|sign in|log in)(\b|$)|إغلاق|تجاهل|المتابعة|الهاتف|تسجيل الدخول/.test(label);
          });
          const responses = querySelectors(responseSelectors);
          const composerForAssociation = composers.find(el => painted(el) && intersects(rectOf(el))) || null;
          // Auth controls are described for rendering diagnosis only. This
          // intentionally reads type/placeholder/labels/styles/geometry,
          // never entered text, passwords, cookies, or tokens.
          function authKind(el) {
            const tag = (el.tagName || '').toUpperCase();
            const type = (el.getAttribute && el.getAttribute('type') || '').toLowerCase();
            const label = labelOf(el).toLowerCase();
            if (tag === 'INPUT') return 'AUTH_INPUT';
            if (/cookie|necessary cookies|accept all|ملفات تعريف|الكوكيز/.test(label)) {
              return 'AUTH_COOKIE_CONTROL';
            }
            if (tag === 'A') return 'AUTH_LINK';
            return 'AUTH_BUTTON';
          }
          function isAuthControl(el) {
            const tag = (el.tagName || '').toUpperCase();
            const type = (el.getAttribute && el.getAttribute('type') || '').toLowerCase();
            const label = (labelOf(el) + ' ' +
              (el.getAttribute && el.getAttribute('placeholder') || '') + ' ' +
              (el.getAttribute && el.getAttribute('autocomplete') || '') + ' ' +
              (el.getAttribute && el.getAttribute('name') || '')).toLowerCase();
            if (tag === 'INPUT') {
              return ['email','password','tel','text','number'].includes(type) &&
                (loginPathForAuth || /email|phone|password|username|otp|code|البريد|الهاتف|كلمة المرور|رمز/.test(label));
            }
            return /google|apple|sign in|log in|login|sign up|register|forgot|continue|cookie|necessary cookies|accept all|تسجيل|دخول|حساب|نسيت|المتابعة|ملفات تعريف|الكوكيز/.test(label);
          }
          const loginPathForAuth = /(login|signin|sign-in|auth|oauth)/.test(
            location.pathname.toLowerCase());
          const authControls = body ? Array.from(new Set(Array.from(body.querySelectorAll(
            "input,button,a[href],[role='button']"
          )).filter(isAuthControl))) : [];
          const elements = []
            .concat(composers.slice(0, 12).map(el => describe('COMPOSER', el, null)))
            .concat(sends.slice(0, 12).map(el => describe('SEND', el, composerForAssociation)))
            .concat(responses.slice(0, 12).map(el => describe('RESPONSE', el, null)))
            .concat(authControls.slice(0, 20).map(el => describe(authKind(el), el, null)));
          function covers(overlayRect, targets) {
            return targets.some(el => {
              const rect = rectOf(el);
              const x = rect.left + rect.width / 2;
              const y = rect.top + rect.height / 2;
              return x >= overlayRect.left && x <= overlayRect.right &&
                y >= overlayRect.top && y <= overlayRect.bottom;
            });
          }
          const overlays = all.filter(el => {
            const style = styleOf(el);
            const rect = rectOf(el);
            if (!style || !intersects(rect)) return false;
            // ChatGPT's sticky <main>/<footer> app layout is not an overlay.
            if (/^(MAIN|FOOTER|HEADER|NAV)$/.test(el.tagName || '')) return false;
            if (/^(main|banner|contentinfo|navigation)$/.test(
              (el.getAttribute && el.getAttribute('role') || '').toLowerCase())) return false;
            const areaRatio = (rect.width * rect.height) /
              Math.max(1, window.innerWidth * window.innerHeight);
            const z = parseInt(style.zIndex, 10);
            return (style.position === 'fixed' || style.position === 'sticky') &&
              areaRatio >= 0.35 &&
              style.display !== 'none' && style.visibility !== 'hidden' &&
              (areaRatio >= 0.7 || (!isNaN(z) && z >= 100) ||
                /modal|backdrop|overlay|dialog|loading|challenge|captcha/i.test(labelOf(el)));
          }).slice(0, 12).map(el => {
            const style = styleOf(el);
            const rect = rectOf(el);
            return {
              tagName: (el.tagName || '').toLowerCase(),
              role: el.getAttribute('role') || '',
              label: labelOf(el),
              left: rect.left, top: rect.top, width: rect.width, height: rect.height,
              viewportAreaRatio: (rect.width * rect.height) /
                Math.max(1, window.innerWidth * window.innerHeight),
              position: style.position,
              zIndex: style.zIndex,
              opacity: Number(style.opacity || '1'),
              backgroundColor: style.backgroundColor,
              pointerEvents: style.pointerEvents,
              coversComposer: covers(rect, composers),
              coversAuthControl: covers(rect, authControls)
            };
          });
          const bodyText = (body && body.innerText || '').slice(0, 8000).toLowerCase();
          const path = location.pathname.toLowerCase();
          const loginDetected = /(login|signin|sign-in|auth|oauth)/.test(path) ||
            !!document.querySelector("input[type='password']") ||
            /(sign in to continue|log in to continue|تسجيل الدخول للمتابعة)/.test(bodyText);
          const captchaDetected = /(captcha|challenge|verify you are human|checking your browser|turnstile)/.test(path + ' ' + bodyText) ||
            !!document.querySelector(
              "iframe[src*='turnstile'],iframe[src*='captcha'],iframe[src*='challenge']," +
              "[class*='turnstile'],[class*='captcha'],[id*='captcha']"
            );
          const generating = generatingSelectors.some(selector => {
            try {
              return Array.from(document.querySelectorAll(selector))
                .some(el => painted(el) && intersects(rectOf(el)));
            } catch (e) { return false; }
          });
          const activeElement = document.activeElement || null;
          let documentHasFocus = false;
          try { documentHasFocus = document.hasFocus(); } catch (e) {}
          let resourceTimingCount = 0;
          try { resourceTimingCount = performance.getEntriesByType('resource').length; } catch (e) {}
          let shadowRootCount = 0;
          all.forEach(el => { try { if (el.shadowRoot) shadowRootCount++; } catch (e) {} });
          return JSON.stringify({
            innerWidth: Math.round(window.innerWidth || 0),
            innerHeight: Math.round(window.innerHeight || 0),
            outerWidth: Math.round(window.outerWidth || 0),
            outerHeight: Math.round(window.outerHeight || 0),
            devicePixelRatio: window.devicePixelRatio || 0,
            documentClientWidth: root ? root.clientWidth : 0,
            documentClientHeight: root ? root.clientHeight : 0,
            bodyClientWidth: body ? body.clientWidth : 0,
            bodyClientHeight: body ? body.clientHeight : 0,
            scrollX: window.scrollX || 0,
            scrollY: window.scrollY || 0,
            readyState: document.readyState || '',
            visibilityState: document.visibilityState || '',
            url: location.href,
            domElementCount: all.length,
            visibleElementCount: visible.length,
            inViewportVisibleElementCount: inViewport.length,
            interactiveElementCount: interactive.filter(painted).length,
            inViewportInteractiveCount: interactive.filter(el => painted(el) && intersects(rectOf(el))).length,
            inViewportEditableCount: editable.filter(el => painted(el) && intersects(rectOf(el))).length,
            inViewportTextLength: inViewportTextLength,
            bodyTextLength: body && body.innerText ? body.innerText.trim().length : 0,
            iframeCount: document.querySelectorAll('iframe').length,
            shadowRootCount: shadowRootCount,
            offscreenVisibleCount: visible.filter(el => !intersects(rectOf(el))).length,
            resourceTimingCount: resourceTimingCount,
            openerAvailable: !!window.opener,
            documentHasFocus: documentHasFocus,
            // Focus evidence only: tag/type/role, never an entered value.
            activeElementTag: activeElement ? (activeElement.tagName || '').toLowerCase() : '',
            activeElementType: activeElement && activeElement.getAttribute ?
              (activeElement.getAttribute('type') || '').toLowerCase() : '',
            activeElementRole: activeElement && activeElement.getAttribute ?
              (activeElement.getAttribute('role') || '') : '',
            composerCandidateCount: composers.length,
            sendCandidateCount: sends.length,
            responseCandidateCount: responses.length,
            loginDetected: loginDetected,
            captchaDetected: captchaDetected,
            generating: generating,
            elements: elements,
            overlays: overlays
          });
        })();
    """.trimIndent()
}
