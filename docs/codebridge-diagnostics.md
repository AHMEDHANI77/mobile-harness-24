# CodeBridge Browser Compatibility & Rendering Diagnostics

Diagnostic mode is evidence collection only. It does not change User-Agent,
viewport settings, popup routing, authentication behavior, provider
selectors, or provider pages. The one host-scoped rendering experiment is
documented below and is reported in every diagnostic snapshot.

## Concepts

- **Page Health** — whether the page is visually usable.
- **Adapter Health** — whether composer/send/response candidates are visible,
  enabled, inside the viewport, and not covered.
- **Automation Readiness** — `READY`, `NOT_READY`, or
  `NEEDS_MANUAL_INSPECTION`. DOM detection alone is never sufficient.

Blank, header-only, login, CAPTCHA/challenge, unknown, and visually unhealthy
pages are not automation-ready and cannot receive high confidence. The safety
gate blocks context injection, automatic send, manual send through CodeBridge,
and response capture on unhealthy pages.

## DeepSeek lifecycle/fresh-WebView fix (1216)

Ahmed's 1215 evidence showed the software layer did not fix DeepSeek's
blank sign-in page. Diagnostics also showed `visibilityState=hidden` for
long periods despite a visible/attached WebView, becoming visible only
after reload, with `activeElement=body` and no input focus from touch.

VersionCode 1216 therefore:

- reverts every provider to `LAYER_TYPE_HARDWARE` and IMPORTANT renderer
  priority;
- explicitly calls `WebView.onResume()` and `resumeTimers()` on lifecycle
  resume, after WebView creation/provider transition, and after DeepSeek
  page finish; calls `onPause()` on lifecycle pause without globally
  pausing timers;
- creates a fresh WebView instance when entering DeepSeek or explicitly
  retrying its blank page, while preserving app-level cookies/session;
- disables multiple windows and automatic window opening for DeepSeek only
  (this may affect Google sign-in if it requires a popup);
- enables WebContents debugging only in debuggable builds.

The embedded browser is DeepSeek-only. Other AI providers were removed
from its registry, favorites, trusted origins, and calibration UI; saved
settings migrate to DeepSeek. Paste/share import remains generic, and the
core Antigravity, Claude Code, and DeepSeek Harness agents are unchanged.

Reports include native `layerType`, `renderingExperiment`,
`supportMultipleWindows`, `lifecycleResumed`, `webViewGeneration`,
`providerTransitionCount`, `freshDeepSeekInstance`, and
`rendererPriorityPolicy`. Focus evidence is limited to
`document.hasFocus()`, `visibilityState`, and the active element's
tag/type/role. Entered values are never read.

## On-device use

1. Open a project, then CodeBridge, then **AI browser**.
2. Open DeepSeek and wait for the page to settle.
3. Tap **Diagnostics**.
4. Tap **Run diagnostics**.
5. Optionally capture a screenshot of the visible browser only. It is not
   uploaded; choose Share or Save yourself.
6. Copy the summary or export the JSON report.
7. Repeat after sign-in and after opening a conversation.
8. If testing login manually, run diagnostics before login, after any auth
   redirect/popup, and after returning to DeepSeek.

Diagnostics also run in a bounded way after page load settles, after popup
close settles, before context injection/send, and at most every 15 seconds
while the browser screen is active.

## Report privacy

Reports contain sanitized URLs and diagnostic text. Query values on auth-like
URLs and sensitive keys are redacted. Cookies, passwords, OAuth tokens,
authorization headers, and authentication codes are not collected. Screenshots
and reports are never uploaded automatically.

## Known Android WebView limitations

- WebView does not expose a complete network log; only `WebViewClient`
  callbacks are recorded.
- `ConsoleMessage` exposes console errors/warnings and source line, but not
  every uncaught exception or Promise rejection. No page error handler is
  installed because diagnostic scripts are read-only.
- Cross-origin iframe contents and closed shadow roots cannot be inspected.
- Resource timing does not reliably expose HTTP status; native HTTP/error
  callbacks are used where available.
- Authentication completion is inferred only from observable popup/main-page
  state, never from tokens or cookies.


## Plain DeepSeek WebView test Activity (1217)

VersionCode 1217 adds `DeepSeekPlainWebViewTestActivity`, reachable from CodeBridge browser Details. It is a plain Android Activity (no Compose) with one MATCH_PARENT WebView, only JavaScript and DOM storage enabled, default User-Agent/viewport/layer/multiple-window behavior, basic WebViewClient/WebChromeClient, no CodeBridge scripts/diagnostics/overlays, and no JavaScript interface. It loads `https://chat.deepseek.com/sign_in`.

Interpretation: if this plain Activity renders and accepts touch, the fault is in the Compose host or CodeBridge browser settings. If it is also blank/untouchable, the fault is DeepSeek anti-embedding, the device WebView, or their interaction; use an external browser/Custom Tab plus Paste/Share import.


## DeepSeek plain parity (1218)

The plain Activity rendered DeepSeek sign-in correctly on Ahmed's phone.
VersionCode 1218 therefore aligns the embedded CodeBridge DeepSeek WebView
with it: default User-Agent including `; wv`, default viewport/zoom/text
zoom/dark-mode/layer/renderer/multiple-window behavior, and only JavaScript
plus DOM storage explicitly enabled. Automatic probe, health, diagnostic,
and capture `evaluateJavascript` calls are suppressed on DeepSeek home,
sign-in, and auth URLs; they resume only for conversation URLs. Manual
diagnostics and manual context insertion remain explicit user actions. The
plain test Activity remains available for comparison.
