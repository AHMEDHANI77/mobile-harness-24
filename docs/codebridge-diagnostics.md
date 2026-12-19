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

## DeepSeek software-layer experiment (1215)

Ahmed's 1214 evidence showed DeepSeek's sign-in DOM and auth controls with
normal geometry/colors and no JS/resource/SSL errors, while the expanded
WebView painted white and taps did not focus an input. To isolate
paint/compositing, `chat.deepseek.com` alone uses
`View.LAYER_TYPE_SOFTWARE` and the platform-default BOUND renderer priority.
Other providers keep `LAYER_TYPE_HARDWARE` and IMPORTANT renderer priority.
The policy is applied before the initial load and on main-frame navigation,
without repeated toggling when the policy is unchanged. A DeepSeek popup
receives the same policy; other auth popups are unchanged.

Reports include the actual native `layerType`, `renderingExperiment`,
`deepSeekSoftwareLayerActive`, and `rendererPriorityPolicy`. Focus evidence
is limited to `document.hasFocus()`, `visibilityState`, and the active
element's tag/type/role. Entered values are never read.

## On-device use

1. Open a project, then CodeBridge, then **AI browser**.
2. Open one provider and wait for the page to settle.
3. Tap **Diagnostics**.
4. Tap **Run diagnostics**.
5. Optionally capture a screenshot of the visible browser only. It is not
   uploaded; choose Share or Save yourself.
6. Copy the summary or export the JSON report.
7. Repeat for ChatGPT, Perplexity, Grok, Gemini, Claude, and DeepSeek.
8. If testing login manually, run diagnostics before login, after a popup
   opens/closes, and after returning to the provider.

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
