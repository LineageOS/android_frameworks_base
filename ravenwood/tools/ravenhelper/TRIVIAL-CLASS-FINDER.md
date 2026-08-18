# `ravenhelper trivial-finder`: Trivial Class Finder for Ravenwood

## 1. Overview & Motivation

Ravenwood executes Android platform code on host JVMs. To make framework APIs available on Ravenwood, [HostStubGen](file:///android/main-without-vendor8/frameworks/base/ravenwood/README.md) (HSG) processes framework JARs (such as `framework-minus-apex-for-host`) based on annotations (e.g. `@RavenwoodKeepWholeClass`, `@RavenwoodKeep`) and policy files (e.g. [`ravenwood-framework-policies.txt`](file:///android/main-without-vendor8/frameworks/base/ravenwood/texts/ravenwood-framework-policies.txt)).

Today, enabling new APIs on Ravenwood is often a manual, reactive process: developers or test authors discover a missing class during test execution, investigate why it was stripped, check for native dependencies or system service calls, and incrementally annotate or policy-keep it.

However, a large portion of classes in the Android platform are **"trivial"**:
- Pure Java/Kotlin data models, POJOs, builders, and value objects.
- Pure utility classes and mathematical/algorithmic helpers.
- Standard collections, ring buffers, tree structures, and parsers.
- Interfaces, enums, exceptions, and pure constants.
- Parcelables with pure Java serialization (no native parceling).

These classes have **no JNI/native methods**, **no hardware or Binder IPC dependencies**, and depend only on the Java standard library or foundational Android classes. Enabling them in bulk via policy (`class <name> keepclass`) is low risk, high reward, and dramatically increases Ravenwood API surface coverage out of the box.

The `ravenhelper trivial-finder` tool automates the discovery, classification, and reporting of these candidate classes directly from Soong build outputs and JAR files.

---

## 2. How to Use

### 2.1. Quick Build

To build `ravenhelper` quickly:
```bash
m ravenhelper
```

To ensure both `ravenhelper` and the target framework module / stats CSV are up-to-date:
```bash
m ravenhelper ravenwood-stats-checker
```

### 2.2. Running `trivial-finder`

#### 1. Basic Summary Report
Analyze `framework-minus-apex-for-host` across all threads and view candidate counts per tier:
```bash
ravenhelper trivial-finder --soong-module framework-minus-apex-for-host -j 8
```

#### 2. Generate a Policy Snippet
Generate a ready-to-use policy file with `class <name> keepclass` for all Tier 0 and Tier 1 candidates:
```bash
ravenhelper trivial-finder \
    --soong-module framework-minus-apex-for-host \
    --max-tier 1 \
    --generate-policy /tmp/trivial_candidates.txt \
    -j 8
```

#### 3. Filter Specific Packages
Target only a specific package or subsystem:
```bash
ravenhelper trivial-finder \
    --soong-module framework-minus-apex-for-host \
    --include-package android.util \
    --include-package android.text \
    --out-format list
```

#### 4. Analyze Direct JAR Files
Inspect any arbitrary compiled JAR directly without Soong JSON lookup:
```bash
ravenhelper trivial-finder \
    --in-jar out/soong/.intermediates/frameworks/base/framework-minus-apex/android_common/combined/framework.jar \
    -j 8
```

---

## 3. Soong Module & JAR Resolution

### 3.1. Reading `out/soong/module_bp_java_deps.json`

Soong generates a comprehensive dependency graph in `out/soong/module_bp_java_deps.json` (or `${ANDROID_BUILD_TOP}/out/soong/module_bp_java_deps.json`). Each entry is keyed by the Soong module name (e.g. `"framework-minus-apex-for-host"`), containing:

```json
{
  "framework-minus-apex-for-host": {
    "module_type": "java_library",
    "dependencies": [
      "stable.core.platform.api.stubs",
      "core-lambda-stubs",
      "ext",
      "framework",
      "stable-core-platform-api-stubs-system-modules",
      "framework-minus-apex"
    ],
    "jars": [
      "out/soong/.intermediates/frameworks/base/framework-minus-apex-for-host/android_common/turbine-combined/framework-minus-apex-for-host.jar"
    ],
    "path": [
      "frameworks/base"
    ],
    "static_libs": [
      "framework-minus-apex"
    ]
  }
}
```

### 3.2. Resolution Flow

1. **Locate JSON**: Locate `module_bp_java_deps.json` using the explicit `--soong-deps-json` flag, `$ANDROID_BUILD_TOP/out/soong/module_bp_java_deps.json`, or `$OUT_DIR/soong/module_bp_java_deps.json`.
2. **Lookup Target Module**: Query the JSON by module name (e.g. `--soong-module framework-minus-apex-for-host`).
3. **Extract Output JARs**: Read the `"jars"` field to locate intermediate JARs.
4. **Extract Dependencies & Classpath**: Read `"dependencies"` and `"static_libs"` to locate dependency JARs if needed for deep type resolution.
5. **Validation**: Check that the resolved JARs exist on disk. If absent, prompt the user to build the module (e.g., `m <module-name>`).

---

## 4. Defining "Trivial" Classes: Criteria & Classification

### 4.1. What Makes a Class "Trivial"?

A class is considered a trivial candidate for Ravenwood if it satisfies the following criteria:

| Category | Requirement | Rationale |
| :--- | :--- | :--- |
| **Native Methods** | **0 native methods** (`ACC_NATIVE == 0` on all methods). | Native methods fail on JVM unless backed by Host JNI or redirected via `@RavenwoodRedirect`. |
| **Static Initializer (`<clinit>`)** | Safe `<clinit>`: No `System.loadLibrary`, no native invocations, no immediate calls to device singletons (e.g. `ServiceManager.getServiceOrThrow`). | JVM eagerly runs `<clinit>` upon class loading; unsafe static initializers cause fatal crashes during loading. |
| **Dependencies** | All referenced classes/interfaces/superclasses are either in Java stdlib (`java.*`, `javax.*`), Kotlin stdlib, or the allowed Android baseline. | Ensures the class won't trigger `NoClassDefFoundError` or `ClassNotFoundException` at runtime. |
| **IPC / Hardware** | No direct Binder calls, HIDL/AIDL HAL calls, or direct hardware device interactions. | Ravenwood runs on host JVM without Android hardware drivers or kernel binder. |
| **Reflection / Unsafe** | No low-level native pointer manipulations (e.g. `sun.misc.Unsafe` pointer offsets). | Native pointers and ART-specific memory layout differ on host JVM. |
| **Annotations** | **Ignored**: All annotations are skipped during dependency analysis. | Annotations do not introduce runtime executable dependencies or native linkage issues. |

---

### 4.2. Curated Foundational Android Core (Tier 1 Allowlist)

To prevent the candidate pool from jumping directly from "pure Java" into the thousands of classes supported in full Ravenwood, a curated, hardcoded whitelist of foundational Android core classes forms the boundary for **Tier 1**:

#### 1. Parcel & Bundles (Data Transfer / Serialization)
- `android.os.Parcelable`, `android.os.Parcelable$Creator`, `android.os.Parcelable$ClassLoaderCreator`
- `android.os.Parcel`
- `android.os.Bundle`, `android.os.PersistableBundle`, `android.os.BaseBundle`
- `android.os.BadParcelableException`
- `android.os.ParcelUuid`
- `android.os.PatternMatcher`

#### 2. Collections & Data Structures (`android.util.*`)
- `android.util.ArraySet`, `android.util.ArrayMap`
- `android.util.SparseArray`, `android.util.SparseIntArray`, `android.util.SparseLongArray`, `android.util.SparseBooleanArray`
- `android.util.LongSparseArray`
- `android.util.LruCache`
- `android.util.Pair`
- `android.util.Range`
- `android.util.Size`, `android.util.SizeF`, `android.util.Rational`
- `android.util.Pools`, `android.util.Pools$SimplePool`, `android.util.Pools$SynchronizedPool`
- `android.util.CircularArray`, `android.util.CircularIntArray`
- `android.util.AtomicFile`
- `android.util.FastImmutableArraySet`

#### 3. Core Utilities, Text & Math (`android.util.*`, `android.text.*`)
- `android.util.MathUtils` (`clamp`, `lerp`, `addWithOverflowSupport`, etc.)
- `android.util.Log` (`Log.v`, `Log.d`, `Log.i`, `Log.w`, `Log.e`, `Log.wtf`, `Log.isLoggable`, `Log.getStackTraceString`)
- `android.util.Patterns` (regex patterns for Web, email, phone, IP, domain)
- `android.util.Base64`
- `android.util.TimeUtils` (`formatDuration`, `formatUptime`)
- `android.util.TypedValue`
- `android.util.CharsetUtils`
- `android.text.TextUtils` (`isEmpty`, `equals`, `isDigitsOnly`, `join`, `split`, `trimNoCopy`, `indexOf`, `lastIndexOf`, etc.)

#### 4. Geometry & Coordinate Value Types (`android.graphics.*`)
- `android.graphics.Point`, `android.graphics.PointF`
- `android.graphics.Rect`, `android.graphics.RectF`
- `android.graphics.Insets`

#### 5. Identifiers & Routing Tokens (`android.net.*`, `android.content.*`)
- `android.net.Uri` (and inner classes: `Uri$Builder`, `Uri$StringUri`, `Uri$HierarchicalUri`, `Uri$OpaqueUri`, `Uri$Part`, `Uri$PathPart`)
- `android.content.ComponentName`

#### 6. Annotations Policy: Complete Exclusion
All annotations (e.g. `android.annotation.*`, `androidx.annotation.*`, `java.lang.annotation.*`, custom annotations) are **completely ignored** during dependency scanning. Whether a class, method, or parameter has annotations does not affect its eligibility or tier.

---

### 4.3. Candidate Tiers (Triviality Scoring)

Classes are classified into progressive candidate tiers (Tier 0 to Tier 3) based on their readiness and dependency requirements. **Tiers 4 and 5 are not supported for now**; classes with native methods, unsafe `<clinit>`, or unresolved dependencies are classified as unsupported / non-candidates:

```mermaid
graph TD
    A["Target Module JAR (Bytecode)"] --> B{"Has Native Methods / Unsafe &lt;clinit&gt;?"}
    B -->|Yes| NonTrivial["Unsupported / Non-Candidate (Needs JNI / Redirect / Porting)"]
    B -->|No| C{"Referenced Classes"}
    C -->|Only java.* / javax.* / kotlin.*| Tier0["Tier 0: Pure Java Leaf (100% Plug-and-Play)"]
    C -->|java.* + Curated Allowlist (Parcel, Collections, Utils, Rect, Uri, ComponentName)| Tier1["Tier 1: Foundational Android Core"]
    C -->|java.* + Full Supported API CSV| Tier2["Tier 2: Full Ravenwood Supported API Baseline"]
    C -->|Depends on other candidate classes in same module| Tier3["Tier 3: Self-Contained Cluster (Candidate Group)"]
    C -->|Unresolved external dependencies| NonTrivial
```

#### **Supported Candidate Tiers**

##### **Tier 0: Pure Java Leaf (Zero Android Dependencies)**
- **Definition**: Classes with no native methods and zero external Android framework dependencies (referencing only `java.*`, `javax.*`, `kotlin.*`, or self).
- **Examples**: Pure algorithmic helpers, string/math formatters, pure Java data classes, standalone enums, pure interfaces.
- **Action**: Can be kept unconditionally in policy (`class <name> keepclass`).

##### **Tier 1: Foundational Android Core (Curated Core Allowlist)**
- **Definition**: Classes with no native methods whose dependencies only reference Tier 0 classes or the **Curated Foundational Android Core** whitelist (Section 4.2: `Parcelable`, `Bundle`, `ArraySet`, `ArrayMap`, `MathUtils`, `TextUtils`, `Rect`, `Uri`, `ComponentName`, `Log`, etc.).
- **Examples**: Model classes implementing `Parcelable` with standard fields, utility classes using `android.util.*`, builders, coordinate handlers.
- **Action**: Can be kept immediately in policy (`class <name> keepclass`).

##### **Tier 2: Full Ravenwood API Baseline (Supported API CSV)**
- **Definition**: Classes with no native methods whose dependencies reference any API listed as supported in the Ravenwood API stats CSV (`hoststubgen_framework-minus-apex_apis.csv`).
- **Examples**: Classes depending on broader platform components (e.g. `android.content.Intent`, `android.os.Handler`, `android.os.Message`) that are supported on Ravenwood.
- **Action**: Can be kept in policy (`class <name> keepclass`), subject to dependency verification.

##### **Tier 3: Self-Contained Candidate Clusters**
- **Definition**: Groups of classes in the target module that reference each other, but the entire cluster as a whole has no external unsupported dependencies or native methods.
- **Examples**: A parser package containing 10 interdependent classes (e.g., `Node`, `Parser`, `Tokenizer`, `State`, `Config`) that are self-contained.
- **Action**: Keep the entire cluster / package simultaneously (`class <name> keepclass`).

---

#### **Unsupported Tiers (Not Supported for Now)**

- **Tier 4 (Near-Trivial / Partial Stubs)**: *Not supported for now.* Partial stubbing and single-method throw/remove policies are out of scope for the current automated trivial finder.
- **Tier 5 (Non-Trivial)**: *Not supported for now.* Classes with native methods, unsafe `<clinit>` initializers, or unresolved external dependencies are excluded from candidate pools and flagged as unsupported.

---

## 5. Detecting Already Supported Classes

To avoid re-proposing classes that Ravenwood already supports, `trivial-finder` identifies currently supported classes before reporting new candidates.

### 5.1. Single Source of Truth: HostStubGen Stats CSV

Instead of manually parsing fragmented policy files or inspecting source annotations, `trivial-finder` uses HostStubGen's canonical API stats CSV (`hoststubgen_framework-minus-apex_apis.csv`, produced by `ravenhelper stats`).

The stats CSV is the ultimate source of truth because HostStubGen compiles and unifies all sources of Ravenwood support:
1. **Policy Files**: `ravenwood-framework-policies.txt`, `ravenwood-common-policies.txt` (`keep`, `keepclass`).
2. **Source Code Annotations**: `@RavenwoodKeepWholeClass`, `@RavenwoodKeep`, `@RavenwoodRedirect`.
3. **Special Generators**: `:r` (resource IDs), `:feature_flags` (aconfig flags), `:sysprops` (system properties), and `:aidl` stubs.

### 5.2. Auto-Discovery & Loading

The tool automatically locates the stats CSV at:
```
out/soong/.intermediates/frameworks/base/ravenwood/framework-minus-apex.ravenwood-stats/android_common/gen/hoststubgen_framework-minus-apex_apis.csv
```
(or via `--supported-apis-csv <path>`).

When loading the CSV:
- Any row with `Supported == "1"` or `Policy == "Keep" | "KeepClass"` marks the corresponding `DeclareClass` and full `PackageName.ClassName` as already supported.
- `trivial-finder` stores these in an in-memory lookup set (`alreadyKeptClasses`).

### 5.3. Outer-Class Keep Propagation

When an outer class is kept class-wide (e.g. `android.animation.ValueAnimator` kept via `@RavenwoodKeepWholeClass` or `class ... keepclass`), all nested inner classes (e.g. `ValueAnimator$AnimatorUpdateListener`, `ValueAnimator$RepeatMode`) are also kept by HostStubGen's `ClassWidePolicyPropagatingFilter`.

To mirror this behavior, `trivial-finder` checks outer class prefixes: if `Foo$Bar$Baz` is inspected and `Foo` or `Foo$Bar` is in `alreadyKeptClasses`, `Foo$Bar$Baz` is immediately recognized as already supported.

### 5.4. Annotation Classes & Scope Filtering

- **Annotation Classes**: All `@interface` classes (`Opcodes.ACC_ANNOTATION`) are skipped from candidate generation.
- **Scope Restriction**: By default, only classes in `android.*` and `com.android.*` packages are emitted in the report and generated policy snippets (configurable via `--include-package`).

---

## 6. CLI Design: `ravenhelper trivial-finder`

### 6.1. Usage Syntax

```bash
ravenhelper trivial-finder [options]
```

### 6.2. Options

| Option | Description | Default |
| :--- | :--- | :--- |
| `--soong-module <name>` | Soong module name to analyze (e.g. `framework-minus-apex-for-host`). Repeatable. | (Required unless `--in-jar` is used) |
| `--soong-deps-json <path>` | Path to `module_bp_java_deps.json`. | Auto-detected: `$ANDROID_BUILD_TOP/out/soong/module_bp_java_deps.json` or `out/soong/module_bp_java_deps.json` |
| `--in-jar <path>` | Direct input JAR file path to analyze (alternative or supplement to `--soong-module`). | None |
| `--supported-apis-csv <path>` | Ravenwood supported API CSV (e.g. `hoststubgen_framework-minus-apex_apis.csv`) for already-supported and Tier 2 evaluation. | Auto-detected in Soong intermediates |
| `--include-package <prefix>` | Filter: Only inspect classes matching this package prefix (e.g. `android.util.`, `android.content.res.`). Repeatable. | `android.` and `com.android.` |
| `--exclude-package <prefix>` | Filter: Exclude classes matching this package prefix. Repeatable. | None |
| `--max-tier <0|1|2|3>` | Maximum tier to include in the candidate report. | `1` (Tiers 0 and 1) |
| `--out-format <format>` | Output format: `summary`, `list`, `policy`, `json`, `csv`. | `summary` |
| `--out <path>` | Output file path. If omitted, prints to standard output. | stdout |
| `--generate-policy <path>` | Generate a policy file snippet with `class <name> keepclass` for all eligible candidates. | Optional |
| `-j, --num-shards <n>` | Parallel processing shards. | `1` |

---

## 7. System Architecture & Processing Pipeline

```mermaid
flowchart TD
    subgraph Input Phase
        A1["--soong-module"] --> B1["Soong JSON Resolver"]
        A2["module_bp_java_deps.json"] --> B1
        B1 --> C1["Input JAR(s)"]
        A3["--supported-apis-csv"] --> D1["Supported API DB (CSV)"]
        A4["Curated Core Whitelist (Sections 1-5)"] --> D2["Tier 1 Allowed Set"]
    end

    subgraph Analysis Phase
        C1 --> E1["Concurrent JAR Reader (ASM ClassNodes)"]
        E1 --> F1["Class Structure & Bytecode Inspection"]
        F1 --> G1["Extract Method Opcodes & Field Descriptors"]
        F1 --> G2["Detect Native Methods & <clinit> Invocations"]
        F1 --> G3["Build Class-Level Dependency Graph (Ignore Annotations)"]
    end

    subgraph Classification Engine
        G1 & G2 & G3 & D1 & D2 --> H1["Triviality Evaluator & Tier Scorer"]
        H1 --> I1["Cluster & Closure Resolver (Dependency Closure)"]
        I1 --> J1["Ranked Candidate Pool (Tier 0, Tier 1, Tier 2, etc.)"]
    end

    subgraph Output Phase
        J1 --> K1["Summary Report / Console Stats"]
        J1 --> K2["Policy Snippet Generator: 'class <name> keepclass'"]
        J1 --> K3["JSON / CSV Export for Tooling"]
    end
```

### 7.1. Pipeline Steps

1. **Module Resolution**: Read `module_bp_java_deps.json`, find the target module, and obtain its JAR file path.
2. **Bytecode Extraction**: Use ASM `ClassNode` to parse every `.class` in the JAR.
3. **Symbol & Dependency Graph Construction**:
   - Extract superclass, interfaces, field types, method signatures, exceptions.
   - Walk method bytecode instructions (`INVOKEVIRTUAL`, `INVOKESTATIC`, `INVOKESPECIAL`, `INVOKEINTERFACE`, `GETSTATIC`, `GETFIELD`, `LDC`, `CHECKCAST`, `INSTANCEOF`, `NEW`) to collect all referenced class descriptors.
   - **Ignore all annotations**: Skip visible and invisible runtime/class annotations on classes, methods, and fields.
   - Detect `ACC_NATIVE` methods.
   - Analyze `<clinit>` instructions for suspicious calls (`System.loadLibrary`, native calls, static service registry).
4. **Knowledge Base Matching**:
   - Match referenced symbols against:
     - Tier 0: Java stdlib (`java.*`, `javax.*`), Kotlin stdlib.
     - Tier 1: Curated Foundational Android Core allowlist (Parcel/Bundle, Collections, Math/Text/Log utils, Point/Rect/Insets, Uri, ComponentName).
     - Tier 2: Full Ravenwood supported API CSV (`hoststubgen_framework-minus-apex_apis.csv`).
5. **Tier Scoring & Cluster Resolution**:
   - Resolve interdependent candidates via dependency closure analysis to discover self-contained clusters (Tier 3).
   - Score each class and assign Tiers (Tier 0 to Tier 3, or mark as Unsupported).
6. **Report & Policy Generation**:
   - Emit human-readable statistics (e.g., total classes scanned, already supported, candidates per tier).
   - Generate policy file snippets with `class <class-name> keepclass` ready to be added to [`ravenwood-framework-policies.txt`](file:///android/main-without-vendor8/frameworks/base/ravenwood/texts/ravenwood-framework-policies.txt).
