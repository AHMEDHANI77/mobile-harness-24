<div align="center">

<img src="assets/readme/logo.svg" alt="Mobile Harness 24 logo" width="104" height="104" />

# Mobile Harness 24

### Build Android apps and work with AI coding agents directly on your phone

A personal fork of [Mobile Harness](https://github.com/techjarves/Mobile-Harness) by techjarves, updated for modern Android development on ARM64 phones.

[![Android 9+](https://img.shields.io/badge/Android-9%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#requirements)
[![ARM64](https://img.shields.io/badge/CPU-ARM64-5B8DEF?style=flat-square)](#requirements)
[![Ubuntu 24.04](https://img.shields.io/badge/Ubuntu-24.04-E95420?style=flat-square&logo=ubuntu&logoColor=white)](#what-changed-in-this-fork)
[![MIT License](https://img.shields.io/badge/License-MIT-8B7CF6?style=flat-square&logo=opensourceinitiative&logoColor=white)](LICENSE)

**Current source version:** `1.0.11-ubuntu24.19-web-preview` · **versionCode 1220**

</div>

> [!IMPORTANT]
> There is currently **no GitHub Release APK for this fork**. Build it from source, or use an APK/delta update supplied directly by the maintainer. The original project's APKs use a different package/signing key and Ubuntu 20.04; they are not updates for Mobile Harness 24.

## What changed in this fork

Mobile Harness 24 was created to make phone-only Android development practical, especially with Antigravity's free plan. It was tested on a Redmi Note 14 4G with 8 GB RAM, including a Kotlin/Jetpack Compose build performed on the phone.

- **Ubuntu 24.04.5 LTS ARM64** instead of Ubuntu 20.04, with Node.js 24, npm 11, Git 2.43, and current C/C++ tooling.
- **Balanced Gradle limits for an 8 GB phone:** 4 workers, 1.5 GB Gradle memory, parallel builds, build cache, daemon not forced off, and Kotlin in-process.
- **Smoother GitHub workflow:** login requests the `workflow` scope; one-tap sync fetches, commits selected changes, rebases/fast-forwards safely, and pushes without force-pushing.
- **GitHub Actions from the app:** create/link repositories, add an Android workflow and `.gitignore`, view the latest run, download the APK artifact, install it, and copy failure-log tails.
- **Android Stack import:** import an existing Android Stack backup archive from Settings instead of downloading the full stack again.
- **CodeBridge:** turn structured AI responses into reviewed project changes without manual copy/paste.
- **Delta Update:** download a small patch between exact APK versions, reconstruct and verify the new APK on-device, then confirm installation in Android's installer.
- **Arabic/English improvements** and clearer Arabic GitHub/auth/error guidance.

The original capabilities remain: projects, terminal, file manager, PRoot Linux userspace, Antigravity/Claude Code/DeepSeek Harness integrations, optional Python/Android/C/C++/PHP stacks, backup/restore, and local web preview.

## CodeBridge

CodeBridge is a native feature inside each project. It lets you use AI models through their web interfaces or pasted/shared responses while Mobile Harness validates and applies file changes safely.

### CB1 protocol and safe changes

- Paste a model response, share text into Mobile Harness 24, or capture a completed CB1 response from the embedded browser.
- CB1 supports `create`, `update`, `delete`, and `rename` operations for arbitrary text-file extensions.
- Mandatory diff preview before manual application.
- Sensitive files such as Gradle scripts, manifests, workflows, configuration, and database files require extra approval.
- Delete and rename always require destructive approval.
- Protected paths, secrets, keystores, traversal, absolute paths, and unsafe symlinks are blocked.
- Stale-file detection with `base=` tokens.
- Backup, transaction journal, rollback on failure, history, undo, and duplicate-transaction prevention.
- A `create` operation can write to an existing empty placeholder file. Creating over a non-empty file is shown explicitly as **Replace existing file**, requires separate approval, and keeps backup/undo.
- Optional Trusted Auto Apply for ordinary create/update operations only; it is off by default and never auto-applies sensitive, delete, rename, replace, duplicate, or blocked changes.
- Web projects (`index.html` or `package.json`) get a one-tap localhost preview server in CodeBridge: start, open, stop, status, and automatic free-port selection—no terminal commands to memorize.
- No arbitrary terminal commands are executed from AI responses, and CodeBridge does not auto-commit or auto-push.

See [docs/codebridge.md](docs/codebridge.md) and [docs/codebridge-protocol.md](docs/codebridge-protocol.md).

### Embedded AI browser

- DeepSeek-only embedded browser, with persistent cookies/DOM storage and clear-data controls. Other AI websites are not supported in the embedded browser; use paste/share import for them.
- DeepSeek browser runs in a plain Android Activity (no Compose WebView host), using near-default WebView settings that rendered sign-in correctly in the 1217 test.
- Project-context generation with secret/build/cache exclusions and a delivery ledger to avoid resending identical context.
- Manual context insertion, manual insert-and-send after rechecking the send button, and auto-send only at high confidence with a visible enabled send button and reliable conversation ID.
- Response capture only after completion, nonce validation, and stabilization. Capture picks the newest complete CB1 block in a conversation and is not blocked merely because automation diagnostics are degraded; **Details → Capture response now** is available as a manual retry.
- Browser Compatibility Diagnostics separates page health, adapter health, and automation readiness; it can export redacted JSON and capture the visible WebView with PixelCopy.
- No JavaScript interface exposes files, Git, shell, or terminal access to websites.
- Login, MFA, CAPTCHA, and provider anti-bot checks are never bypassed.

Provider websites change frequently and may restrict embedded WebViews. Login rendering and automation confidence can therefore vary by provider, account, region, and site update. The 1217 plain-Activity test rendered DeepSeek sign-in correctly while the Compose-hosted browser stayed blank, so versionCode 1220 moves the DeepSeek CodeBridge browser itself into a plain Android Activity with near-default WebView settings and suppresses automatic scripts on home/sign-in/auth pages. Paste/Share import remains the reliable fallback when a provider blocks or breaks the embedded browser.

## Delta Update

The updater downloads an `MHDELTA1` patch for one exact installed APK, verifies source and target SHA-256 hashes, reconstructs the target APK byte-for-byte, verifies package/version/signing certificate, and opens Android's installer for user confirmation. It does not silently install updates or bypass signature checks.

A delta is valid only for the exact source APK it was generated from. Rebuilding the same versionCode can change the APK bytes and requires a new patch.

See [docs/delta-updates.md](docs/delta-updates.md).

## Requirements

- 64-bit ARM Android phone (`arm64-v8a`)
- Android 9/API 28 or newer for the direct APK
- Several GB of free storage for Ubuntu, optional toolchains, Gradle caches, and projects
- Internet access for first-time runtime/toolchain downloads and provider sign-in
- A GitHub account for GitHub sync/Actions features
- A Google account for Antigravity, subject to Google's plan, age, and country eligibility

Performance depends heavily on CPU cores, RAM, storage speed, and thermals. Small and medium Android projects can build locally; GitHub Actions is usually much faster for larger builds.

## Build from source

You need JDK 17, the Android SDK, Android NDK 28, and the Ubuntu 24.04 Core runtime bundle expected by the online flavor.

The large runtime bundle is intentionally not stored in Git. Place this file at:

```text
dist/runtime-bundles/pocketdev-core-arm64-ubuntu24-2026.12.1.tar.zst
```

Its expected SHA-256 and metadata are recorded in [`dist/runtime-bundles/manifest.json`](dist/runtime-bundles/manifest.json). Runtime-bundle build notes are in [`scripts/runtime-bundles/README.md`](scripts/runtime-bundles/README.md).

Then build and test:

```bash
./gradlew :app:assembleOnlineDebug
./gradlew :app:testOnlineDebugUnitTest
```

The debug APK is written under `app/build/outputs/apk/online/debug/`.

Mobile Harness 24 uses application ID `com.jarves.mh.ubuntu24`. An APK signed with a different key cannot update an existing installation; back up projects/settings before switching signing keys.

## Security notes

- Mobile Harness runs Linux through a private PRoot userspace. PRoot is not a virtual machine or hardened security boundary.
- Only run projects, dependencies, and commands you trust.
- Review AI-generated changes in the diff before application, commit, or push.
- Do not put API keys, passwords, keystores, or private keys in project files or GitHub repositories.
- Embedded-browser sessions stay in the app's WebView storage; diagnostic reports redact sensitive URL parameters and do not export cookies, passwords, or tokens.

## Screenshots

<p align="center">
  <img src="assets/readme/projects.png" alt="Projects workspace" width="30%" />
  <img src="assets/readme/terminal.png" alt="Linux terminal" width="30%" />
  <img src="assets/readme/settings.png" alt="Runtime and provider settings" width="30%" />
</p>

Screenshots are inherited from upstream and may not show every Mobile Harness 24/CodeBridge screen.

## Upstream and license

Mobile Harness 24 is a personal fork of [techjarves/Mobile-Harness](https://github.com/techjarves/Mobile-Harness). Credit for the original application and architecture belongs to the upstream project and its contributors.

This fork is distributed under the [MIT License](LICENSE). Third-party components retain their own licenses; see `app/src/main/assets/licenses/` and `third_party/`.

---

# Mobile Harness 24 بالعربي

دي نسخة معدّلة شخصية من مشروع [Mobile Harness](https://github.com/techjarves/Mobile-Harness) الأصلي، معمولة عشان تطوير تطبيقات أندرويد والشغل مع وكلاء ذكاء اصطناعي من الموبايل نفسه، خصوصًا باستخدام خطة Antigravity المجانية. اتجربت على Redmi Note 14 4G بذاكرة 8 جيجا، ومنها بناء تطبيق Kotlin/Jetpack Compose على الموبايل.

**إصدار السورس الحالي:** `1.0.11-ubuntu24.19-web-preview` · **versionCode 1220**

> [!IMPORTANT]
> لسه مفيش APK منشور في GitHub Releases للنسخة المعدّلة دي. ابنِها من السورس أو استخدم APK/Delta يبعته صاحب النسخة مباشرة. نسخ المشروع الأصلي بتستخدم Package وتوقيع مختلفين وUbuntu 20.04، فهي مش تحديثات لـMobile Harness 24.

## أهم التعديلات

- **Ubuntu 24.04.5 LTS ARM64** بدل 20.04، مع Node.js 24 وGit حديث وأدوات C/C++ مناسبة.
- **حدود Gradle متوازنة لموبايل 8 جيجا:** 4 workers و1.5 جيجا ذاكرة Gradle وبناء متوازي وBuild Cache، مع Kotlin in-process.
- **مزامنة GitHub أسهل:** تسجيل الدخول بيطلب صلاحية `workflow`، والمزامنة بتجيب آخر نسخة وتعمل Commit وRebase/Fast-forward آمن وبعدين Push من غير Force Push.
- **GitHub Actions من جوه التطبيق:** إنشاء أو ربط Repository، إضافة Workflow و`.gitignore`، متابعة آخر Run، تنزيل APK وتثبيته، ونسخ آخر سطور من سجل الفشل.
- **استيراد Android Stack** من ملف Backup موجود بدل تنزيله من الأول.
- **CodeBridge** لتحويل ردود الذكاء الاصطناعي المنظمة إلى تعديلات ملفات بعد مراجعتها.
- **Delta Update** لتنزيل الفرق الصغير بين نسختين بدل APK كامل حوالي 136 ميجا.
- تحسينات عربي/إنجليزي ورسائل أوضح لأخطاء GitHub وتسجيل الدخول.

## CodeBridge

- لصق رد النموذج أو مشاركته للتطبيق أو التقاط رد CB1 مكتمل من المتصفح المدمج.
- عمليات إنشاء وتعديل وحذف وإعادة تسمية لملفات نصية بأي امتداد.
- معاينة Diff إلزامية قبل التطبيق اليدوي.
- موافقات إضافية للملفات الحساسة والحذف وإعادة التسمية.
- منع المسارات المحمية والأسرار وKeystores والخروج بره المشروع والروابط الرمزية غير الآمنة.
- Backup وRollback وUndo وسجل تغييرات ومنع تطبيق نفس المعاملة مرتين.
- عملية الإنشاء تقدر تكتب على ملف موجود وفاضي. ولو الملف فيه محتوى، بتظهر صراحة كـ**استبدال ملف موجود** وبتحتاج موافقة منفصلة مع Backup وUndo.
- Trusted Auto Apply اختياري ومقفول افتراضيًا، وللإنشاء/التعديل العادي فقط، ومش بيطبق الاستبدال تلقائيًا.
- مشاريع الويب (`index.html` أو `package.json`) ليها زرار **تشغيل المعاينة** في CodeBridge: سيرفر localhost يفتح ويتقفل من التطبيق مع اختيار بورت فاضي تلقائيًا، من غير أوامر Terminal.
- التقاط رد DeepSeek بيختار أحدث بلوك CB1 مكتمل في المحادثة، وفيه **التفاصيل → التقاط الرد الآن** كإعادة محاولة يدوية.
- مفيش تنفيذ أوامر Terminal من ردود الذكاء الاصطناعي، ومفيش Commit أو Push تلقائي.

المتصفح المدمج بقى لـDeepSeek فقط وبيحفظ جلسته، مع تشخيص لصحة الصفحة والمحول وجاهزية الأتمتة وتصدير تقارير منقحة. باقي مواقع الذكاء الاصطناعي مش مدعومة في المتصفح المدمج، لكن الاستيراد باللصق أو المشاركة لسه شغال لها. تسجيل الدخول وCAPTCHA وفحوص الحماية ما بيتمش تجاوزها.

اختبار Activity البسيطة في 1217 رسم صفحة دخول DeepSeek صح بينما متصفح Compose فضل أبيض، فنسخة 1219 نقلت متصفح DeepSeek نفسه إلى Activity عادية من غير Compose وبإعدادات WebView شبه افتراضية، وبتمنع السكربتات التلقائية على صفحات البداية والدخول. ده ما بيحذفش وكلاء Antigravity أو Claude Code أو DeepSeek Harness الأساسيين.

## Delta Update

التطبيق بينزّل Patch صغير لنسخة APK محددة بالضبط، يتحقق من الهاشات، يعيد بناء النسخة الجديدة بايت ببايت، يتحقق من الحزمة والإصدار والتوقيع، وبعدين يفتح مثبت أندرويد للتأكيد. مفيش تثبيت صامت أو تجاوز لفحص التوقيع.

## البناء من السورس

محتاج JDK 17 وAndroid SDK وNDK 28 وملف Ubuntu Core bundle في:

```text
dist/runtime-bundles/pocketdev-core-arm64-ubuntu24-2026.12.1.tar.zst
```

الهاش والبيانات المتوقعة موجودة في `dist/runtime-bundles/manifest.json`، لأن ملفات Runtime الكبيرة مش بتتخزن في Git.

```bash
./gradlew :app:assembleOnlineDebug
./gradlew :app:testOnlineDebugUnitTest
```

## الأمان والترخيص

بيئة Linux شغالة بـPRoot، وده مش جهاز افتراضي ولا حدود أمان صلبة؛ شغّل بس المشاريع والأوامر اللي تثق فيها، وراجع Diff قبل التطبيق أو الرفع، وما تحطش مفاتيح أو كلمات مرور أو Keystores في المشروع أو GitHub.

المشروع الأصلي من techjarves، والنسخة دي موزعة تحت [MIT License](LICENSE)، ومكونات الطرف التالت محتفظة بتراخيصها.
