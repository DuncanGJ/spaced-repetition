# Choosing an expression language for LP3 tools

Date: 2026-12-02. Each claim is tagged **[run]** (I executed it), **[read]** (source, docs or an issue, with path or URL) or **[inferred]**. All runs were on a desktop JVM (JDK 17, 256 MB heap). None is an Android result.

## 1. Recommendation

Request **EvalEx** (`com.ezylang:EvalEx`, version 3.8.0). It is the only candidate that a card author can use with spreadsheet-style formulas exactly as you wrote them, that other tool authors can wire in with about twenty lines, and whose code has no path from a script to a Java class, a file or a socket.

Re-ranking under your steer did not change the winner. Nothing I reconsidered (Lua, a Kotlin JavaScript interpreter, Starlark, CEL's Android runtime) beats the earlier three. The order is EvalEx, then Rhino (broadest, but the hardest to approve and to keep boxed), then CEL (safest by design, but the least friendly to type and the heaviest).

One finding changes the security picture and you should read it first: this tool's locally built debug APK already holds the Android `INTERNET` permission although `lighttool.toml` declares none (section 2).

## 2. How LP3 tools are restricted

- A tool is an ordinary Android APK with its own application id, generated from `tool/lighttool.toml`. **[read]** `plugin/src/main/kotlin/com/thelightphone/plugin/ManifestGenerator.kt`. It therefore runs in the normal Android per-app sandbox and cannot read other apps' private data. **[inferred]**
- `permissions` accepts 14 allowlisted Android permissions, including `INTERNET`. This tool declares `permissions = []`. **[read]** `LightToolMetadata.kt` line 199, `tool/lighttool.toml`.
- **A tool that declares no network permission can still open sockets, at least in a local debug build.** The merged manifest contains `android.permission.INTERNET`, added by `com.squareup.okhttp3:okhttp-android:5.3.2`, a library the SDK brings in. **[read]** `tool/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml` line 50 and `tool/build/outputs/logs/manifest-merger-debug-report.txt` line 1096.
- The plugin's blocked-import scan does not block `java.net`. It reads only the tool's own `.kt` files, so a library may do anything internally. **[read]** `LightSdkPlugin.kt`, `BLOCKED_IMPORTS` and `validateSourceFiles`.
- Dependency rules are as the earlier pass said: first-level modules are checked, transitives of an allowed module are trusted, native libraries from transitives fail closed. **[read]** `ValidateResolvedDependenciesTask.kt`, `builder/lightbuilder/native.py`.

**Consequence.** Treat the tool as network-capable. If a hostile deck ever ran code as the tool, it could read the tool's own data (decks, review history, files in the Tool Manager folder) and send it out. The permission model does not bound that damage. The library must.

## 3. What "remote code execution" means here

A deck is a file from a stranger. Remote code execution would mean that importing or studying it makes the phone do something other than compute a card: call Java or Android APIs chosen by the deck author, read or write files, open a connection, or load more code. Denial of service (a card that freezes or crashes the tool) is a separate, lesser harm.

## 4. Comparison

| | EvalEx | Rhino | CEL |
|---|---|---|---|
| Coordinates | `com.ezylang:EvalEx:3.8.0` | `org.mozilla:rhino:1.9.2` | `dev.cel:cel:0.15.0` |
| Released | 2026-10-17 | 2026-10-27 | 2026-10-27 |
| Licence | Apache-2.0 | MPL-2.0 | Apache-2.0 |
| Size before R8 | 176 KB, 148 classes | 1.6 MB, 710 classes | 8.1 MB across 18 jars |
| Runtime transitives | 0 | 0 | 17 (Guava, protobuf, ANTLR, RE2J, SnakeYAML and others) |
| Language | Formulas, no loops or assignment | Full JavaScript | Typed expressions, no loops |
| Your three scripts as written | All three work | Work with a two-line host prelude | Only `a * b` works |
| Script can reach Java classes | No | Yes by default; no when configured | No |
| Misconfiguration | Fails closed for code execution, open for CPU and memory | Fails open | Fails closed |
| Time bound | No general one; remove the three known bombs | Instruction observer works | Size and depth limits built in |
| Memory bound | Script length cap | None | Size limits |
| Known CVEs | None found | CVE-2025-66453 (CPU, low) | None found |

Sizes, dates, licences and transitives: **[read]** Maven Central POMs and jars; CEL jar count **[run]** via Gradle resolution.

## 5. EvalEx (recommended)

**What it is.** A Java library that evaluates one expression: numbers (decimal arithmetic), strings, booleans, dates, about 75 built-in functions. Pure JVM. Its only POM dependency is Lombok at `provided` scope, so nothing else ships. **[read]** POM. The repository has 1,117 stars, 44 contributors, and one principal maintainer with 235 commits; six releases since April 2025. **[read]** GitHub API, `ezylang/EvalEx`.

**Ease for card authors.** All three scripts ran unchanged. **[run]**

```
a = rand(2, 12)
a * b
abs(input - a / b) < 0.01
```

`rand(lo, hi)` is a function the tool registers; the built-in `RANDOM()` returns 0 to 1. The tool splits `a = ...` lines itself because EvalEx has no assignment. Function names are case-insensitive, and there is no `Math.` prefix to type. Decimal arithmetic means `0.1 + 0.2 == 0.3` is true (false in JavaScript), which suits answer checks. **[run]** Text checks work: `STR_LOWER(STR_TRIM(input)) == "paris" || STR_LOWER(input) == "lutetia"` and `STR_MATCHES(input, "(?i)colou?r")`. **[run]** Ignoring accents needs one registered helper function.

**Ease for tool developers.** Build one configuration, then `Expression(text, config).withValues(map).evaluate()`. A custom function is one class with four methods. About twenty lines of Kotlin in total. **[run, in Java]**

**Other LP3 uses.** A unit converter with user-defined conversions; a tip and bill splitter; fitness or habit trackers with user formulas (pace, body mass index, weekly targets); a budget tool with computed categories; a recipe scaler; a notes or list tool with computed fields; condition checks such as `hour >= 22 && done < goal` in a reminder tool. A stretch: anything that needs loops, state or actions. EvalEx evaluates one formula; it is not a scripting language.

**Security.**
- *Code execution.* The language has no syntax that names a class or calls a method. `java.lang.Runtime.getRuntime()` and `Class.forName(...)` fail with "Undefined function". Passing a host object as a variable throws "Unsupported data type 'java.io.File'". **[run]** I disassembled all 148 classes: none references `java.net`, `java.io`, `java.nio`, `Runtime`, `ProcessBuilder`, `ClassLoader`, `Class.forName` or `java.lang.reflect.Method`. **[run]** `javap -c -p`. The only route from a script to host code is a function the tool registers.
- *Default reach.* Maths, strings, random numbers, and date functions that read the clock and time zone. No input or output.
- *Denial of service, default configuration.* **[run]**
  - `9^9^9^9` gave no result in 5 seconds, and the thread ignored interruption (stuck in `BigInteger` squaring). Replacing `^` with an operator that caps the exponent returned "exponent too large" in 0 ms.
  - `STR_FORMAT("%999999999s", "x")` threw `OutOfMemoryError`. Leaving `STR_FORMAT` out of the function dictionary gives "Undefined function".
  - Two 2,000,000-digit numbers multiplied gave no result in 5 seconds; a 2,000,000-term sum ran out of memory. A script length cap removes both.
  - A catastrophic regular expression over 5,000 characters stopped at 101 ms with "RegEx matching timed out" (default 100 ms).
  - 3,000 nested calls and `FACT(100000)` were rejected by the recursion limit (default 2,000).
- *Record.* No GitHub security advisory or CVE found. Issue 570 (June 2026) reported the regex and factorial problems; version 3.7.0 fixed both. The maintainer states that EvalEx "is not intended to be a security sandbox" and that applications must restrict functions and resources themselves. **[read]** https://github.com/ezylang/EvalEx/issues/570, `SECURITY.md`.
- *Data leaving the device.* The library has no network code, so only the tool's own code could send anything. **[run, by the bytecode scan]**

**Android and R8.** D8 dexed the jar at minimum API 34 without errors. **[run]** The jar ships its own keep rules. **[read]** `META-INF/proguard/evalex/evalex.pro`. After R8 shrinking (class-file mode, executed on the JVM), built-ins worked, but a custom function declared with EvalEx's annotations failed with "Too many parameters for function". A custom function that implements `FunctionIfc` directly worked with no extra rule. **[run]**

**Approval likelihood: good.** Light granted Bouncy Castle and ZXing in one line each when the request said pure Java, no native code, open source, maintained (issues 149 and 157). EvalEx has the same shape, with zero transitives. **[read]**

## 6. Rhino (runner-up on breadth, not on safety)

**What it is.** Mozilla's JavaScript engine in Java, run by volunteers "on a reasonable-effort basis". **[read]** its `SECURITY.md`.

**Ease.** `rand(2, 12)` and `a * b` ran; the third ran as written once the host defined `var abs = Math.abs`. Text checks, including accent stripping with `normalize('NFD')`, ran. **[run]** Wiring is about forty lines: a `ContextFactory` subclass, interpreted mode, safe standard objects, a class shutter, an instruction observer.

**Other uses.** Everything EvalEx covers, plus real scripting: automation rules with actions, user-written plug-ins, text transforms.

**Security.**
- Configured with `initSafeStandardObjects()` and a deny-all `ClassShutter`, `java`, `Packages` and `getClass` were undefined and a host object was refused. **[run]**
- **It fails open.** With `initStandardObjects()` (the name most examples use), a script read a system property and constructed `java.io.File`. With safe objects but one host object exposed and no shutter, a script obtained `java.lang.Runtime` through `getClass().forName`. **[run]**
- `while(true){}` and three regex bombs were stopped at the 1,000 ms deadline by the instruction observer. **[run]**
- Memory is not bounded: `'x'.repeat(1e9)`, `padStart`, `Array.join` and a growing array all ended in `OutOfMemoryError`, one after 2,024 ms against a 1,000 ms deadline. **[run]** On Android that can kill the tool. **[inferred]**
- CVE-2025-66453: CPU exhaustion in `toFixed()`, low severity, fixed in 1.8.1. **[read]** GitHub advisory GHSA-3w8q-xq97-5j7x.

**Approval likelihood: low.** Light refused JNA because it "kinda undermines the purpose of our dependency monitoring" (issue 348). Rhino in its default mode lets a string reach any Java class, which the plugin's source scan cannot see. I expect the same objection. **[inferred]**

## 7. CEL (third)

Google's Common Expression Language. `a * b` ran. `rand` and `abs` are undeclared by default, and `input - a / b` with integer `a` and `b` failed: "no matching overload for '_-_' applied to '(double, int)'". **[run]** That strictness is safe but unfriendly on a phone keyboard. Size and depth limits are built in (100,000 characters, depth 250), and regex bombs returned in under 20 ms because it uses RE2J. **[run]** `dev.cel:runtime-android` contains no parser or checker classes, so compiling card text on the phone needs the full compiler with full protobuf and ANTLR. **[run]** jar listing. Heavy transitives make approval harder. **[inferred]**

## 8. Candidates reconsidered and still rejected

**[read]** Maven Central metadata and POMs unless tagged.
- **Lua.** `org.luaj:luaj-jse` last released 2015. `party.iroiro.luajava:luaj` 4.1.0 depends on a JitPack artifact, which Light's build proxy does not serve. `io.github.taoguan:luaj` depends on a bytecode generator. Korlibs `luak` stopped at an alpha in 2023.
- **Cobalt, `cc.tweaked`, Starlark-java.** Not on Maven Central.
- **Keight** (pure Kotlin JavaScript). Version 0.0.07, 17 stars, 3 contributors: too young.
- **Apache JEXL** is active but resolves methods on host objects by reflection. **[inferred from its design]**

## 9. Guard rails (recommendations, whatever the library)

1. Cap script length (for example 500 characters) before parsing.
2. Never evaluate at import time; evaluate only when a card is shown.
3. Evaluate off the main thread with a deadline, and treat a timeout as a failed card. A deadline alone is not enough: the `9^9^9^9` thread could not be stopped.
4. Pass only numbers, strings and booleans in. Never pass a host object.
5. Build the function dictionary as an explicit allowlist. Leave out `STR_FORMAT` and the date functions, replace `^` with an exponent-capped operator, and keep the recursion limit low.
6. Cap output length and the length of typed input.
7. Catch `Throwable` around evaluation, including `OutOfMemoryError` and `StackOverflowError`.
8. Keep a test file of hostile scripts and run it on every dependency update.

## 10. What to request from Light

Allowlist line for `plugin/src/main/resources/com/thelightphone/plugin/allowed-dependencies.txt`:

```
com.ezylang:EvalEx
```

Supporting facts:
- On Maven Central; Apache-2.0; pure Java, no native code; no runtime transitive dependencies.
- 176 KB jar; ships its own R8 keep rules.
- No reflection onto arbitrary classes, no file or network code (bytecode scan above).
- Active: 3.8.0 released 2026-10-17; security report 570 fixed within three weeks.
- General use: any tool with user-entered formulas (converter, splitter, tracker, budget, recipe scaler).
- Process: open an issue in your own words, wait for a green light, then open the pull request (`CONTRIBUTING.md`; issue 273).

**Fallback if refused.** First ask whether Light would rather offer an expression evaluator through the SDK, as they preferred for the barcode scanner (issue 155). Failing that, the only route that needs no approval is a small Kotlin evaluator inside the tool. Vendoring EvalEx is not possible, because Java sources and jar files are rejected. I do not recommend Rhino as the fallback.

## 11. Not verified

- Anything on a real LP3 or an Android emulator. No Android build with EvalEx was made.
- Whether Light's builder or LightOS removes the `INTERNET` permission from a tool that did not declare it. Only the local debug build was inspected; no release build.
- Whether R8 inside the Android Gradle plugin picks up EvalEx's bundled rules, and whether Light's builder accepts extra keep rules in a tool. Issue 516 reports a leftover `lombok.Generated` warning on 3.6.2.
- That EvalEx has no further resource bombs beyond those tested.
- The earlier claim that Rhino's maintainers named memory exhaustion as a residual risk. I found no such statement; I reproduced the behaviour instead.
- Whether an old report that `ClassShutter` does not stop reflection (Mozilla bug 392825, 2007) still applies.
- CEL with its maths and string extensions, and CEL's compiler on Android.
- CVE databases beyond GitHub advisories and one web search per library.
- How Light would actually respond; the approval estimates are my reading of six issues.

