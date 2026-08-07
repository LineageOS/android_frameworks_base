# Ravenwood Filter Policy Files

While `@RavenwoodKeepWholeClass`, `@RavenwoodReplace`, and other Java/Kotlin annotations are the primary mechanism for configuring Ravenwood runtime behaviors in source code, **policy text files** provide an alternative way to define HostStubGen filtering rules without modifying source files.

Policy files are especially useful for:
*   Generated code (e.g., AIDL interfaces, Sysprops, resource `R` classes, feature flag implementations) where annotations cannot be directly added to source files.
*   External or upstream libraries where modifying source code is impractical.
*   Class and package renaming rules (e.g., repackaging `services.jar` classes).
*   Local testing of annotations. Changes to policy files make the next incremental build a lot faster compared to adding annotations to Java source files, so it's a good way to simulate Ravenwood annotations. Note: when you commit your change, make sure to convert all policies to annotations.

Policy files are parsed by `TextFileFilterPolicyParser.kt` in the HostStubGen toolchain.

---

## General File Syntax

*   **Comments:** Lines starting with `#` are comments. Inline comments (`# comment` after a rule) are supported and are automatically recorded as part of the rule's explanation reason.
*   **Case Insensitivity:** Directives (`class`, `method`, etc.) and basic policies (`keep`, `throw`, etc.) are case-insensitive.

```txt
# This is a full-line comment
class android.app.Activity keepclass # This inline comment is recorded in filter reasons
```

---

## Policy Resolution & Priority

*   **Policy File vs. Annotations:** When a class or member has both source annotations and a policy file directive, the policy file directive takes precedence.
*   **Specificity Priority:** More specific policies win over less specific rules. For example, a class policy or annotation wins over a package policy.

---

## Directives Reference

### 1. `package` / `p`
Defines a default policy for all classes within a package and its sub-packages.

*   **Syntax:** `package <package.name> <policy>` (or `p <package.name> <policy>`)
*   **Restrictions:** Cannot be used with superclass wildcards (`*`), special classes (`:`), substitutions (`!`), or class-load hooks (`~`).

```txt
package android.app keep
package android.content throw
```

---

### 2. `class` / `c`
Defines a class policy and encloses subsequent `method` and `field` directives until the next `class` or `package` directive.

*   **Syntax:** `class <class.name> [<policy>]` (or `c <class.name> [<policy>]`)
*   **Enclosing Class:** If `<policy>` is omitted, `class <class.name>` specifies the class for subsequent `method` and `field` rules without applying a policy to the class itself.

```txt
class android.app.Activity keepclass
    method onCreate (Landroid/os/Bundle;)V keep
    method onDestroy ()V keep
```

#### Superclass Wildcards (`*`)
Applies a policy to all classes that extend or implement the specified superclass or interface.
*   **Syntax:** `class *<super.class.name> <policy>`

```txt
# Keep all subclasses of FrameworkService
class *com.android.server.FrameworkService keepclass
```

---

### 3. `method` / `m`
Defines a policy for a method within the enclosing class.

*   **Syntax:** `method <methodName> [<descriptor>] <policy>` (or `m <methodName> [<descriptor>] <policy>`)
*   **Wildcard Descriptor:** If `<descriptor>` is omitted, the policy applies to all methods named `<methodName>` regardless of parameter signature (`*`).

```txt
class android.app.Activity
    method onCreate (Landroid/os/Bundle;)V keep
    method onDestroy keep # Matches onDestroy() with any signature
```

---

### 4. `field` / `f`
Defines a policy for a field within the enclosing class.

> [!NOTE]
> Field policies are rarely needed.

*   **Syntax:** `field <fieldName> <policy>` (or `f <fieldName> <policy>`)
*   **Prerequisite:** Must follow a `class` directive.

```txt
class android.os.Build
    field TYPE keep
    field VERSION_CODES keep
```

---

### 5. `rename` / `r`
Renames matching classes or packages during HostStubGen processing (used instead of JarJar to avoid renaming references to non-existent classes).

*   **Syntax:** `rename <prefixPattern> <newPrefix>`
*   **Prefix Matching:** `<prefixPattern>` is evaluated as a regular expression prefix (`.*` is implicitly appended).
*   **Negative Rules:** A single `/` for `<newPrefix>` acts as an empty/negative suffix, preventing subsequent renames from applying.

```txt
# Repackage all classes in services.jar under repackaged/ravenwood/
rename .* repackaged/ravenwood/services/
```

---

### 6. `signature` / `sig` / `s`
A shorthand directive that combines a class context and method declaration into a single line.

*   **Syntax:** `signature <class.name>.<methodName>[<descriptor>] [<policy>]` (or `sig` / `s`)
*   **Default Policy:** If `<policy>` is omitted, it defaults to `keep`.
*   **Wildcard Descriptor:** Can specify method name with or without the JVM `(...)` descriptor.

```txt
# Shorthand for keeping specific methods
sig android.app.ActionBar$LayoutParams.<init>(II)V keep
s android.app.ActionBar.onDestroy # Implicitly applies "keep" with wildcard descriptor
```

---

### 7. Special Generated Class Types (`:`)
Applies a policy to specific categories of generated classes across the codebase:
*   `:aidl <policy>` — Applies to all AIDL-generated interfaces and stubs.
*   `:feature_flags <policy>` — Applies to all generated feature flag implementations.
*   `:sysprops <policy>` — Applies to all generated sysprops classes.
*   `:r <policy>` — Applies to all Android resource `R` classes.

```txt
class :aidl keepclass
class :feature_flags keepclass
class :sysprops keepclass
class :r keepclass
```

---

## Policies Reference

To avoid confusion about which policy names can apply to which elements, the supported policies are organized below by element type (Single Class, Multi-Class, Method, and Field).

### 1. Single Class Policies
These policies can be applied to individual `class` directives:

| Policy Name | Short / Alias | Description |
| :--- | :--- | :--- |
| **`keep`** | `k` | Keep the class itself in the output jar (the opposite of `remove`). Does not determine or affect member (field/method) policies. |
| **`keepclass`** | `kc` | Keep the class definition along with all of its fields and methods intact. |
| **`throw`** | `t` | All methods in the class throw an exception by default. |
| **`ignore`** | `i` | All methods in the class are replaced with a no-op implementation by default. |
| **`remove`** | `r` | Remove class completely from generated bytecode. |
| **`experimental`** | `exp` | Mark class as experimental. |
| **`allow-annotation`** | - | Permit Ravenwood annotations on this class. |
| **`!<targetClass>`** | - | Class redirection (`class` directives only). Maps to `@RavenwoodRedirectionClass`. |
| **`~<callbackMethod>`** | - | Class-load hook (`class` directives only). |

#### Class Redirection (`!<targetClass>`)
Redirects references from a class to a companion redirection class (equivalent to `@RavenwoodRedirectionClass`).
*   **Syntax:** `class <class.name> !<target.class.name>`

```txt
class com.android.server.SystemConfig !com.android.server.SystemConfig_ravenwood
```

#### Class-Load Hook (`~<callbackMethod>`)
Registers a callback method to be invoked when the class is loaded by the JVM.
*   **Syntax:** `class <class.name> ~<callbackMethod>`

---

### 2. Multi-Class Policies
Multi-class policies apply rules across sets of classes. They encompass **packages** (`package <pkg>`), **special generated class categories** (`:aidl`, `:feature_flags`, `:sysprops`, `:r`), and **subclass hierarchies** (`class *<SuperClass>`):

| Policy Name | Short / Alias | Description |
| :--- | :--- | :--- |
| **`keep`** | `k` | Keep matching classes themselves in the output jar (the opposite of `remove`). Does not determine or affect member (field/method) policies. |
| **`keepclass`** | `kc` | Keep matching class definitions along with all of their fields and methods intact. |
| **`throw`** | `t` | All methods in matching classes throw an exception by default. |
| **`ignore`** | `i` | All methods in matching classes are replaced with no-op implementations by default. |
| **`remove`** | `r` | Remove matching classes completely from generated bytecode. |
| **`experimental`** | `exp` | Mark matching classes as experimental. |
| **`allow-annotation`** | - | Permit Ravenwood annotations on matching classes. |

> [!NOTE]
> Class redirection (`!`) and class-load hooks (`~`) are **not** supported in multi-class policies. All multi-class rules are evaluated early in the filter evaluation chain via `MultiClassFilter`, ensuring that any single class policy takes precedence over a multi-class rule.

#### Package Policies (`package <pkg> <policy>`)
Applies a default policy to all classes in a package and its sub-packages.

#### Special Class Group Policies (`class :<type> <policy>`)
Applies a policy to generated class categories (`:aidl`, `:feature_flags`, `:sysprops`, `:r`).

#### Subclass Policies (`class *<SuperClass> <policy>`)
Applies a policy to all classes extending or implementing `<SuperClass>`.

---

### 3. Method Policies
These policies can be applied to `method` directives (as well as `signature` shorthand rules):

| Policy Name | Short / Alias | Description |
| :--- | :--- | :--- |
| **`keep`** | `k` | Keep method implementation intact as-is. |
| **`throw`** | `t` | Replace method implementation with throwing an exception. |
| **`ignore`** | `i` | Replace method implementation with a no-op returning default/zero/null. |
| **`remove`** | `r` | Remove method completely from generated bytecode. |
| **`redirect`** | `rdr` | Redirect method call to a companion method in the redirection class. |
| **`experimental`** | `exp` | Mark method as an experimental API. |
| **`allow-annotation`** | - | Permit Ravenwood annotations on this method. |
| **`@<target>`** | - | Method substitution. In-class replacement (`@<methodName>`) or out-of-class redirection (`@<targetClass>.<methodName>`). |

> [!NOTE]
> Notice that `keepclass` (`kc`) is **not** valid on methods.

#### Method Substitution / Redirection (`@<target>`)
Replaces method implementation with another target method using the `@` prefix:
*   **In-Class Replacement (`@<targetMethodName>`):** When the target name has no period (`.`), replaces calls to `<methodName>` with `<targetMethodName>` within the same class (equivalent to `@RavenwoodReplace`).
*   **Out-of-Class Replacement (`@<targetClass>.<targetMethodName>`):** When the target name contains a period (`.`), redirects calls to `<targetMethodName>` on `<targetClass>`.

```txt
class android.os.Process
    # In-class replacement
    method isSystemProcess ()Z @isSystemProcess$ravenwood keep
    # Out-of-class redirection
    method getUidForName (Ljava/lang/String;)I @android.os.Process_ravenwood.getUidForName
```

---

### 4. Field Policies
Fields support a restricted subset of policies:

> [!NOTE]
> Field policies are rarely needed.

| Policy Name | Short / Alias | Description |
| :--- | :--- | :--- |
| **`keep`** | `k` | Keep field intact in generated Ravenwood output jar. |
| **`remove`** | `r` | Remove field completely from generated bytecode. |

> [!NOTE]
> `throw`, `ignore`, `redirect`, `experimental`, and `allow-annotation` are **not** supported on fields.

---

## Complete Example

```txt
# Common policy for generated code
class :aidl keepclass
class :feature_flags keepclass
class :sysprops keepclass
class :r keepclass

# Package-wide default policy
package com.android.internal.util keep

# Class redirection and method rules
class com.android.server.SystemConfig !com.android.server.SystemConfig_ravenwood
    method getInstance ()Lcom/android/server/SystemConfig; keep

# Subclass rules
class *com.android.server.SystemService keepclass

# Signature shorthand
sig android.app.Activity.<init>()V keep
s android.app.Activity.<clinit>()V throw
```
