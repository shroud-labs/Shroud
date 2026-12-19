# Play policy: running generated code

Created by S1 (2026-12-19). Re-check the policy text before B4 (Play release). Neither policy page shows a "last updated" date. They were read on 2026-12-19 (footer "©2026 Google").

## Sources
- Device and Network Abuse: https://support.google.com/googleplay/android-developer/answer/9888379?hl=en
- Malware (Backdoors, Hostile downloaders, Riskware): https://support.google.com/googleplay/android-developer/answer/9888380?hl=en

## Key quotes (verbatim fragments)

**Device and Network Abuse, Full Policy**
- "An app distributed via Google Play may not modify, replace, or update itself using any method other than Google Play's update mechanism."
- "Likewise, an app may not download executable code (such as dex, JAR, .so files) from a source other than Google Play."
- "This restriction does not apply to code that runs in a virtual machine or an interpreter where either provides indirect access to Android APIs (such as JavaScript in a webview or browser)."
- "Apps or third-party code, like SDKs, with interpreted languages (JavaScript, Python, Lua, etc.) loaded at run time (for example, not packaged with the app) must not allow potential violations of Google Play policies."
- Violation example: "Apps or third party code (for example, SDKs) that download executable code, such as dex files or native code from a source other than Google Play."
- Violation example: "Apps that install other apps on a device without the user's prior consent."
- Key Considerations, Don't: "Don't use third-party SDKs in your app that download executable code (like dex or .so files) from outside Google Play (except in VMs/interpreters)."
- The page says nothing about AI-generated code.

**Malware**
- Backdoor: "if an app allows dynamic code loading and the dynamically loaded code is extracting text messages, it will be classified as a backdoor malware."
- Backdoor: "if an app allows arbitrary code execution and we don’t have any reason to believe that this code execution was added to perform a malicious behaviour then the app will be treated as having a vulnerability..."
- Backdoor definition: "Code that allows the execution of unwanted, potentially harmful, remote-controlled operations on a device."
- Riskware: "using methods like obfuscation or dynamic code loading to reveal harmful content later."

## Analysis for Shroud

1. **Interpreted preview (`play` flavor): allowed, with conditions.** The interpreter exception covers code running "in a virtual machine or an interpreter where either provides indirect access to Android APIs". The Shroud Runtime only maps a whitelist of composables and state primitives onto Shroud-owned Compose calls, so its access to Android APIs is indirect. The interpreted-languages clause makes Shroud responsible for what interpreted code can do ("must not allow potential violations").
2. **Compiled dex preview: keep it out of the Play build.** The rule names downloaded dex. Shroud would compile downloaded *source* to dex on the device, which is arguably different, but that is a grey area: the effect is dynamic code loading of code that came from outside Play, and the Malware policy calls arbitrary code execution a vulnerability at best. Not worth the account risk. It stays `dev` flavor (sideload) only.
3. **No APK installs from Shroud.** "Install other apps" is a violation without consent, and `REQUEST_INSTALL_PACKAGES` is restricted anyway. Firebase App Distribution and TestFlight stay the path.

## Hard constraints for the interpreter (E4 and later)
These keep the interpreter inside the "indirect access" exception. Treat them as policy requirements, not style.
- No reflection, `Class.forName`, JNI or `System.loadLibrary` reachable from interpreted code. Calls are resolved only against Shroud's whitelist.
- No direct Android API access from interpreted code: no Intents, ContentResolver, file system, SMS, contacts, telephony or sockets. Network access, if added later, goes through a Shroud-owned API (for example the OpenAPI fakes or a guarded HTTP client).
- Interpreted code can't install, update or launch other apps.
- The `play` flavor contains no `DexClassLoader`/`InMemoryDexClassLoader`, `kotlinc` or D8 code. Enforce it with flavor source sets and verify with a dependency or APK check in B4.
- The agent's output is shown to the user and accepted by them (user-initiated, not hidden remote control). Keep it that way: nothing executes without a user request.

## Draft question for Play developer support (the user sends this)

> Subject: Policy pre-check: in-app interpreter that previews user-requested UI source code
>
> Hello,
>
> We are building an Android app for Google Play that helps non-developers design their own mobile apps. The user describes a change ("add a button under the title"), an AI model edits the Kotlin source files of the user's own project (stored in the user's GitHub repository), and our app shows a live preview of the result.
>
> The preview works as follows:
> - Our app contains an interpreter bundled in the APK. It parses the Kotlin source text and renders a restricted subset of UI elements (text, buttons, columns, lists, simple state) using UI components that ship inside our APK.
> - No dex, JAR or .so files are downloaded, generated or loaded at any point. Nothing is compiled on the device in the Play build.
> - Interpreted code can only reach a fixed allow-list of UI functions that we provide. It has no reflection, no native code, no access to files, intents, contacts, SMS, network or any other Android API.
> - Real builds of the user's project run in GitHub Actions. Our app does not install APKs; the user installs test builds through Firebase App Distribution.
>
> Questions:
> 1. Does this interpreter fall under the exception in the Device and Network Abuse policy for "code that runs in a virtual machine or an interpreter where either provides indirect access to Android APIs"?
> 2. Are there additional requirements (disclosures, Data safety entries, review notes) we should meet for this kind of feature?
> 3. Separately, we are considering a developer-only build distributed outside Google Play that compiles the source to dex on the device. We assume this must never be part of the Google Play build. Is that correct?
>
> Thank you.

Status: drafted, not sent. Q9 in `docs/OPEN_QUESTIONS.md` stays open until Play answers. Their answer is needed before B4.
