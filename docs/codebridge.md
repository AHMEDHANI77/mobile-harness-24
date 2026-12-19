# CodeBridge

CodeBridge connects AI websites to the active Mobile Harness project without
giving websites native filesystem, Git, shell, or terminal access.

## Implemented

- CB1 protocol parsing and validation.
- Paste/share import, diff preview, backup, rollback, history, and undo.
- DeepSeek-only embedded browser with persistent cookies/DOM storage,
  back/forward/reload, file picker, and clear-data controls. Saved
  last-site/favorite values for removed providers migrate to DeepSeek.
- Conservative DeepSeek adapter only. Other AI websites can still be used
  through paste/share import, but not through the embedded browser.
- Native polling for adapter health and complete CB1 capture. No JavaScript
  interface is exposed to web pages.
- Local reconciling project index, concise context generation, exclusions,
  context versioning, and a delivery ledger.
- Automatic context insertion/sending only for the trusted DeepSeek HTTPS origin with a
  unique composer, unique send button, reliable conversation ID, and no
  login/generation ambiguity. Submission is verified before delivery is
  recorded.
- Optional Trusted Auto Apply for standard create/update transactions only.
  It is off by default. Sensitive, delete, rename, duplicate, and blocked
  operations always require review.
- User-configurable protected, excluded, and sensitive path patterns and
  context/transaction limits.
- Existing Files/Git/GitHub sync and Actions workflows remain the route for
  review, commit, push, and remote builds. CodeBridge never auto-commits or
  auto-pushes.

## Safety boundaries

- Sign in manually inside the embedded browser. CodeBridge does not bypass
  login, MFA, CAPTCHA, provider security checks, or terms.
- Some providers, especially Google sign-in, may block embedded WebViews.
  In that case use Copy Context plus paste/share import.
- DeepSeek DOM changes. Adapter selectors are conservative scaffolding and
  must be verified on-device with the user's logged-in session. Ambiguous
  composer/send detection stops automation.
- Context is minimized and excludes secrets, signing material, build output,
  caches, `node_modules`, `.git`, and large binaries by default.
- Captured responses must match the active nonce, be complete, stable, and
  pass the same parser/trust/transaction checks as pasted responses.
