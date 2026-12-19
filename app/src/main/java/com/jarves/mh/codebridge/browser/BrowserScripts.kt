package com.jarves.mh.codebridge.browser

import com.jarves.mh.codebridge.settings.CodeBridgeSiteCalibration
import org.json.JSONArray
import org.json.JSONObject

/**
 * Scripts evaluated by native code. CodeBridge intentionally does not add a
 * JavaScript interface, so websites cannot call filesystem/Git/terminal APIs.
 */
object CodeBridgeBrowserScripts {
    fun health(adapter: CodeBridgeSiteAdapter, calibration: CodeBridgeSiteCalibration): String =
        script(adapter, calibration, HEALTH_BODY)

    fun capture(adapter: CodeBridgeSiteAdapter, calibration: CodeBridgeSiteCalibration): String =
        script(adapter, calibration, CAPTURE_BODY)

    fun insert(
        adapter: CodeBridgeSiteAdapter,
        calibration: CodeBridgeSiteCalibration,
        text: String,
    ): String = script(
        adapter,
        calibration,
        INSERT_BODY.replace("__CB_TEXT__", JSONObject.quote(text)),
    )

    fun send(adapter: CodeBridgeSiteAdapter, calibration: CodeBridgeSiteCalibration): String =
        script(adapter, calibration, SEND_BODY)

    fun verifySubmitted(marker: String): String =
        VERIFY_BODY.replace("__CB_MARKER__", JSONObject.quote(marker))

    fun composerText(adapter: CodeBridgeSiteAdapter, calibration: CodeBridgeSiteCalibration): String =
        script(adapter, calibration, COMPOSER_TEXT_BODY)

    const val PAGE_PROBE: String = """
        (function() {
          const body = document.body;
          const root = document.documentElement;
          function styleOf(el) {
            try { return window.getComputedStyle(el); } catch (e) { return null; }
          }
          function rectOf(el) {
            try { return el.getBoundingClientRect(); }
            catch (e) { return {left:0,right:0,top:0,bottom:0,width:0,height:0}; }
          }
          function intersectsViewport(rect) {
            return rect.right > 0 && rect.bottom > 0 &&
              rect.left < window.innerWidth && rect.top < window.innerHeight &&
              Math.min(rect.right, window.innerWidth) - Math.max(rect.left, 0) > 2 &&
              Math.min(rect.bottom, window.innerHeight) - Math.max(rect.top, 0) > 2;
          }
          function painted(el) {
            const style = styleOf(el);
            if (!style) return false;
            const rect = rectOf(el);
            return style.display !== 'none' && style.visibility !== 'hidden' &&
              Number(style.opacity || '1') > 0.05 &&
              rect.width > 2 && rect.height > 2;
          }
          const all = body ? Array.from(body.querySelectorAll('*')) : [];
          const visible = all.filter(painted);
          const inViewport = visible.filter(el => intersectsViewport(rectOf(el)));
          let inViewportTextLength = 0;
          if (body) {
            const walker = document.createTreeWalker(body, NodeFilter.SHOW_TEXT);
            let node;
            while ((node = walker.nextNode())) {
              const text = (node.nodeValue || '').trim();
              const parent = node.parentElement;
              if (!text || !parent || !painted(parent)) continue;
              if (intersectsViewport(rectOf(parent))) {
                inViewportTextLength += text.length;
                if (inViewportTextLength > 5000) break;
              }
            }
          }
          const interactive = body ? Array.from(body.querySelectorAll(
            "input,button,a[href],textarea,select,[role='button'],[contenteditable='true']"
          )).filter(el => painted(el) && intersectsViewport(rectOf(el))).length : 0;
          const editable = body ? Array.from(body.querySelectorAll(
            "textarea,input:not([type='hidden']),[contenteditable='true'],[role='textbox']"
          )).filter(el => painted(el) && intersectsViewport(rectOf(el))).length : 0;
          const bodyStyle = body ? styleOf(body) : null;
          const rootRect = root ? rectOf(root) : {width:0,height:0};
          let resourceCount = 0;
          try { resourceCount = performance.getEntriesByType('resource').length; } catch (e) {}
          return JSON.stringify({
            readyState: document.readyState || '',
            bodyTextLength: body && body.innerText ? body.innerText.trim().length : 0,
            visibleElementCount: visible.length,
            bodyChildCount: body ? body.children.length : 0,
            inViewportTextLength: inViewportTextLength,
            inViewportVisibleElementCount: inViewport.length,
            inViewportInteractiveCount: interactive,
            inViewportEditableCount: editable,
            innerWidth: Math.round(window.innerWidth || 0),
            innerHeight: Math.round(window.innerHeight || 0),
            scrollWidth: Math.round(root ? root.scrollWidth : 0),
            scrollHeight: Math.round(root ? root.scrollHeight : 0),
            rootWidth: Math.round(rootRect.width || 0),
            rootHeight: Math.round(rootRect.height || 0),
            iframeCount: document.querySelectorAll('iframe').length,
            resourceCount: resourceCount,
            colorScheme: window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches
              ? 'dark' : 'light',
            bodyBackground: bodyStyle ? bodyStyle.backgroundColor : '',
            bodyColor: bodyStyle ? bodyStyle.color : '',
            title: document.title || '',
            url: location.href
          });
        })();
    """


    const val CLEAR_SITE_DATA: String = """
        (function() {
          try { localStorage.clear(); } catch (e) {}
          try { sessionStorage.clear(); } catch (e) {}
          // A stale service worker / Cache Storage entry can keep serving a
          // blank app shell after cookies and localStorage are cleared.
          // Start every origin-scoped cleanup now; native code waits briefly
          // before reloading so these promises can settle.
          try {
            if (navigator.serviceWorker && navigator.serviceWorker.getRegistrations) {
              navigator.serviceWorker.getRegistrations()
                .then(regs => Promise.all(regs.map(reg => reg.unregister())))
                .catch(() => {});
            }
          } catch (e) {}
          try {
            if (window.caches && caches.keys) {
              caches.keys()
                .then(keys => Promise.all(keys.map(key => caches.delete(key))))
                .catch(() => {});
            }
          } catch (e) {}
          try {
            if (window.indexedDB && indexedDB.databases) {
              indexedDB.databases()
                .then(dbs => (dbs || []).forEach(db => {
                  if (db && db.name) indexedDB.deleteDatabase(db.name);
                }))
                .catch(() => {});
            }
          } catch (e) {}
          return JSON.stringify({ok:true});
        })();
    """

    private fun script(
        adapter: CodeBridgeSiteAdapter,
        calibration: CodeBridgeSiteCalibration,
        body: String,
    ): String {
        val composer = selectors(calibration.composerSelector, adapter.composerSelectors)
        val send = selectors(calibration.sendSelector, adapter.sendSelectors)
        val response = selectors(calibration.responseSelector, adapter.responseSelectors)
        return COMMON
            .replace("__CB_COMPOSER_SELECTORS__", JSONArray(composer).toString())
            .replace("__CB_SEND_SELECTORS__", JSONArray(send).toString())
            .replace("__CB_RESPONSE_SELECTORS__", JSONArray(response).toString())
            .replace("__CB_GENERATING_SELECTORS__", JSONArray(adapter.generatingSelectors).toString())
            .replace("__CB_BODY__", body)
    }

    private fun selectors(calibrated: String, defaults: List<String>): List<String> =
        listOf(calibrated.trim()).filter { it.isNotBlank() } + defaults

    private val COMMON = """
        (function() {
          const composerSelectors = __CB_COMPOSER_SELECTORS__;
          const sendSelectors = __CB_SEND_SELECTORS__;
          const responseSelectors = __CB_RESPONSE_SELECTORS__;
          const generatingSelectors = __CB_GENERATING_SELECTORS__;
          function painted(el, allowDisabled) {
            if (!el) return false;
            const style = window.getComputedStyle(el);
            const rect = el.getBoundingClientRect();
            if (style.display === 'none' || style.visibility === 'hidden' ||
                Number(style.opacity || '1') <= 0.05 ||
                rect.width <= 2 || rect.height <= 2) return false;
            if (!allowDisabled && (el.disabled || el.getAttribute('aria-disabled') === 'true')) {
              return false;
            }
            return true;
          }
          function visible(el) { return painted(el, false); }
          function nearViewport(el) {
            const rect = el.getBoundingClientRect();
            return rect.bottom > -80 && rect.top < window.innerHeight + 160 &&
              rect.right > 0 && rect.left < window.innerWidth;
          }
          function labelOf(el) {
            return ((el.getAttribute && (el.getAttribute('aria-label') || '')) + ' ' +
              (el.getAttribute && (el.getAttribute('placeholder') || '')) + ' ' +
              (el.getAttribute && (el.getAttribute('data-testid') || '')) + ' ' +
              (el.id || '') + ' ' + (el.className || '') + ' ' +
              (el.textContent || '')).toLowerCase();
          }
          function dedupeNested(elements) {
            const unique = Array.from(new Set(elements));
            return unique.filter(el => !unique.some(other =>
              other !== el && el.contains && el.contains(other) &&
              /textarea|input/i.test(other.tagName || '') === false &&
              other.getAttribute && other.getAttribute('contenteditable') === 'true'));
          }
          function queryAll(selector, allowDisabled) {
            try {
              return Array.from(document.querySelectorAll(selector))
                .filter(el => painted(el, !!allowDisabled));
            } catch (e) { return []; }
          }
          function selectorMatches(selectors, allowDisabled) {
            let found = [];
            selectors.forEach((selector, index) => {
              queryAll(selector, allowDisabled).forEach(el => {
                found.push({el, selectorScore: Math.max(0, 30 - index * 3)});
              });
            });
            return found;
          }
          function isSearchOrLoginField(el) {
            const hint = labelOf(el);
            const type = (el.getAttribute && el.getAttribute('type') || '').toLowerCase();
            return type === 'password' || type === 'email' || type === 'search' ||
              /(^|\b)(search|password|email|username|sign in|log in)(\b|$)|بحث|كلمة المرور|البريد/.test(hint);
          }
          function composerCandidates() {
            let scored = selectorMatches(composerSelectors, false)
              .filter(item => nearViewport(item.el) && !isSearchOrLoginField(item.el));
            if (!scored.length) {
              scored = Array.from(document.querySelectorAll(
                "textarea,[contenteditable='true'],[role='textbox']"
              )).filter(el => visible(el) && nearViewport(el) && !isSearchOrLoginField(el))
                .map(el => ({el, selectorScore: 0}));
            }
            const byElement = new Map();
            scored.forEach(item => {
              const old = byElement.get(item.el);
              if (!old || item.selectorScore > old.selectorScore) byElement.set(item.el, item);
            });
            let ranked = Array.from(byElement.values()).map(item => {
              const el = item.el;
              const hint = labelOf(el);
              const rect = el.getBoundingClientRect();
              let score = item.selectorScore;
              if (/(message|prompt|ask|chat|follow up|رسالة|اسأل|اكتب)/.test(hint)) score += 18;
              if (el.closest && el.closest('form,fieldset,main')) score += 4;
              if (rect.top > window.innerHeight * 0.30) score += 5;
              if (rect.width > window.innerWidth * 0.45) score += 5;
              if (rect.height >= 28 && rect.height <= window.innerHeight * 0.55) score += 3;
              return {el, score};
            }).sort((a,b) => b.score - a.score);
            ranked = ranked.filter(item =>
              !ranked.some(other => other !== item && item.el.contains &&
                item.el.contains(other.el) && other.score >= item.score - 4));
            if (!ranked.length) return [];
            if (ranked.length > 1 && ranked[0].score - ranked[1].score < 6) {
              return ranked.filter(item => ranked[0].score - item.score < 6).map(item => item.el);
            }
            return [ranked[0].el];
          }
          function isDialogOrAuthButton(el) {
            const label = labelOf(el);
            const exactSubmit = el.id === 'composer-submit-button' ||
              (el.getAttribute && ['send-button','composer-submit-button'].includes(
                (el.getAttribute('data-testid') || '').toLowerCase()));
            if (exactSubmit) return false;
            const inDialog = !!(el.closest && el.closest(
              "dialog,[role='dialog'],[role='alertdialog'],.mobile-auth-dialog,[class*='auth-dialog']"
            ));
            return inDialog || /(^|\b)(close|ignore|continue|phone|login|sign in|log in)(\b|$)|إغلاق|تجاهل|المتابعة|الهاتف|تسجيل الدخول/.test(label);
          }
          function sendCandidateItems() {
            const composers = composerCandidates();
            const composer = composers.length === 1 ? composers[0] : null;
            let scored = selectorMatches(sendSelectors, true)
              .filter(item => nearViewport(item.el) && !isDialogOrAuthButton(item.el));
            if (!scored.length) {
              scored = Array.from(document.querySelectorAll(
                "button,[role='button'],input[type='submit']"
              )).filter(el => painted(el, true) && nearViewport(el) &&
                !isDialogOrAuthButton(el)).filter(el => {
                const label = labelOf(el).trim();
                return /(^|\b)(send|submit|إرسال)(\b|$)|send message|send prompt/.test(label);
              }).map(el => ({el, selectorScore: 0}));
            }
            const byElement = new Map();
            scored.forEach(item => {
              const old = byElement.get(item.el);
              if (!old || item.selectorScore > old.selectorScore) byElement.set(item.el, item);
            });
            let ranked = Array.from(byElement.values()).map(item => {
              const el = item.el;
              const label = labelOf(el);
              const rect = el.getBoundingClientRect();
              let score = item.selectorScore;
              if (/send|submit|إرسال/.test(label)) score += 18;
              if (/voice|microphone|attach|upload|search|login|sign in|upgrade|mic\b|close|ignore|continue|phone|إغلاق|تجاهل|المتابعة|الهاتف/.test(label)) score -= 80;
              if (composer) {
                const c = composer.getBoundingClientRect();
                const sameForm = el.closest && composer.closest &&
                  el.closest('form,fieldset') && el.closest('form,fieldset') === composer.closest('form,fieldset');
                if (sameForm) score += 18;
                const dx = Math.abs((rect.left + rect.right) / 2 - (c.left + c.right) / 2);
                const dy = Math.abs((rect.top + rect.bottom) / 2 - (c.top + c.bottom) / 2);
                if (dy < 140) score += 10;
                if (rect.left > c.left + c.width * 0.45) score += 6;
                score -= Math.min(12, Math.round((dx + dy) / 180));
              }
              if (rect.width <= 96 && rect.height <= 96) score += 3;
              return {el, score};
            }).filter(item => item.score > 0).sort((a,b) => b.score - a.score);
            if (!ranked.length) return [];
            if (ranked.length > 1 && ranked[0].score - ranked[1].score < 6) {
              return ranked.filter(item => ranked[0].score - item.score < 6);
            }
            return [ranked[0]];
          }
          function sendCandidates() {
            return sendCandidateItems().map(item => item.el);
          }
          function enabledSendCandidates() {
            return sendCandidates().filter(el =>
              !el.disabled && el.getAttribute('aria-disabled') !== 'true');
          }
          function responseElements() {
            for (const selector of responseSelectors) {
              const found = queryAll(selector);
              if (found.length) return found;
            }
            return [];
          }
          function isGenerating() {
            return generatingSelectors.some(selector => queryAll(selector).length > 0) ||
              Array.from(document.querySelectorAll('button')).some(el => visible(el) &&
                /stop|cancel generation|إيقاف/.test(((el.getAttribute('aria-label') || '') + ' ' +
                  (el.textContent || '')).toLowerCase()));
          }
          function loginLikely() {
            const path = location.pathname.toLowerCase();
            if (/(login|signin|sign-in|auth|oauth|challenge|captcha)/.test(path)) return true;
            const hasPassword = !!document.querySelector("input[type='password']");
            const body = (document.body && document.body.innerText || '').slice(0, 4000).toLowerCase();
            return hasPassword || /(verify you are human|complete the captcha|sign in to continue)/.test(body);
          }
          function elementText(el) {
            return (el.innerText || el.textContent || '').trim();
          }
          __CB_BODY__
        })();
    """.trimIndent()

    private val HEALTH_BODY = """
        return JSON.stringify({
          composerCount: composerCandidates().length,
          sendCount: sendCandidates().length,
          sendEnabledCount: enabledSendCandidates().length,
          responseCount: responseElements().length,
          generating: isGenerating(),
          loginLikely: loginLikely(),
          url: location.href,
          title: document.title || ''
        });
    """.trimIndent()

    private val CAPTURE_BODY = """
        const responses = responseElements();
        const text = responses.map(elementText).filter(Boolean).join('\n\n');
        return JSON.stringify({
          text: text.slice(-500000),
          responseCount: responses.length,
          generating: isGenerating(),
          loginLikely: loginLikely(),
          url: location.href
        });
    """.trimIndent()

    private val INSERT_BODY = """
        const composers = composerCandidates();
        if (composers.length !== 1) {
          return JSON.stringify({ok:false, composerCount:composers.length});
        }
        const el = composers[0];
        const text = __CB_TEXT__;
        el.focus();
        if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') {
          const prototype = el.tagName === 'TEXTAREA'
            ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
          const setter = Object.getOwnPropertyDescriptor(prototype, 'value').set;
          setter.call(el, text);
        } else {
          document.execCommand('selectAll', false, null);
          const inserted = document.execCommand('insertText', false, text);
          if (!inserted) el.textContent = text;
        }
        el.dispatchEvent(new InputEvent('input', {bubbles:true, inputType:'insertText', data:text}));
        el.dispatchEvent(new Event('change', {bubbles:true}));
        try {
          el.style.maxHeight = '38vh';
          el.style.overflowY = 'auto';
          if (el.scrollTop !== undefined) el.scrollTop = el.scrollHeight;
          el.scrollIntoView({block:'end', inline:'nearest'});
          el.focus();
        } catch (e) {}
        return JSON.stringify({ok:true, composerCount:1});
    """.trimIndent()

    private val SEND_BODY = """
        const sends = sendCandidates();
        const enabled = enabledSendCandidates();
        if (sends.length !== 1 || enabled.length !== 1) {
          return JSON.stringify({ok:false, sendCount:sends.length, sendEnabledCount:enabled.length});
        }
        enabled[0].click();
        return JSON.stringify({ok:true, sendCount:1, sendEnabledCount:1});
    """.trimIndent()

    private val COMPOSER_TEXT_BODY = """
        const composers = composerCandidates();
        if (composers.length !== 1) {
          return JSON.stringify({ok:false, composerCount:composers.length, text:''});
        }
        const el = composers[0];
        return JSON.stringify({
          ok:true,
          composerCount:1,
          text:(el.value || el.innerText || el.textContent || '')
        });
    """.trimIndent()

    private val VERIFY_BODY = """
        (function() {
          const marker = __CB_MARKER__;
          const body = (document.body && document.body.innerText || '');
          return JSON.stringify({found: body.includes(marker), url: location.href});
        })();
    """.trimIndent()
}
